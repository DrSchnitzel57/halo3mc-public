package dev.halo3mc.arena;

import dev.halo3mc.arms.Frame;
import dev.halo3mc.motion.HaloBones;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.hull.HullPose;
import dev.halo3mc.physics.hull.HullSpec;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** What moves about one of a map's machines: a gate, a wheel that turns for ever, a target on its rail. */
public final class Machine {
    /** How it goes: there and back when somebody asks for it, round and round, or by itself for whoever comes near. */
    public enum Way { ASKED, ROUND, NEAR }

    private static final Map<String, Optional<Machine>> KNOWN = new ConcurrentHashMap<>();
    public final Way way;
    public final float seconds;
    public final Frame.Device device;
    public final HaloMotions.Motion motion;
    private final HaloSkeleton skeleton;
    private final HaloBones bones;
    /** What is solid of it by the bone it moves with; the first of them stands for the machine itself. */
    final String[] limbs;
    private final int[] on;

    private Machine(Frame.Device device, HaloBones bones, HaloMotions.Motion motion, HullSpec hull) {
        this.device = device;
        way = device.way().equals("gear") ? Way.ROUND : device.near() > 0.0f ? Way.NEAR : Way.ASKED;
        seconds = Math.max(0.05f, device.time());
        this.bones = bones;
        this.motion = motion;
        skeleton = HaloSkeleton.of(motion.graph(), bones);
        Set<String> nodes = new LinkedHashSet<>();
        for (HullSpec.Part p : hull == null ? java.util.List.<HullSpec.Part>of() : hull.parts()) {
            nodes.add(p.node());
        }
        String[] all = nodes.toArray(String[]::new);
        on = new int[Math.max(1, all.length)];
        for (int i = 0; i < all.length; i++) {
            on[i] = Math.max(0, bones.node(all[i]));
        }
        limbs = all.length < 2 ? new String[0] : java.util.Arrays.copyOfRange(all, 1, all.length);
    }

    /** Null for everything that stands still. @param what as {@link HaloProp#what} has it */
    public static Machine of(String what) {
        return KNOWN.computeIfAbsent(what, w -> {
            String path = w.startsWith("map:") ? w.substring(4) : w;
            Frame.Device device = Frame.device(path);
            String[] files = device == null ? null : Frame.files(path);
            HaloBones bones = files == null ? null : HaloBones.get(files[0]);
            HaloMotions graph = bones == null ? null : HaloMotions.get(files[1]);
            HaloMotions.Motion motion = graph == null ? null : graph.anywhere("position");
            return motion == null ? Optional.empty() : Optional.of(new Machine(device, bones, motion, HullLibrary.get(w)));
        }).orElse(null);
    }

    static void clear() {
        KNOWN.clear();
    }

    /** Where in its motion something is that never stops, 0 to 1. */
    float runs(double time) {
        return (float) (time / seconds % 1.0);
    }

    /** Every bone, counted from where the machine stands. */
    public void pose(float position, Matrix4f root, Matrix4f[] out) {
        new HaloPose(skeleton).rest().add(motion, Math.clamp(position, 0.0f, 1.0f) * (motion.frames - 1), 1.0f).place(root, out);
    }

    /** The same in the order the model itself has them, which is how {@link dev.halo3mc.arms.Frame} counts. */
    Matrix4f[] stands(float position, Matrix4f root) {
        Matrix4f[] all = HaloPose.matrices(skeleton.size());
        pose(position, root, all);
        HaloSkeleton own = HaloSkeleton.of(bones);
        Matrix4f[] out = HaloPose.matrices(own.size());
        for (HaloBones.Node n : bones.nodes) {
            out[own.bone(n.name())].set(all[skeleton.bone(n.name())]);
        }
        return out;
    }

    /** Where a marker is, or null when it has none of that name; an empty one stands for the first thing of it that moves. */
    Matrix4f marker(String name, float position, Matrix4f root) {
        HaloBones.Marker m = name.isEmpty() ? null : bones.marker(name);
        if (m == null && !name.isEmpty()) {
            return null;
        }
        Matrix4f[] all = HaloPose.matrices(skeleton.size());
        pose(position, root, all);
        int bone = m == null ? on[0] : m.node();
        Matrix4f out = new Matrix4f(all[skeleton.bone(bones.nodes[bone].name())]);
        return m == null ? out : out.mulAffine(m.onBone());
    }

    /**
     * Where the whole would stand if all of it moved with one of its solid parts.
     *
     * @param limb -1 for the machine itself
     */
    void stand(int limb, float position, Quaternionf turn, double x, double y, double z, HullPose out) {
        Matrix4f[] all = HaloPose.matrices(skeleton.size());
        pose(position, new Matrix4f().rotation(turn), all);
        int bone = on[limb + 1];
        Matrix4f m = all[skeleton.bone(bones.nodes[bone].name())].mulAffine(bones.inverseBind[bone], new Matrix4f());
        Vector3f at = m.getTranslation(new Vector3f());
        out.x = x + at.x;
        out.y = y + at.y;
        out.z = z + at.z;
        m.getNormalizedRotation(out.turn);
    }

    /**
     * Starts gently and comes to rest gently.
     *
     * @param f    how much of its time has gone by, 0 to 1
     * @param ease the share of it until it goes at full speed
     */
    static float smooth(float f, float ease) {
        float a = Math.min(ease, 0.5f), full = 1.0f / (1.0f - a);
        f = Math.clamp(f, 0.0f, 1.0f);
        return f < a ? full * f * f / (2.0f * a) : f > 1.0f - a ? 1.0f - full * (1.0f - f) * (1.0f - f) / (2.0f * a) : full * (f - a * 0.5f);
    }
}
