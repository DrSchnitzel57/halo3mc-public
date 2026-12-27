package dev.halo3mc.arena;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One of Halo's levels as blocks, and Bungie's own faces of what is not made of blocks: panes, pipes and lamps. Written
 * by the converter's {@code grounds.py}; never changes, so one copy serves everybody.
 */
public final class MapGround {
    /** Faces are looked up in boxes of this many blocks, and those lie sorted in larger ones. */
    static final int GRID = 4;
    private static final int WIDE = 16 / GRID;
    private static final int TWO_SIDED = 1;
    private static final int INVISIBLE = 2;
    private static final int SLIPPERY = 64;
    /** So far behind a face lies the block it belongs to. */
    static final float INSIDE = 0.02f;
    /** So many columns of blocks are kept unpacked. */
    private static final int KEPT = 64;
    private static final int OWN = 65535;
    /** Air beyond the end of a level. */
    private static final int END = 65534;

    public final String name;
    /** Halo's names of what the faces are made of. */
    public final String[] materials;
    /** Blocks whose faces have no picture of Bungie's: where each is, and the number of its face. */
    public final long[] plainBlocks;
    public final byte[] plainFaces;
    public final int lowX, lowY, lowZ;
    public final int sizeX, sizeY, sizeZ;
    final int triangles;
    /** Three corners of three numbers for each face. */
    final float[] corners;
    /** The way each face looks. */
    final float[] normals;
    private final byte[] stuff;
    private final byte[] flags;
    /** What each number of a block is: 0 for air, or 1 and up for a block and its shape. */
    private final BlockState[] states;

    /** The blocks over one chunk, as they lie in the file. */
    private record Packed(int at, int length) {
    }

    private final Long2ObjectOpenHashMap<Packed> packed = new Long2ObjectOpenHashMap<>();
    private final byte[] body;
    private final Long2ObjectLinkedOpenHashMap<Column> columns = new Long2ObjectLinkedOpenHashMap<>();

    private final int gridX, gridY, gridZ;
    private final int bigX, bigZ;
    /** Which of the larger boxes have any faces: their number among those, or -1. */
    private final int[] bigs;
    private final int[] gridStart;
    private final int[] gridFaces;

    /** The blocks over one chunk. */
    public final class Column {
        private final int low;
        private final short[] fill;
        private final short[][] own;
        private short[] lowest;

        private Column(ByteBuffer in) {
            int count = in.getShort() & 0xFFFF;
            int first = Integer.MAX_VALUE, last = Integer.MIN_VALUE;
            for (int i = 0; i < count; i++) {
                first = Math.min(first, in.getShort(2 + i * 4));
                last = Math.max(last, in.getShort(2 + i * 4));
            }
            low = count == 0 ? 0 : first;
            fill = new short[count == 0 ? 0 : last - first + 1];
            own = new short[fill.length][];
            int next = 2 + count * 4;
            for (int i = 0; i < count; i++) {
                int y = in.getShort(2 + i * 4) - low;
                fill[y] = in.getShort(4 + i * 4);
                if ((fill[y] & 0xFFFF) == OWN) {
                    own[y] = new short[4096];
                    in.position(next).asShortBuffer().get(own[y]);
                    next += 8192;
                }
            }
        }

        /** Whether there is nothing but air in a section. */
        public boolean empty(int sectionY) {
            return sectionY < low || sectionY >= low + fill.length || fill[sectionY - low] == 0;
        }

        /** The block at a place in this chunk, or null for air. */
        public BlockState block(int x, int y, int z) {
            int s = y >> 4;
            if (empty(s)) {
                return null;
            }
            int number = number(s, x, y, z);
            return number == END ? null : states[number];
        }

        /** The height of the lowest block at a place in this chunk. */
        private int lowest(int x, int z) {
            if (lowest == null) {
                short[] found = new short[256];
                for (int i = 0; i < 256; i++) {
                    int y = low << 4, top = low + fill.length << 4;
                    while (y < top && block(i & 15, y, i >> 4) == null) {
                        y += empty(y >> 4) ? 16 : 1;
                    }
                    found[i] = (short) y;
                }
                lowest = found;
            }
            return lowest[(z & 15) << 4 | x & 15];
        }

        private int number(int s, int x, int y, int z) {
            short[] mixed = own[s - low];
            return (mixed == null ? fill[s - low] : mixed[(y & 15) << 8 | (z & 15) << 4 | x & 15]) & 0xFFFF;
        }
    }

    /** Another one for every way the converter ever laid it out. */
    public final long sign;

    private MapGround(String name, byte[] file) {
        this.name = name;
        java.util.zip.CRC32 sum = new java.util.zip.CRC32();
        sum.update(file);
        sign = sum.getValue();
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 8 || !new String(file, 0, 4, StandardCharsets.US_ASCII).equals("HGN2")) {
            throw new IllegalArgumentException("not the ground of a map");
        }
        int length = in.getInt(4);
        JsonObject head = JsonParser.parseString(new String(file, 8, length, StandardCharsets.UTF_8)).getAsJsonObject();
        materials = texts(head.getAsJsonArray("materials"));
        JsonArray low = head.getAsJsonArray("low");
        JsonArray size = head.getAsJsonArray("size");
        lowX = low.get(0).getAsInt();
        lowY = low.get(1).getAsInt();
        lowZ = low.get(2).getAsInt();
        sizeX = size.get(0).getAsInt();
        sizeY = size.get(1).getAsInt();
        sizeZ = size.get(2).getAsInt();
        triangles = head.get("triangles").getAsInt();
        int next = 8 + length;
        corners = new float[triangles * 9];
        normals = new float[triangles * 3];
        in.position(next).asFloatBuffer().get(corners);
        next += corners.length * 4;
        for (int t = 0; t < triangles; t++) {
            normal(corners, t * 9, normals, t * 3);
        }
        stuff = java.util.Arrays.copyOfRange(file, next, next + triangles);
        flags = java.util.Arrays.copyOfRange(file, next + triangles, next + triangles * 2);
        next += triangles * 2;
        int shapes = head.get("shapes").getAsInt();
        if (shapes != Form.ALL.length) {
            throw new IllegalArgumentException("made by another version of the converter");
        }
        String[] blocks = texts(head.getAsJsonArray("blocks"));
        states = new BlockState[1 + blocks.length * shapes];
        for (int i = 0; i < blocks.length; i++) {
            for (HaloBlock block : HaloBlock.ALL) {
                if (block.name.equals(blocks[i])) {
                    for (int f = 0; f < shapes; f++) {
                        states[1 + i * shapes + f] = block.with(Form.ALL[f]);
                    }
                }
            }
        }
        plainBlocks = new long[head.get("plain").getAsInt()];
        for (int i = 0; i < plainBlocks.length; i++, next += 6) {
            plainBlocks[i] = BlockPos.asLong(in.getShort(next), in.getShort(next + 2), in.getShort(next + 4));
        }
        plainFaces = java.util.Arrays.copyOfRange(file, next, next + plainBlocks.length);
        next += plainBlocks.length;
        for (int i = head.get("columns").getAsInt(); i > 0; i--, next += 12) {
            packed.put(column(in.getShort(next), in.getShort(next + 2)), new Packed(in.getInt(next + 4), in.getInt(next + 8)));
        }
        body = java.util.Arrays.copyOfRange(file, next, file.length);

        gridX = (sizeX + GRID - 1) / GRID;
        gridY = (sizeY + GRID - 1) / GRID;
        gridZ = (sizeZ + GRID - 1) / GRID;
        bigX = (gridX + WIDE - 1) / WIDE;
        bigZ = (gridZ + WIDE - 1) / WIDE;
        bigs = new int[bigX * ((gridY + WIDE - 1) / WIDE) * bigZ];
        java.util.Arrays.fill(bigs, -1);
        int[] box = new int[6];
        int used = 0;
        for (int t = 0; t < triangles; t++) {
            boxes(t, box);
            for (int y = box[1] / WIDE; y <= box[4] / WIDE; y++) {
                for (int z = box[2] / WIDE; z <= box[5] / WIDE; z++) {
                    for (int x = box[0] / WIDE; x <= box[3] / WIDE; x++) {
                        int b = (y * bigZ + z) * bigX + x;
                        if (bigs[b] < 0) {
                            bigs[b] = used++;
                        }
                    }
                }
            }
        }
        gridStart = new int[used * WIDE * WIDE * WIDE + 1];
        for (int t = 0; t < triangles; t++) {
            boxes(t, box);
            for (int y = box[1]; y <= box[4]; y++) {
                for (int z = box[2]; z <= box[5]; z++) {
                    for (int x = box[0]; x <= box[3]; x++) {
                        gridStart[grid(x, y, z) + 1]++;
                    }
                }
            }
        }
        for (int i = 1; i < gridStart.length; i++) {
            gridStart[i] += gridStart[i - 1];
        }
        gridFaces = new int[gridStart[gridStart.length - 1]];
        int[] put = gridStart.clone();
        for (int t = 0; t < triangles; t++) {
            boxes(t, box);
            for (int y = box[1]; y <= box[4]; y++) {
                for (int z = box[2]; z <= box[5]; z++) {
                    for (int x = box[0]; x <= box[3]; x++) {
                        gridFaces[put[grid(x, y, z)]++] = t;
                    }
                }
            }
        }
    }

    private static String[] texts(JsonArray a) {
        String[] out = new String[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsString();
        }
        return out;
    }

    static void normal(float[] p, int i, float[] out, int o) {
        float ax = p[i + 3] - p[i], ay = p[i + 4] - p[i + 1], az = p[i + 5] - p[i + 2];
        float bx = p[i + 6] - p[i], by = p[i + 7] - p[i + 1], bz = p[i + 8] - p[i + 2];
        float x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx;
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length < 1.0e-12f) {
            out[o + 1] = 1.0f;
            return;
        }
        out[o] = x / length;
        out[o + 1] = y / length;
        out[o + 2] = z / length;
    }

    /** The number of a small box, or -1 where there are no faces far around. */
    private int grid(int x, int y, int z) {
        int big = bigs[(y / WIDE * bigZ + z / WIDE) * bigX + x / WIDE];
        return big < 0 ? -1 : ((big * WIDE + y % WIDE) * WIDE + z % WIDE) * WIDE + x % WIDE;
    }

    /** The boxes of the lookup a face reaches into, low and high ones. */
    private void boxes(int t, int[] out) {
        for (int k = 0; k < 3; k++) {
            float a = corners[t * 9 + k], b = corners[t * 9 + 3 + k], c = corners[t * 9 + 6 + k];
            int low = k == 0 ? lowX : k == 1 ? lowY : lowZ;
            int most = (k == 0 ? gridX : k == 1 ? gridY : gridZ) - 1;
            out[k] = Math.clamp((int) Math.floor((Math.min(a, Math.min(b, c)) - low - 1.0e-3) / GRID), 0, most);
            out[k + 3] = Math.clamp((int) Math.floor((Math.max(a, Math.max(b, c)) - low + 1.0e-3) / GRID), 0, most);
        }
    }

    // ------------------------------------------------------------------ what there is

    public boolean covers(int x, int y, int z) {
        return x >= lowX && y >= lowY && z >= lowZ && x < lowX + sizeX && y < lowY + sizeY && z < lowZ + sizeZ;
    }

    /** The block the map has at a place, or null for air. */
    public BlockState block(int x, int y, int z) {
        Column c = covers(x, y, z) ? column(x >> 4, z >> 4, true) : null;
        return c == null ? null : c.block(x, y, z);
    }

    /** Whether a place lies beyond the end of the level: outside of it, or behind the last of its blocks. */
    private boolean beyond(int x, int y, int z) {
        if (!covers(x, y, z)) {
            return true;
        }
        Column c = column(x >> 4, z >> 4, true);
        return c != null && !c.empty(y >> 4) && c.number(y >> 4, x, y, z) == END;
    }

    /** Whether a block is the last before the end of the level, or a floor with nothing but the abyss under it. */
    public boolean last(int x, int y, int z) {
        Column c = column(x >> 4, z >> 4, true);
        return c != null && y <= c.lowest(x, z) || beyond(x, y - 1, z) || beyond(x - 1, y, z) || beyond(x + 1, y, z) || beyond(x, y, z - 1) || beyond(x, y, z + 1) || beyond(x, y + 1, z);
    }

    private static long column(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    /** All blocks over one chunk, or null when there are none. */
    public Column blocks(int chunkX, int chunkZ) {
        return column(chunkX, chunkZ, false);
    }

    private Column column(int x, int z, boolean keep) {
        long key = column(x, z);
        Packed p = packed.get(key);
        if (p == null) {
            return null;
        }
        synchronized (columns) {
            Column c = columns.getAndMoveToLast(key);
            if (c != null) {
                return c;
            }
        }
        Column c = new Column(ByteBuffer.wrap(unpacked(p)).order(ByteOrder.LITTLE_ENDIAN));
        if (keep) {
            synchronized (columns) {
                columns.putAndMoveToLast(key, c);
                if (columns.size() > KEPT) {
                    columns.removeFirst();
                }
            }
        }
        return c;
    }

    private byte[] unpacked(Packed p) {
        java.util.zip.Inflater inflater = new java.util.zip.Inflater();
        try {
            inflater.setInput(body, p.at, p.length);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(p.length * 8);
            byte[] some = new byte[16384];
            for (int got; (got = inflater.inflate(some)) > 0; ) {
                out.write(some, 0, got);
            }
            return out.toByteArray();
        } catch (java.util.zip.DataFormatException e) {
            throw new IllegalStateException("the ground of " + name + " is broken", e);
        } finally {
            inflater.end();
        }
    }

    public String material(int face) {
        return materials[stuff[face] & 255];
    }

    /** Whether there is a wall here that nobody sees. */
    public boolean hidden(int face) {
        return (flags[face] & INVISIBLE) != 0;
    }

    boolean twoSided(int face) {
        return (flags[face] & TWO_SIDED) != 0;
    }

    /** Calls for every face that comes near a box of blocks; some come more than once. */
    void near(int x0, int y0, int z0, int x1, int y1, int z1, java.util.function.IntConsumer each) {
        int gx1 = Math.min(gridX - 1, Math.floorDiv(x1 - lowX, GRID));
        int gy1 = Math.min(gridY - 1, Math.floorDiv(y1 - lowY, GRID));
        int gz1 = Math.min(gridZ - 1, Math.floorDiv(z1 - lowZ, GRID));
        for (int y = Math.max(0, Math.floorDiv(y0 - lowY, GRID)); y <= gy1; y++) {
            for (int z = Math.max(0, Math.floorDiv(z0 - lowZ, GRID)); z <= gz1; z++) {
                for (int x = Math.max(0, Math.floorDiv(x0 - lowX, GRID)); x <= gx1; x++) {
                    int g = grid(x, y, z);
                    for (int i = g < 0 ? 0 : gridStart[g]; g >= 0 && i < gridStart[g + 1]; i++) {
                        each.accept(gridFaces[i]);
                    }
                }
            }
        }
    }

    /** Which faces a line may meet. */
    @FunctionalInterface
    interface Sieve {
        /** @param t how far along the line, 0 to 1 */
        boolean test(int face, double t);
    }

    /**
     * The first face a line meets.
     *
     * @param back whether faces also stop what comes from behind them
     * @param how  gets how far along it lies, 0 to 1
     * @return the face, or -1
     */
    int meet(double x, double y, double z, double dx, double dy, double dz, boolean back, Sieve which, double[] how) {
        // Only where the line is inside the box of the map.
        double from = 0, to = 1;
        double[] o = {x - lowX, y - lowY, z - lowZ};
        double[] d = {dx, dy, dz};
        int[] size = {gridX, gridY, gridZ};
        for (int k = 0; k < 3; k++) {
            double far = size[k] * (double) GRID;
            if (Math.abs(d[k]) < 1.0e-12) {
                if (o[k] < 0 || o[k] > far) {
                    return -1;
                }
                continue;
            }
            double a = -o[k] / d[k], b = (far - o[k]) / d[k];
            from = Math.max(from, Math.min(a, b));
            to = Math.min(to, Math.max(a, b));
        }
        if (from > to) {
            return -1;
        }
        int[] at = new int[3], step = new int[3];
        double[] next = new double[3], each = new double[3];
        for (int k = 0; k < 3; k++) {
            double p = (o[k] + d[k] * from) / GRID;
            at[k] = Math.clamp((int) Math.floor(p), 0, size[k] - 1);
            step[k] = d[k] > 0 ? 1 : -1;
            if (Math.abs(d[k]) < 1.0e-12) {
                next[k] = each[k] = Double.MAX_VALUE;
                continue;
            }
            each[k] = GRID / Math.abs(d[k]);
            next[k] = ((at[k] + (d[k] > 0 ? 1 : 0)) * (double) GRID - o[k]) / d[k];
        }
        int struck = -1;
        double best = to + 1.0e-9;
        while (true) {
            int g = grid(at[0], at[1], at[2]);
            for (int i = g < 0 ? 0 : gridStart[g]; g >= 0 && i < gridStart[g + 1]; i++) {
                int t = gridFaces[i];
                double share = share(t, x, y, z, dx, dy, dz, back || twoSided(t));
                if (share >= 0 && share < best && (which == null || which.test(t, share))) {
                    best = share;
                    struck = t;
                }
            }
            int k = next[0] < next[1] ? next[0] < next[2] ? 0 : 2 : next[1] < next[2] ? 1 : 2;
            if (next[k] >= best) {
                break;
            }
            at[k] += step[k];
            if (at[k] < 0 || at[k] >= size[k]) {
                break;
            }
            next[k] += each[k];
        }
        if (struck >= 0 && how != null) {
            how[0] = best;
        }
        return struck;
    }

    /** How far along a line meets a face, or -1. */
    private double share(int t, double x, double y, double z, double dx, double dy, double dz, boolean back) {
        double nx = normals[t * 3], ny = normals[t * 3 + 1], nz = normals[t * 3 + 2];
        double toward = nx * dx + ny * dy + nz * dz;
        if (back ? Math.abs(toward) < 1.0e-12 : toward > -1.0e-12) {
            return -1;
        }
        int i = t * 9;
        double ax = corners[i], ay = corners[i + 1], az = corners[i + 2];
        double s = (nx * (ax - x) + ny * (ay - y) + nz * (az - z)) / toward;
        if (s < 0 || s > 1) {
            return -1;
        }
        double px = x + dx * s, py = y + dy * s, pz = z + dz * s;
        for (int c = 0; c < 3; c++) {
            int a = i + c * 3, b = i + (c + 1) % 3 * 3;
            double ex = corners[b] - corners[a], ey = corners[b + 1] - corners[a + 1], ez = corners[b + 2] - corners[a + 2];
            double qx = px - corners[a], qy = py - corners[a + 1], qz = pz - corners[a + 2];
            double side = nx * (ey * qz - ez * qy) + ny * (ez * qx - ex * qz) + nz * (ex * qy - ey * qx);
            // A hair past the edge still counts, or lines slip through between two faces.
            if (side < -1.0e-5 * Math.sqrt(ex * ex + ey * ey + ez * ez)) {
                return -1;
            }
        }
        return s;
    }

    // ------------------------------------------------------------------ reading

    private static final Map<String, Optional<MapGround>> READ = new ConcurrentHashMap<>();

    /** Null when the player's files do not have it. */
    public static MapGround get(String name) {
        return READ.computeIfAbsent(name, n -> {
            try {
                byte[] file = HaloFiles.read("maps/" + n + ".ground");
                return file == null ? Optional.empty() : Optional.of(new MapGround(n, file));
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read the ground of {}", n, e);
                return Optional.empty();
            }
        }).orElse(null);
    }

    public static MapGround parse(String name, byte[] file) {
        return new MapGround(name, file);
    }

    /** Forgets what could not be read, for when the player's files have just come. */
    public static void clear() {
        READ.clear();
    }
}
