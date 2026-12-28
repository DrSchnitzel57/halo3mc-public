package dev.halo3mc.scarab;

import dev.halo3mc.HaloDestruction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** The world as a Scarab feels it: what holds a foot up, what a foot flattens, and the hole it lands in. */
final class ScarabGround {
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;
    /** Half the hull's width and length, blocks. */
    private static final double WIDE = 9.0, LONG = 22.0;

    private ScarabGround() {
    }

    /** Its feet go no deeper into water than that: where it is deeper it wades on as if there were ground, and its deck stays dry. */
    private static final double WADES = 8.0;

    /** Height of what carries it: trees and plants give way, and water does down to where it can wade. */
    static double height(ServerLevel level, double x, double z) {
        double solid = solid(level, x, z);
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (Double.isNaN(solid)) {
            return solid;
        }
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) - 1;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(bx, top, bz);
        if (top + 1 - WADES <= solid) {
            return solid;
        }
        // Plants and thin ice can sit above the water surface. Stop at the first load-bearing floor.
        while (pos.getY() + 1 - WADES > solid) {
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty() || state.is(BlockTags.ICE)) {
                return pos.getY() + 1 - WADES;
            }
            if (!crumples(state)) {
                break;
            }
            pos.move(0, -1, 0);
        }
        return solid;
    }

    private static double solid(ServerLevel level, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) == null) {
            return Double.NaN;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(bx,
                level.getHeight(Heightmap.Types.OCEAN_FLOOR, bx, bz) - 1, bz);
        for (int i = 0; i < 48 && at.getY() > level.getMinY(); i++) {
            BlockState state = level.getBlockState(at);
            if (!crumples(state)) {
                var shape = state.getCollisionShape(level, at);
                if (!shape.isEmpty()) {
                    return at.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                }
            }
            at.move(0, -1, 0);
        }
        return at.getY() + 1;
    }

    /** Height a sole comes to rest at: the highest thing under it. */
    static double footing(ServerLevel level, double x, double z, double otherwise) {
        double top = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 5; i++) {
            double h = height(level, x + (i == 1 ? 1.3 : i == 2 ? -1.3 : 0), z + (i == 3 ? 1.3 : i == 4 ? -1.3 : 0));
            if (!Double.isNaN(h)) {
                top = Math.max(top, h);
            }
        }
        return top == Double.NEGATIVE_INFINITY ? otherwise : top;
    }

    private static boolean crumples(BlockState state) {
        return state.is(BlockTags.SMALL_FLOWERS) || state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)
                || state.is(BlockTags.ICE) || state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK)
                || state.is(Blocks.MELON) || state.is(Blocks.PUMPKIN) || state.is(Blocks.CARVED_PUMPKIN)
                || state.is(Blocks.LILY_PAD) || state.is(Blocks.RED_MUSHROOM_BLOCK) || state.is(Blocks.BROWN_MUSHROOM_BLOCK)
                || state.is(Blocks.MUSHROOM_STEM) || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.canBeReplaced()
                || state.is(BlockTags.WOOL) || state.is(Blocks.BAMBOO)
                || state.is(Blocks.MANGROVE_ROOTS)
                || state.is(Blocks.CACTUS);
    }

    /** Breaks whatever cannot carry a Scarab inside a box; {@code most} bounds the work of one tick. */
    static int crush(ServerLevel level, HaloScarab scarab, Vec3 middle, double radius, double up, int most) {
        if (!HaloDestruction.allowed(level, scarab)) {
            return 0;
        }
        int broken = 0;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(middle.x - radius, middle.y, middle.z - radius),
                BlockPos.containing(middle.x + radius, middle.y + up, middle.z + radius))) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || !state.getFluidState().isEmpty() || !crumples(state) && !HaloDestruction.isSoft(level, pos, state)) {
                continue;
            }
            if (dev.halo3mc.combat.Litter.smash(level, pos.immutable(), state, scarab) && ++broken >= most) {
                break;
            }
        }
        return broken;
    }

    /**
     * The hole a Scarab makes when it comes down: the hull digs in and the rim is left at a slope. What was
     * there is thrown out over the edge.
     *
     * @return how many blocks went
     */
    static int crater(ServerLevel level, HaloScarab scarab, Vec3 centre, float yaw) {
        // Halo's own places are only a skin of ground with nothing below: a hole there goes through to the void.
        if (!HaloDestruction.allowed(level, scarab) || dev.halo3mc.arena.Terrain.mapOf(level) != null) {
            return 0;
        }
        boolean full = dev.halo3mc.HaloSettings.isFullDestruction();
        double a = Math.toRadians(180.0 - yaw);
        double cos = Math.cos(a), sin = Math.sin(a);
        int reach = 34;
        int gone = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        var random = level.getRandom();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int bx = (int) Math.floor(centre.x) + dx, bz = (int) Math.floor(centre.z) + dz;
                if (level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) == null) {
                    continue;
                }
                // Distance outside the hull's own outline, in the hull's directions.
                double side = Math.abs(dx * cos - dz * sin), along = Math.abs(dx * sin + dz * cos);
                // A rounded trough with a ragged edge, not a box.
                double ragged = 1.0 + 0.09 * Math.sin(bx * 0.61 + bz * 0.23) + 0.07 * Math.sin(bz * 0.83 - bx * 0.37);
                double round = Math.pow(Math.pow(side / WIDE, 3) + Math.pow(along / (LONG * 0.8), 3), 1.0 / 3.0) * ragged;
                double out = Math.max(0.0, round - 1.0) * WIDE;
                double floor = centre.y - 2.8 + out * 1.2 + Math.pow(Math.min(1.0, round), 3) * 1.9 + random.nextDouble() * 0.6;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
                for (int y = top - 1; y >= floor && y >= level.getMinY(); y--) {
                    BlockState state = level.getBlockState(at.set(bx, y, bz));
                    if (state.isAir() || HaloDestruction.isIndestructible(level, at, state)
                            || !full && !crumples(state) && !HaloDestruction.isSoft(level, at, state)) {
                        continue;
                    }
                    if (level.setBlock(at, y < centre.y && !state.getFluidState().isEmpty()
                            ? state.getFluidState().createLegacyBlock() : Blocks.AIR.defaultBlockState(), QUIET)) {
                        gone++;
                    }
                }
            }
        }
        return gone;
    }
}
