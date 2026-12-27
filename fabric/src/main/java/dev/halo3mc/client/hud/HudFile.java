package dev.halo3mc.client.hud;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.model.HaloModels;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Halo's HUD as its artists wrote it down ({@code converter/h3ek/hud.py}). */
public final class HudFile {
    /** The picture everything is laid out on, whatever the window's size. */
    public static final float HIGH = 720.0f;
    public static final float WIDE = 1280.0f;

    /** A bitmap: its size, and by sequence and frame each sprite's left, top, width, height, pin x and pin y. */
    public record Sheet(String path, float wide, float high, float[][][] sprites) {
        float[] sprite(int sequence, int frame) {
            float[][] row = sprites[Math.clamp(sequence, 0, sprites.length - 1)];
            return row[Math.floorMod(frame, row.length)];
        }
    }

    /** Where something hangs. */
    public record Place(String anchor, float pinX, float pinY, float x, float y, float scaleX, float scaleY) {
        static final Place NONE = new Place("parent", 0.0f, 0.0f, 0.0f, 0.0f, 1.0f, 1.0f);
    }

    /** One thing changing over time: key frames of the same few numbers. */
    public record Track(int[] at, float[][] value) {
        void read(float time, float[] out) {
            int last = at.length - 1;
            int i = 0;
            while (i < last && time >= at[i + 1]) {
                i++;
            }
            if (i == last || time <= at[i]) {
                System.arraycopy(value[i], 0, out, 0, value[i].length);
                return;
            }
            float t = (time - at[i]) / Math.max(1, at[i + 1] - at[i]);
            for (int k = 0; k < value[i].length; k++) {
                out[k] = value[i][k] + (value[i + 1][k] - value[i][k]) * t;
            }
        }
    }

    /** A movement of a widget; any track may be missing. */
    public static final class Motion {
        public final boolean loops;
        public final boolean swings;
        public final int length;
        final Track position;
        final Track turn;
        final Track scale;
        final Track alpha;
        final Track flash;
        final Track texture;

        Motion(JsonObject o) {
            List<String> flags = strings(o, "flags");
            loops = flags.contains("loop");
            swings = flags.contains("loop_seesaw");
            position = track(o, "position", 0.0f, "position", 3);
            turn = track(o, "rotation", 0.0f, "rotation", 3);
            scale = track(o, "scale", 0.0f, "scale", 2);
            alpha = track(o, "alpha", 0.0f, "scalar_value", 1);
            flash = track(o, "flash", 0.0f, "scalar_value", 1);
            texture = texture(o);
            int most = 0;
            for (Track t : new Track[] {position, turn, scale, alpha, flash, texture}) {
                most = t == null ? most : Math.max(most, t.at[t.at.length - 1]);
            }
            length = most;
        }

        private static Track track(JsonObject o, String key, float usual, String what, int size) {
            JsonArray frames = frames(o, key);
            if (frames == null) {
                return null;
            }
            int[] at = new int[frames.size()];
            float[][] value = new float[frames.size()][];
            for (int i = 0; i < at.length; i++) {
                JsonObject f = frames.get(i).getAsJsonObject();
                at[i] = (int) number(f, "time_offset", 0.0f);
                value[i] = size == 1 ? new float[] {number(f, what, usual)} : numbers(f, what, size, usual);
            }
            return new Track(at, value);
        }

        /** How much of the picture is seen, and from where. */
        private static Track texture(JsonObject o) {
            JsonArray frames = frames(o, "texture");
            if (frames == null) {
                return null;
            }
            int[] at = new int[frames.size()];
            float[][] value = new float[frames.size()][];
            for (int i = 0; i < at.length; i++) {
                JsonObject f = frames.get(i).getAsJsonObject();
                at[i] = (int) number(f, "time_offset", 0.0f);
                float[] scale = numbers(f, "texture_scale", 2, 1.0f);
                float[] from = numbers(f, "texture_offset", 2, 0.0f);
                value[i] = new float[] {scale[0], scale[1], from[0], from[1]};
            }
            return new Track(at, value);
        }

        private static JsonArray frames(JsonObject o, String key) {
            if (!o.has(key) || o.getAsJsonArray(key).isEmpty()) {
                return null;
            }
            JsonObject first = o.getAsJsonArray(key).get(0).getAsJsonObject();
            return first.has("keyframes") ? first.getAsJsonArray("keyframes") : null;
        }
    }

    /** A movement and what drives it: 0 time, 1 or 2 one of the widget's own values. */
    public record Moves(Motion motion, int by) {
    }

    /** How a widget is coloured. */
    public static final class Look {
        static final Look NONE = new Look(new JsonObject());
        public final HudCanvas.Kind kind;
        public final String a;
        public final String b;
        final float[] scalar = new float[4];
        final int[] colour = new int[4];
        final String[] colours = new String[6];
        final String[] scalars = new String[6];

        Look(JsonObject o) {
            kind = HudCanvas.Kind.of(text(o, "shader_type", "simple"));
            a = text(o, "external_input_a", "zero");
            b = text(o, "external_input_b", "zero");
            for (int i = 0; i < 4; i++) {
                scalar[i] = number(o, "custom_scalar_" + (char) ('a' + i), 0.0f);
                colour[i] = (int) number(o, "custom_color_" + (char) ('a' + i), 0.0f);
            }
            for (int i = 0; i < 6; i++) {
                colours[i] = text(o, "color_output_" + (char) ('a' + i), "custom_color_a");
                scalars[i] = text(o, "scalar_output_" + (char) ('a' + i), "external_input_a");
            }
        }
    }

    /** One picture or line of text, or a group of them. */
    public static final class Widget {
        public final String name;
        public final String role;
        public final String layer;
        final List<String> flags;
        /** Of each of these sets, one has to hold. */
        final int[][] oneOf;
        final int[] all;
        final int[] none;
        final int[] flashes;
        final int[] impulses;
        public final Place place;
        final Moves starting;
        final Moves active;
        final Moves flashing;
        final Moves readying;
        final Moves leaving;
        final Moves impulse;
        public final Look look;
        // a picture
        public final Sheet sheet;
        public final int sequence;
        final boolean mirrorX;
        final boolean mirrorY;
        final boolean extend;
        final boolean wrap;
        final boolean stretch;
        final boolean dies;
        // a line of text
        public final String font;
        public final String input;
        final List<String> writing;
        // a group
        public final List<Widget> inside = new ArrayList<>();

        Widget(JsonObject o, HudFile file) {
            name = text(o, "artist_name", "");
            role = text(o, "scripting_class", "");
            layer = text(o, "sort_layer", "inherited");
            flags = strings(o, "base_flags");
            dies = flags.contains("die_on_active");
            List<int[]> one = new ArrayList<>();
            List<Integer> every = new ArrayList<>();
            List<Integer> not = new ArrayList<>();
            List<Integer> flash = new ArrayList<>();
            List<Integer> hits = new ArrayList<>();
            boolean elsewhere = false;
            for (JsonElement e : array(o, "state_data")) {
                for (var s : e.getAsJsonObject().entrySet()) {
                    String set = s.getKey();
                    List<String> names = strings(e.getAsJsonObject(), set);
                    if (set.equals("window_state")) {
                        elsewhere |= !names.contains("720p_fullscreen");
                        continue;
                    }
                    int[] ids = names.stream().mapToInt(n -> HudState.id(set + "/" + n)).toArray();
                    List<Integer> into = switch (set) {
                        case "hidden_state" -> not;
                        case "weapon_flash", "non_weapon_flash" -> flash;
                        case "weapon_impulse_state", "unit_impulse_state" -> hits;
                        case "unit_misc_state", "misc_state", "game_engine_state" -> every;
                        default -> null;
                    };
                    if (into == null) {
                        one.add(ids);
                    } else {
                        for (int id : ids) {
                            into.add(id);
                        }
                    }
                }
            }
            if (elsewhere) {
                every.add(HudState.NEVER);
            }
            oneOf = one.toArray(int[][]::new);
            all = every.stream().mapToInt(i -> i).toArray();
            none = not.stream().mapToInt(i -> i).toArray();
            flashes = flash.stream().mapToInt(i -> i).toArray();
            impulses = hits.stream().mapToInt(i -> i).toArray();
            JsonArray places = array(o, "placement_data");
            if (places.isEmpty()) {
                place = Place.NONE;
            } else {
                JsonObject p = places.get(0).getAsJsonObject();
                float[] pin = numbers(p, "widget_origin", 2, 0.0f);
                float[] off = numbers(p, "origin_offset", 2, 0.0f);
                float[] scale = numbers(p, "widget_scale", 2, 1.0f);
                place = new Place(text(p, "anchor_type", "top_left"), pin[0], pin[1], off[0], off[1],
                        scale[0] == 0.0f ? 1.0f : scale[0], scale[1] == 0.0f ? 1.0f : scale[1]);
            }
            JsonArray moves = array(o, "animation_data");
            JsonObject m = moves.isEmpty() ? new JsonObject() : moves.get(0).getAsJsonObject();
            starting = file.moves(m, "initializing");
            active = file.moves(m, "active");
            flashing = file.moves(m, "flashing");
            readying = file.moves(m, "readying");
            leaving = file.moves(m, "unreadying");
            impulse = file.moves(m, "impulse");
            JsonArray looks = array(o, "render_data");
            look = looks.isEmpty() ? Look.NONE : new Look(looks.get(0).getAsJsonObject());
            sheet = file.sheets.get(cut(text(o, "bitmap", "")));
            sequence = (int) number(o, "sequence_index", 0.0f);
            List<String> how = strings(o, "flags");
            mirrorX = how.contains("mirror_horizontal");
            mirrorY = how.contains("mirror_vertical");
            extend = how.contains("extend_border");
            wrap = how.contains("use_wrap_sampling");
            stretch = how.contains("stretch");
            font = text(o, "font_type", "full_screen_hud_message");
            input = text(o, "input_string", "");
            writing = how;
            for (String kind : new String[] {"bitmap_widgets", "text_widgets"}) {
                for (JsonElement e : array(o, kind)) {
                    inside.add(new Widget(e.getAsJsonObject(), file));
                }
            }
        }
    }

    /** Everything one gun, machine or body shows. */
    public static final class Board {
        public final String path;
        public final List<Widget> groups = new ArrayList<>();
        public final int ammoLow;
        public final int batteryLow;

        Board(String path, JsonObject o, HudFile file) {
            this.path = path;
            for (JsonElement e : array(o, "widget_collections")) {
                groups.add(new Widget(e.getAsJsonObject(), file));
            }
            JsonObject info = o.has("info") ? o.getAsJsonObject("info") : new JsonObject();
            ammoLow = (int) number(info, "low_ammo_loaded_threshold", 0.0f);
            batteryLow = (int) number(info, "low_battery_threshold", 0.0f);
        }
    }

    /** One kind of player's colours and measures. */
    public static final class Skin {
        private final JsonObject row;
        private final Map<String, Integer> colours = new HashMap<>();
        public final float fov;
        public final float aspect;
        public final float depth;
        public final float safeX;
        public final float safeY;
        public final float sensorX;
        public final float sensorY;
        public final float sensorRadius;
        public final float blipRadius;
        public final float messages;
        public final float prompts;
        public final float promptScale;
        public final float messageHeight;
        public final float medalWidth;
        public final float grenadeStep;
        public final float gearPaired;
        public final float gearAlone;
        public final Map<String, String> sounds = new HashMap<>();
        public final List<String> medals = new ArrayList<>();

        /** One that bends nothing. */
        static Skin flat() {
            JsonObject bend = new JsonObject();
            bend.addProperty("dest_offset_z", 0.0f);
            JsonArray all = new JsonArray();
            all.add(bend);
            JsonObject o = new JsonObject();
            o.add("curvature_infos", all);
            return new Skin(o);
        }

        Skin(JsonObject o) {
            row = o;
            JsonArray all = array(o, "curvature_infos");
            JsonObject c = all.isEmpty() ? new JsonObject() : all.get(0).getAsJsonObject();
            fov = number(c, "source_fov_y", 0.0785f);
            aspect = number(c, "source_aspect", 1.2f);
            depth = number(c, "dest_offset_z", -0.95f);
            safeX = (1.0f - number(c, "global_safe_frame_horiz", 0.87f)) * 0.5f;
            safeY = (1.0f - number(c, "global_safe_frame_vert", 0.87f)) * 0.5f;
            float[] sensor = numbers(c, "sensor_origin", 2, 0.0f);
            sensorX = sensor[0];
            sensorY = sensor[1];
            sensorRadius = number(c, "sensor_radius", 58.0f);
            blipRadius = number(c, "blip_radius", 4.0f);
            messages = number(c, "message_anchor_v_offset", 0.72f);
            prompts = number(c, "state_message_v_offset", 0.15f);
            promptScale = number(c, "state_message_scale", 1.25f);
            messageHeight = number(c, "message_height", 25.0f);
            medalWidth = number(c, "medal_width", 58.0f);
            JsonObject config = o.has("config_info") ? o.getAsJsonObject("config_info") : new JsonObject();
            grenadeStep = number(config, "grenade_anchor_offset", 53.0f);
            gearPaired = number(config, "backpack_equipment_v_offset_dual", 30.0f);
            gearAlone = number(config, "backpack_equipment_v_offset_none", -38.0f);
            for (JsonElement e : array(o, "hud_sounds")) {
                JsonObject s = e.getAsJsonObject();
                JsonArray who = array(s, "characters");
                for (String when : strings(s, "latched_to")) {
                    sounds.put(when, who.isEmpty() ? "" : text(who.get(0).getAsJsonObject(), "sound", ""));
                }
            }
            for (JsonElement e : array(o, "medal_names")) {
                medals.add(text(e.getAsJsonObject(), "medal_name", ""));
            }
        }

        private final Map<String, Integer> given = new HashMap<>();

        /** A colour the file leaves to the game, such as that of a team. */
        void give(String name, int rgb) {
            given.put(name, rgb);
        }

        /** A colour by Halo's name for it, 0xRRGGBB. */
        public int colour(String name) {
            Integer own = given.isEmpty() ? null : given.get(name);
            return own != null ? own : colours.computeIfAbsent(name, n -> {
                String key = switch (n) {
                    case "highlight" -> "highlight_background";
                    case "flash" -> "flash_background";
                    default -> n;
                };
                return (int) number(row, key, 0.0f) & 0xFFFFFF;
            });
        }

        public String path(String key) {
            return cut(text(row, key, ""));
        }
    }

    public final Map<String, Skin> skins = new HashMap<>();
    public final Map<String, Board> boards = new HashMap<>();
    final Map<String, Motion> motions = new HashMap<>();
    final Map<String, Sheet> sheets = new HashMap<>();
    /** Whose HUD is which, by kit path. */
    private final Map<String, String> of = new HashMap<>();
    private final Map<String, Map<String, String>> says = new HashMap<>();
    public final Map<String, String> words = new HashMap<>();

    private static HudFile loaded;
    private static boolean tried;

    private HudFile() {
    }

    /** What is in the resource packs, or null when that is nothing. */
    public static HudFile get() {
        if (!tried) {
            tried = true;
            try {
                byte[] file = HaloModels.read("hud.json");
                loaded = file == null ? null : read(new String(file, StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read Halo's HUD", e);
            }
        }
        return loaded;
    }

    public static void clear() {
        loaded = null;
        tried = false;
    }

    static HudFile read(String json) {
        JsonObject all = JsonParser.parseString(json).getAsJsonObject();
        HudFile out = new HudFile();
        for (var e : all.getAsJsonObject("sheets").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            JsonArray rows = o.getAsJsonArray("sprites");
            float[][][] sprites = new float[rows.size()][][];
            for (int i = 0; i < sprites.length; i++) {
                JsonArray row = rows.get(i).getAsJsonArray();
                sprites[i] = new float[row.size()][];
                for (int k = 0; k < row.size(); k++) {
                    JsonArray s = row.get(k).getAsJsonArray();
                    sprites[i][k] = new float[s.size()];
                    for (int n = 0; n < s.size(); n++) {
                        sprites[i][k][n] = s.get(n).getAsFloat();
                    }
                }
            }
            float[] size = numbers(o, "size", 2, 1.0f);
            out.sheets.put(e.getKey(), new Sheet(e.getKey(), size[0], size[1], sprites));
        }
        for (var e : all.getAsJsonObject("animations").entrySet()) {
            out.motions.put(e.getKey(), new Motion(e.getValue().getAsJsonObject()));
        }
        for (var e : all.getAsJsonObject("skins").entrySet()) {
            out.skins.put(e.getKey(), new Skin(e.getValue().getAsJsonObject()));
        }
        for (var e : all.getAsJsonObject("boards").entrySet()) {
            out.boards.put(e.getKey(), new Board(e.getKey(), e.getValue().getAsJsonObject(), out));
        }
        for (var e : all.getAsJsonObject("of").entrySet()) {
            out.of.put(e.getKey(), e.getValue().getAsString());
            int seat = e.getKey().indexOf('@');
            if (seat > 0) {
                out.of.putIfAbsent(e.getKey().substring(seat), e.getValue().getAsString());
            }
        }
        for (var e : all.getAsJsonObject("says").entrySet()) {
            Map<String, String> row = new HashMap<>();
            e.getValue().getAsJsonObject().entrySet().forEach(w -> row.put(w.getKey(), w.getValue().getAsString()));
            out.says.put(e.getKey(), row);
            int seat = e.getKey().indexOf('@');
            if (seat > 0) {
                out.says.putIfAbsent(e.getKey().substring(seat), row);
            }
        }
        for (var e : all.getAsJsonObject("words").entrySet()) {
            out.words.put(e.getKey(), e.getValue().getAsString().replace("\r\n", "\n").replace("|n", "\n"));
        }
        return out;
    }

    /** The HUD of a gun, a body or a seat ({@code vehicle@seat}), or null. */
    public Board board(String whose) {
        String path = of.get(whose);
        return path == null ? null : boards.get(path);
    }

    /** What Halo writes on the screen about a thing: {@code pickup}, {@code swap}, {@code enter_seat}, ...; "" for nothing. */
    public String says(String whose, String what) {
        String word = says.getOrDefault(whose, Map.of()).getOrDefault(what, "");
        return words.getOrDefault(word, "");
    }

    /** The HUD of a seat by Halo's name for the seat, or null when it has none of its own. */
    public Board seat(String label) {
        return boards.get(of.getOrDefault("@" + label, ""));
    }

    /** The same for what is written about taking that seat. */
    public String saysSeat(String label) {
        return says("@" + label, "enter_seat");
    }

    /** The same for a seat of one machine; several can have seats of the same name. */
    public String saysSeat(String vehicleId, String label) {
        dev.halo3mc.arms.Arms.Body body = dev.halo3mc.arms.Arms.get().body(vehicleId);
        String own = body == null ? "" : says(body.key.substring(0, body.key.lastIndexOf('.')) + "@" + label, "enter_seat");
        return own.isEmpty() ? saysSeat(label) : own;
    }

    /** What is written while somebody has a seat of one machine. */
    public String saysOf(String vehicleId, int seat, String what) {
        dev.halo3mc.arms.Arms.Body body = dev.halo3mc.arms.Arms.get().body(vehicleId);
        dev.halo3mc.vehicle.HaloVehicleSeats.Seat its = dev.halo3mc.vehicle.HaloVehicleSeats.seat(vehicleId, seat);
        return body == null || its == null ? "" : says(body.key.substring(0, body.key.lastIndexOf('.')) + "@" + its.label(), what);
    }

    /** The name those messages go by, without what they are for. */
    public String word(String whose, String what) {
        return says.getOrDefault(whose, Map.of()).getOrDefault(what, "");
    }

    private Moves moves(JsonObject o, String when) {
        if (!o.has(when)) {
            return null;
        }
        JsonObject m = o.getAsJsonObject(when);
        Motion motion = motions.get(cut(text(m, "animation", "")));
        String by = text(m, "input_type", "time");
        return motion == null ? null : new Moves(motion, by.equals("extern_1") ? 1 : by.equals("extern_2") ? 2 : 0);
    }

    // ------------------------------------------------------------------ reading

    private static String cut(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? path : path.substring(0, dot);
    }

    static JsonArray array(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    static List<String> strings(JsonObject o, String key) {
        List<String> out = new ArrayList<>();
        array(o, key).forEach(e -> out.add(e.getAsString()));
        return out;
    }

    static String text(JsonObject o, String key, String usual) {
        return o.has(key) ? o.get(key).getAsString() : usual;
    }

    static float number(JsonObject o, String key, float usual) {
        return o.has(key) ? o.get(key).getAsFloat() : usual;
    }

    static float[] numbers(JsonObject o, String key, int size, float usual) {
        float[] out = new float[size];
        JsonArray a = array(o, key);
        for (int i = 0; i < size; i++) {
            out[i] = a.isEmpty() ? usual : i < a.size() ? a.get(i).getAsFloat() : 0.0f;
        }
        return out;
    }
}
