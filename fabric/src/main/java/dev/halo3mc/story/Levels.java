package dev.halo3mc.story;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Evens the ground out for something that has to stand on it: flat in the middle, and then back into the land as it is. A few milliseconds a tick. */
final class Levels {
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final long EACH_TICK = 5_000_000L;
    private final ServerLevel level;
    private final Vec3 middle;
    private final double flat, blend;
    private final int reach;
    private int next;

    /** @param middle how high it is to be, and where; @param flat how far it is even; @param blend over how much more it goes back to what was there */
    Levels(ServerLevel level, Vec3 middle, double flat, double blend) {
        this.level = level;
        this.middle = middle;
        this.flat = flat;
        this.blend = blend;
        reach = Mth.ceil(flat + blend);
    }

    /** Goes on with it. @return whether all of it is done */
    boolean done() {
        int wide = reach * 2 + 1, mx = Mth.floor(middle.x), mz = Mth.floor(middle.z), my = Mth.floor(middle.y);
        if (next < wide * wide && !Scout.there(level, mx - reach, mz - reach, mx + reach, mz + reach)) {
            return false;
        }
        long until = System.nanoTime() + EACH_TICK;
        double rough = Math.min(0.8, blend * 0.08);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (; next < wide * wide && System.nanoTime() < until; next++) {
            int x = mx - reach + next % wide, z = mz - reach + next / wide;
            double far = Math.hypot(x - mx, z - mz) + (Mth.sin(x * 0.9f) + Mth.cos(z * 1.1f)) * rough;
            if (far > flat + blend || Site.made(level, x, z)) {
                continue;
            }
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, y = top;
            while (y > level.getMinY() && dev.halo3mc.frontier.SitePiece.grown(level.getBlockState(at.set(x, y, z)))) {
                y--;
            }
            BlockState floor = level.getBlockState(at);
            boolean wet = !floor.getFluidState().isEmpty();
            if (wet) {
                floor = Blocks.GRASS_BLOCK.defaultBlockState();
            }
            BlockState under = level.getBlockState(at.below());
            under = under.isAir() || !under.getFluidState().isEmpty() || under.is(Blocks.GRASS_BLOCK) ? Blocks.DIRT.defaultBlockState() : under;
            double share = Math.clamp((far - flat) / blend, 0.0, 1.0);
            share = share * share * (3.0 - 2.0 * share);
            int to = (int) Math.round(Mth.lerp(share, my - 1, y));
            if (to == y && !wet) {
                if (share < 0.6) {
                    clear(at, x, z, y + 1, top);
                }
                continue;
            }
            for (int up = Math.min(y, to) - (wet ? 6 : 0); up < to; up++) {
                level.setBlock(at.set(x, up, z), under, QUIET);
            }
            level.setBlock(at.set(x, to, z), floor, QUIET);
            clear(at, x, z, to + 1, Math.max(top, y));
        }
        return next >= wide * wide;
    }

    private void clear(BlockPos.MutableBlockPos at, int x, int z, int from, int to) {
        for (int up = to; up >= from; up--) {
            if (!level.getBlockState(at.set(x, up, z)).isAir()) {
                level.setBlock(at, Blocks.AIR.defaultBlockState(), QUIET);
            }
        }
    }
}
