package dev.halo3mc.arena;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A shape a Halo block can have, counted in the converter's order ({@code forms.py}): it leans on one of the block's
 * six sides and is as deep there as its four corners say, in quarters, or it is made of some of the block's eighths.
 */
public final class Form {
    /** One face: the side of the block it lies flat on, or -1, and its corners counter-clockwise seen from outside. */
    public static final class Face {
        public final int side;
        public final float[] corners;
        public final float nx, ny, nz;
        /** Which of 8 x 8 spots of the side it covers. */
        final long covers;

        Face(float[] corners) {
            this.corners = corners;
            float[] n = new float[3];
            for (int i = 3; i + 5 < corners.length; i += 3) {
                float ax = corners[i] - corners[0], ay = corners[i + 1] - corners[1], az = corners[i + 2] - corners[2];
                float bx = corners[i + 3] - corners[0], by = corners[i + 4] - corners[1], bz = corners[i + 5] - corners[2];
                n[0] += ay * bz - az * by;
                n[1] += az * bx - ax * bz;
                n[2] += ax * by - ay * bx;
            }
            float l = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
            nx = n[0] / l;
            ny = n[1] / l;
            nz = n[2] / l;
            int on = -1;
            for (int s = 0; s < 6; s++) {
                float at = FAR[s] ? 1.0f : 0.0f;
                boolean flat = n[AXIS[s]] / l * (FAR[s] ? 1 : -1) > 0.99f;
                for (int i = AXIS[s]; i < corners.length && flat; i += 3) {
                    flat = Math.abs(corners[i] - at) < 1.0e-6f;
                }
                if (flat) {
                    on = s;
                }
            }
            side = on;
            covers = on < 0 ? 0L : covers(corners, U[on], V[on]);
        }

        private static long covers(float[] c, int u, int v) {
            long out = 0;
            for (int k = 0; k < 64; k++) {
                float x = (k % 8 + 0.5f) / 8, y = (k / 8 + 0.5f) / 8;
                boolean in = true, other = true;
                for (int i = 0; i < c.length; i += 3) {
                    int j = (i + 3) % c.length;
                    float d = (c[j + u] - c[i + u]) * (y - c[i + v]) - (c[j + v] - c[i + v]) * (x - c[i + u]);
                    in &= d >= -1.0e-6f;
                    other &= d <= 1.0e-6f;
                }
                if (in || other) {
                    out |= 1L << k;
                }
            }
            return out;
        }
    }

    // Sides: 0 the floor, 1 the ceiling, 2 -z, 3 +z, 4 -x, 5 +x.
    static final int[] AXIS = {1, 1, 2, 2, 0, 0};
    static final boolean[] FAR = {false, true, false, true, false, true};
    static final int[] U = {0, 0, 0, 0, 2, 2};
    static final int[] V = {2, 2, 1, 1, 1, 1};
    static final int[] OPPOSITE = {1, 0, 3, 2, 5, 4};

    // Rectangles of a square of two by two, large ones first.
    private static final int[][] BOXES = {{0, 0, 2, 2}, {0, 0, 2, 1}, {0, 1, 2, 2}, {0, 0, 1, 2}, {1, 0, 2, 2}, {0, 0, 1, 1}, {1, 0, 2, 1},
            {0, 1, 1, 2}, {1, 1, 2, 2}};

    private static final Map<Long, Integer> NUMBERS = new HashMap<>();
    public static final Form[] ALL = all();
    /** The whole block. */
    public static final Form FULL = lean(0, 4, 4, 4, 4);

    public final int number;
    /** The side it leans on, or -1 when it is made of eighths. */
    public final int side;
    /** How deep it is at the corners 00, 10, 01 and 11 in quarters, or which eighths there are: x + 2 y + 4 z. */
    public final int[] deep;
    public final Face[] faces;
    /** Which spots of each side it covers. */
    final long[] sides = new long[6];
    /** Whether it has a face that is not in line with the world. */
    public final boolean slanted;
    /** Whether it is a whole block or a slab. */
    public final boolean boxy;
    private VoxelShape shape;

    private Form(int number, int side, int... deep) {
        this.number = number;
        this.side = side;
        this.deep = deep;
        faces = side < 0 ? parts() : leaning();
        boolean slant = false;
        for (Face f : faces) {
            if (f.side >= 0) {
                sides[f.side] |= f.covers;
            }
            slant |= Math.max(Math.abs(f.nx), Math.max(Math.abs(f.ny), Math.abs(f.nz))) < 0.999f;
        }
        slanted = slant;
        boxy = side == 0 && (deep[0] == 2 || deep[0] == 4) && deep[1] == deep[0] && deep[2] == deep[0] && deep[3] == deep[0];
    }

    private static Form[] all() {
        List<Form> out = new ArrayList<>();
        for (int i = 1; i < 625; i++) {
            add(out, 0, i / 125, i / 25 % 5, i / 5 % 5, i % 5);
        }
        halves(out, 1);
        for (int side = 2; side < 6; side++) {
            halves(out, side);
            for (int a = 0; a < 5; a++) {
                for (int b = 0; b < 5; b++) {
                    if (a % 2 != 0 || b % 2 != 0) {
                        add(out, side, a, b, a, b);
                    }
                }
            }
        }
        for (int i = 1; i < 255; i++) {
            int[] have = new int[8];
            for (int k = 0; k < 8; k++) {
                have[k] = i >> k & 1;
            }
            out.add(new Form(out.size(), -1, have));
            NUMBERS.put(1L << 40 | i, out.size() - 1);
        }
        return out.toArray(new Form[0]);
    }

    private static void halves(List<Form> out, int side) {
        for (int i = 1; i < 80; i++) {
            add(out, side, i / 27 * 2, i / 9 % 3 * 2, i / 3 % 3 * 2, i % 3 * 2);
        }
    }

    private static void add(List<Form> out, int side, int a, int b, int c, int d) {
        out.add(new Form(out.size(), side, a, b, c, d));
        NUMBERS.put(key(side, a, b, c, d), out.size() - 1);
    }

    private static long key(int side, int a, int b, int c, int d) {
        return side * 10000L + a * 1000L + b * 100L + c * 10L + d;
    }

    /** The shape that is so deep at its corners, in quarters; whole when it is that everywhere. Null when there is none. */
    public static Form lean(int side, int a, int b, int c, int d) {
        Integer n = NUMBERS.get(a == 4 && b == 4 && c == 4 && d == 4 ? key(0, 4, 4, 4, 4) : key(side, a, b, c, d));
        return n == null ? null : ALL[n];
    }

    /** The shape made of these eighths, a bit each: x + 2 y + 4 z. Null for none, whole for all. */
    public static Form parts(int eighths) {
        if (eighths == 255) {
            return FULL;
        }
        Integer n = NUMBERS.get(1L << 40 | eighths);
        return n == null ? null : ALL[n];
    }

    // ------------------------------------------------------------------ faces

    private static float[] point(int side, float u, float v, float w) {
        float[] p = new float[3];
        p[U[side]] = u;
        p[V[side]] = v;
        p[AXIS[side]] = FAR[side] ? 1.0f - w : w;
        return p;
    }

    /** Whether the slanted face is folded along the corners 10 and 01 rather than 00 and 11. */
    private boolean folded() {
        int one = Math.abs(deep[1] - deep[2]), other = Math.abs(deep[0] - deep[3]);
        return one < other || one == other && deep[1] + deep[2] > deep[0] + deep[3];
    }

    private Face[] leaning() {
        float[][] low = new float[4][], high = new float[4][];
        for (int i = 0; i < 4; i++) {
            low[i] = point(side, i & 1, i >> 1, 0.0f);
            high[i] = point(side, i & 1, i >> 1, deep[i] / 4.0f);
        }
        int[][] halves = folded() ? new int[][] {{0, 1, 2}, {1, 3, 2}} : new int[][] {{0, 1, 3}, {0, 3, 2}};
        List<int[]> thick = new ArrayList<>();
        for (int[] h : halves) {
            if (deep[h[0]] + deep[h[1]] + deep[h[2]] > 0) {
                thick.add(h);
            }
        }
        float[] out = new float[3];
        out[AXIS[side]] = FAR[side] ? -1.0f : 1.0f;
        float[] in = {-out[0], -out[1], -out[2]};
        List<Face> faces = new ArrayList<>();
        int[] square = {0, 1, 3, 2};
        if (thick.size() == 2) {
            put(faces, in, low, square);
        } else {
            thick.forEach(h -> put(faces, in, low, h));
        }
        if (thick.size() == 2 && deep[0] + deep[3] == deep[1] + deep[2]) {
            put(faces, out, high, square);
        } else {
            thick.forEach(h -> put(faces, out, high, h));
        }
        float[] middle = point(side, 0.5f, 0.5f, 0.0f);
        for (int[] e : new int[][] {{0, 1}, {1, 3}, {3, 2}, {2, 0}}) {
            float[] away = new float[3];
            for (int k = 0; k < 3; k++) {
                away[k] = (low[e[0]][k] + low[e[1]][k]) / 2 - middle[k];
            }
            put(faces, away, new float[][] {low[e[0]], low[e[1]], high[e[1]], high[e[0]]}, new int[] {0, 1, 2, 3});
        }
        return faces.toArray(new Face[0]);
    }

    private static void put(List<Face> to, float[] toward, float[][] points, int[] which) {
        float[] ring = new float[which.length * 3];
        int n = 0;
        for (int i = 0; i < which.length; i++) {
            float[] p = points[which[i]], before = points[which[(i + which.length - 1) % which.length]];
            if (Math.abs(p[0] - before[0]) + Math.abs(p[1] - before[1]) + Math.abs(p[2] - before[2]) > 1.0e-6f) {
                System.arraycopy(p, 0, ring, n, 3);
                n += 3;
            }
        }
        if (n < 9) {
            return;
        }
        Face f = new Face(Arrays.copyOf(ring, n));
        if (f.nx * toward[0] + f.ny * toward[1] + f.nz * toward[2] < 0) {
            float[] back = new float[n];
            for (int i = 0; i < n; i += 3) {
                System.arraycopy(ring, n - 3 - i, back, i, 3);
            }
            f = new Face(back);
        }
        to.add(f);
    }

    private boolean eighth(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < 2 && y < 2 && z < 2 && deep[x + 2 * y + 4 * z] != 0;
    }

    private Face[] parts() {
        List<Face> faces = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            int a = axis == 0 ? 1 : 0, b = axis == 2 ? 1 : 2;
            for (int at = 0; at < 3; at++) {
                for (int way = 0; way < 2; way++) {
                    int open = 0;
                    for (int u = 0; u < 2; u++) {
                        for (int v = 0; v < 2; v++) {
                            int[] p = new int[3];
                            p[a] = u;
                            p[b] = v;
                            p[axis] = way == 1 ? at - 1 : at;
                            boolean here = eighth(p[0], p[1], p[2]);
                            p[axis] = way == 1 ? at : at - 1;
                            if (here && !eighth(p[0], p[1], p[2])) {
                                open |= 1 << u + 2 * v;
                            }
                        }
                    }
                    for (int[] box : BOXES) {
                        int own = 0;
                        for (int u = box[0]; u < box[2]; u++) {
                            for (int v = box[1]; v < box[3]; v++) {
                                own |= 1 << u + 2 * v;
                            }
                        }
                        if ((open & own) != own) {
                            continue;
                        }
                        open &= ~own;
                        float[][] ring = new float[4][3];
                        for (int i = 0; i < 4; i++) {
                            ring[i][a] = box[i == 1 || i == 2 ? 2 : 0] / 2.0f;
                            ring[i][b] = box[i >= 2 ? 3 : 1] / 2.0f;
                            ring[i][axis] = at / 2.0f;
                        }
                        float[] toward = new float[3];
                        toward[axis] = way == 1 ? 1.0f : -1.0f;
                        put(faces, toward, ring, new int[] {0, 1, 2, 3});
                    }
                }
            }
        }
        return faces.toArray(new Face[0]);
    }

    // ------------------------------------------------------------------ what it is to others

    /** Whether it hides whatever lies behind one of its sides. */
    public boolean covers(int side) {
        return sides[side] == -1L;
    }

    /** Whether this face of a neighbour's, on the side opposite to one of ours, is hidden by us. */
    public boolean hides(int side, Face other) {
        return (other.covers & ~sides[side]) == 0;
    }

    /** How deep it is at a place on the side it leans on, both from 0 to 1. */
    private float depth(float u, float v) {
        float a = deep[0] / 4.0f, b = deep[1] / 4.0f, c = deep[2] / 4.0f, d = deep[3] / 4.0f;
        if (folded()) {
            return u + v <= 1.0f ? a + (b - a) * u + (c - a) * v : d + (c - d) * (1.0f - u) + (b - d) * (1.0f - v);
        }
        return u >= v ? a + (b - a) * u + (d - b) * v : a + (c - a) * v + (d - c) * u;
    }

    /** Whether a point of the block, from 0 to 1 each way, is filled. */
    public boolean holds(float x, float y, float z) {
        if (side < 0) {
            return eighth(x < 0.5f ? 0 : 1, y < 0.5f ? 0 : 1, z < 0.5f ? 0 : 1);
        }
        float u = U[side] == 0 ? x : z, v = V[side] == 2 ? z : y;
        float w = AXIS[side] == 0 ? x : AXIS[side] == 1 ? y : z;
        return (FAR[side] ? 1.0f - w : w) < depth(u, v);
    }

    /** Boxes that are as good as it: exact unless it is {@link #slanted}, and then steps of an eighth. */
    public VoxelShape shape() {
        if (shape == null) {
            shape = make();
        }
        return shape;
    }

    private VoxelShape make() {
        if (this.number == 623) {
            return Shapes.block();
        }
        int n = slanted ? 8 : 4;
        VoxelShape all = Shapes.empty();
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                int from = -1;
                for (int y = 0; y <= n; y++) {
                    boolean on = y < n && holds((x + 0.5f) / n, (y + 0.5f) / n, (z + 0.5f) / n);
                    if (on && from < 0) {
                        from = y;
                    } else if (!on && from >= 0) {
                        all = Shapes.joinUnoptimized(all, Shapes.box(x / (double) n, from / (double) n, z / (double) n, (x + 1) / (double) n,
                                y / (double) n, (z + 1) / (double) n), BooleanOp.OR);
                        from = -1;
                    }
                }
            }
        }
        return all.optimize();
    }

    /** How much of a block it is. */
    public float volume() {
        int in = 0;
        for (int i = 0; i < 512; i++) {
            in += holds((i % 8 + 0.5f) / 8, (i / 8 % 8 + 0.5f) / 8, (i / 64 + 0.5f) / 8) ? 1 : 0;
        }
        return in / 512.0f;
    }

    /** The same shape turned a quarter to the right, seen from above, so many times. */
    public Form turned(int quarters) {
        Form f = this;
        for (int i = 0; i < (quarters & 3); i++) {
            f = f.turn();
        }
        return f;
    }

    /** The same shape seen in a mirror. @param alongX whether left and right along x change places, rather than along z */
    public Form mirrored(boolean alongX) {
        if (side < 0) {
            int out = 0;
            for (int k = 0; k < 8; k++) {
                out |= deep[k] != 0 ? 1 << (alongX ? k ^ 1 : k ^ 4) : 0;
            }
            return parts(out);
        }
        int to = alongX ? side < 4 ? side : 9 - side : side == 2 || side == 3 ? 5 - side : side;
        // The corners change places where they run along the axis that is turned about.
        if ((U[side] == 0) == alongX && AXIS[side] != (alongX ? 0 : 2)) {
            return lean(to, deep[1], deep[0], deep[3], deep[2]);
        }
        return V[side] == 2 && !alongX ? lean(to, deep[2], deep[3], deep[0], deep[1]) : lean(to, deep[0], deep[1], deep[2], deep[3]);
    }

    // From north to east: x becomes -z's place, so (x, z) goes to (1 - z, x).
    private Form turn() {
        if (side < 0) {
            int out = 0;
            for (int k = 0; k < 8; k++) {
                if (deep[k] != 0) {
                    int x = k & 1, y = k >> 1 & 1, z = k >> 2;
                    out |= 1 << (1 - z) + 2 * y + 4 * x;
                }
            }
            return parts(out);
        }
        if (side < 2) {
            // Corners are (x, z): 00, 10, 01, 11.
            return lean(side, deep[2], deep[0], deep[3], deep[1]);
        }
        return switch (side) {
            case 2 -> lean(5, deep[0], deep[1], deep[2], deep[3]);
            case 5 -> lean(3, deep[1], deep[0], deep[3], deep[2]);
            case 3 -> lean(4, deep[0], deep[1], deep[2], deep[3]);
            default -> lean(2, deep[1], deep[0], deep[3], deep[2]);
        };
    }
}
