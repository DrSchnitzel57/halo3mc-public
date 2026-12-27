package dev.halo3mc;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Whether somebody can be set down at a place in an ordinary world. */
public final class SafeGround {
    private SafeGround() {
    }

    /** The first of these places that is good, or null. */
    public static BlockPos first(List<BlockPos> places, Predicate<BlockPos> good) {
        return places.stream().filter(good).findFirst().orElse(null);
    }

    /** Firm, dry ground with room for somebody over it, in a chunk that is there. */
    public static boolean stands(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos.below()) || !level.isInWorldBounds(pos.above()) || !level.getWorldBorder().isWithinBounds(pos)
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return false;
        }
        BlockState below = level.getBlockState(pos.below());
        return below.getFluidState().isEmpty() && below.isFaceSturdy(level, pos.below(), Direction.UP) && !EntityTypes.PLAYER.isBlockDangerous(below)
                && !below.is(Blocks.MAGMA_BLOCK) && level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir();
    }

    /** The same, with nobody in the way. */
    public static boolean free(ServerLevel level, BlockPos pos, Player player) {
        if (!stands(level, pos)) {
            return false;
        }
        Vec3 feet = Vec3.atBottomCenterOf(pos);
        var box = player == null ? EntityTypes.PLAYER.getDimensions().makeBoundingBox(feet)
                : player.getDimensions(Pose.STANDING).makeBoundingBox(feet).minmax(player.getBoundingBox().move(feet.subtract(player.position())));
        return level.getWorldBorder().isWithinBounds(box) && level.noCollision(player, box)
                && level.getEntities(player, box, e -> e.isAlive() && !e.isSpectator() && (e instanceof LivingEntity || e.isPickable())).isEmpty();
    }
}
