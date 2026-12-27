package dev.halo3mc.motion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Vector3f;

/**
 * One of Halo's animation graphs: every motion a creature, weapon or vehicle has, and the tables that
 * pick one by stance, weapon class, weapon and action. Written by {@code converter/h3ek/animations.py}.
 */
public final class HaloMotions {
    public static final float FRAMES_PER_SECOND = 30.0f;

    /** How a motion combines with what plays under it. */
    public enum Kind { POSE, OVERLAY, REPLACEMENT }

    /** Things a motion announces while it plays. */
    public enum Mark { KEY, SECOND_KEY, LEFT_FOOT, RIGHT_FOOT, MAY_INTERRUPT, SHUFFLE, BODY_IMPACT }

    public record Event(int frame, Mark mark) { }

    /** A sound or effect started by a motion, by kit path; {@code marker} may be empty. */
    public record Cue(int frame, String path, String marker) { }

    /** How an aiming grid is laid out: radians per frame and frames each way from the middle. */
    public record Screen(float leftStep, float rightStep, int left, int right,
                         float downStep, float upStep, int down, int up) {
        int columns() {
            return left + right + 1;
        }

        int rows() {
            return down + up + 1;
        }
    }

    /** A hand or foot that goes to a marker on whatever the body holds or sits in. */
    public record Grip(String mode, String held, String body, String target) { }

    /** A wheel or tread arm: its overlay runs from hanging to pressed as the ground comes up (blocks). */
    public record Suspension(String label, Motion motion, String marker, float hang, float press,
                             float bareHang, float barePress, String region) { }

    /** An overlay the object plays from one of its own values. */
    public record Driven(String label, Motion motion, String value) { }

    private record Entry(Map<String, Integer> actions, Map<String, Integer> overlays, Map<String, int[][]> hurt,
                         Map<String, Map<String, Integer>> transitions) { }

    public final String path;
    final String[] nodeNames;
    final int[] nodeParents;
    private final Screen[] screens;
    private final Motion[] motions;
    private final Map<String, Motion> byName = new HashMap<>();
    /** mode, weapon class, weapon. */
    private final Map<String, Map<String, Map<String, Entry>>> modes = new LinkedHashMap<>();
    private final List<Grip> grips = new ArrayList<>();
    private final String[] parents;
    public final List<Suspension> suspension;
    public final List<Driven> driven;
    private final ByteBuffer data;
    private final Map<String, Motion> found = new ConcurrentHashMap<>();
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();

    /** One motion. */
    public final class Motion {
        public final String name;
        public final Kind kind;
        public final int frames;
        public final int loopFrame;
        public final Screen screen;
        /** How many rows below the last one an aiming grid goes on in the same way. */
        final float beyond;
        final float weight;
        final int next;
        public final Event[] events;
        public final Cue[] sounds;
        public final Cue[] effects;
        /** node, x, y, z, w: how the node a replacement hangs off was turned when it was made. */
        final float[][] hangsFrom;
        private final int at;
        Tracks tracks;

        private Motion(JsonObject json, Cue[] sounds, Cue[] effects) {
            name = json.get("n").getAsString();
            kind = Kind.values()[Math.clamp(json.get("t").getAsInt(), 0, 2)];
            frames = Math.max(1, json.get("f").getAsInt());
            loopFrame = json.has("l") ? json.get("l").getAsInt() : 0;
            screen = json.has("s") ? screens[json.get("s").getAsInt()] : null;
            // Bungie's gunner never had to hit what is at a Scarab's feet; whoever takes one wants to.
            beyond = path.contains("scarab/turrets/main_turret") ? 2.5f : 0.0f;
            weight = json.has("w") ? json.get("w").getAsFloat() : 0.0f;
            next = json.has("nx") ? json.get("nx").getAsInt() : -1;
            at = json.has("at") ? json.get("at").getAsInt() : -1;
            List<Event> list = new ArrayList<>();
            for (JsonElement e : array(json, "ev")) {
                Mark mark = mark(e.getAsJsonArray().get(1).getAsInt());
                if (mark != null) {
                    list.add(new Event(e.getAsJsonArray().get(0).getAsInt(), mark));
                }
            }
            events = list.toArray(Event[]::new);
            this.sounds = sounds;
            this.effects = effects;
            JsonArray os = array(json, "os");
            hangsFrom = new float[os.size()][];
            for (int i = 0; i < hangsFrom.length; i++) {
                JsonArray row = os.get(i).getAsJsonArray();
                hangsFrom[i] = new float[] {row.get(0).getAsFloat(), row.get(1).getAsFloat(), row.get(2).getAsFloat(),
                    row.get(3).getAsFloat(), row.get(4).getAsFloat()};
            }
        }

        public HaloMotions graph() {
            return HaloMotions.this;
        }

        public float seconds() {
            return frames / FRAMES_PER_SECOND;
        }

        Tracks tracks() {
            if (tracks == null) {
                tracks = at < 0 ? Tracks.NONE : new Tracks(data, at, frames);
            }
            return tracks;
        }

        /** How far the whole body goes in one play: blocks right, up, and forward (forward is negative z), then turn. */
        public float[] travel() {
            return tracks().total;
        }

        /** How far the whole body has gone after some seconds of it: blocks right, up, and forward (negative z), then turn. */
        public float[] travelled(float seconds) {
            return tracks().travelled(seconds * FRAMES_PER_SECOND);
        }

        /** Where the hips are on a frame, from the point the body hangs from; null when it does not move them. */
        public Vector3f hips(int frame) {
            Tracks t = tracks();
            for (int i = 0; i < t.moves.length; i += 4) {
                if (t.moves[i] == 0) {
                    int every = Math.max(1, t.moves[i + 2]);
                    int o = t.moves[i + 1] + Math.min(t.moves[i + 3] - 1, Math.max(0, frame) / every) * 12;
                    return new Vector3f(t.data.getFloat(o), t.data.getFloat(o + 4), t.data.getFloat(o + 8));
                }
            }
            return null;
        }

        /** Speed over the ground this motion was made for, blocks a second. */
        public float speed() {
            float[] t = travel();
            return (float) Math.hypot(t[0], t[2]) / seconds();
        }

        /** The first frame carrying a mark, in seconds, or the fallback. */
        public float when(Mark mark, float otherwise) {
            for (Event e : events) {
                if (e.mark() == mark) {
                    return e.frame() / FRAMES_PER_SECOND;
                }
            }
            return otherwise;
        }

        @Override
        public String toString() {
            return path + "#" + name;
        }
    }

    /** Where each bone's keys lie in the file. */
    static final class Tracks {
        static final Tracks NONE = new Tracks();
        final ByteBuffer data;
        final int frames;
        /** Per turning track: node, first byte, frames between keys (0 = one key), keys. */
        final int[] turns;
        final int[] moves;
        final int[] scales;
        final float[] total = new float[4];
        private int steps;
        private int stride;

        private Tracks() {
            data = ByteBuffer.allocate(0);
            frames = 1;
            turns = new int[0];
            moves = new int[0];
            scales = new int[0];
        }

        Tracks(ByteBuffer data, int at, int frames) {
            this.data = data;
            this.frames = frames;
            int[] n = new int[7];
            for (int i = 0; i < 7; i++) {
                n[i] = data.get(at + i) & 0xFF;
            }
            int step = at + 8;
            int node = step + n[3] + n[4];
            int head = node + n[0] + n[1] + n[2] + n[3] + n[4] + n[5];
            int p = at + (head - at + 3 & ~3);
            turns = new int[(n[0] + n[3]) * 4];
            moves = new int[(n[1] + n[4]) * 4];
            scales = new int[(n[2] + n[5]) * 4];
            p = still(turns, n[0], node, p, 8);
            p = still(moves, n[1], node + n[0], p, 12);
            p = still(scales, n[2], node + n[0] + n[1], p, 4);
            node += n[0] + n[1] + n[2];
            p = live(turns, n[0], n[3], node, step, p, 8);
            p = live(moves, n[1], n[4], node + n[3], step + n[3], p, 12);
            for (int i = 0; i < n[5]; i++) {
                int row = (n[2] + i) * 4;
                scales[row] = data.get(node + n[3] + n[4] + i) & 0xFF;
                scales[row + 1] = p;
                scales[row + 2] = 1;
                scales[row + 3] = frames;
                p += frames * 4;
            }
            steps = p;
            stride = n[6];
            for (int f = 0; f < frames && n[6] >= 2; f++) {
                int o = p + f * n[6] * 4;
                total[0] += data.getFloat(o);
                total[2] += data.getFloat(o + 4);
                if (n[6] >= 4) {
                    total[1] += data.getFloat(o + 8);
                    total[3] += data.getFloat(o + 12);
                }
            }
        }

        float[] travelled(float frame) {
            float[] out = new float[4];
            for (int f = 0; f < Math.min(frames, frame) && stride >= 2; f++) {
                float share = Math.min(1.0f, frame - f);
                int o = steps + f * stride * 4;
                out[0] += data.getFloat(o) * share;
                out[2] += data.getFloat(o + 4) * share;
                if (stride >= 4) {
                    out[1] += data.getFloat(o + 8) * share;
                    out[3] += data.getFloat(o + 12) * share;
                }
            }
            return out;
        }

        private int still(int[] rows, int count, int node, int p, int size) {
            for (int i = 0; i < count; i++) {
                rows[i * 4] = data.get(node + i) & 0xFF;
                rows[i * 4 + 1] = p;
                rows[i * 4 + 3] = 1;
                p += size;
            }
            return p;
        }

        private int live(int[] rows, int from, int count, int node, int step, int p, int size) {
            for (int i = 0; i < count; i++) {
                int row = (from + i) * 4;
                int every = Math.max(1, data.get(step + i) & 0xFF);
                int keys = every == 1 ? frames : (frames - 1 + every - 1) / every + 1;
                rows[row] = data.get(node + i) & 0xFF;
                rows[row + 1] = p;
                rows[row + 2] = every;
                rows[row + 3] = keys;
                p += keys * size;
            }
            return p;
        }
    }

    private static Mark mark(int type) {
        return switch (type) {
            case 0 -> Mark.KEY;
            case 1 -> Mark.SECOND_KEY;
            case 2 -> Mark.LEFT_FOOT;
            case 3 -> Mark.RIGHT_FOOT;
            case 4 -> Mark.MAY_INTERRUPT;
            case 9 -> Mark.SHUFFLE;
            case 10 -> Mark.BODY_IMPACT;
            default -> null;
        };
    }

    private static JsonArray array(JsonObject json, String key) {
        return json.has(key) ? json.getAsJsonArray(key) : new JsonArray();
    }

    private HaloMotions(String path, JsonObject json, ByteBuffer data) {
        this.path = path;
        this.data = data;
        parents = strings(array(json, "parents"));
        JsonArray nodes = json.getAsJsonArray("nodes");
        nodeNames = new String[nodes.size()];
        nodeParents = new int[nodes.size()];
        for (int i = 0; i < nodeNames.length; i++) {
            nodeNames[i] = nodes.get(i).getAsJsonArray().get(0).getAsString();
            nodeParents[i] = nodes.get(i).getAsJsonArray().get(1).getAsInt();
        }
        JsonArray list = array(json, "screens");
        screens = new Screen[list.size()];
        for (int i = 0; i < screens.length; i++) {
            JsonArray s = list.get(i).getAsJsonArray();
            screens[i] = new Screen(s.get(0).getAsFloat(), s.get(1).getAsFloat(), s.get(2).getAsInt(), s.get(3).getAsInt(),
                    s.get(4).getAsFloat(), s.get(5).getAsFloat(), s.get(6).getAsInt(), s.get(7).getAsInt());
        }
        String[] sounds = strings(array(json, "sounds"));
        String[] effects = strings(array(json, "effects"));
        list = json.getAsJsonArray("anims");
        motions = new Motion[list.size()];
        for (int i = 0; i < motions.length; i++) {
            JsonObject row = list.get(i).getAsJsonObject();
            motions[i] = new Motion(row, cues(array(row, "sn"), sounds), cues(array(row, "fx"), effects));
            byName.putIfAbsent(motions[i].name, motions[i]);
        }
        json.getAsJsonObject("modes").entrySet().forEach(mode -> mode.getValue().getAsJsonObject().entrySet()
                .forEach(held -> held.getValue().getAsJsonObject().entrySet().forEach(kind ->
                        modes.computeIfAbsent(mode.getKey(), k -> new LinkedHashMap<>())
                                .computeIfAbsent(held.getKey(), k -> new LinkedHashMap<>())
                                .put(kind.getKey(), entry(kind.getValue().getAsJsonObject())))));
        for (JsonElement e : array(json, "ik")) {
            JsonArray r = e.getAsJsonArray();
            grips.add(new Grip(r.get(0).getAsString(), r.get(1).getAsString(), r.get(2).getAsString(),
                    r.get(3).getAsString()));
        }
        List<Suspension> springs = new ArrayList<>();
        for (JsonElement e : array(json, "suspension")) {
            JsonObject r = e.getAsJsonObject();
            float hang = number(r, "hang", 0.0f);
            float press = number(r, "press", 0.0f);
            springs.add(new Suspension(r.get("label").getAsString(), motion(r.get("anim").getAsInt()),
                    r.get("marker").getAsString(), hang, press, number(r, "bare_hang", hang),
                    number(r, "bare_press", press), r.has("region") ? r.get("region").getAsString() : ""));
        }
        suspension = List.copyOf(springs);
        List<Driven> moved = new ArrayList<>();
        for (JsonElement e : array(json, "driven")) {
            JsonArray r = e.getAsJsonArray();
            moved.add(new Driven(r.get(0).getAsString(), motion(r.get(1).getAsInt()), r.get(2).getAsString()));
        }
        driven = List.copyOf(moved);
    }

    private static float number(JsonObject json, String key, float otherwise) {
        return json.has(key) ? json.get(key).getAsFloat() : otherwise;
    }

    private static String[] strings(JsonArray list) {
        String[] out = new String[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i).getAsString();
        }
        return out;
    }

    private static Cue[] cues(JsonArray rows, String[] paths) {
        List<Cue> out = new ArrayList<>();
        for (JsonElement e : rows) {
            JsonArray r = e.getAsJsonArray();
            int which = r.get(1).getAsInt();
            if (which >= 0 && which < paths.length && !paths[which].isEmpty()) {
                out.add(new Cue(r.get(0).getAsInt(), paths[which], r.get(2).getAsString()));
            }
        }
        return out.toArray(Cue[]::new);
    }

    private static Entry entry(JsonObject json) {
        Map<String, int[][]> hurt = new HashMap<>();
        if (json.has("d")) {
            json.getAsJsonObject("d").entrySet().forEach(e -> {
                JsonArray ways = e.getValue().getAsJsonArray();
                int[][] table = new int[ways.size()][];
                for (int w = 0; w < table.length; w++) {
                    JsonArray regions = ways.get(w).getAsJsonArray();
                    table[w] = new int[regions.size()];
                    for (int r = 0; r < table[w].length; r++) {
                        table[w][r] = regions.get(r).getAsInt();
                    }
                }
                hurt.put(e.getKey(), table);
            });
        }
        Map<String, Map<String, Integer>> transitions = new HashMap<>();
        if (json.has("t")) {
            json.getAsJsonObject("t").entrySet().forEach(e -> transitions.put(e.getKey(), numbers(e.getValue().getAsJsonObject())));
        }
        return new Entry(json.has("a") ? numbers(json.getAsJsonObject("a")) : Map.of(),
                json.has("o") ? numbers(json.getAsJsonObject("o")) : Map.of(), hurt, transitions);
    }

    private static Map<String, Integer> numbers(JsonObject json) {
        Map<String, Integer> out = new LinkedHashMap<>();
        json.entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsInt()));
        return out;
    }

    /** Reads an {@code .hka} file. */
    public static HaloMotions parse(String path, byte[] file) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 16 || in.getInt() != 0x31414B48) {
            throw new IOException(path + " is not a Halo animation graph");
        }
        int text = in.getInt();
        int size = in.getInt();
        if (16L + text + size != file.length) {
            throw new IOException(path + " is cut short");
        }
        JsonObject json = JsonParser.parseString(new String(file, 16, text, StandardCharsets.UTF_8)).getAsJsonObject();
        return new HaloMotions(path, json, ByteBuffer.wrap(file, 16 + text, size).slice().order(ByteOrder.LITTLE_ENDIAN));
    }

    // ------------------------------------------------------------------ library

    private static final Map<String, HaloMotions> LOADED = new ConcurrentHashMap<>();

    /** A graph by kit path, or null when the resource packs lack it. */
    public static HaloMotions get(String path) {
        if (path == null || path.isEmpty() || MISSING.contains(path)) {
            return null;
        }
        HaloMotions graph = LOADED.get(path);
        if (graph != null) {
            return graph;
        }
        try {
            byte[] file = HaloFiles.read("animations/" + path + ".hka");
            if (file != null) {
                graph = parse(path, file);
                LOADED.put(path, graph);
                return graph;
            }
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: animations {} cannot be read: {}", path, e.toString());
        }
        MISSING.add(path);
        return null;
    }

    public static void clear() {
        LOADED.clear();
        MISSING.clear();
    }

    // ------------------------------------------------------------------ choosing

    /** A motion by number; numbers past 65535 belong to a parent graph. */
    Motion motion(int number) {
        if (number < 0) {
            return null;
        }
        if (number < 65536) {
            return number < motions.length ? motions[number] : null;
        }
        int parent = (number >> 16) - 1;
        HaloMotions graph = parent < parents.length ? get(parents[parent]) : null;
        return graph == null ? null : graph.motion(number & 0xFFFF);
    }

    /** A motion by its full name, here or in a parent. */
    /** Every motion it has, in the order of its file. */
    public List<Motion> all() {
        return List.of(motions);
    }

    public Motion named(String name) {
        Motion m = byName.get(name);
        for (int i = 0; m == null && i < parents.length; i++) {
            HaloMotions graph = get(parents[i]);
            m = graph == null ? null : graph.named(name);
        }
        return m;
    }

    public java.util.Collection<String> modes() {
        return modes.keySet();
    }

    private Entry entry(String mode, String held, String kind) {
        var classes = modes.get(mode);
        var kinds = classes == null ? null : classes.get(held);
        return kinds == null ? null : kinds.get(kind);
    }

    private interface Reader<T> {
        T read(HaloMotions graph, Entry entry);
    }

    /** Walks from the exact weapon out to "any", asking this graph and then its parents at each step. */
    private <T> T search(String mode, String held, String kind, Reader<T> reader) {
        String[][] steps = {{mode, held, kind}, {mode, held, "any"}, {mode, "any", "any"}, {"any", held, kind},
            {"any", held, "any"}, {"any", "any", "any"}};
        for (String[] s : steps) {
            T out = here(s[0], s[1], s[2], reader);
            if (out != null) {
                return out;
            }
        }
        return null;
    }

    private <T> T here(String mode, String held, String kind, Reader<T> reader) {
        Entry e = entry(mode, held, kind);
        T out = e == null ? null : reader.read(this, e);
        for (int i = 0; out == null && i < parents.length; i++) {
            HaloMotions graph = get(parents[i]);
            out = graph == null ? null : graph.here(mode, held, kind, reader);
        }
        return out;
    }

    /**
     * What {@code label} means for a stance and a weapon, or null. An action listed several times
     * ({@code :var1}, {@code :var2}) gives its first; see {@link #variant}.
     */
    public Motion find(String mode, String held, String kind, String label) {
        String key = mode + ":" + held + ":" + kind + ":" + label;
        Motion m = found.get(key);
        if (m == null) {
            m = search(mode, held, kind, (graph, e) -> {
                Integer number = e.actions().get(label);
                if (number == null) {
                    number = e.overlays().get(label);
                }
                return number == null ? null : graph.motion(number);
            });
            if (m != null) {
                found.put(key, m);
            }
        }
        return m;
    }

    /** The first motion of this name in any stance, for things with only one gun to fire. */
    public Motion anywhere(String label) {
        for (var classes : modes.values()) {
            for (var kinds : classes.values()) {
                for (Entry e : kinds.values()) {
                    Integer number = e.overlays().getOrDefault(label, e.actions().get(label));
                    if (number != null) {
                        return motion(number);
                    }
                }
            }
        }
        return null;
    }

    /** Whether the graph has any motions of its own for a weapon class in a stance. */
    public boolean holds(String mode, String held) {
        return here(mode, held, "any", (g, e) -> e.actions().isEmpty() ? null : e) != null
                || modes.getOrDefault(mode, Map.of()).getOrDefault(held, Map.of()).values().stream()
                .anyMatch(e -> !e.actions().isEmpty());
    }

    private static final Map<String, String[]> NEAREST = Map.of(
            "rifle", new String[] {"rifle", "pistol", "support", "missile", "unarmed"},
            "pistol", new String[] {"pistol", "rifle", "unarmed"},
            "support", new String[] {"support", "missile", "rifle", "pistol", "unarmed"},
            "missile", new String[] {"missile", "support", "rifle", "pistol", "unarmed"},
            "turret", new String[] {"turret", "support", "missile", "rifle", "pistol", "unarmed"},
            "sword", new String[] {"sword", "unarmed", "pistol", "rifle"},
            "hammer", new String[] {"hammer", "sword", "support", "rifle", "unarmed"},
            "dual", new String[] {"dual", "pistol", "rifle"},
            "flag", new String[] {"flag", "ball", "unarmed", "pistol", "rifle"},
            "ball", new String[] {"ball", "flag", "unarmed", "pistol", "rifle"});

    /** What a body carries a class of weapon like: as itself, or like the closest one it knows. */
    public String nearest(String weaponClass) {
        for (String c : NEAREST.getOrDefault(weaponClass, new String[] {weaponClass, "unarmed", "pistol", "rifle"})) {
            if (holds("combat", c)) {
                return c;
            }
        }
        return weaponClass;
    }

    /** One of a motion's alternatives by their own odds. {@code roll} is 0..1. */
    public static Motion variant(Motion first, float roll) {
        if (first == null || first.next < 0) {
            return first;
        }
        HaloMotions graph = first.graph();
        float total = 0.0f;
        int count = 0;
        for (Motion m = first; m != null && count < 64; m = graph.motion(m.next), count++) {
            total += m.weight;
        }
        float at = roll * (total > 0.0f ? total : count);
        count = 0;
        for (Motion m = first; m != null && count < 64; m = graph.motion(m.next), count++) {
            at -= total > 0.0f ? m.weight : 1.0f;
            if (at < 0.0f) {
                return m;
            }
        }
        return first;
    }

    /**
     * How the body takes a hit or dies.
     *
     * @param label {@code s_ping}, {@code h_ping}, {@code s_kill} or {@code h_kill}
     * @param way   where it came from: 0 front, 1 left, 2 right, 3 back
     */
    public Motion hurt(String mode, String held, String kind, String label, int way) {
        return hurt(mode, held, kind, label, way, -1);
    }

    /** The side a push comes from: 0 front, 1 left, 2 right, 3 back. */
    public static int side(double x, double z, float yaw) {
        double turn = Math.toRadians(yaw);
        double ahead = -(-Math.sin(turn) * x + Math.cos(turn) * z);
        double left = -(Math.cos(turn) * x + Math.sin(turn) * z);
        return Math.abs(ahead) >= Math.abs(left) ? ahead >= 0 ? 0 : 3 : left >= 0 ? 1 : 2;
    }

    /** How far a motion carries whoever acts it between two moments, in the world. */
    public static net.minecraft.world.phys.Vec3 step(Motion m, float from, float to, float yaw) {
        float[] a = m.travelled(from);
        float[] b = m.travelled(to);
        double right = b[0] - a[0];
        double ahead = -(b[2] - a[2]);
        double turn = Math.toRadians(yaw);
        return new net.minecraft.world.phys.Vec3(-Math.sin(turn) * ahead - Math.cos(turn) * right, 0.0,
                Math.cos(turn) * ahead - Math.sin(turn) * right);
    }

    /** @param part what was struck: 0 the belly, 1 the chest, 2 the head; -1 takes whatever there is */
    public Motion hurt(String mode, String held, String kind, String label, int way, int part) {
        return search(mode, held, kind, (graph, e) -> {
            int[][] table = e.hurt().get(label);
            if (table == null || way >= table.length) {
                return null;
            }
            if (part >= 0) {
                return part < table[way].length && table[way][part] >= 0 ? graph.motion(table[way][part]) : null;
            }
            for (int number : table[way]) {
                if (number >= 0) {
                    return graph.motion(number);
                }
            }
            return null;
        });
    }

    /** The short motion between two actions, or null. */
    public Motion between(String mode, String held, String kind, String from, String toMode, String to) {
        return search(mode, held, kind, (graph, e) -> {
            Map<String, Integer> ends = e.transitions().get(from);
            if (ends != null) {
                for (var end : ends.entrySet()) {
                    if (end.getKey().endsWith(":2:" + toMode + ":" + to)) {
                        return graph.motion(end.getValue());
                    }
                }
            }
            return null;
        });
    }

    /** Where hands and feet go in a stance or seat with a weapon class. */
    public List<Grip> grips(String mode, String held) {
        List<Grip> out = new ArrayList<>();
        collect(out, mode, held);
        if (out.isEmpty()) {
            collect(out, mode, "any");
        }
        if (out.isEmpty()) {
            collect(out, "any", "any");
        }
        collect(out, mode, "");
        return out;
    }

    private void collect(List<Grip> out, String mode, String held) {
        for (Grip g : grips) {
            if (g.mode().equals(mode) && g.held().equals(held) && out.stream().noneMatch(o -> o.body().equals(g.body()))) {
                out.add(g);
            }
        }
        for (String parent : parents) {
            HaloMotions graph = get(parent);
            if (graph != null) {
                graph.collect(out, mode, held);
            }
        }
    }

    @Override
    public String toString() {
        return "HaloMotions[" + path + ", " + motions.length + " motions]";
    }
}
