package dev.halo3mc.motion;

import java.util.Arrays;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * An arm or leg that reaches for something: bends at the elbow or knee so the marker in its hand or on its
 * foot lands on another marker, and turns the hand the way that marker faces.
 */
public final class HaloLimb {
    /** Shoulder or hip, elbow or knee, and the hand or foot. Creatures without hands reach with the forearm itself. */
    private final int top;
    private final int middle;
    private final int end;
    private final boolean hand;
    private final Matrix4f marker;
    /** For every bone hanging off the limb: which of the three carries it. */
    private final int[] carried;
    private final int[] carrier;
    private final Matrix4f[] change = {new Matrix4f(), new Matrix4f(), new Matrix4f()};
    private final Matrix4f scratch = new Matrix4f();
    private final Matrix4f wanted = new Matrix4f();
    private final Vector3f shoulder = new Vector3f();
    private final Vector3f elbow = new Vector3f();
    private final Vector3f grip = new Vector3f();
    private final Vector3f goal = new Vector3f();
    private final Vector3f bend = new Vector3f();
    private final Vector3f way = new Vector3f();
    private final Vector3f from = new Vector3f();
    private final Vector3f to = new Vector3f();
    private final Quaternionf turn = new Quaternionf();
    private final Quaternionf own = new Quaternionf();

    private HaloLimb(HaloSkeleton s, int top, int middle, int end, boolean hand, Matrix4f marker) {
        this.top = top;
        this.middle = middle;
        this.end = end;
        this.hand = hand;
        this.marker = marker;
        int[] owner = new int[s.size()];
        Arrays.fill(owner, -1);
        int count = 0;
        for (int bone : s.order) {
            if (bone == end && hand) {
                owner[bone] = 2;
            } else if (bone == middle) {
                owner[bone] = 1;
            } else if (bone == top) {
                owner[bone] = 0;
            } else if (s.parents[bone] >= 0) {
                owner[bone] = owner[s.parents[bone]];
            }
            count += owner[bone] >= 0 ? 1 : 0;
        }
        carried = new int[count];
        carrier = new int[count];
        int at = 0;
        for (int bone = 0; bone < owner.length; bone++) {
            if (owner[bone] >= 0) {
                carried[at] = bone;
                carrier[at++] = owner[bone];
            }
        }
    }

    /**
     * A limb named bone by bone, whose last bone turns the way the target does.
     *
     * @param marker what should land on the target, seen from {@code end}
     */
    public static HaloLimb of(HaloSkeleton s, int top, int middle, int end, Matrix4f marker) {
        return new HaloLimb(s, top, middle, end, true, marker);
    }

    /** @return null when the marker's bone has no arm or leg behind it */
    public static HaloLimb of(HaloSkeleton s, int bone, Matrix4f marker) {
        String name = s.names[bone];
        boolean hand = name.contains("hand") || name.contains("foot");
        int middle = hand ? s.parents[bone] : bone;
        int top = middle < 0 ? -1 : s.parents[middle];
        return top < 0 ? null : new HaloLimb(s, top, middle, bone, hand, marker);
    }

    /** @param target where the marker should be, in the same space as {@code bones} */
    public void reach(Matrix4f[] bones, Matrix4f target, float amount) {
        if (amount <= 0.0f) {
            return;
        }
        bones[top].getTranslation(shoulder);
        bones[middle].getTranslation(elbow);
        if (hand) {
            target.mulAffine(scratch.set(marker).invertAffine(), wanted);
            bones[end].getTranslation(grip);
            wanted.getTranslation(goal);
        } else {
            bones[end].mulAffine(marker, scratch).getTranslation(grip);
            target.getTranslation(goal);
        }
        grip.lerp(goal, amount, goal);
        float upper = shoulder.distance(elbow);
        float lower = elbow.distance(grip);
        if (!(upper > 1e-4f && lower > 1e-4f && upper + lower < 1e4f)) {
            return; // no limb at all, or one that is not anywhere
        }
        // Bend about the limb's mechanical hinge axis so raising the target past the rest upper bone never flips 180 deg.
        goal.sub(shoulder, way);
        float reach = way.length();
        float far = (upper + lower) * 0.9995f;
        float near = Math.abs(upper - lower) + 1e-3f;
        if (!(reach > 1e-4f && reach < 1e6f)) {
            return;
        }
        way.div(reach);
        reach = Math.clamp(reach, near, far);
        goal.set(way).mul(reach).add(shoulder);
        grip.sub(shoulder, from);
        elbow.sub(shoulder, to);
        // hinge = (grip - shoulder) x (elbow - shoulder) is perpendicular to the rest bend plane;
        // hinge x way keeps the knee/elbow on the same side of the chord for every elevation angle.
        from.cross(to, bend);
        if (bend.lengthSquared() > 1e-8f) {
            bend.normalize().cross(way);
        }
        if (bend.lengthSquared() < 1e-6f) {
            elbow.sub(shoulder, bend);
            bend.sub(from.set(way).mul(bend.dot(way)));
        }
        if (bend.lengthSquared() < 1e-8f) {
            bend.set(0.0f, 1.0f, 0.0f).sub(from.set(way).mul(way.y));
            if (bend.lengthSquared() < 1e-8f) {
                bend.set(1.0f, 0.0f, 0.0f).sub(from.set(way).mul(way.x));
            }
        }
        bend.normalize();
        float along = (reach * reach + upper * upper - lower * lower) / (2.0f * reach);
        float out = (float) Math.sqrt(Math.max(0.0f, upper * upper - along * along));
        Vector3f joint = to.set(way).mul(along).add(from.set(bend).mul(out)).add(shoulder);
        float jx = joint.x;
        float jy = joint.y;
        float jz = joint.z;
        // Upper bone: swing about the shoulder.
        elbow.sub(shoulder, from).normalize();
        to.set(jx, jy, jz).sub(shoulder).normalize();
        turn.rotationTo(from, to);
        about(change[0], turn, shoulder, shoulder);
        // Lower bone: carried by the upper one, then swung so its end lands on the goal.
        change[0].transformPosition(grip, from).sub(jx, jy, jz).normalize();
        to.set(goal).sub(jx, jy, jz).normalize();
        turn.rotationTo(from, to);
        elbow.set(jx, jy, jz);
        about(change[1], turn, elbow, elbow).mulAffine(change[0]);
        if (hand) {
            change[1].mulAffine(bones[end], scratch);
            scratch.getNormalizedRotation(own);
            wanted.getNormalizedRotation(turn);
            own.slerp(turn, amount);
            wanted.translationRotate(goal.x, goal.y, goal.z, own);
            wanted.mulAffine(scratch.set(bones[end]).invertAffine(), change[2]);
        }
        for (int i = 0; i < carried.length; i++) {
            Matrix4f bone = bones[carried[i]];
            change[carrier[i]].mulAffine(bone, bone);
        }
    }

    private static Matrix4f about(Matrix4f out, Quaternionf turn, Vector3f from, Vector3f to) {
        return out.translationRotate(to.x, to.y, to.z, turn).translate(-from.x, -from.y, -from.z);
    }
}
