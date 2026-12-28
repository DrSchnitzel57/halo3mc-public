package dev.halo3mc.scarab;

import dev.halo3mc.motion.HaloLimb;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.physics.hull.HullPose;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Turns a {@link ScarabStance} into bones. Both sides use this: the server and every player's own game hang
 * the same collision on the same bones that are drawn.
 */
public final class ScarabPose {
    /** The ankle gives this share of what the knee cannot reach; from the giant's tag. */
    private static final float ANKLE = 0.8f;
    /** The furthest the hip pivot swings a leg fore and aft, and the most an over-stretched ankle tilts. */
    private static final float HIP = (float) Math.toRadians(60);
    private static final float ANKLE_MAX_TILT = (float) Math.toRadians(40);
    /** Height the hull tips about when it lies down on a slope. */
    private static final float BELLY = 8.0f;

    private final ScarabRig rig;
    private final HaloPose pose;
    private final HaloPose other;
    private final HaloPose third;
    /** Where every bone is, from the stance's own position, in world directions. */
    public final Matrix4f[] bones;
    private final HaloLimb[] limbs = new HaloLimb[ScarabRig.LEGS];
    private final int[][] below = new int[ScarabRig.LEGS][];
    /** Thigh and shin with all that hangs on them, and the foot by itself. */
    private final int[][] shafts = new int[ScarabRig.LEGS][];
    private final int[][] foot = new int[ScarabRig.LEGS][];
    /** So many times its length a leg can be drawn out: on steep ground it gets longer rather than leave its foot in the air. */
    private static final float DRAWN = 1.9f;
    private final Matrix4f root = new Matrix4f();
    private final Matrix4f flat = new Matrix4f();
    private final Matrix4f ankle = new Matrix4f();
    private final Matrix4f scratch = new Matrix4f();
    private final Vector3f goal = new Vector3f();
    private final Vector3f hip = new Vector3f();
    private final Vector3f joint = new Vector3f();
    private final Vector3f was = new Vector3f();
    private final Vector3f is = new Vector3f();
    private final Vector3f axis = new Vector3f();
    private final Vector3f part = new Vector3f();
    private final Quaternionf turn = new Quaternionf();
    /** Where the motion alone has the soles. */
    private final Matrix4f[] soles = HaloPose.matrices(ScarabRig.LEGS);

    public ScarabPose(ScarabRig rig) {
        this.rig = rig;
        pose = new HaloPose(rig.skeleton);
        other = new HaloPose(rig.skeleton);
        third = new HaloPose(rig.skeleton);
        bones = HaloPose.matrices(rig.skeleton.size());
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            int[] leg = rig.leg[i];
            limbs[i] = HaloLimb.of(rig.skeleton, leg[1], leg[2], leg[3], new Matrix4f());
            below[i] = under(leg[0]);
            foot[i] = under(leg[3]);
            int[] ends = foot[i];
            shafts[i] = java.util.Arrays.stream(under(leg[1])).filter(b -> java.util.Arrays.stream(ends).noneMatch(e -> e == b)).toArray();
        }
    }

    /** A bone and everything that hangs off it. */
    private int[] under(int top) {
        int[] parents = rig.skeleton.parents;
        return java.util.stream.IntStream.range(0, parents.length).filter(b -> {
            for (int at = b; at >= 0; at = parents[at]) {
                if (at == top) {
                    return true;
                }
            }
            return false;
        }).toArray();
    }

    /** Works out {@link #bones} for a stance. */
    public Matrix4f[] solve(ScarabStance s) {
        float facing = (float) Math.toRadians(180.0f - s.yaw);
        body(s);
        // The soles stay flat however the hull tips.
        pose.place(flat.rotationY(facing), bones);
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            bones[rig.leg[i][4]].mulAffine(rig.sole[i], soles[i]);
        }
        root.translation(0.0f, s.lift, 0.0f).rotateY(facing);
        if (s.pitch != 0.0f || s.roll != 0.0f) {
            root.translate(0.0f, BELLY, 0.0f).rotateX(s.pitch).rotateZ(s.roll).translate(0.0f, -BELLY, 0.0f);
        }
        if (s.lift != 0.0f || s.pitch != 0.0f || s.roll != 0.0f) {
            pose.place(root, bones);
        }
        if (s.planted > 0.0f) {
            for (int i = 0; i < ScarabRig.LEGS; i++) {
                reach(s, i);
            }
        }
        return bones;
    }

    /** The sole of a foot as the last stance had it, before it was put on the ground. */
    Matrix4f sole(int i, Matrix4f out) {
        return out.set(soles[i]);
    }

    private void body(ScarabStance s) {
        if (s.drop >= 1.0f) {
            falling(pose, s.fall);
            return;
        }
        pose.play(rig.idle, s.idle);
        if (s.march > 0.0f) {
            other.play(rig.march, s.phase);
            blend(s.forward >= 0.0f ? rig.front : rig.back, s.phase, Math.abs(s.forward));
            blend(s.turn >= 0.0f ? rig.right : rig.left, s.phase, Math.abs(s.turn) * (1.0f - 0.5f * Math.abs(s.forward)));
            pose.toward(other, smooth(s.march));
        }
        if (s.buckle > 0.0f || s.dead > 0.0f) {
            if (s.buckle > 0.0f) {
                other.play(rig.buckle, s.buckle * (rig.buckle.frames - 1));
                pose.toward(other, Math.min(1.0f, s.buckle * 12.0f));
            }
            if (s.dead > 0.0f) {
                // One that already lies on its belly goes limp where it is.
                float share = Math.max(s.dead, s.buckle);
                other.play(rig.death, share * (rig.death.frames - 1));
                pose.toward(other, Math.min(1.0f, s.dead * (s.buckle > s.dead ? 1.0f : 12.0f)));
            }
        }
        if (s.wobble > 0.0f) {
            pose.add(rig.wobble, s.idle % (rig.wobble.frames - 1), s.wobble);
        }
        if (s.beam > 1.0f) {
            pose.add(rig.firing, s.idle % rig.firing.frames, Math.min(1.0f, s.beam - 1.0f));
        }
        pose.aim(rig.aim, (float) Math.toRadians(-s.headYaw), (float) Math.toRadians(s.headPitch), 1.0f);
        if (s.drop > 0.0f) {
            falling(other, s.fall);
            pose.toward(other, smooth(s.drop));
        }
    }

    /** The arrival, moved from where it was filmed to under this machine. */
    private void falling(HaloPose out, float frame) {
        out.play(rig.drop, frame);
        int t = rig.hull * 4;
        int m = rig.hull * 3;
        rig.dropRoot.transformPosition(was.set(out.move[m], out.move[m + 1], out.move[m + 2]));
        out.move[m] = was.x;
        out.move[m + 1] = was.y;
        out.move[m + 2] = was.z;
        rig.dropRoot.getNormalizedRotation(turn).mul(out.turn[t], out.turn[t + 1], out.turn[t + 2], out.turn[t + 3]);
        out.turn[t] = turn.x;
        out.turn[t + 1] = turn.y;
        out.turn[t + 2] = turn.z;
        out.turn[t + 3] = turn.w;
    }

    private void blend(HaloMotions.Motion m, float frame, float share) {
        if (share > 0.01f) {
            other.toward(third.play(m, frame), Math.min(1.0f, share));
        }
    }

    private static float smooth(float t) {
        t = Math.clamp(t, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    /** Puts one sole where the stance wants it and bends the leg to follow. */
    private void reach(ScarabStance s, int i) {
        int[] leg = rig.leg[i];
        Matrix4f sole = soles[i];
        goal.set(s.feet[i * 3], s.feet[i * 3 + 1] + rig.rest[i].y, s.feet[i * 3 + 2]);
        bones[leg[4]].mulAffine(rig.sole[i], scratch).getTranslation(was);
        was.lerp(goal, s.planted, goal);
        // Where that puts the ankle, with the foot the way the motion holds it.
        scratch.set(bones[leg[3]]).invertAffine().mulAffine(bones[leg[4]]).mulAffine(rig.sole[i]).invertAffine();
        // A foot on the ground does not turn with the hull.
        flat.translation(goal).rotateY((float) Math.toRadians(-s.toes[i]) * s.planted)
                .translate(-sole.m30(), -sole.m31(), -sole.m32()).mulAffine(sole, sole);
        sole.mulAffine(scratch, ankle);
        // The hip pivot swings the leg towards it first, the way the machine is built.
        bones[leg[0]].getTranslation(hip);
        bones[leg[3]].getTranslation(was).sub(hip);
        ankle.getTranslation(is).sub(hip);
        up(was);
        up(is);
        float flatLen = is.length();
        float swing = flatLen > 0.25f && was.lengthSquared() > 1.0e-4f ? angle(was, is) : 0.0f;
        if (flatLen < 1.5f) {
            swing *= Math.max(0.0f, (flatLen - 0.25f) / 1.25f);
        }
        swing = Math.clamp(swing, -HIP, HIP);
        if (Math.abs(swing) > 1.0e-4f) {
            scratch.translation(hip).rotate(swing, axis.x, axis.y, axis.z).translate(-hip.x, -hip.y, -hip.z);
            for (int bone : below[i]) {
                scratch.mulAffine(bones[bone], bones[bone]);
            }
        }
        // What the knee cannot reach the ankle gives: the foot stays where it is and the shaft over it leans in.
        bones[leg[1]].getTranslation(hip);
        bones[leg[2]].getTranslation(joint);
        float span = hip.distance(joint) + joint.distance(bones[leg[3]].getTranslation(was));
        ankle.getTranslation(joint);
        if (hip.distance(joint) > span * 0.985f) {
            was.set(joint).sub(goal);
            float shaft = was.length();
            for (int k = 0; k < 4; k++) {
                joint.sub(hip).normalize(span * 0.985f).add(hip);
                joint.sub(goal).normalize(shaft).add(goal);
            }
            is.set(joint).sub(goal);
            turn.rotationTo(was.normalize(), is.normalize());
            // Keep the foot upright when climbing steep ledges so over-reach never inverts the ankle.
            float tilt = turn.angle();
            float share = tilt > 1.0e-4f ? Math.min(ANKLE, ANKLE_MAX_TILT / tilt) : ANKLE;
            new Quaternionf().slerp(turn, share, turn);
            scratch.translation(goal).rotate(turn).translate(-goal.x, -goal.y, -goal.z).mulAffine(ankle, ankle);
        }
        ankle.getTranslation(joint);
        float far = hip.distance(joint), longer = Math.min(DRAWN, far / (span * 0.985f));
        if (longer < 1.001f) {
            limbs[i].reach(bones, ankle, 1.0f);
            return;
        }
        // Still too far: it reaches as far as it can, and what is missing the shafts give.
        is.set(joint).sub(hip).div(far);
        was.set(is).mul(far / longer).add(hip);
        ankle.setTranslation(was);
        limbs[i].reach(bones, ankle, 1.0f);
        float more = longer - 1.0f;
        scratch.set(1.0f + more * is.x * is.x, more * is.x * is.y, more * is.x * is.z, 0.0f, more * is.y * is.x, 1.0f + more * is.y * is.y, more * is.y * is.z, 0.0f,
                more * is.z * is.x, more * is.z * is.y, 1.0f + more * is.z * is.z, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f);
        flat.translation(hip).mulAffine(scratch).translate(-hip.x, -hip.y, -hip.z);
        for (int bone : shafts[i]) {
            flat.mulAffine(bones[bone], bones[bone]);
        }
        joint.sub(was);
        for (int bone : foot[i]) {
            bones[bone].translateLocal(joint.x, joint.y, joint.z);
        }
    }

    /** Drops the part along the hull's own upright. */
    private void up(Vector3f v) {
        root.transformDirection(axis.set(0.0f, 1.0f, 0.0f));
        v.sub(part.set(axis).mul(v.dot(axis)));
    }

    private float angle(Vector3f a, Vector3f b) {
        part.set(a).cross(b);
        return (float) Math.atan2(part.dot(axis), a.dot(b));
    }

    /** The floor before the screens at its front. No level of Halo lets anybody drive one, so its files have no marker there. */
    public static final String HELM = "helm";

    /** Where a marker on the machine is, from the stance's position; null when it has none of that name. */
    public Matrix4f marker(String name, Matrix4f out) {
        if (name.equals(HELM)) {
            return bones[rig.hull].mulAffine(rig.bones.inverseBind[rig.hull], out).translate(0.0f, 11.31f, -12.7f);
        }
        var marker = rig.bones.marker(name);
        return marker == null ? null : bones[marker.node()].mulAffine(marker.onBone(), out);
    }

    /** The pose of the collision that hangs on one bone; {@code bone} -1 is the hull. */
    public void hull(ScarabStance s, int bone, HullPose out) {
        int at = bone < 0 ? rig.hull : bone;
        bones[at].mulAffine(rig.bones.inverseBind[at], scratch);
        scratch.getNormalizedRotation(turn);
        out.set(s.x + scratch.m30(), s.y + scratch.m31(), s.z + scratch.m32(), turn.x, turn.y, turn.z, turn.w);
    }
}
