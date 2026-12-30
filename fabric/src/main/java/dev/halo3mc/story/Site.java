package dev.halo3mc.story;

import dev.halo3mc.frontier.SitePiece;
import dev.halo3mc.physics.jolt.HaloJoltChunkBridge;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Where a scene of the story takes place, and whether it may change blocks there: only on ground nobody built on.
 *
 * @param yaw  which way the scene looks from its anchor
 * @param free whether blocks may be changed; if not, the scene goes without what it would have built
 */
record Site(float yaw, boolean free) {
    /** Blocks around what is built that have to be nobody's too. */
    private static final int MARGIN = 3;
    private static final float[] TURNS = {0, 45, -45, 90, -90, 135, -135, 180};

    /** What a scene builds: how far before the anchor, how far to every side, and how high. */
    private record Plot(int ahead, int around, int high) {
    }

    private static final Map<String, Plot> PLOTS = Map.of(
            "fob_drop", new Plot(24, 7, 6),
            "spire_meeting", new Plot(15, 2, 14),
            "cartographer_secret", new Plot(15, 2, 14),
            "vault_breach", new Plot(15, 5, 6),
            "citadel_two_scarabs", new Plot(36, 13, 15),
            "draft_void_gate", new Plot(14, 3, 6));

    /** The way it was asked for if that is free, or else the nearest that is. */
    static Site find(ServerLevel level, String scene, Vec3 anchor, float yaw) {
        Plot plot = PLOTS.get(scene);
        if (plot == null) {
            return new Site(yaw, true);
        }
        for (float turn : TURNS) {
            Vec3 middle = anchor.add(Vec3.directionFromRotation(0.0f, yaw + turn).scale(plot.ahead));
            if (nobodys(level, BlockPos.containing(middle), plot.around + MARGIN, plot.high)) {
                return new Site(yaw + turn, true);
            }
        }
        return new Site(yaw, false);
    }

    /** Whether everything from the floor up is as the world made it. Unknown blocks count as built. */
    static boolean nobodys(ServerLevel level, BlockPos middle, int around, int high) {
        if (!level.hasChunksAt(middle.getX() - around, middle.getZ() - around, middle.getX() + around, middle.getZ() + around)) {
            return false;
        }
        int floor = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, middle.getX(), middle.getZ()) - 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = -around; x <= around; x++) {
            for (int z = -around; z <= around; z++) {
                for (int y = floor - 1; y <= floor + high; y++) {
                    BlockState state = level.getBlockState(at.set(middle.getX() + x, y, middle.getZ() + z));
                    if (state.hasBlockEntity() || !wild(state)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean wild(BlockState state) {
        return state.isAir() || state.liquid() || HaloJoltChunkBridge.natural(state) || SitePiece.grown(state) && !put(state);
    }

    /** Things without a body that somebody put there, which would pass for a plant. */
    private static boolean put(BlockState state) {
        return state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH) || state.is(Blocks.REDSTONE_WIRE) || state.is(Blocks.LEVER)
                || state.is(BlockTags.RAILS) || state.is(BlockTags.CROPS) || state.is(BlockTags.BUTTONS) || state.is(BlockTags.PRESSURE_PLATES)
                || state.is(BlockTags.WOOL_CARPETS) || state.is(BlockTags.PORTALS);
    }
}
