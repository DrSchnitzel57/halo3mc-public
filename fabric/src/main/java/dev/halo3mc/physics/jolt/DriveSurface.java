package dev.halo3mc.physics.jolt;

/**
 * Minecraft's hills as something to drive over. Around every place the tops of the blocks that a vehicle could roll on to
 * are taken together and a smooth slope is laid through them: a single step becomes a gentle ramp, a staircase of blocks a
 * hillside, and what is too high to climb stays the wall it is.
 */
public final class DriveSurface {
    /** The blocks: how much of each is solid from the bottom, 0 to 1, with {@link #NATURAL} added for ground nobody built. */
    @FunctionalInterface
    public interface Blocks {
        float at(int x, int y, int z);
    }

    public static final float NATURAL = 8.0f;
    /** A kerb this high is driven over. */
    private static final float STEP = 1.05f;
    /** And so is a ledge this high when it is one of the hill's own. */
    private static final float LEDGE = 2.05f;
    private static final float REACH = 2.45f;
    private static final int SIDE = 5;

    private final float[] tops = new float[SIDE * SIDE];
    private final boolean[] natural = new boolean[SIDE * SIDE];
    private final byte[] state = new byte[SIDE * SIDE];
    private final int[] queue = new int[SIDE * SIDE];

    /** What the last look found: how high the slope is there, and how it rises along x and z. */
    public float height, riseX, riseZ;

    static float solid(float v) {
        return v >= NATURAL ? v - NATURAL : v;
    }

    /**
     * Lays the slope around a place.
     *
     * @param x0  the first of the columns that count, and how many there are along x and z
     * @param bx  the column to start from, whose top is at {@code level}
     */
    public void look(Blocks blocks, double px, double pz, int x0, int z0, int many, int bx, int bz, float level) {
        java.util.Arrays.fill(state, (byte) 0);
        int start = (bz - z0) * many + bx - x0;
        tops[start] = level;
        natural[start] = blocks.at(bx, (int) Math.ceil(level) - 1, bz) >= NATURAL;
        state[start] = 1;
        queue[0] = start;
        int size = 1;
        double sw = 0, sx = 0, sz = 0, sh = 0, xx = 0, xz = 0, zz = 0, xh = 0, zh = 0;
        for (int q = 0; q < size; q++) {
            int i = queue[q], cx = i % many, cz = i / many;
            double dx = x0 + cx + 0.5 - px, dz = z0 + cz + 0.5 - pz;
            double w = Math.max(0.0, 1.0 - (dx * dx + dz * dz) / (REACH * REACH));
            w *= w;
            double h = tops[i] - level;
            sw += w;
            sx += w * dx;
            sz += w * dz;
            sh += w * h;
            xx += w * dx * dx;
            xz += w * dx * dz;
            zz += w * dz * dz;
            xh += w * dx * h;
            zh += w * dz * h;
            for (int side = 0; side < 4; side++) {
                int nx = cx + (side == 0 ? 1 : side == 1 ? -1 : 0), nz = cz + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (nx < 0 || nz < 0 || nx >= many || nz >= many || state[nz * many + nx] != 0) {
                    continue;
                }
                int n = nz * many + nx;
                if (find(blocks, x0 + nx, z0 + nz, tops[i], natural[i], n)) {
                    state[n] = 1;
                    queue[size++] = n;
                }
            }
        }
        if (sw < 1e-6) {
            height = level;
            riseX = riseZ = 0;
            return;
        }
        double mx = sx / sw, mz = sz / sw, mh = sh / sw;
        double a = xx / sw - mx * mx + 0.12, b = xz / sw - mx * mz, c = zz / sw - mz * mz + 0.12;
        double e = xh / sw - mx * mh, f = zh / sw - mz * mh;
        double det = a * c - b * b;
        riseX = (float) Math.clamp((c * e - b * f) / det, -1.3, 1.3);
        riseZ = (float) Math.clamp((a * f - b * e) / det, -1.3, 1.3);
        height = (float) (level + mh - riseX * mx - riseZ * mz);
    }

    /** The top in a column that one gets to from a neighbour. */
    private boolean find(Blocks blocks, int x, int z, float from, boolean wild, int into) {
        float best = Float.MAX_VALUE;
        int low = (int) Math.floor(from - LEDGE) - 1;
        float above = blocks.at(x, (int) Math.floor(from + LEDGE) + 1, z);
        for (int y = (int) Math.floor(from + LEDGE); y >= low; y--) {
            float here = blocks.at(x, y, z);
            if (here > 0 && above <= 0) {
                float top = y + solid(here), off = Math.abs(top - from);
                boolean own = here >= NATURAL;
                if (off < best && off <= (own && wild ? LEDGE : STEP)) {
                    best = off;
                    tops[into] = top;
                    natural[into] = own;
                }
            }
            above = here;
        }
        return best < Float.MAX_VALUE;
    }

    /** The slope at a corner between four columns, seen from the column at {@code bx, bz}. */
    float corner(Blocks blocks, int x, int z, int bx, int bz, float level) {
        look(blocks, x, z, x - 2, z - 2, 4, bx, bz, level);
        return height;
    }

    /** The slope anywhere over the column at {@code bx, bz}. */
    public void over(Blocks blocks, double x, double z, int bx, int bz, float level) {
        look(blocks, x, z, bx - 2, bz - 2, SIDE, bx, bz, level);
    }
}
