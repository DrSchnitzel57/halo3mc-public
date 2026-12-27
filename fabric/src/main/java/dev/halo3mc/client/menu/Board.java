package dev.halo3mc.client.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.client.fx.FxPicture;
import dev.halo3mc.client.hud.HudCanvas;
import dev.halo3mc.client.hud.HudFont;
import dev.halo3mc.client.model.HaloTextures;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix3x2f;

/**
 * One of Halo's own screens ({@code screens.json}), drawn the way its file says: its panels, letters and lists, how
 * they slide in and how the chosen row glows. Everything is measured in the 1152 by 640 dots of the picture Halo paints
 * its screens on, all of which fills the window.
 */
public final class Board {
    /** What a screen shows beyond what its file says. */
    public interface Facts {
        /** The words of a text; null for those of the file. */
        default String words(Piece piece) {
            return null;
        }

        default boolean shows(Piece piece) {
            return true;
        }

        /** The same for a piece of a group, where that makes a difference. */
        default boolean shows(String group, Piece piece) {
            return shows(piece);
        }

        /** Whether a piece of a list's row is there. */
        default boolean shows(Piece piece, Row row) {
            return true;
        }

        /** What a piece of a list's row is coloured with, 0xAARRGGBB. */
        default int tint(Piece piece, int row) {
            return 0xFFFFFFFF;
        }

        /** Which of a picture's sprites. */
        default int sprite(Piece piece) {
            return piece.frame;
        }

        /** A picture other than the file's own. */
        default HaloTextures.Entry picture(Piece piece) {
            return null;
        }

        /** How much higher up a picture begins than the file has it. */
        default float raised(Piece piece) {
            return 0.0f;
        }

        /** The rows of a list. */
        default List<Row> rows(Lines list) {
            return List.of();
        }
    }

    /** A row of a list: its words, how long ago the choice came to it or left it, and where it stands from the list's corner. */
    public record Row(String words, boolean chosen, boolean open, float since, float x, float y) {
    }

    /** How something changes: key frames of time and values. */
    private record Track(float[][] keys, boolean loops, boolean swings) {
        static Track of(JsonObject o, String name) {
            if (!o.has(name)) {
                return null;
            }
            JsonObject t = o.getAsJsonObject(name);
            JsonArray rows = t.getAsJsonArray("keys");
            float[][] keys = new float[rows.size()][];
            for (int i = 0; i < keys.length; i++) {
                JsonArray r = rows.get(i).getAsJsonArray();
                keys[i] = new float[r.size()];
                for (int k = 0; k < keys[i].length; k++) {
                    keys[i][k] = r.get(k).getAsFloat();
                }
            }
            int how = t.has("loops") ? t.get("loops").getAsInt() : 0;
            return new Track(keys, (how & 1) != 0, (how & 2) != 0);
        }

        float value(float at, int which) {
            float[] last = keys[keys.length - 1];
            if (loops && last[0] > 0.0f) {
                at = at % last[0];
            } else if (swings && last[0] > 0.0f) {
                at = at % (2.0f * last[0]);
                at = at > last[0] ? 2.0f * last[0] - at : at;
            }
            for (int i = 1; i < keys.length; i++) {
                if (at < keys[i][0]) {
                    float share = Math.clamp((at - keys[i - 1][0]) / Math.max(1.0e-4f, keys[i][0] - keys[i - 1][0]), 0.0f, 1.0f);
                    share = share * share * (3.0f - 2.0f * share);
                    return keys[i - 1][1 + which] + (keys[i][1 + which] - keys[i - 1][1 + which]) * share;
                }
            }
            return last[1 + which];
        }
    }

    private record Moves(Track colour, Track move, Track scale) {
    }

    /** A picture or a line of text. */
    public static final class Piece {
        static final int LEFT = 8, RIGHT = 16, CAPITALS = 64, WRAPS = 8192, NO_SHADOW = 65536, FITS = 8, SOFTENS = 16;

        public final boolean text;
        public final String name;
        public final float[] box = new float[4];
        public final String says;
        public final String font;
        public final int frame;
        final int flags;
        final int depth;
        final int sequence;
        final Map<String, Moves> moves;
        final int blend;
        final String colour;
        final String tex;

        Piece(JsonObject o, List<Map<String, Moves>> all) {
            text = "text".equals(string(o, "kind"));
            name = string(o, "name");
            box(o, box);
            says = string(o, "says");
            font = string(o, "font");
            flags = whole(o, "flags");
            depth = whole(o, "depth");
            sequence = whole(o, "sequence");
            frame = whole(o, "frame");
            blend = whole(o, "blend");
            colour = string(o, "colour");
            tex = string(o, "tex");
            moves = o.has("moves") ? all.get(whole(o, "moves") - 1) : Map.of();
        }
    }

    /** A list and what each of its rows looks like. */
    public static final class Lines {
        public final String of;
        public final float x;
        public final float y;
        /** Where the file has its rows. */
        public final float[][] rows;
        final List<Piece> skin = new ArrayList<>();

        Lines(JsonObject o, List<Map<String, Moves>> all) {
            of = string(o, "of");
            float[] box = new float[4];
            box(o, box);
            x = box[0];
            y = box[1];
            JsonArray r = o.getAsJsonArray("rows");
            rows = new float[r.size()][];
            for (int i = 0; i < rows.length; i++) {
                rows[i] = new float[] {r.get(i).getAsJsonArray().get(0).getAsFloat(), r.get(i).getAsJsonArray().get(1).getAsFloat()};
            }
            o.getAsJsonArray("skin").forEach(p -> skin.add(new Piece(p.getAsJsonObject(), all)));
        }
    }

    private record Group(String name, float x, float y, List<Piece> pieces, List<Lines> lists) {
        static Group of(JsonObject o, List<Map<String, Moves>> all) {
            float[] box = new float[4];
            box(o, box);
            List<Piece> pieces = new ArrayList<>();
            List<Lines> lists = new ArrayList<>();
            o.getAsJsonArray("pieces").forEach(p -> pieces.add(new Piece(p.getAsJsonObject(), all)));
            if (o.has("lists")) {
                o.getAsJsonArray("lists").forEach(l -> lists.add(new Lines(l.getAsJsonObject(), all)));
            }
            return new Group(string(o, "name"), box[0], box[1], pieces, lists);
        }
    }

    private record Sprites(float wide, float high, float[][][] rows) {
    }

    private static Map<String, Board> boards;
    private static final Map<String, Integer> COLOURS = new HashMap<>();
    private static final Map<String, String> SOUNDS = new HashMap<>();
    private static final Map<String, Sprites> PICTURES = new HashMap<>();
    private static int shadow = 0x80000000;

    /** The screen's corner from the middle of the picture. */
    private final float left;
    private final float top;
    private final List<Group> groups = new ArrayList<>();
    private final Map<String, String> words = new HashMap<>();

    private Board(JsonObject o, List<Map<String, Moves>> all) {
        float[] box = new float[4];
        box(o, box);
        left = box[0];
        top = box[1];
        o.getAsJsonArray("groups").forEach(g -> groups.add(Group.of(g.getAsJsonObject(), all)));
        o.getAsJsonObject("words").entrySet().forEach(w -> words.put(w.getKey(), w.getValue().getAsString()));
    }

    // ------------------------------------------------------------------ reading

    private static String string(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsString() : "";
    }

    private static int whole(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsInt() : 0;
    }

    private static void box(JsonObject o, float[] out) {
        JsonArray b = o.getAsJsonArray("box");
        for (int i = 0; b != null && i < 4; i++) {
            out[i] = b.get(i).getAsFloat();
        }
    }

    private static int colour(JsonArray argb) {
        int out = 0;
        for (int i = 0; i < 4; i++) {
            out = out << 8 | Math.clamp(Math.round(argb.get(i).getAsFloat() * 255.0f), 0, 255);
        }
        return out;
    }

    private static void load() {
        if (boards != null) {
            return;
        }
        boards = new HashMap<>();
        try {
            byte[] file = HaloFiles.read("screens.json");
            if (file == null) {
                return;
            }
            JsonObject o = JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject();
            List<Map<String, Moves>> all = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("moves")) {
                Map<String, Moves> states = new HashMap<>();
                e.getAsJsonObject().entrySet().forEach(s -> {
                    JsonObject m = s.getValue().getAsJsonObject();
                    states.put(s.getKey(), new Moves(Track.of(m, "colour"), Track.of(m, "move"), Track.of(m, "scale")));
                });
                all.add(states);
            }
            o.getAsJsonObject("colours").entrySet().forEach(c -> COLOURS.put(c.getKey(), colour(c.getValue().getAsJsonArray())));
            shadow = colour(o.getAsJsonArray("shadow"));
            o.getAsJsonObject("sounds").entrySet().forEach(s -> SOUNDS.put(s.getKey(), s.getValue().getAsString()));
            o.getAsJsonObject("pictures").entrySet().forEach(p -> {
                JsonObject s = p.getValue().getAsJsonObject();
                JsonArray rows = s.getAsJsonArray("sprites");
                float[][][] sprites = new float[rows.size()][][];
                for (int i = 0; i < sprites.length; i++) {
                    JsonArray row = rows.get(i).getAsJsonArray();
                    sprites[i] = new float[row.size()][7];
                    for (int j = 0; j < sprites[i].length; j++) {
                        for (int k = 0; k < 7; k++) {
                            sprites[i][j][k] = row.get(j).getAsJsonArray().get(k).getAsFloat();
                        }
                    }
                }
                PICTURES.put(p.getKey(), new Sprites(s.getAsJsonArray("size").get(0).getAsFloat(), s.getAsJsonArray("size").get(1).getAsFloat(), sprites));
            });
            o.getAsJsonObject("screens").entrySet().forEach(s -> boards.put(s.getKey(), new Board(s.getValue().getAsJsonObject(), all)));
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.error("Could not read Halo's screens", e);
        }
    }

    /** One of Halo's screens by our short name for it; null without the files. */
    public static Board of(String name) {
        load();
        return boards.get(name);
    }

    /** The files changed. */
    public static void forget() {
        boards = null;
        COLOURS.clear();
        SOUNDS.clear();
        PICTURES.clear();
    }

    /** What the interface sounds like, by Halo's names: {@code button a}, {@code cursor sound up-down}. */
    public static String sound(String what) {
        load();
        return SOUNDS.getOrDefault(what, "");
    }

    /** One of Halo's named colours, 0xAARRGGBB. */
    public static int colour(String name) {
        load();
        return COLOURS.getOrDefault(name, 0xFFEBEBEB);
    }

    public String words(String id) {
        return words.get(id);
    }

    public Lines list(String of) {
        for (Group g : groups) {
            for (Lines l : g.lists) {
                if (l.of.equals(of)) {
                    return l;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ drawing

    /** How many of Halo's lines tall a window is taken to be; narrow ones show everything smaller. */
    public static float lines(int width, int height) {
        return Math.max(640.0f, 1152.0f * height / Math.max(1, width));
    }

    /** Where the corner of a list is, in the lines of this window. */
    public float[] corner(Lines list, int width, int height) {
        float high = lines(width, height);
        for (Group g : groups) {
            if (g.lists.contains(list)) {
                return new float[] {high * width / height * 0.5f + left + g.x + list.x, high * 0.5f + top + g.y + list.y};
            }
        }
        return new float[2];
    }

    private record Drawn(int depth, int order, Runnable what) {
    }

    /**
     * Draws all of it over a picture.
     *
     * @param phase what it is doing: {@code to} coming, {@code from} going, {@code back-to} coming back
     * @param since seconds since that began
     */
    public void draw(RenderTarget target, HudCanvas canvas, String phase, float since, float now, Facts facts) {
        float high = lines(target.width, target.height);
        float shrink = 720.0f / high;
        float wide = high * target.width / Math.max(1, target.height);
        canvas.beginFlat(target.width, target.height);
        Matrix3x2f to = new Matrix3x2f().scale(shrink).translate(wide * 0.5f + left, high * 0.5f + top);
        List<Drawn> all = new ArrayList<>();
        GpuTextureView[] soft = new GpuTextureView[1];
        for (Group g : groups) {
            Matrix3x2f here = new Matrix3x2f(to).translate(g.x, g.y);
            float[] edges = {-wide * 0.5f - left - g.x, -high * 0.5f - top - g.y, wide * 0.5f - left - g.x, high * 0.5f - top - g.y};
            for (Piece p : g.pieces) {
                if (facts.shows(g.name, p)) {
                    if (!p.text && (p.flags & Piece.SOFTENS) != 0 && soft[0] == null) {
                        soft[0] = FxPicture.INSTANCE.soften(target);
                    }
                    all.add(new Drawn(p.depth, all.size(), () -> piece(canvas, target, here, p, facts, facts.words(p), phase, since, "", 0.0f, now, soft[0], edges, 0xFFFFFFFF)));
                }
            }
            for (Lines l : g.lists) {
                int number = 0;
                for (Row r : facts.rows(l)) {
                    int which = number++;
                    Matrix3x2f at = new Matrix3x2f(here).translate(l.x + r.x, l.y + r.y);
                    String state = (r.open ? "" : "disabled-") + (r.chosen ? "focused" : "unfocused");
                    for (Piece p : l.skin) {
                        if (facts.shows(p, r)) {
                            all.add(new Drawn(p.depth, all.size(), () -> piece(canvas, target, at, p, facts, r.words, phase, since, state, r.since, now, null, null,
                                    facts.tint(p, which))));
                        }
                    }
                }
            }
        }
        all.sort(Comparator.comparingInt(Drawn::depth).thenComparingInt(Drawn::order));
        all.forEach(d -> d.what.run());
        canvas.endFlat(target);
    }

    private void piece(HudCanvas canvas, RenderTarget target, Matrix3x2f to, Piece p, Facts facts, String words, String phase, float since,
                       String state, float stateSince, float now, GpuTextureView soft, float[] edges, int argb) {
        float[] tint = {(argb >>> 24) / 255.0f, (argb >> 16 & 255) / 255.0f, (argb >> 8 & 255) / 255.0f, (argb & 255) / 255.0f};
        boolean painted = false;
        float x = 0.0f;
        float y = 0.0f;
        for (int i = 0; i < 3; i++) {
            Moves m = i == 0 ? p.moves.get(phase) : i == 1 ? p.moves.get(state) : state.equals("unfocused") ? p.moves.get("control-lost-focus") : null;
            if (m == null) {
                continue;
            }
            float at = i == 0 ? since : i == 1 ? now : stateSince;
            if (i == 2 && m.colour != null) {
                // Fading out after the choice left it takes the place of being plainly off.
                if (stateSince >= m.colour.keys[m.colour.keys.length - 1][0]) {
                    continue;
                }
                Arrays.fill(tint, 1.0f);
            }
            if (m.colour != null) {
                for (int c = 0; c < 4; c++) {
                    tint[c] *= m.colour.value(at, c);
                }
                painted |= i == 1;
            }
            if (m.move != null) {
                x += m.move.value(at, 0);
                y += m.move.value(at, 1);
            }
        }
        if (tint[0] <= 0.002f) {
            return;
        }
        Matrix3x2f here = x == 0.0f && y == 0.0f ? to : new Matrix3x2f(to).translate(x, y);
        if (p.text) {
            text(canvas, here, p, words == null ? this.words.getOrDefault(p.says, "") : words, tint, painted);
        } else {
            picture(canvas, target, here, p, facts, tint, soft, edges);
        }
    }

    /** Draws a few words of a menu's own over what is there. */
    public static void say(RenderTarget target, HudCanvas canvas, List<Word> words) {
        float shrink = 720.0f / lines(target.width, target.height);
        canvas.beginFlat(target.width, target.height);
        HudCanvas.Paint paint = new HudCanvas.Paint();
        for (Word w : words) {
            HudFont font = HudFont.of(w.font);
            if (font != null) {
                Matrix3x2f at = new Matrix3x2f().scale(shrink).translate(w.x, w.y);
                float alpha = (w.argb >>> 24) / 255.0f;
                canvas.text(font, w.words, new Matrix3x2f(at).translate(1.0f, 1.0f), w.pin, -1.0f,
                        paint.set(HudCanvas.Kind.LETTERS, alpha * (shadow >>> 24) / 255.0f, shadow | 0xFF000000));
                canvas.text(font, w.words, at, w.pin, -1.0f, paint.set(HudCanvas.Kind.LETTERS, alpha, w.argb | 0xFF000000));
            }
        }
        canvas.endFlat(target);
    }

    /** Words at a place, in lines; {@code pin} is -1 to start there, 0 to be centred on it and 1 to end there. */
    public record Word(String words, float x, float y, float pin, String font, int argb) {
        public float wide() {
            HudFont f = HudFont.of(font);
            return f == null ? 0.0f : f.width(words);
        }
    }

    private static int mix(int argb, float[] tint) {
        int out = 0;
        for (int i = 0; i < 4; i++) {
            out = out << 8 | Math.clamp(Math.round((argb >>> 24 - i * 8 & 255) * tint[i]), 0, 255);
        }
        return out;
    }

    private static void text(HudCanvas canvas, Matrix3x2f to, Piece p, String words, float[] tint, boolean painted) {
        HudFont font = HudFont.of(p.font.isEmpty() ? "body_text" : p.font);
        if (words.isEmpty() || font == null) {
            return;
        }
        if ((p.flags & Piece.CAPITALS) != 0) {
            words = words.toUpperCase(java.util.Locale.ROOT);
        }
        int argb = mix(painted ? 0xFFFFFFFF : colour(p.colour), tint);
        boolean start = (p.flags & Piece.LEFT) != 0;
        boolean end = (p.flags & Piece.RIGHT) != 0;
        float pin = start ? -1.0f : end ? 1.0f : 0.0f;
        float x = start ? p.box[0] : end ? p.box[2] : (p.box[0] + p.box[2]) * 0.5f;
        if ((p.flags & Piece.WRAPS) != 0 && p.box[2] - p.box[0] > 1.0f && (words.indexOf('\n') >= 0 || font.width(words) > p.box[2] - p.box[0])) {
            float y = p.box[1];
            for (String line : wrap(font, words, p.box[2] - p.box[0])) {
                line(canvas, font, line, new Matrix3x2f(to).translate(x, y), pin, argb, (p.flags & Piece.NO_SHADOW) == 0);
                y += font.height();
            }
            return;
        }
        line(canvas, font, words, new Matrix3x2f(to).translate(x, p.box[1]), pin, argb, (p.flags & Piece.NO_SHADOW) == 0);
    }

    private static List<String> wrap(HudFont font, String words, float wide) {
        List<String> out = new ArrayList<>();
        for (String own : words.split("\n")) {
            String line = "";
            for (String w : own.split(" ")) {
                String longer = line.isEmpty() ? w : line + " " + w;
                if (!line.isEmpty() && font.width(longer) > wide) {
                    out.add(line);
                    line = w;
                } else {
                    line = longer;
                }
            }
            out.add(line);
        }
        return out;
    }

    private static void line(HudCanvas canvas, HudFont font, String words, Matrix3x2f at, float pin, int argb, boolean shaded) {
        HudCanvas.Paint paint = new HudCanvas.Paint();
        float alpha = (argb >>> 24) / 255.0f;
        if (shaded) {
            canvas.text(font, words, new Matrix3x2f(at).translate(1.0f, 1.0f), pin, -1.0f,
                    paint.set(HudCanvas.Kind.LETTERS, alpha * (shadow >>> 24) / 255.0f, shadow | 0xFF000000));
        }
        canvas.text(font, words, at, pin, -1.0f, paint.set(HudCanvas.Kind.LETTERS, alpha, argb | 0xFF000000));
    }

    private static void picture(HudCanvas canvas, RenderTarget target, Matrix3x2f to, Piece p, Facts facts, float[] tint, GpuTextureView soft,
                                float[] edges) {
        int argb = mix(0xFFFFFFFF, tint);
        HudCanvas.Paint paint = new HudCanvas.Paint().set(p.blend == 1 ? HudCanvas.Kind.ADDED : HudCanvas.Kind.PICTURE, (argb >>> 24) / 255.0f, argb | 0xFF000000);
        HaloTextures.Entry entry = facts.picture(p);
        if (entry == null && !p.tex.isEmpty()) {
            entry = HaloTextures.get(p.tex);
        }
        if (entry == null || !entry.ready()) {
            return;
        }
        float[] box = p.box.clone();
        box[1] -= facts.raised(p);
        reach(box, edges);
        if (soft != null && (p.flags & Piece.SOFTENS) != 0) {
            org.joml.Vector2f a = to.transformPosition(new org.joml.Vector2f(box[0], box[1]));
            org.joml.Vector2f b = to.transformPosition(new org.joml.Vector2f(box[2], box[3]));
            canvas.blur(soft, a.x, a.y, b.x, b.y, target.width, target.height, paint);
            return;
        }
        float[] s = {0.0f, 0.0f, 1.0f, 1.0f, 0.5f, 0.5f, 0.0f};
        Sprites known = PICTURES.get(p.tex);
        float wide = entry.view(0).getWidth(0);
        float high = entry.view(0).getHeight(0);
        if (known != null) {
            float[][] row = known.rows[Math.clamp(p.sequence, 0, known.rows.length - 1)];
            int which = facts.sprite(p);
            if (which < 0) {
                return;
            }
            s = row[Math.floorMod(which, row.length)];
            wide = known.wide;
            high = known.high;
        }
        boolean fits = ((p.flags & Piece.FITS) != 0 || p.tex.isEmpty()) && p.box[2] > p.box[0];
        float x1 = fits ? box[2] : p.box[0] + s[2] * wide;
        float y1 = fits ? box[3] : p.box[1] + s[3] * high;
        canvas.quad(entry, (int) s[6], to, box[0], box[1], x1, y1, s[0], s[1], s[0] + s[2], s[1] + s[3], paint);
    }

    /** What goes from one side of Halo's picture to the other does so in a window of any shape. */
    private static void reach(float[] box, float[] edges) {
        if (edges == null) {
            return;
        }
        float wide = 1152.0f, high = 640.0f, slack = 12.0f;
        for (int i = 0; i < 2; i++) {
            float middle = (edges[i] + edges[i + 2]) * 0.5f, half = (i == 0 ? wide : high) * 0.5f - slack;
            if (box[i] <= middle - half && box[i + 2] >= middle + half) {
                box[i] = Math.min(box[i], edges[i]);
                box[i + 2] = Math.max(box[i + 2], edges[i + 2]);
            }
        }
    }
}
