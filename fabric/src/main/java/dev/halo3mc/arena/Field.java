package dev.halo3mc.arena;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A round piece of a world of Minecraft's own that a match is played on: its blocks as they were when it began, for whoever
 * has to know them away from the game's thread, and which of them have changed since.
 */
public final class Field {
    /** So far below the open ground nobody goes: caves are no part of it. */
    private static final double DEEP = 9.0;
    private static final Map<ServerLevel, Field> NOW = new WeakHashMap<>();

    /** What the lobby calls it. */
    public final String map;
    /** Its middle and how far it goes from there, in blocks. */
    public final int x, z, reach;
    /** The lowest ground there is on it. */
    public final int low;
    /** What stands on it; null until that is known. */
    public MapThings things;
    final LongOpenHashSet touched = new LongOpenHashSet();
    /** Goes up with every block that changes. */
    int version;

    /** Whether somebody built it: then all of it counts, cellars and roofs. */
    final boolean built;
    /** What is known of land so wide that nobody has all of it at once; null for land that is known block by block. */
    public final Chart chart;
    /** Below which players begin to fall on such land; it is there before the match is. */
    public final BlockPos gate;
    private final ServerLevel level;

    private final int firstX, firstZ, wide, bottom;
    private final LevelChunkSection[] sections;
    private final int tall;
    private final short[] heights;

    /** Land for a great many. It is made as people get there. */
    Field(ServerLevel level, String map, Chart chart, BlockPos gate) {
        this.level = level;
        this.gate = gate;
        this.map = map;
        this.chart = chart;
        built = false;
        x = chart.x;
        z = chart.z;
        reach = chart.reach;
        low = chart.sea;
        firstX = firstZ = wide = bottom = tall = 0;
        sections = new LevelChunkSection[0];
        heights = new short[0];
        things = MapThings.made("", java.util.List.of(), java.util.List.of(), java.util.List.of());
    }

    /** Everything on it has to be loaded. */
    Field(ServerLevel level, String map, int x, int z, int reach, boolean built) {
        this.level = level;
        gate = null;
        chart = null;
        this.map = map;
        this.built = built;
        this.x = x;
        this.z = z;
        this.reach = reach;
        firstX = x - reach >> 4;
        firstZ = z - reach >> 4;
        wide = Math.max((x + reach >> 4) - firstX, (z + reach >> 4) - firstZ) + 1;
        bottom = level.getMinY() >> 4;
        tall = level.getSectionsCount();
        sections = new LevelChunkSection[wide * wide * tall];
        heights = new short[wide * wide * 256];
        int least = Integer.MAX_VALUE;
        for (int cx = 0; cx < wide; cx++) {
            for (int cz = 0; cz < wide; cz++) {
                LevelChunk chunk = level.getChunk(firstX + cx, firstZ + cz);
                for (int y = 0; y < tall; y++) {
                    LevelChunkSection s = chunk.getSection(y);
                    sections[(cx * wide + cz) * tall + y] = s.hasOnlyAir() ? null : s.copy();
                }
                for (int i = 0; i < 256; i++) {
                    int h = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, i & 15, i >> 4) + 1; // the first free block
                    heights[(cx * wide + cz) * 256 + i] = (short) h;
                    least = Math.min(least, h);
                }
            }
        }
        low = least;
    }

    /** The one a level is being played on, or null. */
    public static Field of(ServerLevel level) {
        return NOW.isEmpty() ? null : NOW.get(level);
    }

    static void now(ServerLevel level, Field field) {
        if (field == null) {
            NOW.remove(level);
        } else {
            NOW.put(level, field);
        }
    }

    /** Whether it goes that far. */
    public boolean holds(double px, double pz) {
        return Math.hypot(px - x, pz - z) < reach - 2.0;
    }

    BlockState block(int bx, int by, int bz) {
        int cx = (bx >> 4) - firstX, cz = (bz >> 4) - firstZ, cy = (by >> 4) - bottom;
        if (cx < 0 || cz < 0 || cy < 0 || cx >= wide || cz >= wide || cy >= tall) {
            return Blocks.AIR.defaultBlockState();
        }
        LevelChunkSection s = sections[(cx * wide + cz) * tall + cy];
        return s == null ? Blocks.AIR.defaultBlockState() : s.getBlockState(bx & 15, by & 15, bz & 15);
    }

    /** How high the open ground is; trees are no ground, but their trunks are. */
    public int height(double px, double pz) {
        if (chart != null) {
            return level.getChunkSource().getChunkNow(Mth.floor(px) >> 4, Mth.floor(pz) >> 4) == null ? Math.max(chart.high(px, pz), chart.sea)
                    : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(px), Mth.floor(pz));
        }
        int bx = Mth.floor(px), bz = Mth.floor(pz), cx = (bx >> 4) - firstX, cz = (bz >> 4) - firstZ;
        return cx < 0 || cz < 0 || cx >= wide || cz >= wide ? low : heights[(cx * wide + cz) * 256 + (bz & 15) * 16 + (bx & 15)];
    }

    /** How uneven the ground about a place is, in blocks. */
    double slope(double px, double pz, double reach) {
        int least = Integer.MAX_VALUE, most = Integer.MIN_VALUE;
        for (int i = 0; i < 25; i++) {
            int h = height(px + (i % 5 - 2) * reach * 0.5, pz + (i / 5 - 2) * reach * 0.5);
            least = Math.min(least, h);
            most = Math.max(most, h);
        }
        return most - least;
    }

    /** Whether anybody would walk there: neither into caves nor over treetops, not through deep water and not into what hurts. */
    boolean good(BlockState floor, BlockState feet, BlockState head, double px, double py, double pz) {
        if (!built && (py < height(px, pz) - DEEP || floor.is(BlockTags.LEAVES)) || head.getFluidState().is(FluidTags.WATER)) {
            return false;
        }
        for (BlockState s : new BlockState[] {floor, feet}) {
            if (s.getFluidState().is(FluidTags.LAVA) || s.is(BlockTags.FIRE) || s.is(Blocks.CACTUS) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.SWEET_BERRY_BUSH)
                    || s.is(BlockTags.CAMPFIRES) || s.is(Blocks.COBWEB)) {
                return false;
            }
        }
        return true;
    }

    private static boolean solid(BlockState s) {
        return !s.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    /** Only what somebody walks on or into matters; leaves fall and grass grows all the time. */
    void touch(BlockPos pos, BlockState before, BlockState after) {
        if (chart == null && solid(before) != solid(after) && !before.is(BlockTags.LEAVES) && !after.is(BlockTags.LEAVES) && holds(pos.getX(), pos.getZ())) {
            touched.add(pos.asLong());
            version++;
        }
    }
}
