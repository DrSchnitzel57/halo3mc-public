package dev.halo3mc.client.motion;

import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloModel;
import dev.halo3mc.client.model.HaloObject;
import org.joml.Matrix4f;

/**
 * A weapon or gadget with moving parts of its own: the needles that sink into a needler as it empties, a
 * fan that turns. Things without any simply stay as they were built.
 */
public final class HaloThing {
    public final HaloSkeleton skeleton;
    /** Where every bone is after {@link #place}. */
    public final Matrix4f[] bones;
    private final HaloMotions graph;
    private final HaloPose pose;

    public HaloThing(HaloModel model, HaloObject object) {
        skeleton = HaloSkeleton.of(model);
        graph = object == null ? null : HaloMotions.get(object.animation);
        pose = new HaloPose(skeleton);
        bones = HaloPose.matrices(skeleton.size());
    }

    /** @param values the object's live values, by Halo's names */
    public Matrix4f[] place(Matrix4f root, HaloInputs values) {
        pose.rest();
        if (graph != null) {
            HaloMotions.Motion idle = graph.find("any", "any", "any", "idle");
            if (idle != null && idle.kind == HaloMotions.Kind.POSE) {
                pose.play(idle, 0.0f);
            }
            for (HaloMotions.Driven d : graph.driven) {
                if (d.motion() != null) {
                    pose.add(d.motion(), Math.clamp(values.value(d.value()), 0.0f, 1.0f) * (d.motion().frames - 1), 1.0f);
                }
            }
        }
        pose.place(root, bones);
        return bones;
    }
}
