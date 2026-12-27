package dev.halo3mc.physics.loose;

import com.github.stephengold.joltjni.BoxShapeSettings;
import com.github.stephengold.joltjni.CapsuleShapeSettings;
import com.github.stephengold.joltjni.ConvexHullShapeSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RotatedTranslatedShapeSettings;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.ShapeResult;
import com.github.stephengold.joltjni.ShapeSettings;
import com.github.stephengold.joltjni.SphereShapeSettings;
import com.github.stephengold.joltjni.StaticCompoundShapeSettings;
import com.github.stephengold.joltjni.Vec3;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.physics.jolt.HaloJoltNative;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/** One of Halo's physics models: what a body is made of when nobody holds it up any more ({@code bodies.json}). */
public final class BodyPlan {
    /** One stiff piece on a node. Shapes are {@code radius, x, y, z, ...} inside the node. */
    public static final class Solid {
        public final String node;
        public final String region;
        public final String permutation;
        public final String material;
        public final float mass;
        public final float linear;
        public final float angular;
        private final List<float[]> shapes = new ArrayList<>();
        private final Map<Integer, ShapeRefC> built = new HashMap<>();

        Solid(JsonObject o) {
            node = o.get("node").getAsString();
            region = o.get("region").getAsString();
            permutation = o.get("permutation").getAsString();
            material = o.get("material").getAsString();
            mass = o.has("mass") ? o.get("mass").getAsFloat() : 0.0f;
            linear = o.get("linear").getAsFloat();
            angular = o.get("angular").getAsFloat();
            for (JsonElement s : o.getAsJsonArray("shapes")) {
                shapes.add(floats(s.getAsJsonArray()));
            }
        }

        /** Its shape at a size, or null when nothing of it is thick enough to touch anything. */
        synchronized ShapeRefC shape(float scale) {
            return built.computeIfAbsent(Math.round(scale * 64.0f), k -> build(shapes, k / 64.0f));
        }

        /** How far it reaches from its node. */
        public float reach() {
            float far = 0.0f;
            for (float[] s : shapes) {
                for (int i = 1; i < s.length; i += 3) {
                    far = Math.max(far, s[0] + (float) Math.sqrt(s[i] * s[i] + s[i + 1] * s[i + 1] + s[i + 2] * s[i + 2]));
                }
            }
            return far;
        }
    }

    public enum Kind { SWING, HINGE, FREE_HINGE, BALL }

    /** Two pieces that hang together; frames are forward, left, up as columns, inside each piece's node. */
    public record Joint(Kind kind, int a, int b, Matrix3f frameA, Vector3f at, Matrix3f frameB, Vector3f atB, float[] limits,
                        float rubs, float[][] motors) {
        static Joint of(JsonObject o) {
            JsonArray held = o.has("motors") ? o.getAsJsonArray("motors") : new JsonArray();
            float[][] motors = new float[held.size()][];
            for (int i = 0; i < motors.length; i++) {
                motors[i] = floats(held.get(i).getAsJsonArray());
            }
            Kind kind = switch (o.get("kind").getAsString()) {
                case "swing" -> Kind.SWING;
                case "hinge" -> Kind.HINGE;
                case "ball" -> Kind.BALL;
                default -> Kind.FREE_HINGE;
            };
            return new Joint(kind, o.get("a").getAsInt(), o.get("b").getAsInt(), columns(o, "fa"), point(o, "pa"), columns(o, "fb"),
                    point(o, "pb"), o.has("limits") ? floats(o.getAsJsonArray("limits")) : new float[0],
                    o.has("rubs") ? o.get("rubs").getAsFloat() : 0.0f, motors);
        }

        private static Matrix3f columns(JsonObject o, String key) {
            float[] v = floats(o.getAsJsonArray(key));
            return new Matrix3f(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8]);
        }

        private static Vector3f point(JsonObject o, String key) {
            float[] v = floats(o.getAsJsonArray(key));
            return new Vector3f(v[0], v[1], v[2]);
        }
    }

    public final Solid[] solids;
    public final Joint[] joints;

    private BodyPlan(JsonObject o) {
        List<Solid> pieces = new ArrayList<>();
        o.getAsJsonArray("bodies").forEach(b -> pieces.add(new Solid(b.getAsJsonObject())));
        solids = pieces.toArray(new Solid[0]);
        List<Joint> held = new ArrayList<>();
        if (o.has("joints")) {
            o.getAsJsonArray("joints").forEach(j -> held.add(Joint.of(j.getAsJsonObject())));
        }
        joints = held.toArray(new Joint[0]);
    }

    /** The first piece of a node, or -1. */
    public int on(String node) {
        for (int i = 0; i < solids.length; i++) {
            if (solids[i].node.equals(node)) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ all of them

    private static volatile Map<String, BodyPlan> all;

    /** @param path a physics model's kit path; null when there is none */
    public static BodyPlan get(String path) {
        Map<String, BodyPlan> known = all;
        if (known == null) {
            synchronized (BodyPlan.class) {
                known = all;
                if (known == null) {
                    all = known = read();
                }
            }
        }
        return known.get(path);
    }

    private static Map<String, BodyPlan> read() {
        Map<String, BodyPlan> out = new HashMap<>();
        try {
            byte[] file = HaloFiles.read("bodies.json");
            if (file != null) {
                for (var e : JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()) {
                    out.put(e.getKey(), new BodyPlan(e.getValue().getAsJsonObject()));
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: the physics models cannot be read", e);
        }
        return Map.copyOf(out);
    }

    public static void clear() {
        all = null;
    }

    // ------------------------------------------------------------------ shapes

    static float[] floats(JsonArray a) {
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsFloat();
        }
        return out;
    }

    private static ShapeRefC build(List<float[]> shapes, float scale) {
        HaloJoltNative.ensureLoaded();
        List<ShapeRefC> pieces = new ArrayList<>();
        for (float[] s : shapes) {
            ShapeRefC piece = piece(s, scale);
            if (piece != null) {
                pieces.add(piece);
            }
        }
        if (pieces.size() < 2) {
            return pieces.isEmpty() ? null : pieces.getFirst();
        }
        StaticCompoundShapeSettings all = new StaticCompoundShapeSettings();
        pieces.forEach(p -> all.addShape(new Vec3(0.0f, 0.0f, 0.0f), Quat.sIdentity(), p));
        return made(all);
    }

    private static ShapeRefC piece(float[] s, float scale) {
        float round = Math.max(s[0] * scale, 0.02f);
        if (s.length == 4) {
            return made(new RotatedTranslatedShapeSettings(new Vec3(s[1] * scale, s[2] * scale, s[3] * scale), Quat.sIdentity(),
                    made(new SphereShapeSettings(round))));
        }
        if (s.length == 7) {
            Vec3 along = new Vec3((s[4] - s[1]) * scale, (s[5] - s[2]) * scale, (s[6] - s[3]) * scale);
            float half = along.length() * 0.5f;
            Quat turn = half < 1.0e-4f ? Quat.sIdentity() : Quat.sFromTo(new Vec3(0.0f, 1.0f, 0.0f), along);
            return made(new RotatedTranslatedShapeSettings(new Vec3((s[1] + s[4]) * 0.5f * scale, (s[2] + s[5]) * 0.5f * scale,
                    (s[3] + s[6]) * 0.5f * scale), turn, made(new CapsuleShapeSettings(Math.max(half, 1.0e-3f), round))));
        }
        Vec3[] corners = new Vec3[(s.length - 1) / 3];
        float[] low = {1e9f, 1e9f, 1e9f};
        float[] high = {-1e9f, -1e9f, -1e9f};
        for (int i = 0; i < corners.length; i++) {
            corners[i] = new Vec3(s[1 + i * 3] * scale, s[2 + i * 3] * scale, s[3 + i * 3] * scale);
            for (int k = 0; k < 3; k++) {
                low[k] = Math.min(low[k], s[1 + i * 3 + k] * scale);
                high[k] = Math.max(high[k], s[1 + i * 3 + k] * scale);
            }
        }
        ShapeResult hull = new ConvexHullShapeSettings(corners, 0.015f).create();
        if (!hull.hasError()) {
            return hull.get();
        }
        // A sheet with no thickness: a thin box does.
        return made(new RotatedTranslatedShapeSettings(new Vec3((low[0] + high[0]) * 0.5f, (low[1] + high[1]) * 0.5f, (low[2] + high[2]) * 0.5f),
                Quat.sIdentity(), made(new BoxShapeSettings(Math.max(0.03f, (high[0] - low[0]) * 0.5f), Math.max(0.03f, (high[1] - low[1]) * 0.5f),
                Math.max(0.03f, (high[2] - low[2]) * 0.5f), 0.01f))));
    }

    static ShapeRefC made(ShapeSettings settings) {
        ShapeResult result = settings.create();
        if (result.hasError()) {
            throw new IllegalArgumentException("unusable piece: " + result.getError());
        }
        return result.get();
    }
}
