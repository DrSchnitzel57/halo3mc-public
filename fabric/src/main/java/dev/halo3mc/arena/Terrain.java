package dev.halo3mc.arena;

import com.github.stephengold.joltjni.MeshShapeSettings;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.ShapeResult;
import dev.halo3mc.physics.jolt.HaloJoltNative;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.BitSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

/**
 * What of a level is walked on as it is drawn rather than as boxes: Halo blocks wherever some of them are sloped, and in
 * one of Halo's maps what Bungie made that is not a block. Feet, wheels, shots and loose things all ask here.
 */
public final class Terrain {
    /** Kept on every level by {@code LevelTerrainMixin}. */
    public interface Holder {
        Terrain halo3mc$terrain();

        void halo3mc$terrain(Terrain terrain);
    }

    /** One spot where a line meets the ground. */
    public record Meeting(double share, Vec3 at, Vec3 normal, String material, BlockPos block) {
    }

    private final Level level;
    /** What is not a block of the map this is, or null. */
    public final MapGround map;

    private Terrain(Level level, MapGround map) {
        this.level = level;
        this.map = map;
        whole = map == null ? null : WHOLE.computeIfAbsent(map, Whole::new);
        versions = new int[map == null ? 0 : whole.shapes.length];
        shapes = map == null ? new ShapeRefC[0] : whole.shapes.clone();
    }

    /** This level's, made when it is first asked for. */
    public static Terrain at(Level level) {
        Terrain t = ((Holder) level).halo3mc$terrain();
        if (t == null) {
            t = new Terrain(level, null);
            ((Holder) level).halo3mc$terrain(t);
        }
        return t;
    }

    /** This level's, or null when nobody has needed one. */
    public static Terrain known(Level level) {
        return ((Holder) level).halo3mc$terrain();
    }

    /** Whether the blocks around a place have come; until then there is nothing to stand on. */
    public static boolean arrived(Level level, BlockPos pos) {
        return arrived(level, pos, 1);
    }

    /** @param round how many chunks on each side */
    public static boolean arrived(Level level, BlockPos pos, int round) {
        int x = pos.getX() >> 4, z = pos.getZ() >> 4, wide = 2 * round + 1;
        for (int i = 0; i < wide * wide; i++) {
            if (!level.getChunkSource().hasChunk(x + i % wide - round, z + i / wide - round)) {
                return false;
            }
        }
        return true;
    }

    /** The map a level is, or null when it is a world of Minecraft's own or not read yet. */
    public static MapGround mapOf(Level level) {
        Terrain t = ((Holder) level).halo3mc$terrain();
        return t == null ? null : t.map;
    }

    /** Makes a level one of Halo's maps. Slow the first time; {@link #prepare} does the work beforehand. */
    public static Terrain open(Level level, MapGround map) {
        Terrain t = new Terrain(level, map);
        ((Holder) level).halo3mc$terrain(t);
        return t;
    }

    public static void prepare(MapGround map) {
        if (HaloJoltNative.isAvailable()) {
            WHOLE.computeIfAbsent(map, Whole::new);
        }
    }

    // ------------------------------------------------------------------ blocks

    /** The Halo blocks of one section. */
    static final class Section {
        boolean slanted;
        boolean any;
        /** Goes up when its blocks change. */
        int version;
        int shaped = -1;
        ShapeRefC shape;
        /** Whether some of them are neither whole blocks nor slabs, and the faces of those. */
        boolean odd;
        int oddShaped = -1;
        ShapeRefC oddShape;
        /** Whether people walk on its faces rather than on its boxes, and when that was found out. */
        boolean carries;
        int asked = -1;
    }

    private final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();
    /** Goes up when a slope comes or goes, or a chunk. */
    private int epoch;
    private int stamp;
    private final BlockPos.MutableBlockPos look = new BlockPos.MutableBlockPos();

    /** Null where nothing is loaded. */
    private Section section(int x, int y, int z) {
        long key = SectionPos.asLong(x, y, z);
        Section s = sections.get(key);
        if (s == null) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
            int i = chunk == null ? -1 : chunk.getSectionIndexFromSectionY(y);
            if (i < 0 || i >= chunk.getSectionsCount()) {
                return null;
            }
            s = new Section();
            s.version = ++stamp;
            LevelChunkSection own = chunk.getSection(i);
            if (!own.hasOnlyAir() && own.maybeHas(b -> b.getBlock() instanceof HaloBlock)) {
                s.any = true;
                s.slanted = own.maybeHas(b -> b.getBlock() instanceof HaloBlock && HaloBlock.form(b).slanted);
                s.odd = s.slanted || own.maybeHas(b -> b.getBlock() instanceof HaloBlock && !HaloBlock.form(b).boxy);
            }
            sections.put(key, s);
        }
        return s;
    }

    /** Whether the Halo blocks at a place are walked on by their faces: when any near them is sloped. */
    boolean faces(int x, int y, int z) {
        Section s = section(x, y, z);
        if (s == null || !s.any) {
            return false;
        }
        if (s.asked != epoch) {
            s.asked = epoch;
            s.carries = false;
            for (int i = 0; i < 27 && !s.carries; i++) {
                Section n = section(x + i % 3 - 1, y + i / 3 % 3 - 1, z + i / 9 - 1);
                s.carries = n != null && n.slanted;
            }
        }
        return s.carries;
    }

    /** Whether somebody walks on the faces of the Halo blocks here, so that their boxes must let him through. */
    public static boolean carries(Level level, Entity who, BlockPos pos) {
        return HaloJoltNative.isAvailable() && !(who instanceof dev.halo3mc.physics.hull.HullCarrier)
                && at(level).faces(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
    }

    /** A block has become another. */
    public static void changed(Level level, BlockPos pos, BlockState before, BlockState after) {
        Terrain t = ((Holder) level).halo3mc$terrain();
        if (t != null && (before.getBlock() instanceof HaloBlock || after.getBlock() instanceof HaloBlock)) {
            t.forget(pos.getX(), pos.getY(), pos.getZ());
        }
    }

    private void forget(int x, int y, int z) {
        // Whatever lies against it shows a face more or less.
        for (int i = 0; i < 27; i++) {
            long key = SectionPos.asLong(x + i % 3 - 1 >> 4, y + i / 3 % 3 - 1 >> 4, z + i / 9 - 1 >> 4);
            Section old = sections.get(key);
            if (old != null && (i == 13 || old.shaped >= 0 || old.oddShaped >= 0)) {
                old.version = ++stamp;
            }
        }
        long key = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
        Section old = sections.remove(key);
        if (old == null) {
            return;
        }
        Section now = section(x >> 4, y >> 4, z >> 4);
        if (now != null && (now.slanted != old.slanted || now.any != old.any)) {
            epoch++;
        }
    }

    /** A chunk has come or gone. */
    public static void chunk(Level level, int x, int z) {
        Terrain t = ((Holder) level).halo3mc$terrain();
        if (t != null) {
            for (int y = level.getMinSectionY(); y <= level.getMaxSectionY(); y++) {
                t.sections.remove(SectionPos.asLong(x, y, z));
            }
            t.epoch++;
        }
    }

    /**
     * What the faces of a section's blocks look like now; 0 when there is nothing to touch.
     *
     * @param odd for what rolls and falls: whole blocks and slabs are boxes to it, and only the others have faces. People
     *            walk on the faces of all of them, or of none.
     */
    int version(int x, int y, int z, boolean odd) {
        if (!odd) {
            return faces(x, y, z) ? section(x, y, z).version : 0;
        }
        Section s = section(x, y, z);
        return s != null && s.odd ? s.version : 0;
    }

    /** The faces of a section's blocks from its own corner; null when there are none. */
    ShapeRefC shape(int x, int y, int z, boolean odd) {
        Section s = section(x, y, z);
        if (odd ? s.oddShaped == s.version : s.shaped == s.version) {
            return odd ? s.oddShape : s.shape;
        }
        FloatArrayList out = new FloatArrayList();
        for (int i = 0; i < 4096; i++) {
            int bx = i & 15, by = i >> 8, bz = i >> 4 & 15;
            BlockState state = level.getBlockState(look.set((x << 4) + bx, (y << 4) + by, (z << 4) + bz));
            if (state.getBlock() instanceof HaloBlock && !(odd && HaloBlock.form(state).boxy)) {
                faces(HaloBlock.form(state), (x << 4) + bx, (y << 4) + by, (z << 4) + bz, bx, by, bz, out);
            }
        }
        ShapeRefC made = out.isEmpty() ? null : shape(out.elements(), out.size());
        if (odd) {
            s.oddShaped = s.version;
            s.oddShape = made;
        } else {
            s.shaped = s.version;
            s.shape = made;
        }
        return made;
    }

    private void faces(Form form, int x, int y, int z, int ox, int oy, int oz, FloatArrayList out) {
        for (Form.Face f : form.faces) {
            if (f.side >= 0) {
                int a = Form.AXIS[f.side], d = Form.FAR[f.side] ? 1 : -1;
                BlockState beside = level.getBlockState(look.set(x + (a == 0 ? d : 0), y + (a == 1 ? d : 0), z + (a == 2 ? d : 0)));
                if (beside.getBlock() instanceof HaloBlock ? HaloBlock.form(beside).hides(Form.OPPOSITE[f.side], f) : beside.isSolidRender()) {
                    continue;
                }
            }
            for (int i = 3; i + 5 < f.corners.length; i += 3) {
                corner(out, f.corners, 0, ox, oy, oz);
                corner(out, f.corners, i, ox, oy, oz);
                corner(out, f.corners, i + 3, ox, oy, oz);
            }
        }
    }

    private static void corner(FloatArrayList out, float[] c, int i, int x, int y, int z) {
        out.add(c[i] + x);
        out.add(c[i + 1] + y);
        out.add(c[i + 2] + z);
    }

    // ------------------------------------------------------------------ what is not a block

    /** The faces of a map sorted into boxes, with their shapes as long as nothing is broken. */
    private static final class Whole {
        /** The number of each box that has any. */
        private final Long2IntOpenHashMap numbers = new Long2IntOpenHashMap();
        final int[][] faces;
        final ShapeRefC[] shapes;

        Whole(MapGround map) {
            int[] where = new int[map.triangles];
            for (int t = 0; t < map.triangles; t++) {
                long at = box(map, t);
                int n = numbers.getOrDefault(at, numbers.size());
                numbers.put(at, n);
                where[t] = n;
            }
            int[] count = new int[numbers.size()];
            for (int n : where) {
                count[n]++;
            }
            faces = new int[count.length][];
            for (int c = 0; c < count.length; c++) {
                faces[c] = new int[count[c]];
            }
            for (int t = map.triangles - 1; t >= 0; t--) {
                faces[where[t]][--count[where[t]]] = t;
            }
            shapes = new ShapeRefC[count.length];
            HaloJoltNative.ensureLoaded();
            IntStream.range(0, shapes.length).parallel().forEach(c -> {
                float[] some = new float[faces[c].length * 9];
                for (int k = 0; k < faces[c].length; k++) {
                    System.arraycopy(map.corners, faces[c][k] * 9, some, k * 9, 9);
                }
                shapes[c] = shape(some, some.length);
            });
        }

        /** The box the middle of a face lies in. */
        private static long box(MapGround map, int t) {
            float[] p = map.corners;
            int i = t * 9;
            return SectionPos.asLong((int) Math.floor((p[i] + p[i + 3] + p[i + 6]) / 3.0f) >> 4, (int) Math.floor((p[i + 1] + p[i + 4] + p[i + 7]) / 3.0f) >> 4,
                    (int) Math.floor((p[i + 2] + p[i + 5] + p[i + 8]) / 3.0f) >> 4);
        }

        int chunk(MapGround map, int t) {
            return numbers.get(box(map, t));
        }
    }

    private static final Map<MapGround, Whole> WHOLE = new ConcurrentHashMap<>();

    private final Whole whole;
    /** Places of the map where something else is now than was there when it was made. */
    private final LongOpenHashSet touched = new LongOpenHashSet();
    private final int[] versions;
    private final ShapeRefC[] shapes;
    private final BitSet stale = new BitSet();
    private int changes;
    /** Where the last of them were, one for each time {@link #changes} went up. */
    private final long[] lately = new long[4096];

    /**
     * Whether anything has changed in a box since a certain number of changes.
     *
     * @param box its lowest corner and its size
     */
    public boolean changed(int since, int[] box) {
        if (changes - since > lately.length) {
            return true;
        }
        for (int i = since; i < changes; i++) {
            long at = lately[i % lately.length];
            int x = BlockPos.getX(at) - box[0], y = BlockPos.getY(at) - box[1], z = BlockPos.getZ(at) - box[2];
            if (x >= 0 && y >= 0 && z >= 0 && x < box[3] && y < box[4] && z < box[5]) {
                return true;
            }
        }
        return false;
    }

    public boolean touched(int x, int y, int z) {
        return map != null && touched.contains(BlockPos.asLong(x, y, z));
    }

    /** Goes up whenever a block of the map is changed or put back. */
    public int changes() {
        return changes;
    }

    /** The blocks of the map that are not what they were. */
    public LongSet touched() {
        return touched;
    }

    public void touch(int x, int y, int z, boolean now) {
        long at = BlockPos.asLong(x, y, z);
        if (map == null || !map.covers(x, y, z) || !(now ? touched.add(at) : touched.remove(at))) {
            return;
        }
        lately[changes++ % lately.length] = at;
        map.near(x, y, z, x, y, z, t -> {
            float[] p = map.corners;
            int i = t * 9;
            for (int k = 0; k < 3; k++) {
                float here = k == 0 ? x : k == 1 ? y : z;
                if (Math.min(p[i + k], Math.min(p[i + 3 + k], p[i + 6 + k])) > here + 1.1f
                        || Math.max(p[i + k], Math.max(p[i + 3 + k], p[i + 6 + k])) < here - 0.1f) {
                    return;
                }
            }
            int c = whole.chunk(map, t);
            stale.set(c);
            versions[c]++;
        });
    }

    int pieces() {
        return versions.length;
    }

    /** Goes up whenever the shape of this box changes. */
    int version(int piece) {
        return versions[piece];
    }

    /** The faces of one box where they are in the world, or null when it is empty. */
    ShapeRefC shape(int piece) {
        if (stale.get(piece)) {
            stale.clear(piece);
            FloatArrayList out = new FloatArrayList();
            for (int t : whole.faces[piece]) {
                cut(t, out);
            }
            shapes[piece] = out.isEmpty() ? null : shape(out.elements(), out.size());
        }
        return shapes[piece];
    }

    /** A face without the blocks that have been dug out of it. */
    private void cut(int t, FloatArrayList out) {
        float[] p = map.corners;
        int i = t * 9;
        int[] low = new int[3], high = new int[3];
        float[] face = new float[9];
        System.arraycopy(p, i, face, 0, 9);
        for (int k = 0; k < 3; k++) {
            low[k] = (int) Math.floor(Math.min(p[i + k], Math.min(p[i + 3 + k], p[i + 6 + k])));
            high[k] = (int) Math.floor(Math.max(p[i + k], Math.max(p[i + 3 + k], p[i + 6 + k])));
        }
        boolean any = false;
        for (int y = low[1]; y <= high[1] && !any; y++) {
            for (int z = low[2]; z <= high[2] && !any; z++) {
                for (int x = low[0]; x <= high[0] && !any; x++) {
                    any = dug(x, y, z);
                }
            }
        }
        if (!any) {
            out.addElements(out.size(), face, 0, 9);
            return;
        }
        for (int y = low[1]; y <= high[1]; y++) {
            float[] layer = Faces.between(face, 1, y, y + 1);
            for (int z = low[2]; z <= high[2] && layer.length >= 9; z++) {
                float[] row = Faces.between(layer, 2, z, z + 1);
                for (int x = low[0]; x <= high[0] && row.length >= 9; x++) {
                    if (dug(x, y, z)) {
                        continue;
                    }
                    float[] bit = Faces.between(row, 0, x, x + 1);
                    for (int k = 6; k + 2 < bit.length; k += 3) {
                        corner(out, bit, 0, 0, 0, 0);
                        corner(out, bit, k - 3, 0, 0, 0);
                        corner(out, bit, k, 0, 0, 0);
                    }
                }
            }
        }
    }

    /** Whether a block of the map's is gone from here and took what hung in it along. */
    private boolean dug(int x, int y, int z) {
        return touched(x, y, z) && map.block(x, y, z) != null;
    }

    private static ShapeRefC shape(float[] corners, int count) {
        FloatBuffer all = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        all.put(corners, 0, count).flip();
        try (MeshShapeSettings settings = new MeshShapeSettings(all)) {
            ShapeResult result = settings.create();
            // Only slivers were left.
            return result.hasError() ? null : result.get();
        }
    }

    // ------------------------------------------------------------------ lines

    /** Whether a line straight down could meet anything that is no box. */
    public boolean mayHold(double x, double low, double high, double z) {
        if (map != null) {
            return true;
        }
        int sx = (int) Math.floor(x) >> 4, sz = (int) Math.floor(z) >> 4;
        for (int y = (int) Math.floor(low) >> 4; y <= (int) Math.floor(high) >> 4; y++) {
            if (version(sx, y, sz, true) != 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * The first thing here a line meets, or null.
     *
     * @param blocks whether Halo blocks count, or only what is not one
     */
    public Meeting meet(Vec3 from, Vec3 to, boolean blocks) {
        Meeting first = null;
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        if (map != null && map.triangles > 0) {
            double[] how = new double[1];
            MapGround.Sieve there = touched.isEmpty() ? null
                    : (t, s) -> !dug((int) Math.floor(from.x + dx * s), (int) Math.floor(from.y + dy * s), (int) Math.floor(from.z + dz * s));
            int t = map.meet(from.x, from.y, from.z, dx, dy, dz, false, there, how);
            if (t >= 0) {
                double way = map.normals[t * 3] * dx + map.normals[t * 3 + 1] * dy + map.normals[t * 3 + 2] * dz > 0 ? -1 : 1;
                Vec3 at = from.add(dx * how[0], dy * how[0], dz * how[0]);
                first = new Meeting(how[0], at, new Vec3(map.normals[t * 3] * way, map.normals[t * 3 + 1] * way, map.normals[t * 3 + 2] * way),
                        map.material(t), BlockPos.containing(at));
            }
        }
        if (!blocks) {
            return first;
        }
        Meeting block = BlockGetter.traverseBlocks(from, first == null ? to : first.at, this, (terrain, pos) -> {
            BlockState state = level.getBlockState(pos);
            return state.getBlock() instanceof HaloBlock b ? meet(b, HaloBlock.form(state), pos, from, to) : null;
        }, terrain -> null);
        return block != null && (first == null || block.share < first.share) ? block : first;
    }

    /** Where a line first meets the faces of one Halo block, or null. */
    public static Meeting meet(HaloBlock block, Form form, BlockPos pos, Vec3 from, Vec3 to) {
        double x = from.x - pos.getX(), y = from.y - pos.getY(), z = from.z - pos.getZ();
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        double best = 2.0;
        Form.Face struck = null;
        for (Form.Face f : form.faces) {
            double toward = f.nx * dx + f.ny * dy + f.nz * dz;
            if (toward > -1.0e-12) {
                continue;
            }
            float[] c = f.corners;
            double s = (f.nx * (c[0] - x) + f.ny * (c[1] - y) + f.nz * (c[2] - z)) / toward;
            if (s < 0 || s > 1 || s >= best) {
                continue;
            }
            double px = x + dx * s, py = y + dy * s, pz = z + dz * s;
            boolean in = true;
            for (int i = 0; i < c.length && in; i += 3) {
                int j = (i + 3) % c.length;
                double ex = c[j] - c[i], ey = c[j + 1] - c[i + 1], ez = c[j + 2] - c[i + 2];
                double qx = px - c[i], qy = py - c[i + 1], qz = pz - c[i + 2];
                in = f.nx * (ey * qz - ez * qy) + f.ny * (ez * qx - ex * qz) + f.nz * (ex * qy - ey * qx) >= -1.0e-5;
            }
            if (in) {
                best = s;
                struck = f;
            }
        }
        return struck == null ? null : new Meeting(best, from.add(dx * best, dy * best, dz * best), new Vec3(struck.nx, struck.ny, struck.nz),
                block.material, pos.immutable());
    }

}
