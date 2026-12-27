package dev.halo3mc.arena;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** What stands about in one of Halo's maps, where matches start and score in it, and what its air is like. */
public final class MapThings {
    /**
     * Something set down by Bungie.
     *
     * @param what  the kit's path of it
     * @param kind  which of the scenario's lists it is in: weapons, crates, scenery ...
     * @param games which games it is there for, a bit each, 0 for all
     * @param team  0 red, 1 blue, 8 nobody's
     * @param order which one of its kind it is
     * @param every seconds until it is there again after it has been taken
     * @param gone  seconds until one that has been left lying goes
     * @param shape 0 none, 1 sphere, 2 cylinder, 3 box, with its size in blocks
     * @param even  1 for games in which both sides want the same, 2 for those in which one defends, 0 for either
     * @param called what the scripts of a level know of it, or null
     */
    public record Thing(String what, String kind, Vec3 at, Quaternionf turn, float size, String variant, int games, int even, int team, int order, int least,
                        int most, int every, int gone, int channel, int shape, float wide, float deep, float up, float down, Called called) {
        private static final float LOW = 0.8f;

        /** What it is to a {@link HaloProp}. */
        public String look() {
            return "map:" + what + (variant.isEmpty() ? "" : "@" + variant);
        }

        /** The last part of its path. */
        public String name() {
            return what.substring(what.lastIndexOf('/') + 1);
        }

        /** Which way it looks, in Minecraft's degrees. */
        public float yaw() {
            Vector3f ahead = turn.transform(new Vector3f(0, 0, -1));
            return (float) Math.toDegrees(Math.atan2(-ahead.x, ahead.z));
        }

        /** Whether a place is inside the area it marks. The blocks of the ground can lie a little below Halo's own. */
        public boolean holds(Vec3 p) {
            Vector3f d = new Quaternionf(turn).conjugate().transform(new Vector3f((float) (p.x - at.x), (float) (p.y - at.y), (float) (p.z - at.z)));
            return switch (shape) {
                case 1 -> d.lengthSquared() <= wide * wide;
                case 0, 2 -> shape == 0 && wide <= 0.0f ? d.lengthSquared() <= 1.5f : d.x * d.x + d.z * d.z <= wide * wide && d.y <= up && d.y >= -Math.abs(down) - LOW;
                case 3 -> Math.abs(d.x) <= wide * 0.5f && Math.abs(d.z) <= deep * 0.5f && d.y <= up && d.y >= -Math.abs(down) - LOW;
                default -> false;
            };
        }
    }

    /**
     * What the scripts of a level know of a thing.
     *
     * @param name     what they call it, or empty
     * @param folder   and all of its kind around
     * @param waits    whether it is only there once they say so
     * @param power    the switch that gives it power, by its number, or -1
     * @param position the one that moves it
     * @param device   how it is to begin with: {@code open}, {@code off} for without power, {@code once} when it changes no more than
     *                 that, and {@code told} when it does nothing by itself
     */
    public record Called(String name, String folder, boolean waits, int power, int position, java.util.Set<String> device) {
    }

    /**
     * What a thing hangs from that is as far away as the sky.
     *
     * @param sky   which one, as {@link Place#sky} has it
     * @param to    what in it by the scripts' name, or empty for the sky itself
     * @param there the mark on that
     * @param here  the mark of its own that comes to lie on it, or empty
     */
    public record Hung(String sky, String to, String there, String here) {
    }

    /** Haze: thin air that scatters all ways and thick air near the ground that shines around the sun. */
    public record Air(float[] sun, float[] colour, float[] thin, float[] thick, float thinHeight, float thickHeight, float forward, float sea,
                      float from, float most) {
        private static Air of(JsonObject o) {
            return new Air(three(o, "sun"), three(o, "colour"), three(o, "thin"), three(o, "thick"), height(o, "thin_height"),
                    height(o, "thick_height"), o.get("forward").getAsFloat(), o.get("sea").getAsFloat(), o.get("from").getAsFloat(),
                    o.get("most").getAsFloat());
        }

        /** Two of Bungie's maps have nothing here, or less. */
        private static float height(JsonObject o, String name) {
            return Math.max(Math.abs(o.get(name).getAsFloat()), 0.2f);
        }

        private static float[] three(JsonObject o, String name) {
            JsonArray a = o.getAsJsonArray(name);
            return new float[] {a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
        }
    }

    /**
     * Mist in patches: sheets of it one behind the other.
     *
     * @param repeat blocks after which its picture repeats
     * @param apart  blocks from sheet to sheet
     * @param fade   how fast a sheet grows thicker the farther it is in front of something
     * @param dense  how much a whole sheet swallows
     * @param full   up to this height it is all there; from there on it thins out by {@code thins} a block
     */
    public record Mist(String picture, float repeat, float apart, float fade, float dense, float full, float thins, float[] wind) {
        private static Mist of(JsonObject o) {
            return new Mist(o.get("tex").getAsString(), o.get("repeat").getAsFloat(), o.get("apart").getAsFloat(), o.get("fade").getAsFloat(),
                    o.get("dense").getAsFloat(), o.get("full").getAsFloat(), o.get("thins").getAsFloat(), Air.three(o, "wind"));
        }
    }

    /** A sound that goes on at a place; it is whole as far off as {@code near} and is not heard beyond {@code far}, 0 for its own way. */
    public record Noise(String loop, Vec3 at, float near, float far) {
    }

    /** Which of the airs its designers named is where. */
    public static final class Airs {
        public final List<String> names = new ArrayList<>();
        private final int[] low = new int[3];
        private final int[] cells = new int[3];
        private final int cell;
        private final byte[] which;

        private Airs(JsonObject o) {
            o.getAsJsonArray("names").forEach(n -> names.add(n.getAsString()));
            for (int i = 0; i < 3; i++) {
                low[i] = o.getAsJsonArray("low").get(i).getAsInt();
                cells[i] = o.getAsJsonArray("cells").get(i).getAsInt();
            }
            cell = o.get("cell").getAsInt();
            which = new byte[cells[0] * cells[1] * cells[2]];
            java.util.zip.Inflater in = new java.util.zip.Inflater();
            try {
                in.setInput(java.util.Base64.getDecoder().decode(o.get("which").getAsString()));
                for (int at = 0, got; at < which.length && (got = in.inflate(which, at, which.length - at)) > 0; at += got) {
                }
            } catch (java.util.zip.DataFormatException e) {
                Halo3Mod.LOGGER.warn("Halo 3: which air is where cannot be read", e);
            } finally {
                in.end();
            }
        }

        /** The air at a place; empty where none is said. */
        public String at(double x, double y, double z) {
            int cx = Math.floorDiv((int) Math.floor(x) - low[0], cell);
            int cy = Math.floorDiv((int) Math.floor(y) - low[1], cell);
            int cz = Math.floorDiv((int) Math.floor(z) - low[2], cell);
            if (cx < 0 || cy < 0 || cz < 0 || cx >= cells[0] || cy >= cells[1] || cz >= cells[2]) {
                return "";
            }
            int n = which[(cy * cells[2] + cz) * cells[0] + cx];
            return n <= 0 || n > names.size() ? "" : names.get(n - 1);
        }
    }

    /** Blocks of a place that are drawn on their own, once somebody is near: the name of their files, and where they are. */
    public record Part(String name, AABB box) {
    }

    /** What it is like somewhere. A map is one such place; a level that is played along is one after the other. */
    public static final class Place {
        /** What its files are called. */
        public final String name;
        /** Empty when all of it is drawn at once. */
        public final List<Part> parts = new ArrayList<>();
        /** Null when it has none. */
        public final Air air;
        public final Air dome;
        /** Null for most. */
        public final Mist mist;
        /** Null when nothing is said about it. */
        public final Airs airs;
        /** What hangs over it, one of {@code objects.json}. */
        public final String sky;
        /** Between how many doublings the eye lets light in, and how bright it likes things. */
        public final float eyeLeast;
        public final float eyeMost;
        public final float eyeAim;
        /** How much light its sky stands in: it is painted for eyes that let in as little as they ever do there. */
        public final float overhead;

        private Place(String name, JsonObject o) {
            this.name = name;
            air = o.has("air") ? Air.of(o.getAsJsonObject("air")) : null;
            dome = o.has("dome") ? Air.of(o.getAsJsonObject("dome")) : air;
            airs = o.has("airs") && o.get("airs").isJsonObject() ? new Airs(o.getAsJsonObject("airs")) : null;
            mist = o.has("mist") ? Mist.of(o.getAsJsonObject("mist")) : null;
            sky = o.has("sky") ? o.get("sky").getAsString() : "";
            JsonObject eye = o.has("eye") ? o.getAsJsonObject("eye") : new JsonObject();
            eyeLeast = number(eye, "least", 0);
            eyeMost = number(eye, "most", 3);
            eyeAim = number(eye, "aim", 0.05f);
            overhead = (float) Math.min(1.0, Math.pow(2.0, -eyeLeast));
        }
    }

    /** Where people begin, and which way they look. */
    public record Start(Vec3 at, float yaw) {
    }

    public final String title;
    /** The name of its level in the files. */
    public final String level;
    public final Vec3 shift;
    public final List<Thing> things = new ArrayList<>();
    /** Which of them are up in the sky, by their number; their kind is {@code sky}. */
    public final Map<Integer, Hung> hung = new java.util.TreeMap<>();
    public final List<Start> starts = new ArrayList<>();
    /** Spots on the ground all over a level that is played along. */
    public final List<Vec3> footholds = new ArrayList<>();
    /** All its places; a map has one. */
    public final List<Place> places = new ArrayList<>();
    /** Places that are there at the same time, by their numbers. */
    private final List<List<Integer>> sets = new ArrayList<>();
    private final Airs where;
    public final List<Noise> noises = new ArrayList<>();
    /** Leaning boxes the scripts of a level ask about, by name: a corner and three sides. */
    public final Map<String, float[]> volumes = new java.util.HashMap<>();
    /** Whoever comes here has fallen out of the map. */
    public final List<AABB> falls = new ArrayList<>();

    /**
     * The guns that lie on something as Bungie filled it: things of their own, for anybody to take.
     *
     * @param look what it is and which variant, as {@link HaloProp#look} has it
     */
    static List<Thing> on(String look, Vec3 at, Quaternionf turn, Called called) {
        dev.halo3mc.arms.Frame frame = dev.halo3mc.arms.Frame.of(look);
        if (frame == null) {
            return List.of();
        }
        frame.place(new org.joml.Matrix4f().rotation(turn), true, m -> null);
        List<Thing> out = new ArrayList<>();
        for (dev.halo3mc.arms.Frame.Piece p : frame.pieces) {
            int dot = p.object.lastIndexOf('.');
            String kind = switch (p.object.substring(dot + 1)) {
                case "weapon" -> "weapons";
                case "equipment" -> "equipment";
                default -> "";
            };
            if (!kind.isEmpty() && !p.mount.isEmpty()) {
                org.joml.Vector3f off = p.place().getTranslation(new org.joml.Vector3f());
                out.add(new Thing(p.object.substring(0, dot), kind, at.add(off.x, off.y, off.z), p.place().getNormalizedRotation(new Quaternionf()),
                        1.0f, "", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, called));
            }
        }
        return out;
    }

    /** What was set out here rather than by Bungie. */
    static MapThings made(String title, List<Thing> things, List<Start> starts, List<Vec3> footholds) {
        return new MapThings(title, things, starts, footholds);
    }

    private MapThings(String title, List<Thing> things, List<Start> starts, List<Vec3> footholds) {
        this.title = title;
        level = "";
        shift = Vec3.ZERO;
        where = null;
        this.things.addAll(things);
        this.starts.addAll(starts);
        this.footholds.addAll(footholds);
    }

    private MapThings(String name, JsonObject o) {
        title = o.get("title").getAsString();
        String path = o.has("level") ? o.get("level").getAsString() : "";
        level = path.substring(path.lastIndexOf('/') + 1);
        JsonArray s = o.getAsJsonArray("shift");
        shift = new Vec3(s.get(0).getAsDouble(), s.get(1).getAsDouble(), s.get(2).getAsDouble());
        for (JsonElement e : o.getAsJsonArray("things")) {
            JsonObject t = e.getAsJsonObject();
            JsonArray at = t.getAsJsonArray("at"), q = t.getAsJsonArray("turn");
            if (t.has("hung")) {
                JsonObject h = t.getAsJsonObject("hung");
                hung.put(things.size(), new Hung(h.get("sky").getAsString(), h.get("to").getAsString(), h.get("there").getAsString(), h.get("here").getAsString()));
            }
            things.add(new Thing(t.get("what").getAsString(), t.has("hung") ? "sky" : t.get("kind").getAsString(),
                    new Vec3(at.get(0).getAsDouble(), at.get(1).getAsDouble(), at.get(2).getAsDouble()),
                    new Quaternionf(q.get(0).getAsFloat(), q.get(1).getAsFloat(), q.get(2).getAsFloat(), q.get(3).getAsFloat()),
                    number(t, "size", 1), t.has("variant") ? t.get("variant").getAsString() : "", (int) number(t, "games", 0),
                    (int) number(t, "even", 0), (int) number(t, "team", 0), (int) number(t, "order", 0), (int) number(t, "least", 0), (int) number(t, "most", 0),
                    (int) number(t, "every", 0), (int) number(t, "gone", 0), (int) number(t, "channel", 0), (int) number(t, "shape", 0),
                    number(t, "wide", 0), number(t, "long", 0), number(t, "up", 0), number(t, "down", 0),
                    !o.has("sections") && !t.has("hung") ? null : new Called(t.has("name") ? t.get("name").getAsString() : "", t.has("folder") ? t.get("folder").getAsString() : "",
                            t.has("waits"), (int) number(t, "power", -1), (int) number(t, "position", -1),
                            t.has("device") ? java.util.Set.copyOf(t.getAsJsonArray("device").asList().stream().map(JsonElement::getAsString).toList()) : java.util.Set.of())));
        }
        for (Thing t : List.copyOf(things)) {
            if (!t.variant().isEmpty() && !t.look().endsWith("/resupply_capsule_unfired@" + t.variant()) && (t.kind().equals("crates") || t.kind().equals("scenery"))) {
                things.addAll(on(t.look(), t.at(), t.turn(), t.called()));
            }
        }
        if (o.has("starts")) {
            for (JsonElement e : o.getAsJsonArray("starts")) {
                JsonArray a = e.getAsJsonArray();
                starts.add(new Start(new Vec3(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()), a.get(3).getAsFloat()));
            }
        } else {
            things.stream().filter(t -> t.name().equals("respawn_point")).forEach(t -> starts.add(new Start(t.at(), t.yaw())));
        }
        if (o.has("footholds")) {
            for (JsonElement e : o.getAsJsonArray("footholds")) {
                JsonArray a = e.getAsJsonArray();
                footholds.add(new Vec3(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()));
            }
        }
        where = o.has("where") ? new Airs(o.getAsJsonObject("where")) : null;
        if (where == null) {
            places.add(new Place(name, o));
        } else {
            for (JsonElement e : o.getAsJsonArray("sections")) {
                JsonObject one = e.getAsJsonObject();
                Place place = new Place(name + "/" + one.get("name").getAsString(), one);
                for (JsonElement f : one.getAsJsonArray("parts")) {
                    JsonObject part = f.getAsJsonObject();
                    JsonArray low = part.getAsJsonArray("low"), size = part.getAsJsonArray("size");
                    Vec3 corner = new Vec3(low.get(0).getAsInt(), low.get(1).getAsInt(), low.get(2).getAsInt());
                    place.parts.add(new Part(name + "/" + part.get("name").getAsString(),
                            new AABB(corner, corner.add(size.get(0).getAsInt(), size.get(1).getAsInt(), size.get(2).getAsInt()))));
                }
                places.add(place);
            }
            for (JsonElement e : o.getAsJsonArray("sets")) {
                List<Integer> set = new ArrayList<>();
                e.getAsJsonObject().getAsJsonArray("sections").forEach(n -> set.add(number(name + "/" + n.getAsString())));
                sets.add(set);
            }
        }
        if (o.has("noises")) {
            for (JsonElement e : o.getAsJsonArray("noises")) {
                JsonArray n = e.getAsJsonArray();
                noises.add(new Noise(n.get(0).getAsString(), new Vec3(n.get(1).getAsDouble(), n.get(2).getAsDouble(), n.get(3).getAsDouble()),
                        n.get(4).getAsFloat(), n.get(5).getAsFloat()));
            }
        }
        if (o.has("volumes")) {
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("volumes").entrySet()) {
                JsonArray a = e.getValue().getAsJsonArray();
                float[] v = new float[a.size()];
                for (int i = 0; i < v.length; i++) {
                    v[i] = a.get(i).getAsFloat();
                }
                volumes.put(e.getKey(), v);
            }
        }
        if (o.has("falls")) {
            for (JsonElement e : o.getAsJsonArray("falls")) {
                JsonArray b = e.getAsJsonArray();
                falls.add(new AABB(b.get(0).getAsDouble(), b.get(1).getAsDouble(), b.get(2).getAsDouble(), b.get(3).getAsDouble(),
                        b.get(4).getAsDouble(), b.get(5).getAsDouble()));
            }
        }
    }

    private int number(String place) {
        for (int i = 0; i < places.size(); i++) {
            if (places.get(i).name.equals(place)) {
                return i;
            }
        }
        return -1;
    }

    /** The place somebody is in, or the one he was in {@code before} where that cannot be told. */
    public Place place(double x, double y, double z, Place before) {
        int i = where == null ? 0 : places.indexOf(before);
        String name = where == null ? "" : where.at(x, y, z);
        for (int k = 0; !name.isEmpty() && k < places.size(); k++) {
            if (places.get(k).name.endsWith("/" + name)) {
                i = k;
            }
        }
        return places.get(Math.max(i, 0));
    }

    /** Whether a point lies in one of the {@link #volumes}. */
    public boolean in(String volume, Vec3 p) {
        float[] v = volumes.get(volume);
        if (v == null) {
            return false;
        }
        double x = p.x - v[0], y = p.y - v[1], z = p.z - v[2];
        for (int i = 3; i < 12; i += 3) {
            double along = x * v[i] + y * v[i + 1] + z * v[i + 2], all = v[i] * v[i] + v[i + 1] * v[i + 1] + v[i + 2] * v[i + 2];
            if (along < 0.0 || along > all) {
                return false;
            }
        }
        return true;
    }

    /** The places that can be seen from one, itself among them. */
    public List<Place> around(Place one) {
        java.util.TreeSet<Integer> out = new java.util.TreeSet<>(List.of(places.indexOf(one)));
        for (List<Integer> set : sets) {
            if (set.contains(places.indexOf(one))) {
                out.addAll(set);
            }
        }
        out.remove(-1);
        return out.stream().map(places::get).toList();
    }

    private static float number(JsonObject o, String name, float otherwise) {
        return o.has(name) ? o.get(name).getAsFloat() : otherwise;
    }

    private static final Map<String, Optional<MapThings>> READ = new ConcurrentHashMap<>();

    /** Null when the player's files do not have it. */
    public static MapThings get(String map) {
        return READ.computeIfAbsent(map, n -> {
            try {
                byte[] file = HaloFiles.read("maps/" + n + ".json");
                return file == null ? Optional.empty() : Optional.of(new MapThings(n, JsonParser.parseString(new String(file, StandardCharsets.UTF_8))
                        .getAsJsonObject()));
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read what stands in {}", n, e);
                return Optional.empty();
            }
        }).orElse(null);
    }

    public static void clear() {
        READ.clear();
    }
}
