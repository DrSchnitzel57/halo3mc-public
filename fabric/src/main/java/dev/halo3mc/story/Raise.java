package dev.halo3mc.story;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Builds something for the story where it is to stand, a little each tick, from a rule that says what belongs to every block. */
final class Raise {
    /** What belongs there, counted from the middle of it; null for whatever is there already. */
    interface Plan {
        BlockState at(int x, int y, int z);
    }

    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final long EACH_TICK = 6_000_000L;

    private final ServerLevel level;
    private final BlockPos middle, low, high;
    private final Plan plan;
    private final Rotation turn;
    private int next, asked;

    /** @param turned quarter turns, as {@link #way} counts them */
    Raise(ServerLevel level, BlockPos middle, int turned, BlockPos low, BlockPos high, Plan plan) {
        this.level = level;
        this.middle = middle;
        this.low = low;
        this.high = high;
        this.plan = plan;
        turn = Rotation.values()[turned & 3];
    }

    /** Where a place of it is in the world. Quarter turns go clockwise, seen from above. */
    static Vec3 way(Vec3 at, int turned) {
        return switch (turned & 3) {
            case 1 -> new Vec3(-at.z, at.y, at.x);
            case 2 -> new Vec3(-at.x, at.y, -at.z);
            case 3 -> new Vec3(at.z, at.y, -at.x);
            default -> at;
        };
    }

    /** Goes on with it. @return whether all of it stands */
    boolean done() {
        int wide = high.getX() - low.getX() + 1, deep = high.getZ() - low.getZ() + 1, tall = high.getY() - low.getY() + 1, all = wide * deep * tall;
        BlockPos a = middle.offset(new BlockPos(low.getX(), 0, low.getZ()).rotate(turn)), b = middle.offset(new BlockPos(high.getX(), 0, high.getZ()).rotate(turn));
        if (next < all) {
            int west = Math.min(a.getX(), b.getX()), north = Math.min(a.getZ(), b.getZ()), east = Math.max(a.getX(), b.getX()), south = Math.max(a.getZ(), b.getZ());
            boolean there = Scout.there(level, west, north, east, south);
            if (asked++ % 20 == 0) {
                // It may be longer than anybody sees.
                for (int x = west >> 4; x <= (east >> 4) + 2; x += 5) {
                    for (int z = north >> 4; z <= (south >> 4) + 2; z += 5) {
                        level.getChunkSource().addTicketWithRadius(Finale.KEEP, new net.minecraft.world.level.ChunkPos(x, z), 3);
                    }
                }
            }
            if (!there) {
                return false;
            }
        }
        long until = System.nanoTime() + EACH_TICK;
        for (; next < all && (next % 64 != 0 || System.nanoTime() < until); next++) {
            int x = low.getX() + next % wide, z = low.getZ() + next / wide % deep, y = low.getY() + next / (wide * deep);
            BlockState s = plan.at(x, y, z);
            if (s == null) {
                continue;
            }
            BlockPos at = middle.offset(new BlockPos(x, y, z).rotate(turn));
            BlockState put = s.rotate(turn);
            if (level.getBlockState(at) != put) {
                level.setBlock(at, put, QUIET);
            }
        }
        return next >= all;
    }
}
