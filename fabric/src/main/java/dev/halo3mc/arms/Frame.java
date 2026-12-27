package dev.halo3mc.arms;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.motion.HaloBones;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloMotions.Kind;
import dev.halo3mc.motion.HaloMotions.Motion;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * A machine for whoever has to know where its parts are without drawing it: the hull, and every gun on its mount
 * turned to where its gunner looks. Shots leave its barrels and strike its plates by this.
 */
public final class Frame {
    /** One model of it on its own bones. */
    public static final class Piece {
        /** The marker on the hull it is mounted at; empty for the hull itself. */
        public final String mount;
        /** What it is made of, or null when nothing says. */
        public final Body body;
        public final Matrix4f[] bones;
        private final HaloBones model;
        private final HaloSkeleton skeleton;
        private final HaloPose pose;
        private final Motion idle;
        private final Motion opening;
        private final Motion closing;
        private final Motion aiming;
        /** What it is, by the kit's path and type. */
        public final String object;
        private final Matrix4f offset = new Matrix4f();
        private final Matrix4f spot = new Matrix4f();
        /** Where it points, radians left of and above straight ahead. */
        private float yaw;
        private float pitch;

        private Piece(String mount, String own, String object, Plan plan, HaloBones model) {
            this.mount = mount;
            this.object = object;
            this.model = model;
            body = Arms.get().bodies.get(object);
            skeleton = HaloSkeleton.of(model);
            pose = new HaloPose(skeleton);
            bones = HaloPose.matrices(skeleton.size());
            HaloMotions graph = plan.graph.isEmpty() ? null : HaloMotions.get(plan.graph);
            idle = find(graph, "idle", Kind.POSE);
            opening = find(graph, "opening", Kind.POSE);
            closing = find(graph, "closing", Kind.POSE);
            aiming = find(graph, "aim_still_up", Kind.OVERLAY);
            if (!own.isEmpty()) {
                // It hangs by a marker of its own rather than by its origin.
                settle(false);
                pose.place(new Matrix4f(), bones);
                if (marker(own, offset) == null) {
                    offset.identity();
                }
                offset.invertAffine();
            }
        }

        private static Motion find(HaloMotions graph, String label, Kind kind) {
            Motion m = graph == null ? null : graph.find("combat", "fixed", "any", label);
            m = m == null && graph != null ? graph.find("combat", "any", "any", label) : m;
            return m != null && m.kind == kind ? m : null;
        }

        private void settle(boolean crewed) {
            pose.rest();
            if (idle != null) {
                pose.play(idle, 0.0f);
            }
            Motion door = crewed ? closing : opening;
            if (door != null) {
                pose.play(door, door.frames - 1.0f);
            }
            if (aiming != null) {
                pose.aim(aiming, yaw, pitch, 1.0f);
            }
        }

        public Matrix4fc bone(String name) {
            int i = skeleton.bone(name);
            return i < 0 ? null : bones[i];
        }

        /** Where a marker is, or null when it has none of that name. */
        public Matrix4f marker(String name, Matrix4f out) {
            HaloBones.Marker m = model.marker(name);
            return m == null ? null : bones[m.node()].mulAffine(m.onBone(), out);
        }

        /** Where it hangs, as {@link Frame#place} put it. */
        public Matrix4fc place() {
            return spot;
        }

        /** Whether it has a gun that turns or tips. */
        public boolean aims() {
            return aiming != null;
        }

        /** Turns its gun towards a direction, as far as the gun goes. */
        private void look(Matrix4f base, Vec3 way) {
            Vector3f local = base.invertAffine(new Matrix4f()).transformDirection(way.toVector3f()).normalize();
            yaw = (float) Math.atan2(-local.x, -local.z);
            pitch = (float) Math.asin(Math.clamp(local.y, -1.0f, 1.0f));
        }
    }

    /** The hull first. */
    public final List<Piece> pieces = new ArrayList<>();
    /** Guns on stands that belong on it, by the marker each stands at. They are things of their own, for anybody to use or tear off. */
    public final Map<String, String> stands = new java.util.LinkedHashMap<>();
    /** No part of it is further than this from its origin. */
    public final float reach;
    /** How far below its origin it ends, for one that simply stands on the ground. */
    public final float lowest;

    private Frame(float reach, float lowest) {
        this.reach = reach;
        this.lowest = lowest;
    }

    /** The machine behind one of the game's own ids, with a variant of its own behind an {@code @}; null while its files are not there. */
    public static Frame of(String id) {
        Plans all = plans();
        int cut = id.indexOf('@');
        String[] whose = all.ids.get(cut < 0 ? id : id.substring(0, cut));
        whose = whose == null || cut < 0 ? whose : new String[] {whose[0], id.substring(cut + 1)};
        Plan plan = whose == null ? null : all.objects.get(whose[0]);
        HaloBones model = plan == null || plan.model.isEmpty() ? null : HaloBones.get(plan.model);
        if (model == null) {
            return null;
        }
        List<Worn> worn = plan.variants.get(whose[1]);
        worn = worn != null ? worn : plan.variants.getOrDefault(plan.usual, List.of());
        float far = 0.0f;
        for (int i = 0; i < model.bind.length; i++) {
            Vector3f at = model.bind[i].getTranslation(new Vector3f());
            far = Math.max(far, at.length());
        }
        Frame frame = new Frame(Math.max(far * 1.6f, plan.radius) + 6.0f, model.lowest);
        frame.pieces.add(new Piece("", "", whose[0], plan, model));
        for (Worn w : worn) {
            if (stands(w.object)) {
                frame.stands.put(w.at, w.object);
                continue;
            }
            Plan other = all.objects.get(w.object);
            HaloBones its = other == null || other.model.isEmpty() ? null : HaloBones.get(other.model);
            if (its != null && model.marker(w.at) != null) {
                frame.pieces.add(new Piece(w.at, w.own, w.object, other, its));
            }
        }
        return frame;
    }

    /** Whether one of Halo's things is a gun on a stand. */
    public static boolean stands(String object) {
        return object.startsWith("objects/weapons/turret/");
    }

    /** What is mounted at a marker of one of the game's own things, or null. */
    public static Body mounted(String id, String mount) {
        return MOUNTED.computeIfAbsent(id + "@" + mount, k -> {
            Frame frame = of(id);
            Piece piece = frame == null ? null : frame.at(mount);
            return java.util.Optional.ofNullable(piece == null ? null : piece.body);
        }).orElse(null);
    }

    public Piece at(String mount) {
        for (Piece p : pieces) {
            if (p.mount.equals(mount)) {
                return p;
            }
        }
        return null;
    }

    /**
     * Every place shots leave one of its guns at.
     *
     * @param marker what the gun calls them
     * @param number which gun of the machine, counted from its driver's
     */
    public List<Matrix4f> muzzles(String marker, int number) {
        List<Matrix4f> out = List.of();
        for (Piece p : pieces) {
            List<Matrix4f> its = new ArrayList<>();
            for (HaloBones.Marker m : p.model.markers) {
                if (m.name().equals(marker)) {
                    Matrix4f at = p.bones[m.node()].mulAffine(m.onBone(), new Matrix4f());
                    // Some models carry the same one several times over.
                    if (its.stream().noneMatch(o -> Vector3f.distance(o.m30(), o.m31(), o.m32(), at.m30(), at.m31(), at.m32()) < 0.05f)) {
                        its.add(at);
                    }
                }
            }
            if (!its.isEmpty()) {
                out = its;
                if (number-- <= 0) {
                    break;
                }
            }
        }
        return out;
    }

    /** What one of its guns turns around, level with where its shots leave it; null when it has no such gun. */
    public Vector3f pivot(String marker, int number) {
        Vector3f out = null;
        for (Piece p : pieces) {
            HaloBones.Marker m = p.model.marker(marker);
            if (m != null) {
                Matrix4f at = p.bones[m.node()].mulAffine(m.onBone(), new Matrix4f());
                out = p.bones[0].getTranslation(new Vector3f());
                out.y = at.m31();
                if (number-- <= 0) {
                    break;
                }
            }
        }
        return out;
    }

    /**
     * Puts it where the machine stands.
     *
     * @param root   the hull's place and turn, around whatever point the caller counts from
     * @param crewed whether somebody is aboard, which shuts its hatches
     * @param looks  where the gun mounted at a marker is pointed; null leaves it as it was
     */
    public void place(Matrix4f root, boolean crewed, Function<String, Vec3> looks) {
        Piece hull = pieces.getFirst();
        Vec3 ahead = hull.aims() ? looks.apply("") : null;
        if (ahead != null) {
            hull.look(root, ahead);
        }
        hull.settle(crewed);
        hull.pose.place(root, hull.bones);
        mount(crewed, looks);
    }

    /** The same with the hull's bones worked out elsewhere. */
    public void place(Matrix4f[] bones, Function<String, Vec3> looks) {
        Piece hull = pieces.getFirst();
        for (int i = 0; i < bones.length; i++) {
            hull.bones[i].set(bones[i]);
        }
        mount(true, looks);
    }

    private void mount(boolean crewed, Function<String, Vec3> looks) {
        Piece hull = pieces.getFirst();
        for (Piece p : pieces) {
            if (p == hull || hull.marker(p.mount, p.spot) == null) {
                continue;
            }
            p.spot.mulAffine(p.offset);
            Vec3 way = p.aims() ? looks.apply(p.mount) : null;
            if (way != null) {
                p.look(p.spot, way);
            }
            p.settle(crewed);
            p.pose.place(p.spot, p.bones);
        }
    }

    // ------------------------------------------------------------------ what is mounted on what

    private record Worn(String at, String own, String object) {
    }

    private record Plan(String model, String graph, float radius, String usual, Map<String, List<Worn>> variants, Device device) {
    }

    /**
     * How a machine runs, or what a switch does.
     *
     * @param way   "door", "platform" or "gear"
     * @param time  seconds from one end of its motion to the other
     * @param ease  seconds until it goes at full speed, and as long again to stop
     * @param near  how close somebody has to come for it to open by itself, 0 for never
     * @param says  the words over a switch
     */
    public record Device(String way, float time, float ease, float near, float stay, String opens, String shuts, String says) {
    }

    /** Null for whatever is no machine. @param object as for {@link #files} */
    public static Device device(String object) {
        for (String type : new String[] {"", ".device_machine", ".device_control"}) {
            Plan plan = plans().objects.get(object + type);
            if (plan != null) {
                return plan.device;
            }
        }
        return null;
    }

    private record Plans(Map<String, String[]> ids, Map<String, Plan> objects) {
    }

    private static final Map<String, java.util.Optional<Body>> MOUNTED = new ConcurrentHashMap<>();
    private static volatile Plans plans;

    static void clear() {
        plans = null;
        MOUNTED.clear();
    }

    /** The model of an object and what moves it, by the kit's path with or without its type; null when it is not known. */
    public static String[] files(String object) {
        for (String type : new String[] {"", ".device_machine", ".device_control", ".crate", ".scenery"}) {
            Plan plan = plans().objects.get(object + type);
            if (plan != null && !plan.model.isEmpty()) {
                return new String[] {plan.model, plan.graph};
            }
        }
        return null;
    }

    private static Plans plans() {
        Plans p = plans;
        if (p == null) {
            plans = p = read();
        }
        return p;
    }

    private static Plans read() {
        Plans out = new Plans(new HashMap<>(), new HashMap<>());
        try {
            byte[] file = HaloFiles.read("objects.json");
            if (file == null) {
                return out;
            }
            JsonObject all = JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var e : all.getAsJsonObject("ids").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                out.ids.put(e.getKey(), new String[] {text(o, "object"), text(o, "variant")});
            }
            for (var e : all.getAsJsonObject("objects").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                Map<String, List<Worn>> variants = new HashMap<>();
                for (JsonElement v : list(o, "variants")) {
                    JsonObject variant = v.getAsJsonObject();
                    List<Worn> worn = new ArrayList<>();
                    for (JsonElement w : list(variant, "objects")) {
                        JsonObject r = w.getAsJsonObject();
                        worn.add(new Worn(text(r, "at"), text(r, "own"), text(r, "object") + "." + text(r, "type")));
                    }
                    variants.putIfAbsent(text(variant, "name"), worn);
                }
                out.objects.put(e.getKey(), new Plan(text(o, "model"), text(o, "animation"),
                        o.has("radius") ? o.get("radius").getAsFloat() : 0.0f, text(o, "default"), variants, device(o)));
            }
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.error("Could not read what Halo's machines are made of", e);
        }
        return out;
    }

    private static Device device(JsonObject o) {
        if (!o.has("device")) {
            return null;
        }
        JsonObject d = o.getAsJsonObject("device");
        return new Device(text(d, "way"), d.get("time").getAsFloat(), d.has("ease") ? d.get("ease").getAsFloat() : 0.0f, d.get("near").getAsFloat(), d.has("stay") ? d.get("stay").getAsFloat() : 0.0f,
                text(d, "opens"), text(d, "shuts"), text(d, "says"));
    }

    private static JsonArray list(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }
}
