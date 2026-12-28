package dev.halo3mc.physics.jolt;

import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeResult;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Streams live Minecraft terrain into {@link HaloJoltWorld} as 3D greedy-meshed static
 * Jolt boxes inside {@code 8x8x8} micro-cells around active Halo bodies, and evicts stale cells.
 *
 * <p>A flat 8x8 ground plane merges into a <b>single</b> Jolt box instead of 64 individual
 * cubes — keeping broadphase overhead tiny and eliminating internal block-seam catches under
 * rolling Warthog wheels.</p>
 */
public final class HaloJoltChunkBridge {
    public static final int CELL_SIZE = 8;
    private static final int STALE_TICKS = 60;
    /**
     * Block edits arrive through {@link #invalidateBlock}; this slow sweep only catches writes that
     * bypass {@code Level.setBlock}. Each cell gets its own phase so they never re-scan together.
     */
    private static final int SWEEP_INTERVAL_TICKS = 200;

    /** Minimal voxel solidity oracle so greedy meshing is 100% testable without booting Minecraft. */
    @FunctionalInterface
    public interface BlockSolidity {
        boolean isSolid(int bx, int by, int bz);

        /**
         * Optional partial-block collision top height in {@code [0..1]} (default {@code 1.0f}
         * when {@link #isSolid} is true, {@code 0.0f} otherwise). Allows real Minecraft half-slabs
         * and stairs to generate accurate half-height Jolt geometry instead of 1-block brick walls.
         */
        default float solidHeight(int bx, int by, int bz) {
            return isSolid(bx, by, bz) ? 1.0f : 0.0f;
        }

        /** Both at once: how high it is, with {@link DriveSurface#NATURAL} added for ground nobody built. */
        default float both(int bx, int by, int bz) {
            float h = solidHeight(bx, by, bz);
            return h > 0 && isNatural(bx, by, bz) ? h + DriveSurface.NATURAL : h;
        }

        /** Whether it is ground nobody built: a vehicle gets up higher ledges of that. */
        default boolean isNatural(int bx, int by, int bz) {
            return true;
        }
    }

    public record GreedyBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public double centerX() { return 0.5 * (minX + maxX); }
        public double centerY() { return 0.5 * (minY + maxY); }
        public double centerZ() { return 0.5 * (minZ + maxZ); }
        public float halfX() { return 0.5f * (maxX - minX); }
        public float halfY() { return 0.5f * (maxY - minY); }
        public float halfZ() { return 0.5f * (maxZ - minZ); }
    }

    private static final class CellEntry {
        final int cx, cy, cz;
        final List<Integer> bodyIds = new ArrayList<>();
        long lastTouchedTick;
        long nextSweepTick;
        int fingerprint;
        /** How much of each block is solid, from the bottom, as {@link DriveSurface.Blocks} wants it. */
        final float[] tops = new float[CELL_SIZE * CELL_SIZE * CELL_SIZE];

        CellEntry(int cx, int cy, int cz) {
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
        }
    }

    private final HaloJoltWorld world;
    private final Long2ObjectOpenHashMap<CellEntry> cells = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet dirtyCells = new LongOpenHashSet();

    public HaloJoltChunkBridge(HaloJoltWorld world) {
        this.world = world;
    }

    public int loadedCellCount() {
        return cells.size();
    }

    public int totalStaticBoxCount() {
        int n = 0;
        for (CellEntry e : cells.values()) {
            n += e.bodyIds.size();
        }
        return n;
    }

    /**
     * A block changed: every loaded cell whose geometry can depend on it is rebuilt on its next use.
     * Slopes look {@link Samples#PAD_XZ} blocks sideways and {@link Samples#PAD_Y} up and down,
     * so an edit next to a border also belongs to the neighbour.
     */
    public void invalidateBlock(int bx, int by, int bz) {
        if (cells.isEmpty()) return;
        int x1 = Math.floorDiv(bx + Samples.PAD_XZ, CELL_SIZE);
        int y1 = Math.floorDiv(by + Samples.PAD_Y, CELL_SIZE);
        int z1 = Math.floorDiv(bz + Samples.PAD_XZ, CELL_SIZE);
        for (int cx = Math.floorDiv(bx - Samples.PAD_XZ, CELL_SIZE); cx <= x1; cx++) {
            for (int cy = Math.floorDiv(by - Samples.PAD_Y, CELL_SIZE); cy <= y1; cy++) {
                for (int cz = Math.floorDiv(bz - Samples.PAD_XZ, CELL_SIZE); cz <= z1; cz++) {
                    long key = packCell(cx, cy, cz);
                    if (cells.containsKey(key)) dirtyCells.add(key);
                }
            }
        }
    }

    /**
     * One cell's block heights plus the border its ramps look at, read from the world exactly once.
     * Meshing used to ask the world for the same block about nine times.
     */
    private static final class Samples implements BlockSolidity, DriveSurface.Blocks {
        static final int PAD_XZ = 2;
        static final int PAD_Y = 6;
        private static final int NX = CELL_SIZE + 2 * PAD_XZ;
        private static final int NY = CELL_SIZE + 2 * PAD_Y;

        private final float[] heights = new float[NX * NY * NX];
        private int ox, oy, oz;

        void read(BlockSolidity world, int cx, int cy, int cz) {
            ox = cx * CELL_SIZE - PAD_XZ;
            oy = cy * CELL_SIZE - PAD_Y;
            oz = cz * CELL_SIZE - PAD_XZ;
            int i = 0;
            for (int y = 0; y < NY; y++) {
                for (int z = 0; z < NX; z++) {
                    for (int x = 0; x < NX; x++) {
                        heights[i++] = world.both(ox + x, oy + y, oz + z);
                    }
                }
            }
        }

        @Override
        public float solidHeight(int bx, int by, int bz) {
            return DriveSurface.solid(at(bx, by, bz));
        }

        @Override
        public float at(int bx, int by, int bz) {
            // Nothing is known beyond; whatever is there goes on as it is at the edge.
            int y = Math.clamp(by - oy, 0, NY - 1);
            return heights[(y * NX + (bz - oz)) * NX + (bx - ox)];
        }

        @Override
        public boolean isSolid(int bx, int by, int bz) {
            return solidHeight(bx, by, bz) > 0.60f;
        }

        int fingerprint() {
            int h = 0x811c9dc5;
            for (float height : heights) {
                h = (h ^ Float.floatToRawIntBits(height)) * 0x01000193;
            }
            return h;
        }
    }

    private final Samples samples = new Samples();

    /**
     * Height of the first standable surface in a column, looking down from {@code top} no further
     * than {@code bottom}. NaN when there is none, or when {@code top} is already inside something
     * solid. Only knows terrain that {@link #ensureRegion} has read.
     */
    public double surface(int x, int z, double top, double bottom) {
        int y = (int) Math.floor(top);
        CellEntry cell = null;
        int loaded = Integer.MIN_VALUE;
        for (; y >= bottom - 1; y--) {
            int cy = Math.floorDiv(y, CELL_SIZE);
            if (cy != loaded) {
                loaded = cy;
                cell = cells.get(packCell(Math.floorDiv(x, CELL_SIZE), cy, Math.floorDiv(z, CELL_SIZE)));
            }
            float solid = cell == null ? 0 : DriveSurface.solid(cell.tops[(Math.floorMod(y, CELL_SIZE) * CELL_SIZE
                    + Math.floorMod(z, CELL_SIZE)) * CELL_SIZE + Math.floorMod(x, CELL_SIZE)]);
            if (solid <= 0) continue;
            double height = y + solid;
            return height > top || height < bottom ? Double.NaN : height;
        }
        return Double.NaN;
    }

    private final DriveSurface slope = new DriveSurface();
    private CellEntry lastCell;
    private long lastKey = Long.MIN_VALUE;

    /** What was read of a block, for {@link DriveSurface}. */
    private float read(int x, int y, int z) {
        long key = packCell(x >> 3, y >> 3, z >> 3);
        if (key != lastKey) {
            lastKey = key;
            lastCell = cells.get(key);
        }
        return lastCell == null ? 0 : lastCell.tops[((y & 7) * CELL_SIZE + (z & 7)) * CELL_SIZE + (x & 7)];
    }

    /**
     * The slope a tyre feels at a place, looking down from {@code top} no further than {@code bottom}; null when there is
     * nothing to stand on. Good until the next look.
     */
    public DriveSurface slope(double x, double z, double top, double bottom) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        double level = surface(bx, bz, top, bottom);
        if (Double.isNaN(level)) return null;
        lastKey = Long.MIN_VALUE;
        slope.over(this::read, x, z, bx, bz, (float) level);
        return slope;
    }

    /** Ensure every 8x8x8 cell overlapping [min..max] is loaded and fresh in Jolt. */
    public void ensureRegion(BlockSolidity solidity, long tick,
                             int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        int cMinX = Math.floorDiv(minX, CELL_SIZE);
        int cMinY = Math.floorDiv(minY, CELL_SIZE);
        int cMinZ = Math.floorDiv(minZ, CELL_SIZE);
        int cMaxX = Math.floorDiv(maxX, CELL_SIZE);
        int cMaxY = Math.floorDiv(maxY, CELL_SIZE);
        int cMaxZ = Math.floorDiv(maxZ, CELL_SIZE);

        for (int cx = cMinX; cx <= cMaxX; cx++) {
            for (int cy = cMinY; cy <= cMaxY; cy++) {
                for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                    long key = packCell(cx, cy, cz);
                    CellEntry existing = cells.get(key);
                    boolean edited = existing != null && dirtyCells.remove(key);
                    if (existing != null) {
                        existing.lastTouchedTick = tick;
                        if (!edited && tick < existing.nextSweepTick) continue;
                    }
                    samples.read(solidity, cx, cy, cz);
                    int fp = samples.fingerprint();
                    if (existing != null) {
                        existing.nextSweepTick = tick + SWEEP_INTERVAL_TICKS;
                        if (existing.fingerprint == fp) continue;
                    }
                    rebuildCell(key, cx, cy, cz, samples, fp, tick);
                    if (existing != null) {
                        // Parked vehicles and settled ragdolls sleep; wake them for their new ground.
                        world.wakeBodiesNear(cx * CELL_SIZE - 1.0, cy * CELL_SIZE - 1.0, cz * CELL_SIZE - 1.0,
                                (cx + 1) * CELL_SIZE + 1.0, (cy + 1) * CELL_SIZE + 1.0, (cz + 1) * CELL_SIZE + 1.0);
                    }
                }
            }
        }
    }

    /** Remove static cells that haven't been near any active Halo body for {@link #STALE_TICKS}. */
    public void pruneStale(long currentTick) {
        Iterator<Map.Entry<Long, CellEntry>> it = cells.entrySet().iterator();
        while (it.hasNext()) {
            CellEntry entry = it.next().getValue();
            if (currentTick - entry.lastTouchedTick > STALE_TICKS) {
                for (int id : entry.bodyIds) {
                    world.removeAndDestroyBody(id);
                }
                dirtyCells.remove(packCell(entry.cx, entry.cy, entry.cz));
                it.remove();
            }
        }
    }

    public void clearAll() {
        for (CellEntry entry : cells.values()) {
            for (int id : entry.bodyIds) {
                world.removeAndDestroyBody(id);
            }
        }
        cells.clear();
        dirtyCells.clear();
    }

    /**
     * 3D greedy mesher over one 8x8x8 cell: merges contiguous solid voxels along X, then Z,
     * then Y into minimal non-overlapping axis-aligned boxes.
     */
    public static List<GreedyBox> greedyMeshCell(BlockSolidity solidity, int cellX, int cellY, int cellZ) {
        int ox = cellX * CELL_SIZE;
        int oy = cellY * CELL_SIZE;
        int oz = cellZ * CELL_SIZE;
        boolean[][][] grid = new boolean[CELL_SIZE][CELL_SIZE][CELL_SIZE];
        boolean any = false;
        for (int y = 0; y < CELL_SIZE; y++) {
            for (int z = 0; z < CELL_SIZE; z++) {
                for (int x = 0; x < CELL_SIZE; x++) {
                    if (solidity.isSolid(ox + x, oy + y, oz + z)) {
                        grid[y][z][x] = true;
                        any = true;
                    }
                }
            }
        }
        if (!any) {
            return List.of();
        }
        boolean[][][] used = new boolean[CELL_SIZE][CELL_SIZE][CELL_SIZE];
        List<GreedyBox> boxes = new ArrayList<>();
        for (int y = 0; y < CELL_SIZE; y++) {
            for (int z = 0; z < CELL_SIZE; z++) {
                for (int x = 0; x < CELL_SIZE; x++) {
                    if (!grid[y][z][x] || used[y][z][x]) continue;
                    int xEnd = x + 1;
                    while (xEnd < CELL_SIZE && grid[y][z][xEnd] && !used[y][z][xEnd]) {
                        xEnd++;
                    }
                    int zEnd = z + 1;
                    outerZ:
                    while (zEnd < CELL_SIZE) {
                        for (int ix = x; ix < xEnd; ix++) {
                            if (!grid[y][zEnd][ix] || used[y][zEnd][ix]) break outerZ;
                        }
                        zEnd++;
                    }
                    int yEnd = y + 1;
                    outerY:
                    while (yEnd < CELL_SIZE) {
                        for (int iz = z; iz < zEnd; iz++) {
                            for (int ix = x; ix < xEnd; ix++) {
                                if (!grid[yEnd][iz][ix] || used[yEnd][iz][ix]) break outerY;
                            }
                        }
                        yEnd++;
                    }
                    for (int iy = y; iy < yEnd; iy++) {
                        for (int iz = z; iz < zEnd; iz++) {
                            for (int ix = x; ix < xEnd; ix++) {
                                used[iy][iz][ix] = true;
                            }
                        }
                    }
                    boxes.add(new GreedyBox(ox + x, oy + y, oz + z, ox + xEnd, oy + yEnd, oz + zEnd));
                }
            }
        }
        return boxes;
    }

    /** What vehicles meet of a level: no bushes, carpets or thin snow, slabs and stairs at half height. */
    public static BlockSolidity forLevel(Level level) {
        return new LevelBlocks(level);
    }

    private static final class LevelBlocks implements BlockSolidity {
        /** What each kind of block is like, as far as it has been asked for; NaN when not. */
        private static float[] known = new float[0];

        private final Level level;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private net.minecraft.world.level.chunk.LevelChunk chunk;
        private int cx = Integer.MIN_VALUE, cz;

        LevelBlocks(Level level) {
            this.level = level;
        }

        @Override
        public boolean isSolid(int bx, int by, int bz) {
            return solidHeight(bx, by, bz) > 0.60f;
        }

        @Override
        public float solidHeight(int bx, int by, int bz) {
            return DriveSurface.solid(both(bx, by, bz));
        }

        @Override
        public boolean isNatural(int bx, int by, int bz) {
            return both(bx, by, bz) >= DriveSurface.NATURAL;
        }

        @Override
        public float both(int bx, int by, int bz) {
            if (by < level.getMinY() || by > level.getMaxY()) return 0.0f;
            if (chunk == null || bx >> 4 != cx || bz >> 4 != cz) {
                cx = bx >> 4;
                cz = bz >> 4;
                chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return 0.0f;
            }
            var section = chunk.getSection(chunk.getSectionIndex(by));
            if (section.hasOnlyAir()) return 0.0f;
            BlockState state = section.getBlockState(bx & 15, by & 15, bz & 15);
            if (state.isAir()) return 0.0f;
            if (state.getBlock().hasDynamicShape() && !(state.getBlock() instanceof dev.halo3mc.arena.HaloBlock)) return look(state, cursor.set(bx, by, bz));
            int id = Block.getId(state);
            float[] all = known;
            if (id >= all.length) {
                all = java.util.Arrays.copyOf(all, Math.max(id + 1, Block.BLOCK_STATE_REGISTRY.size()));
                java.util.Arrays.fill(all, known.length, all.length, Float.NaN);
                known = all;
            }
            float is = all[id];
            if (Float.isNaN(is)) {
                is = all[id] = look(state, cursor.set(bx, by, bz));
            }
            return is;
        }

        private float look(BlockState state, BlockPos at) {
            float h = height(state, at);
            return h > 0 && natural(state) ? h + DriveSurface.NATURAL : h;
        }

        private float height(BlockState state, BlockPos at) {
            if (isVehicleCrushable(state)) return 0.0f;
            if (state.getBlock() instanceof dev.halo3mc.arena.HaloBlock) {
                // The others have faces of their own: see LevelPhysics.
                dev.halo3mc.arena.Form form = dev.halo3mc.arena.HaloBlock.form(state);
                return form.boxy ? form.deep[0] * 0.25f : 0.0f;
            }
            var shape = state.getCollisionShape(level, at);
            if (shape.isEmpty()) return 0.0f;
            double maxY = shape.max(net.minecraft.core.Direction.Axis.Y);
            if (maxY <= 0.32) return 0.0f; // carpets, thin snow layers, lily pads, flat trapdoors
            if (maxY <= 0.60) return 0.5f;
            // Stairs count as a half step so vehicles roll over them.
            return state.is(BlockTags.STAIRS) ? 0.55f : 1.0f;
        }

    }

    /** Ground nobody built. */
    public static boolean natural(BlockState state) {
        return state.is(BlockTags.SUBSTRATE_OVERWORLD) || state.is(BlockTags.SAND) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.TERRACOTTA) || state.is(BlockTags.SNOW)
                || state.is(BlockTags.ICE) || state.is(BlockTags.NYLIUM) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY)
                || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.END_STONE)
                || state.getBlock() instanceof dev.halo3mc.arena.HaloBlock b && b.wild;
    }

    /** True for foliage, snow layers, crops, fences, and leaves that heavy Halo vehicles smash through. */
    public static boolean isVehicleCrushable(BlockState state) {
        // Water counts as replaceable too, and breaking it leaves water: that went on for ever.
        if (state.isAir() || state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) return false;
        return state.is(BlockTags.LEAVES)
                || state.is(BlockTags.FLOWERS)
                || state.is(BlockTags.REPLACEABLE)
                || state.is(BlockTags.SAPLINGS)
                || state.is(BlockTags.FENCES)
                || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.WOOL_CARPETS)
                || state.is(BlockTags.RAILS)
                || state.is(BlockTags.BANNERS)
                || state.is(BlockTags.ALL_SIGNS)
                || state.is(Blocks.SNOW)
                || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN)
                || state.is(Blocks.LARGE_FERN)
                || state.is(Blocks.LILY_PAD)
                || state.is(Blocks.SUGAR_CANE)
                || state.is(Blocks.BAMBOO)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.COBWEB);
    }

    /** Whether a vehicle's body is in a block. */
    @FunctionalInterface
    public interface Inside {
        boolean at(double x, double y, double z);
    }

    /** What a moving vehicle breaks on its way: leaves, bushes, fences and the like, where its body is. */
    public int crush(Level level, double x, double y, double z, double reach, Inside body) {
        if (level.isClientSide()) return 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int broken = 0;
        for (int by = (int) Math.floor(y - reach * 0.5); by <= Math.floor(y + reach); by++) {
            for (int bz = (int) Math.floor(z - reach); bz <= Math.floor(z + reach); bz++) {
                for (int bx = (int) Math.floor(x - reach); bx <= Math.floor(x + reach); bx++) {
                    if (!body.at(bx + 0.5, by + 0.5, bz + 0.5)) continue;
                    BlockState state = level.getBlockState(pos.set(bx, by, bz));
                    if (state.isAir() || !isVehicleCrushable(state)) continue;
                    level.destroyBlock(pos, false);
                    invalidateBlock(bx, by, bz);
                    broken++;
                }
            }
        }
        return broken;
    }

    private void rebuildCell(long key, int cx, int cy, int cz, Samples samples, int fp, long tick) {
        CellEntry entry = cells.computeIfAbsent(key, k -> {
            CellEntry fresh = new CellEntry(cx, cy, cz);
            fresh.nextSweepTick = tick + SWEEP_INTERVAL_TICKS / 2 + Math.floorMod(Long.hashCode(k), SWEEP_INTERVAL_TICKS / 2);
            return fresh;
        });
        for (int id : entry.bodyIds) {
            world.removeAndDestroyBody(id);
        }
        entry.bodyIds.clear();
        int slot = 0;
        for (int y = 0; y < CELL_SIZE; y++) {
            for (int z = 0; z < CELL_SIZE; z++) {
                for (int x = 0; x < CELL_SIZE; x++) {
                    entry.tops[slot++] = samples.at(cx * CELL_SIZE + x, cy * CELL_SIZE + y, cz * CELL_SIZE + z);
                }
            }
        }
        lastKey = Long.MIN_VALUE;
        BlockSolidity rest = addSlopesForCell(entry, samples, cx, cy, cz);
        List<GreedyBox> boxes = greedyMeshCell(rest, cx, cy, cz);
        for (GreedyBox b : boxes) {
            int id = world.addStaticBox(
                    b.centerX(), b.centerY(), b.centerZ(),
                    b.halfX(), b.halfY(), b.halfZ(),
                    0.85f, 0.02f);
            entry.bodyIds.add(id);
        }
        addHalfSlabBoxesForCell(entry, rest, cx, cy, cz);
        entry.fingerprint = fp;
        entry.lastTouchedTick = tick;
    }

    /**
     * Greedy-merge half-height blocks (slabs, low stairs) along X/Z into accurate 0.5m-tall
     * static Jolt boxes so vehicles roll smoothly over Minecraft slab bridges and roads.
     */
    private void addHalfSlabBoxesForCell(CellEntry entry, BlockSolidity solidity, int cx, int cy, int cz) {
        int ox = cx * CELL_SIZE, oy = cy * CELL_SIZE, oz = cz * CELL_SIZE;
        for (int ly = 0; ly < CELL_SIZE; ly++) {
            int by = oy + ly;
            boolean[][] half = new boolean[CELL_SIZE][CELL_SIZE];
            boolean any = false;
            for (int lz = 0; lz < CELL_SIZE; lz++) {
                for (int lx = 0; lx < CELL_SIZE; lx++) {
                    float h = solidity.solidHeight(ox + lx, by, oz + lz);
                    if (h > 0.32f && h <= 0.60f) {
                        half[lz][lx] = true;
                        any = true;
                    }
                }
            }
            if (!any) continue;
            boolean[][] used = new boolean[CELL_SIZE][CELL_SIZE];
            for (int lz = 0; lz < CELL_SIZE; lz++) {
                for (int lx = 0; lx < CELL_SIZE; lx++) {
                    if (!half[lz][lx] || used[lz][lx]) continue;
                    int xEnd = lx + 1;
                    while (xEnd < CELL_SIZE && half[lz][xEnd] && !used[lz][xEnd]) xEnd++;
                    int zEnd = lz + 1;
                    outerZ:
                    while (zEnd < CELL_SIZE) {
                        for (int ix = lx; ix < xEnd; ix++) {
                            if (!half[zEnd][ix] || used[zEnd][ix]) break outerZ;
                        }
                        zEnd++;
                    }
                    for (int iz = lz; iz < zEnd; iz++) {
                        for (int ix = lx; ix < xEnd; ix++) used[iz][ix] = true;
                    }
                    double centerX = ox + 0.5 * (lx + xEnd);
                    double centerZ = oz + 0.5 * (lz + zEnd);
                    int id = world.addStaticBox(
                            centerX, by + 0.25, centerZ,
                            0.5f * (xEnd - lx), 0.25f, 0.5f * (zEnd - lz),
                            0.85f, 0.02f);
                    entry.bodyIds.add(id);
                }
            }
        }
    }

    /**
     * Where the ground is not level a vehicle's body meets the same smooth slope its tyres roll over, and none of the
     * corners that stick out of it; those would stop it dead on every hill.
     *
     * @return what is left to be boxes
     */
    private BlockSolidity addSlopesForCell(CellEntry entry, Samples blocks, int cx, int cy, int cz) {
        int ox = cx * CELL_SIZE, oy = cy * CELL_SIZE, oz = cz * CELL_SIZE;
        boolean[] gone = new boolean[CELL_SIZE * CELL_SIZE * CELL_SIZE];
        float[] corners = new float[4];
        List<float[]> faces = new ArrayList<>();
        for (int lz = 0; lz < CELL_SIZE; lz++) {
            for (int lx = 0; lx < CELL_SIZE; lx++) {
                int x = ox + lx, z = oz + lz;
                // A slope that starts higher up may still cut into the blocks of this cell.
                for (int y = oy; y < oy + CELL_SIZE + 3; y++) {
                    float own = blocks.solidHeight(x, y, z);
                    if (own <= 0 || blocks.solidHeight(x, y + 1, z) > 0) continue;
                    float top = y + own, least = top;
                    boolean level = true;
                    for (int i = 0; i < 4; i++) {
                        corners[i] = drive.corner(blocks, x + (i & 1), z + (i >> 1), x, z, top);
                        least = Math.min(least, corners[i]);
                        level &= Math.abs(corners[i] - top) < 0.02f;
                    }
                    if (level) continue;
                    if (y < oy + CELL_SIZE) {
                        faces.add(new float[] {lx, corners[0] - oy, lz, lx, corners[2] - oy, lz + 1, lx + 1, corners[1] - oy, lz});
                        faces.add(new float[] {lx + 1, corners[1] - oy, lz, lx, corners[2] - oy, lz + 1, lx + 1, corners[3] - oy, lz + 1});
                    }
                    for (int under = Math.min(y, oy + CELL_SIZE - 1); under >= oy && blocks.solidHeight(x, under, z) > 0
                            && under + blocks.solidHeight(x, under, z) > least + 0.02f; under--) {
                        gone[((under - oy) * CELL_SIZE + lz) * CELL_SIZE + lx] = true;
                    }
                }
            }
        }
        if (!faces.isEmpty()) {
            java.nio.FloatBuffer all = java.nio.ByteBuffer.allocateDirect(faces.size() * 36).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
            faces.forEach(all::put);
            all.flip();
            ShapeResult made = new com.github.stephengold.joltjni.MeshShapeSettings(all).create();
            if (!made.hasError()) {
                BodyCreationSettings body = new BodyCreationSettings(made.get(), new RVec3(ox, oy, oz), Quat.sIdentity(), EMotionType.Static,
                        HaloJoltWorld.LAYER_WORLD_STATIC);
                body.setFriction(0.85f);
                body.setRestitution(0.02f);
                entry.bodyIds.add(world.bodies().createAndAddBody(body, EActivation.DontActivate));
            }
        }
        return new BlockSolidity() {
            private boolean cut(int x, int y, int z) {
                int lx = x - ox, ly = y - oy, lz = z - oz;
                return lx >= 0 && ly >= 0 && lz >= 0 && lx < CELL_SIZE && ly < CELL_SIZE && lz < CELL_SIZE
                        && gone[(ly * CELL_SIZE + lz) * CELL_SIZE + lx];
            }

            @Override
            public boolean isSolid(int x, int y, int z) {
                return !cut(x, y, z) && blocks.isSolid(x, y, z);
            }

            @Override
            public float solidHeight(int x, int y, int z) {
                return cut(x, y, z) ? 0 : blocks.solidHeight(x, y, z);
            }
        };
    }

    private final DriveSurface drive = new DriveSurface();

    private static long packCell(int cx, int cy, int cz) {
        return (((long) cx & 0x3FFFFFL) << 42)
                | (((long) cz & 0x3FFFFFL) << 20)
                | ((long) cy & 0xFFFFFL);
    }
}
