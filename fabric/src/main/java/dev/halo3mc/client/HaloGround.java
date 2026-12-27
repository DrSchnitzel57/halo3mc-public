package dev.halo3mc.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Finds the ground under a point, for feet and wheels. */
public final class HaloGround {
    private HaloGround() {
    }

    /**
     * The highest surface under a point.
     *
     * @param depth how far down to look
     * @return its height, or negative infinity when there is none that near
     */
    public static double under(Level level, double x, double y, double z, double depth) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        double low = y - depth;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int by = Mth.floor(y); by >= Mth.floor(low) - 1; by--) {
            BlockState state = level.getBlockState(pos.set(bx, by, bz));
            if (state.isAir()) {
                continue;
            }
            VoxelShape shape = state.getCollisionShape(level, pos);
            if (shape.isEmpty()) {
                continue;
            }
            double top = by + shape.max(Direction.Axis.Y, x - bx, z - bz);
            if (top <= y && top >= low) {
                return top;
            }
        }
        return Double.NEGATIVE_INFINITY;
    }
}
