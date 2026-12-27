package dev.halo3mc.motion;

import java.nio.ByteBuffer;
import org.joml.Matrix4f;

/**
 * Where every bone of a skeleton is, relative to its parent, and the four ways Halo changes that: play
 * a pose, blend to another, lay an overlay on top, or replace part of the body.
 *
 * <p>Works on plain arrays: a battle poses dozens of bodies of fifty bones every frame.
 */
public final class HaloPose {
    public final HaloSkeleton skeleton;
    /** x, y, z, w per bone. */
    public final float[] turn;
    /** x, y, z per bone, blocks. */
    public final float[] move;
    public final float[] scale;
    private final Matrix4f local = new Matrix4f();
    private final float[] q = new float[4];
    private final float[] r = new float[4];
    private final float[] v = new float[3];
    private final float[] w = new float[3];

    public HaloPose(HaloSkeleton skeleton) {
        this.skeleton = skeleton;
        turn = new float[skeleton.size() * 4];
        move = new float[skeleton.size() * 3];
        scale = new float[skeleton.size()];
        rest();
    }

    /** The pose the model was built in. */
    public HaloPose rest() {
        System.arraycopy(skeleton.bindTurn, 0, turn, 0, turn.length);
        System.arraycopy(skeleton.bindMove, 0, move, 0, move.length);
        java.util.Arrays.fill(scale, 1.0f);
        return this;
    }

    public HaloPose set(HaloPose other) {
        System.arraycopy(other.turn, 0, turn, 0, turn.length);
        System.arraycopy(other.move, 0, move, 0, move.length);
        System.arraycopy(other.scale, 0, scale, 0, scale.length);
        return this;
    }

    // ------------------------------------------------------------------ reading keys

    private static void readTurn(ByteBuffer data, int at, float[] out) {
        out[0] = data.getShort(at) / 32767.0f;
        out[1] = data.getShort(at + 2) / 32767.0f;
        out[2] = data.getShort(at + 4) / 32767.0f;
        out[3] = data.getShort(at + 6) / 32767.0f;
    }

    private static void readMove(ByteBuffer data, int at, float[] out) {
        out[0] = data.getFloat(at);
        out[1] = data.getFloat(at + 4);
        out[2] = data.getFloat(at + 8);
    }

    /** For a frame past the last one: the frame the motion goes on with. Set by {@link #wrap}. */
    private int next = -1;
    private float past;
    private final float[] k0 = new float[4];

    /** Splits a looping frame into a real one and how far it is on the way back to the loop's start. */
    private float wrap(HaloMotions.Motion m, float frame) {
        int last = m.frames - 1;
        next = -1;
        if (frame > last) {
            next = Math.clamp(m.loopFrame, 0, last);
            past = Math.min(1.0f, frame - last);
            return last;
        }
        return frame;
    }

    /** The value of a track at a frame: 4 numbers of a turn or 3 of a move, into {@code a}. */
    private void key(HaloMotions.Tracks t, int[] rows, int row, float frame, int size, float[] a, float[] b) {
        read(t, rows, row, frame, size, a, b);
        if (next >= 0 && rows[row + 3] > 1) {
            read(t, rows, row, next, size, k0, b);
            if (size == 4) {
                blend(a, k0, past);
            } else {
                for (int i = 0; i < 3; i++) {
                    a[i] += (k0[i] - a[i]) * past;
                }
            }
        }
    }

    private static void read(HaloMotions.Tracks t, int[] rows, int row, float frame, int size, float[] a, float[] b) {
        ByteBuffer data = t.data;
        int first = rows[row + 1];
        int keys = rows[row + 3];
        int bytes = size == 4 ? 8 : 12;
        if (keys <= 1) {
            if (size == 4) {
                readTurn(data, first, a);
            } else {
                readMove(data, first, a);
            }
            return;
        }
        int every = rows[row + 2];
        int last = t.frames - 1;
        float at = frame < 0.0f ? 0.0f : Math.min(frame, last);
        int i = Math.min((int) (at / every), keys - 2);
        int from = i * every;
        int to = Math.min(from + every, last);
        float f = (at - from) / (to - from);
        if (size == 4) {
            readTurn(data, first + i * bytes, a);
            if (f > 0.0f) {
                readTurn(data, first + (i + 1) * bytes, b);
                blend(a, b, f);
            }
        } else {
            readMove(data, first + i * bytes, a);
            if (f > 0.0f) {
                readMove(data, first + (i + 1) * bytes, b);
                a[0] += (b[0] - a[0]) * f;
                a[1] += (b[1] - a[1]) * f;
                a[2] += (b[2] - a[2]) * f;
            }
        }
    }

    /** Turns {@code a} part of the way to {@code b}, the short way round. */
    private static void blend(float[] a, float[] b, float f) {
        float dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
        float g = 1.0f - f;
        if (dot < 0.0f) {
            f = -f;
            dot = -dot;
        }
        if (dot < 0.98f) { // far apart: keep the turning speed even
            double angle = Math.acos(Math.min(1.0f, dot));
            double sin = Math.sin(angle);
            float sign = Math.signum(f);
            g = (float) (Math.sin(g * angle) / sin);
            f = sign * (float) (Math.sin(Math.abs(f) * angle) / sin);
        }
        float x = a[0] * g + b[0] * f;
        float y = a[1] * g + b[1] * f;
        float z = a[2] * g + b[2] * f;
        float w = a[3] * g + b[3] * f;
        float n = (float) (1.0 / Math.sqrt(x * x + y * y + z * z + w * w));
        a[0] = x * n;
        a[1] = y * n;
        a[2] = z * n;
        a[3] = w * n;
    }

    /** {@code turn[at] = turn[at] * b}. */
    private void turnBy(int at, float[] b) {
        float ax = turn[at];
        float ay = turn[at + 1];
        float az = turn[at + 2];
        float aw = turn[at + 3];
        turn[at] = aw * b[0] + ax * b[3] + ay * b[2] - az * b[1];
        turn[at + 1] = aw * b[1] - ax * b[2] + ay * b[3] + az * b[0];
        turn[at + 2] = aw * b[2] + ax * b[1] - ay * b[0] + az * b[3];
        turn[at + 3] = aw * b[3] - ax * b[0] - ay * b[1] - az * b[2];
    }

    // ------------------------------------------------------------------ playing

    /** The frame a looping motion shows after {@code seconds}; past its last frame it is on the way back. */
    public static float loop(HaloMotions.Motion m, double seconds) {
        int start = Math.clamp(m.loopFrame, 0, m.frames - 1);
        double frame = seconds * HaloMotions.FRAMES_PER_SECOND;
        return (float) (frame < m.frames ? frame : start + (frame - m.frames) % (m.frames - start));
    }

    /** Takes on a motion's whole pose; bones it does not mention rest. */
    public HaloPose play(HaloMotions.Motion m, float frame) {
        rest();
        frame = wrap(m, frame);
        int[] map = skeleton.map(m.graph());
        HaloMotions.Tracks t = m.tracks();
        for (int i = 0; i < t.turns.length; i += 4) {
            int bone = map[t.turns[i]];
            if (bone >= 0) {
                key(t, t.turns, i, frame, 4, q, r);
                System.arraycopy(q, 0, turn, bone * 4, 4);
            }
        }
        for (int i = 0; i < t.moves.length; i += 4) {
            int bone = map[t.moves[i]];
            if (bone >= 0) {
                key(t, t.moves, i, frame, 3, v, w);
                System.arraycopy(v, 0, move, bone * 3, 3);
            }
        }
        for (int i = 0; i < t.scales.length; i += 4) {
            int bone = map[t.scales[i]];
            if (bone >= 0) {
                scale[bone] = size(t, i, frame);
            }
        }
        return this;
    }

    private static float size(HaloMotions.Tracks t, int row, float frame) {
        int keys = t.scales[row + 3];
        int i = keys <= 1 ? 0 : Math.clamp((int) frame, 0, keys - 1);
        float a = t.data.getFloat(t.scales[row + 1] + i * 4);
        if (i + 1 >= keys) {
            return a;
        }
        float b = t.data.getFloat(t.scales[row + 1] + (i + 1) * 4);
        return a + (b - a) * Math.clamp(frame - i, 0.0f, 1.0f);
    }

    /** Moves the whole pose part of the way to another. */
    public HaloPose toward(HaloPose other, float f) {
        if (f <= 0.0f) {
            return this;
        }
        if (f >= 1.0f) {
            return set(other);
        }
        for (int bone = 0; bone < scale.length; bone++) {
            System.arraycopy(turn, bone * 4, q, 0, 4);
            System.arraycopy(other.turn, bone * 4, r, 0, 4);
            blend(q, r, f);
            System.arraycopy(q, 0, turn, bone * 4, 4);
            scale[bone] += (other.scale[bone] - scale[bone]) * f;
        }
        for (int i = 0; i < move.length; i++) {
            move[i] += (other.move[i] - move[i]) * f;
        }
        return this;
    }

    /** Adds an overlay: each bone it touches turns and shifts by that much on top of what it was doing. */
    public HaloPose add(HaloMotions.Motion m, float frame, float amount) {
        if (amount <= 0.0f) {
            return this;
        }
        frame = wrap(m, frame);
        int[] map = skeleton.map(m.graph());
        HaloMotions.Tracks t = m.tracks();
        for (int i = 0; i < t.turns.length; i += 4) {
            int bone = map[t.turns[i]];
            if (bone >= 0) {
                key(t, t.turns, i, frame, 4, q, r);
                fade(q, amount);
                turnBy(bone * 4, q);
            }
        }
        for (int i = 0; i < t.moves.length; i += 4) {
            int bone = map[t.moves[i]];
            if (bone >= 0) {
                key(t, t.moves, i, frame, 3, v, w);
                shift(bone, amount);
            }
        }
        for (int i = 0; i < t.scales.length; i += 4) {
            int bone = map[t.scales[i]];
            if (bone >= 0) {
                scale[bone] *= 1.0f + (size(t, i, frame) - 1.0f) * amount;
            }
        }
        return this;
    }

    /** Shrinks a turn toward none at all. */
    private void fade(float[] a, float amount) {
        if (amount < 1.0f) {
            r[0] = 0.0f;
            r[1] = 0.0f;
            r[2] = 0.0f;
            r[3] = 1.0f;
            blend(a, r, 1.0f - amount);
        }
    }

    private void shift(int bone, float amount) {
        move[bone * 3] += v[0] * amount;
        move[bone * 3 + 1] += v[1] * amount;
        move[bone * 3 + 2] += v[2] * amount;
    }

    private final float[] g0 = new float[4];
    private final float[] g1 = new float[4];

    /**
     * Adds an aiming grid.
     *
     * @param yaw   radians to the left of where the body faces
     * @param pitch radians up
     */
    public HaloPose aim(HaloMotions.Motion m, float yaw, float pitch, float amount) {
        HaloMotions.Screen s = m.screen;
        if (s == null || amount <= 0.0f || m.frames < s.columns() * s.rows()) {
            return this;
        }
        float column = s.right() + (yaw >= 0.0f ? yaw / Math.max(1e-4f, s.leftStep()) : yaw / Math.max(1e-4f, s.rightStep()));
        float row = s.down() + (pitch >= 0.0f ? pitch / Math.max(1e-4f, s.upStep()) : pitch / Math.max(1e-4f, s.downStep()));
        column = Math.clamp(column, 0.0f, s.columns() - 1.0f);
        row = Math.clamp(row, -m.beyond, s.rows() - 1.0f);
        int c0 = Math.min((int) column, Math.max(0, s.columns() - 2));
        int r0 = Math.clamp((int) row, 0, Math.max(0, s.rows() - 2));
        float cf = column - c0;
        float rf = row - r0;
        int right = s.columns() > 1 ? 1 : 0;
        int up = s.rows() > 1 ? s.columns() : 0;
        int f00 = r0 * s.columns() + c0;
        int[] map = skeleton.map(m.graph());
        HaloMotions.Tracks t = m.tracks();
        for (int i = 0; i < t.turns.length; i += 4) {
            int bone = map[t.turns[i]];
            if (bone < 0) {
                continue;
            }
            if (t.turns[i + 3] <= 1) {
                readTurn(t.data, t.turns[i + 1], q);
            } else {
                int at = t.turns[i + 1];
                readTurn(t.data, at + f00 * 8, q);
                readTurn(t.data, at + (f00 + right) * 8, r);
                blend(q, r, cf);
                if (up > 0 && rf != 0.0f) {
                    readTurn(t.data, at + (f00 + up) * 8, g0);
                    readTurn(t.data, at + (f00 + up + right) * 8, g1);
                    blend(g0, g1, cf);
                    blend(q, g0, rf);
                }
            }
            fade(q, amount);
            turnBy(bone * 4, q);
        }
        for (int i = 0; i < t.moves.length; i += 4) {
            int bone = map[t.moves[i]];
            if (bone < 0) {
                continue;
            }
            if (t.moves[i + 3] <= 1) {
                readMove(t.data, t.moves[i + 1], v);
            } else {
                int at = t.moves[i + 1];
                readMove(t.data, at + f00 * 12, v);
                readMove(t.data, at + (f00 + right) * 12, w);
                for (int k = 0; k < 3; k++) {
                    v[k] += (w[k] - v[k]) * cf;
                }
                if (up > 0 && rf > 0.0f) {
                    readMove(t.data, at + (f00 + up) * 12, g0);
                    readMove(t.data, at + (f00 + up + right) * 12, g1);
                    for (int k = 0; k < 3; k++) {
                        v[k] += (g0[k] + (g1[k] - g0[k]) * cf - v[k]) * rf;
                    }
                }
            }
            shift(bone, amount);
        }
        return this;
    }

    /**
     * Replaces the bones a motion moves. The part keeps the direction it was made in: a reload stays level
     * while the hips under it swing with the run.
     */
    public HaloPose replace(HaloMotions.Motion m, float frame, float amount) {
        if (amount <= 0.0f) {
            return this;
        }
        frame = wrap(m, frame);
        int[] map = skeleton.map(m.graph());
        HaloMotions.Tracks t = m.tracks();
        for (int i = 0; i < t.turns.length; i += 4) {
            int bone = map[t.turns[i]];
            if (bone < 0) {
                continue;
            }
            key(t, t.turns, i, frame, 4, q, r);
            for (float[] hang : m.hangsFrom) {
                int parent = map[(int) hang[0]];
                if (parent >= 0 && skeleton.parents[bone] == parent) {
                    // own = parent now^-1 * parent then * own
                    worldTurn(parent, g0);
                    g0[0] = -g0[0];
                    g0[1] = -g0[1];
                    g0[2] = -g0[2];
                    times(g0, hang, 1, g1);
                    times(g1, q, 0, r);
                    System.arraycopy(r, 0, q, 0, 4);
                    break;
                }
            }
            if (amount < 1.0f) {
                System.arraycopy(turn, bone * 4, g0, 0, 4);
                blend(g0, q, amount);
                System.arraycopy(g0, 0, turn, bone * 4, 4);
            } else {
                System.arraycopy(q, 0, turn, bone * 4, 4);
            }
        }
        for (int i = 0; i < t.moves.length; i += 4) {
            int bone = map[t.moves[i]];
            if (bone >= 0) {
                key(t, t.moves, i, frame, 3, v, w);
                for (int k = 0; k < 3; k++) {
                    move[bone * 3 + k] += (v[k] - move[bone * 3 + k]) * amount;
                }
            }
        }
        for (int i = 0; i < t.scales.length; i += 4) {
            int bone = map[t.scales[i]];
            if (bone >= 0) {
                scale[bone] += (size(t, i, frame) - scale[bone]) * amount;
            }
        }
        return this;
    }

    private static void times(float[] a, float[] b, int at, float[] out) {
        float bx = b[at];
        float by = b[at + 1];
        float bz = b[at + 2];
        float bw = b[at + 3];
        float x = a[3] * bx + a[0] * bw + a[1] * bz - a[2] * by;
        float y = a[3] * by - a[0] * bz + a[1] * bw + a[2] * bx;
        float z = a[3] * bz + a[0] * by - a[1] * bx + a[2] * bw;
        float w = a[3] * bw - a[0] * bx - a[1] * by - a[2] * bz;
        out[0] = x;
        out[1] = y;
        out[2] = z;
        out[3] = w;
    }

    /** How a bone is turned relative to the whole body. */
    private void worldTurn(int bone, float[] out) {
        System.arraycopy(turn, bone * 4, out, 0, 4);
        for (int p = skeleton.parents[bone]; p >= 0; p = skeleton.parents[p]) {
            float ax = turn[p * 4];
            float ay = turn[p * 4 + 1];
            float az = turn[p * 4 + 2];
            float aw = turn[p * 4 + 3];
            float bx = out[0];
            float by = out[1];
            float bz = out[2];
            float bw = out[3];
            out[0] = aw * bx + ax * bw + ay * bz - az * by;
            out[1] = aw * by - ax * bz + ay * bw + az * bx;
            out[2] = aw * bz + ax * by - ay * bx + az * bw;
            out[3] = aw * bw - ax * bx - ay * by - az * bz;
        }
    }

    /** The frame, possibly between two, at which an overlay changes the least. */
    public float still(HaloMotions.Motion m) {
        next = -1;
        HaloMotions.Tracks t = m.tracks();
        float[] a = new float[4];
        float[] b = new float[4];
        float best = 0.0f;
        float least = Float.MAX_VALUE;
        int steps = (m.frames - 1) * 32;
        for (int k = 0; k <= steps; k++) {
            float frame = k / 32.0f;
            float sum = 0.0f;
            for (int i = 0; i < t.turns.length; i += 4) {
                key(t, t.turns, i, frame, 4, a, b);
                sum += 1.0f - Math.min(1.0f, Math.abs(a[3]));
            }
            for (int i = 0; i < t.moves.length; i += 4) {
                key(t, t.moves, i, frame, 3, a, b);
                sum += a[0] * a[0] + a[1] * a[1] + a[2] * a[2];
            }
            if (sum < least - 1.0e-7f) {
                least = sum;
                best = frame;
            }
        }
        return best;
    }

    /** The bones a motion turns. */
    public static int[] touched(HaloSkeleton skeleton, HaloMotions.Motion m) {
        int[] map = skeleton.map(m.graph());
        HaloMotions.Tracks t = m.tracks();
        return java.util.stream.IntStream.range(0, t.turns.length / 4).map(i -> map[t.turns[i * 4]])
                .filter(b -> b >= 0).toArray();
    }

    // ------------------------------------------------------------------ result

    /** Shifts one bone, relative to its parent. */
    public void nudge(int bone, float x, float y, float z) {
        move[bone * 3] += x;
        move[bone * 3 + 1] += y;
        move[bone * 3 + 2] += z;
    }

    /** Where every bone is under {@code root}, one matrix per bone of the skeleton. */
    public void place(Matrix4f root, Matrix4f[] out) {
        for (int bone : skeleton.order) {
            int t = bone * 4;
            int m = bone * 3;
            float x = turn[t];
            float y = turn[t + 1];
            float z = turn[t + 2];
            float w = turn[t + 3];
            float n = 2.0f / (x * x + y * y + z * z + w * w);
            float s = scale[bone];
            float xx = x * x * n;
            float yy = y * y * n;
            float zz = z * z * n;
            float xy = x * y * n;
            float xz = x * z * n;
            float yz = y * z * n;
            float wx = w * x * n;
            float wy = w * y * n;
            float wz = w * z * n;
            local.set((1.0f - yy - zz) * s, (xy + wz) * s, (xz - wy) * s, 0.0f,
                    (xy - wz) * s, (1.0f - xx - zz) * s, (yz + wx) * s, 0.0f,
                    (xz + wy) * s, (yz - wx) * s, (1.0f - xx - yy) * s, 0.0f,
                    move[m], move[m + 1], move[m + 2], 1.0f);
            int parent = skeleton.parents[bone];
            (parent >= 0 ? out[parent] : root).mulAffine(local, out[bone]);
        }
    }

    public static Matrix4f[] matrices(int count) {
        Matrix4f[] out = new Matrix4f[count];
        for (int i = 0; i < count; i++) {
            out[i] = new Matrix4f();
        }
        return out;
    }
}
