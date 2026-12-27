package dev.halo3mc.physics.hull;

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
import dev.halo3mc.physics.jolt.HaloJoltNative;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Turns hull pieces into Jolt shapes. Shapes never change, so one copy serves every world. */
public final class HullShapes {
    private static final Map<Integer, ShapeRefC> PEOPLE = new ConcurrentHashMap<>();

    private HullShapes() {
    }

    /** One rigid shape made of every piece, in model space. Null when there are no usable pieces. */
    public static ShapeRefC compound(List<HullSpec.Part> parts) {
        HaloJoltNative.ensureLoaded();
        StaticCompoundShapeSettings all = new StaticCompoundShapeSettings();
        int count = 0;
        for (HullSpec.Part part : parts) {
            ShapeRefC piece = piece(part);
            if (piece == null) continue;
            all.addShape(new Vec3(0f, 0f, 0f), Quat.sIdentity(), piece);
            count++;
        }
        return count == 0 ? null : built(all);
    }

    /**
     * The pieces above {@code floor}, each cut off flat there, moved so that {@code origin} becomes
     * the shape's own origin. Null when nothing is left.
     */
    public static ShapeRefC above(List<HullSpec.Part> parts, float floor, float[] origin) {
        HaloJoltNative.ensureLoaded();
        StaticCompoundShapeSettings all = new StaticCompoundShapeSettings();
        int count = 0;
        for (HullSpec.Part part : parts) {
            float[] cut = cut(part.points(), floor);
            if (cut.length < 12) continue;
            for (int i = 0; i < cut.length; i++) cut[i] -= origin[i % 3];
            ConvexHullShapeSettings piece = new ConvexHullShapeSettings(corners(cut), 0.02f);
            ShapeResult result = piece.create();
            if (result.hasError()) continue; // a sliver left by the cut
            all.addShape(new Vec3(0f, 0f, 0f), Quat.sIdentity(), result.get());
            count++;
        }
        return count == 0 ? null : built(all);
    }

    /** Corners of the convex shape where it is above {@code floor}. */
    static float[] cut(float[] p, float floor) {
        it.unimi.dsi.fastutil.floats.FloatArrayList out = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        for (int i = 0; i < p.length; i += 3) {
            if (p[i + 1] < floor) continue;
            out.add(p[i]);
            out.add(p[i + 1]);
            out.add(p[i + 2]);
            for (int j = 0; j < p.length; j += 3) {
                if (p[j + 1] >= floor) continue;
                float t = (floor - p[i + 1]) / (p[j + 1] - p[i + 1]);
                out.add(p[i] + (p[j] - p[i]) * t);
                out.add(floor);
                out.add(p[i + 2] + (p[j + 2] - p[i + 2]) * t);
            }
        }
        return out.toFloatArray();
    }

    private static Vec3[] corners(float[] p) {
        Vec3[] corners = new Vec3[p.length / 3];
        for (int i = 0; i < corners.length; i++) corners[i] = new Vec3(p[i * 3], p[i * 3 + 1], p[i * 3 + 2]);
        return corners;
    }

    private static ShapeRefC piece(HullSpec.Part part) {
        float[] p = part.points();
        if (p.length == 3) {
            return built(new RotatedTranslatedShapeSettings(new Vec3(p[0], p[1], p[2]), Quat.sIdentity(),
                    built(new SphereShapeSettings(part.round()))));
        }
        if (p.length == 6) {
            Vec3 along = new Vec3(p[3] - p[0], p[4] - p[1], p[5] - p[2]);
            float half = along.length() * 0.5f;
            Quat turn = half < 1.0e-4f ? Quat.sIdentity()
                    : Quat.sFromTo(new Vec3(0f, 1f, 0f), along);
            return built(new RotatedTranslatedShapeSettings(
                    new Vec3((p[0] + p[3]) / 2, (p[1] + p[4]) / 2, (p[2] + p[5]) / 2), turn,
                    built(new CapsuleShapeSettings(Math.max(half, 1.0e-3f), part.round()))));
        }
        return built(new ConvexHullShapeSettings(corners(p), 0.02f));
    }

    /** A standing body: a capsule whose origin is at the feet, like a Minecraft entity's. */
    static ShapeRefC person(float width, float height) {
        int key = Math.round(width * 50f) << 16 | Math.round(height * 50f);
        return PEOPLE.computeIfAbsent(key, ignored -> {
            float radius = Math.max(0.05f, Math.min(width, height) * 0.5f);
            float half = Math.max(0f, height * 0.5f - radius);
            ShapeRefC shape = half < 0.01f ? built(new SphereShapeSettings(radius))
                    : built(new CapsuleShapeSettings(half, radius));
            return built(new RotatedTranslatedShapeSettings(
                    new Vec3(0f, Math.max(radius, height * 0.5f), 0f), Quat.sIdentity(), shape));
        });
    }

    private static ShapeRefC built(ShapeSettings settings) {
        ShapeResult result = settings.create();
        if (result.hasError()) throw new IllegalArgumentException("unusable hull piece: " + settings.getClass().getSimpleName());
        return result.get();
    }
}
