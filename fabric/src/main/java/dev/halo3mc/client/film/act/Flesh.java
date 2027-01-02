package dev.halo3mc.client.film.act;

import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Somebody's body by what its parts are for, and what can be done with it that no motion knows: to look at something, to reach for it, to lean and to stand
 * firm meanwhile. It works on a body that stands already, in the place where it stands, so it goes with any motion and with everybody who has arms and a head.
 */
public final class Flesh {
    /** Left and right in all that comes twice. */
    public static final int LEFT = 0, RIGHT = 1;
    private static final Vector3f AHEAD = new Vector3f(0.0f, 0.0f, -1.0f), UP = new Vector3f(0.0f, 1.0f, 0.0f);

    private final HaloSkeleton bones;
    private final int[][] below;
    public final int pelvis, spine, chest, neck, head;
    private final int[] eye, collar, upper, fore, hand, thigh, calf, heel;
    /** Every joint of the fingers, and those of the first one, by hand. */
    private final int[][] fingers, first;
    /** Ways of the head and the hands by their own axes. */
    private final Vector3f headAhead = new Vector3f(), headUp = new Vector3f(), chestAhead = new Vector3f();
    private final Vector3f[] along = {new Vector3f(), new Vector3f()}, palm = {new Vector3f(), new Vector3f()};
    private final Vector3f[] eyeAhead = {new Vector3f(), new Vector3f()};
    public final float arm, leg;
    /** How high the eyes are on somebody who stands upright, from his feet. */
    public final float tall;
    /** The open hand, as its model was made. */
    private final HaloPose open;
    /** What each bone belongs to: 0 hips and legs, 1 back and head, 2 arms. */
    private final int[] part;

    private final Quaternionf q = new Quaternionf(), q2 = new Quaternionf();
    private final Matrix4f m = new Matrix4f();

    public Flesh(HaloSkeleton bones) {
        this.bones = bones;
        int n = bones.size();
        below = new int[n][];
        for (int i = 0; i < n; i++) {
            java.util.ArrayList<Integer> under = new java.util.ArrayList<>();
            for (int b : bones.order()) {
                int p = b;
                while (p >= 0 && p != i) {
                    p = bones.parents[p];
                }
                if (p == i) {
                    under.add(b);
                }
            }
            below[i] = under.stream().mapToInt(Integer::intValue).toArray();
        }
        pelvis = bones.bone("pelvis");
        spine = bones.bone("spine");
        chest = bones.bone("spine1");
        neck = bones.bone("neck");
        head = bones.bone("head");
        eye = new int[] {bones.bone("eye_left"), bones.bone("eye_right")};
        collar = both("clavicle");
        upper = both("upperarm");
        fore = both("forearm");
        hand = both("hand");
        thigh = both("thigh");
        calf = both("calf");
        heel = bones.bone("l_horselink") >= 0 ? both("horselink") : both("foot");
        fingers = new int[2][];
        first = new int[2][];
        for (int s = 0; s < 2; s++) {
            String side = s == LEFT ? "l_" : "r_";
            fingers[s] = java.util.stream.IntStream.range(0, n).filter(i -> bones.names[i].startsWith(side)
                    && bones.names[i].matches(".*_(index|middle|ring|pinky|thumb).*")).toArray();
            first[s] = java.util.stream.IntStream.range(0, n).filter(i -> bones.names[i].startsWith(side + "index")).toArray();
        }
        open = new HaloPose(bones).rest();
        Matrix4f[] rest = HaloPose.matrices(n);
        open.place(new Matrix4f(), rest);
        own(rest, head, AHEAD, headAhead);
        own(rest, head, UP, headUp);
        own(rest, chest, AHEAD, chestAhead);
        for (int s = 0; s < 2; s++) {
            own(rest, eye[s], AHEAD, eyeAhead[s]);
            int knuckle = one(s, "middle"), thumb = one(s, "thumb");
            if (hand[s] >= 0 && knuckle >= 0 && thumb >= 0) {
                Vector3f wrist = at(rest, hand[s]), out = at(rest, knuckle).sub(wrist).normalize(), to = at(rest, thumb).sub(wrist).normalize();
                Vector3f face = new Vector3f(out).cross(to).normalize().mul(s == LEFT ? 1.0f : -1.0f);
                own(rest, hand[s], out, along[s]);
                own(rest, hand[s], face, palm[s]);
            } else if (hand[s] >= 0 && fore[s] >= 0) {
                // No fingers, as where the Flood has grown over them: it goes on as his arm does.
                Vector3f out = at(rest, hand[s]).sub(at(rest, fore[s])).normalize();
                own(rest, hand[s], out, along[s]);
                own(rest, hand[s], new Vector3f(out).cross(AHEAD).normalize(), palm[s]);
            }
        }
        arm = upper[0] < 0 || hand[0] < 0 ? 0.0f : at(rest, upper[0]).distance(at(rest, fore[0])) + at(rest, fore[0]).distance(at(rest, hand[0]));
        leg = thigh[0] < 0 || heel[0] < 0 ? 0.0f : at(rest, thigh[0]).distance(at(rest, calf[0])) + at(rest, calf[0]).distance(at(rest, heel[0]));
        part = new int[n];
        for (int b : spine < 0 ? new int[0] : below[spine]) {
            part[b] = 1;
        }
        for (int c : collar) {
            for (int b : c < 0 ? new int[0] : below[c]) {
                part[b] = 2;
            }
        }
        tall = head < 0 ? 1.0f : at(rest, head).y + 0.08f;
    }

    /** Some were modelled with their heads down: in play everybody looks straight ahead. */
    public void looksAhead(HaloPose inPlay) {
        if (head < 0) {
            return;
        }
        Matrix4f[] at = HaloPose.matrices(bones.size());
        inPlay.place(new Matrix4f(), at);
        Vector3f way = facing(at);
        if (way.dot(AHEAD) < 0.975f) {
            own(at, head, AHEAD, headAhead);
            own(at, head, UP, headUp);
            for (int s = 0; s < 2; s++) {
                own(at, eye[s], AHEAD, eyeAhead[s]);
            }
        }
    }

    private int[] both(String what) {
        return new int[] {bones.bone("l_" + what), bones.bone("r_" + what)};
    }

    private int one(int side, String finger) {
        String s = side == LEFT ? "l_" : "r_";
        for (String name : new String[] {s + finger + "_low", s + finger + "1", s + "index1", s + "index_low"}) {
            if (bones.bone(name) >= 0) {
                return bones.bone(name);
            }
        }
        return -1;
    }

    private static void own(Matrix4f[] at, int bone, Vector3f way, Vector3f out) {
        if (bone >= 0) {
            at[bone].getNormalizedRotation(new Quaternionf()).conjugate().transform(way, out);
        }
    }

    public static Vector3f at(Matrix4f[] at, int bone) {
        return at[bone].getTranslation(new Vector3f());
    }

    /** Whether he can look and reach. */
    public boolean whole() {
        return head >= 0 && chest >= 0 && arm > 0.0f;
    }

    public boolean stands() {
        return leg > 0.0f && pelvis >= 0;
    }

    // ------------------------------------------------------------------ before he stands

    /** Opens a hand. @param how 0 as the motion has it, 1 all open; @param onlyFirst whether only the first finger goes out, as somebody does who points */
    public void fingers(HaloPose pose, int side, float how, boolean onlyFirst) {
        for (int b : onlyFirst ? first[side] : fingers[side]) {
            int i = b * 4;
            q.set(pose.turn[i], pose.turn[i + 1], pose.turn[i + 2], pose.turn[i + 3]).normalize();
            q2.set(open.turn[i], open.turn[i + 1], open.turn[i + 2], open.turn[i + 3]).normalize();
            // A hand that is all straight is a doll's.
            q.slerp(q2, how * (onlyFirst ? 1.0f : 0.82f));
            pose.turn[i] = q.x;
            pose.turn[i + 1] = q.y;
            pose.turn[i + 2] = q.z;
            pose.turn[i + 3] = q.w;
        }
    }

    // ------------------------------------------------------------------ as he stands

    /** Turns something and all that hangs on it. */
    public void spin(Matrix4f[] at, int bone, Quaternionf by, Vector3f about) {
        m.translation(about).rotate(by).translate(-about.x, -about.y, -about.z);
        for (int b : below[bone]) {
            m.mulAffine(at[b], at[b]);
        }
    }

    public void shift(Matrix4f[] at, int bone, float x, float y, float z) {
        for (int b : below[bone]) {
            at[b].m30(at[b].m30() + x).m31(at[b].m31() + y).m32(at[b].m32() + z);
        }
    }

    /** Which way his face is. */
    public Vector3f facing(Matrix4f[] at) {
        return at[head].getNormalizedRotation(q).transform(headAhead, new Vector3f());
    }

    /** Which way his chest is, along the ground. */
    public Vector3f front(Matrix4f[] at, int bone) {
        Vector3f v = at[bone].getNormalizedRotation(q).transform(bone == chest ? chestAhead : headAhead, new Vector3f());
        v.y = 0.0f;
        return v.lengthSquared() < 1.0e-6f ? v.set(AHEAD) : v.normalize();
    }

    /** Where his eyes are. */
    public Vector3f eyes(Matrix4f[] at) {
        if (eye[0] >= 0 && eye[1] >= 0) {
            return at(at, eye[0]).add(at(at, eye[1])).mul(0.5f);
        }
        Quaternionf t = at[head].getNormalizedRotation(new Quaternionf());
        return at(at, head).add(t.transform(headUp, new Vector3f()).mul(0.09f)).add(t.transform(headAhead, new Vector3f()).mul(0.10f));
    }

    /**
     * Turns his head from where the motion has it: most of it in the neck, and the chest goes along a little.
     *
     * @param yaw to his left, @param pitch up, @param roll to his right shoulder; radians
     */
    public void head(Matrix4f[] at, float yaw, float pitch, float roll, Vector3f front) {
        Vector3f side = new Vector3f(front).cross(UP).normalize();
        int[] chain = {chest, neck, head};
        float[] yaws = {0.16f, 0.34f, 0.50f}, pitches = {0.06f, 0.36f, 0.58f};
        for (int i = 0; i < 3; i++) {
            if (chain[i] >= 0) {
                q2.identity().rotateAxis(yaw * yaws[i], UP).rotateAxis(pitch * pitches[i], side).rotateAxis(roll * pitches[i], front);
                spin(at, chain[i], q2, at(at, chain[i]));
            }
        }
    }

    /** His eyes go to it by themselves, as far as eyes do. */
    public void gaze(Matrix4f[] at, Vector3f to) {
        for (int s = 0; s < 2; s++) {
            if (eye[s] < 0) {
                continue;
            }
            Vector3f here = at(at, eye[s]), now = at[eye[s]].getNormalizedRotation(q).transform(eyeAhead[s], new Vector3f()), want = new Vector3f(to).sub(here);
            if (want.lengthSquared() < 1.0e-4f) {
                continue;
            }
            want.normalize();
            float off = (float) Math.acos(Math.clamp(now.dot(want), -1.0f, 1.0f)), most = 0.42f;
            q2.rotationTo(now, want);
            if (off > most) {
                q2.slerp(new Quaternionf(), 1.0f - most / off);
            }
            spin(at, eye[s], new Quaternionf(q2), here);
        }
    }

    /** Leans his body. @param ahead, @param side to his right, @param turn to his left; radians. Half of it is in the hips and half in the chest. */
    public void lean(Matrix4f[] at, float ahead, float side, float turn, Vector3f front) {
        Vector3f right = new Vector3f(front).cross(UP).normalize();
        for (int b : new int[] {spine, chest}) {
            if (b >= 0) {
                q2.identity().rotateAxis(turn * 0.5f, UP).rotateAxis(-ahead * 0.5f, right).rotateAxis(side * 0.5f, front);
                spin(at, b, new Quaternionf(q2), at(at, b));
            }
        }
    }

    public void shrug(Matrix4f[] at, int side, float up) {
        if (collar[side] >= 0) {
            shift(at, collar[side], 0.0f, up, 0.0f);
        }
    }

    public Vector3f shoulder(Matrix4f[] at, int side) {
        return at(at, upper[side]);
    }

    public Vector3f wrist(Matrix4f[] at, int side) {
        return at(at, hand[side]);
    }

    public Vector3f along(Matrix4f[] at, int side) {
        return at[hand[side]].getNormalizedRotation(q).transform(along[side], new Vector3f());
    }

    public Vector3f palm(Matrix4f[] at, int side) {
        return at[hand[side]].getNormalizedRotation(q).transform(palm[side], new Vector3f());
    }

    /** Puts a wrist somewhere. @param pole which way the elbow goes */
    public void reach(Matrix4f[] at, int side, Vector3f to, Vector3f pole) {
        bend(at, upper[side], fore[side], hand[side], to, pole);
    }

    /** Puts a foot somewhere, and the knee goes where it was going. */
    public void step(Matrix4f[] at, int side, Vector3f to, Vector3f front) {
        bend(at, thigh[side], calf[side], heel[side], to, front);
    }

    public Vector3f foot(Matrix4f[] at, int side) {
        return at(at, heel[side]);
    }

    public Quaternionf turned(Matrix4f[] at, int side) {
        return at[heel[side]].getNormalizedRotation(new Quaternionf());
    }

    /** Sets a foot flat again after its leg has moved. */
    public void sole(Matrix4f[] at, int side, Quaternionf was) {
        Quaternionf now = turned(at, side);
        spin(at, heel[side], new Quaternionf(was).mul(now.conjugate()), foot(at, side));
    }

    /** Turns a hand. @param how much of it */
    public void turn(Matrix4f[] at, int side, Vector3f fingers, Vector3f face, float how) {
        Vector3f wrist = wrist(at, side), out = new Vector3f(fingers).normalize(), flat = new Vector3f(face);
        flat.sub(new Vector3f(out).mul(out.dot(flat))).normalize();
        Quaternionf to = frame(out, flat).mul(frame(along(at, side), palm(at, side)).conjugate());
        spin(at, hand[side], new Quaternionf().slerp(to, how), wrist);
    }

    private static Quaternionf frame(Vector3f x, Vector3f y) {
        Vector3f b = new Vector3f(y).sub(new Vector3f(x).mul(x.dot(y))).normalize(), c = new Vector3f(x).cross(b);
        return new Quaternionf().setFromNormalized(new org.joml.Matrix3f(x, b, c));
    }

    /** Two bones and a place for their end: the joint between them bends towards the pole. */
    private void bend(Matrix4f[] at, int a, int b, int c, Vector3f to, Vector3f pole) {
        Vector3f A = at(at, a), B = at(at, b), C = at(at, c);
        float ab = A.distance(B), bc = B.distance(C);
        Vector3f way = new Vector3f(to).sub(A);
        float far = Math.clamp(way.length(), Math.abs(ab - bc) + 1.0e-3f, (ab + bc) * 0.998f);
        if (way.lengthSquared() < 1.0e-8f) {
            return;
        }
        way.normalize();
        Vector3f out = new Vector3f(pole).sub(new Vector3f(way).mul(way.dot(pole)));
        if (out.lengthSquared() < 1.0e-6f) {
            out.set(B).sub(A).sub(new Vector3f(way).mul(way.dot(new Vector3f(B).sub(A))));
        }
        out.normalize();
        float cos = Math.clamp((ab * ab + far * far - bc * bc) / (2.0f * ab * far), -1.0f, 1.0f), sin = (float) Math.sqrt(1.0f - cos * cos);
        Vector3f elbow = new Vector3f(A).add(new Vector3f(way).mul(ab * cos)).add(out.mul(ab * sin)), end = new Vector3f(A).add(way.mul(far));
        spin(at, a, new Quaternionf().rotationTo(new Vector3f(B).sub(A).normalize(), new Vector3f(elbow).sub(A).normalize()), A);
        B = at(at, b);
        C = at(at, c);
        spin(at, b, new Quaternionf().rotationTo(new Vector3f(C).sub(B).normalize(), new Vector3f(end).sub(B).normalize()), B);
    }

    // ------------------------------------------------------------------ how he stands when nothing happens

    /** Bends his fingers towards the palm. @param how 1 is a fist */
    public void curl(Matrix4f[] at, int side, float how) {
        if (hand[side] < 0) {
            return;
        }
        Vector3f out = along(at, side), face = palm(at, side), axis = new Vector3f(out).cross(face).normalize();
        for (int b : fingers[side]) {
            boolean thumb = bones.names[b].contains("thumb");
            spin(at, b, new Quaternionf().rotateAxis(how * (thumb ? 0.35f : 1.25f), axis), at(at, b));
        }
    }

    /**
     * Somebody who stands there at his ease, made of his bones alone: upright, more on one leg than on the other, his arms at his sides or both hands on the gun
     * that hangs before him.
     *
     * @param gun how he holds it in play, or null without one; @param left whether he stands on his left leg; @param staff whether what he holds
     *             is so long that it stands on the ground beside him
     * @return that as a pose, to go on from
     */
    public HaloPose stance(HaloPose gun, boolean left, boolean staff) {
        int n = bones.size();
        Matrix4f[] at = HaloPose.matrices(n), held = HaloPose.matrices(n);
        HaloPose out = new HaloPose(bones).rest();
        if (gun != null) {
            for (int s = staff ? RIGHT : 0; s < 2; s++) {
                for (int b : fingers[s]) {
                    System.arraycopy(gun.turn, b * 4, out.turn, b * 4, 4);
                }
            }
            gun.place(new Matrix4f(), held);
        }
        out.place(new Matrix4f(), at);
        Vector3f right = new Vector3f(1.0f, 0.0f, 0.0f);
        float size = tall / 1.72f;
        if (stands()) {
            Vector3f[] to = new Vector3f[2];
            Quaternionf[] soles = new Quaternionf[2];
            for (int s = 0; s < 2; s++) {
                float side = s == LEFT ? -1.0f : 1.0f;
                boolean bears = s == LEFT == left;
                to[s] = foot(at, s);
                to[s].set(side * (bears ? 0.115f : 0.165f) * size, to[s].y, to[s].z + (bears ? 0.02f : -0.09f) * size);
                soles[s] = new Quaternionf().rotateY(-side * (bears ? 0.12f : 0.30f)).mul(turned(at, s));
            }
            shift(at, pelvis, (left ? -0.035f : 0.035f) * size, -0.016f * leg, 0.0f);
            spin(at, pelvis, new Quaternionf().rotateZ(left ? -0.035f : 0.035f), at(at, pelvis));
            for (int s = 0; s < 2; s++) {
                float side = s == LEFT ? -1.0f : 1.0f;
                step(at, s, to[s], new Vector3f(side * 0.18f, 0.0f, -1.0f));
                sole(at, s, soles[s]);
            }
        }
        // His shoulders come down the other way, and his back is not a plank; whoever is made to stoop holds himself as straight as he can.
        float straight = bones.bone("l_horselink") >= 0 ? 0.13f : 0.0f;
        for (int b : new int[] {spine, chest}) {
            if (b >= 0) {
                spin(at, b, new Quaternionf().rotateZ(left ? 0.028f : -0.028f).rotateX((b == chest ? -0.045f : 0.02f) + straight), at(at, b));
            }
        }
        if (neck >= 0) {
            spin(at, neck, new Quaternionf().rotateX(0.03f - straight * 0.4f), at(at, neck));
        }
        Vector3f was = gun == null ? null : shoulder(held, 0).add(shoulder(held, 1)).mul(0.5f), middle = shoulder(at, 0).add(shoulder(at, 1)).mul(0.5f);
        Quaternionf down = new Quaternionf().rotateY(0.50f).rotateX(-0.66f);
        // His right hand comes to rest before his belt, and the gun and the other hand go along with it.
        Vector3f move = gun == null ? null : new Vector3f(0.155f, -0.44f, -0.235f).mul(size).sub(down.transform(wrist(held, RIGHT).sub(was)));
        for (int s = 0; s < 2 && arm > 0.0f; s++) {
            float side = s == LEFT ? -1.0f : 1.0f;
            if (gun != null && staff && s == RIGHT) {
                reach(at, s, shoulder(at, s).add(0.46f * arm, -0.62f * arm, -0.34f * arm), new Vector3f(0.9f, -0.6f, 0.5f));
                turn(at, s, along(held, s), palm(held, s), 1.0f);
            } else if (gun == null || staff) {
                shift(at, collar[s], 0.0f, -0.018f * size, 0.0f);
                Vector3f shoulder = shoulder(at, s), to = new Vector3f(shoulder).add(side * 0.17f * arm, -0.945f * arm, -0.09f * arm);
                reach(at, s, to, new Vector3f(side * 0.45f, 0.0f, 1.0f));
                turn(at, s, new Vector3f(-side * 0.06f, -1.0f, -0.20f), new Vector3f(-side, 0.0f, 0.30f), 1.0f);
                curl(at, s, 0.30f);
            } else {
                Vector3f to = down.transform(wrist(held, s).sub(was)).add(middle).add(move);
                Vector3f fingers = down.transform(along(held, s)), face = down.transform(palm(held, s));
                reach(at, s, to, new Vector3f(side * 0.55f, -1.0f, 0.55f));
                turn(at, s, fingers, face, 1.0f);
            }
        }
        absorb(at, out);
        return out;
    }

    /** Makes a pose of how somebody stands at the middle of everything. */
    private void absorb(Matrix4f[] at, HaloPose out) {
        Matrix4f local = new Matrix4f();
        for (int b : bones.order()) {
            int p = bones.parents[b];
            if (p >= 0) {
                at[p].invertAffine(local).mulAffine(at[b]);
            } else {
                local.set(at[b]);
            }
            local.getNormalizedRotation(q);
            out.turn[b * 4] = q.x;
            out.turn[b * 4 + 1] = q.y;
            out.turn[b * 4 + 2] = q.z;
            out.turn[b * 4 + 3] = q.w;
            out.move[b * 3] = local.m30();
            out.move[b * 3 + 1] = local.m31();
            out.move[b * 3 + 2] = local.m32();
        }
    }

    /** Goes over from one pose to another: all of it below the belt, and of the rest as much as is said. */
    public void mix(HaloPose pose, HaloPose to, float legs, float back, float arms) {
        for (int b = 0; b < bones.size(); b++) {
            float w = part[b] == 0 ? legs : part[b] == 1 ? back : arms;
            if (w <= 0.0f) {
                continue;
            }
            int i = b * 4;
            q.set(pose.turn[i], pose.turn[i + 1], pose.turn[i + 2], pose.turn[i + 3]).normalize();
            q2.set(to.turn[i], to.turn[i + 1], to.turn[i + 2], to.turn[i + 3]).normalize();
            q.slerp(q2, w);
            pose.turn[i] = q.x;
            pose.turn[i + 1] = q.y;
            pose.turn[i + 2] = q.z;
            pose.turn[i + 3] = q.w;
            for (int k = b * 3; k < b * 3 + 3; k++) {
                pose.move[k] += (to.move[k] - pose.move[k]) * w;
            }
        }
    }
}
