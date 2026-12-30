package dev.halo3mc.story;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The story builds nothing where somebody else has. */
public final class SiteGameTest {
    private static final String SCENE = "draft_void_gate";
    private static final int WIDE = 24;

    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void whatPlayersBuildStays(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos middle = BlockPos.containing(h.absoluteVec(new Vec3(0.0, 180.0, 0.0)));
        for (BlockPos at : BlockPos.betweenClosed(middle.offset(-WIDE, -3, -WIDE), middle.offset(WIDE, -1, WIDE))) {
            level.setBlock(at, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        }
        Vec3 anchor = Vec3.atBottomCenterOf(middle);
        Site first = Site.find(level, SCENE, anchor, 0.0f);
        h.assertTrue(first.free() && first.yaw() == 0.0f, Component.literal("open ground is taken as asked for: " + first));

        // Somebody's chest lies right where it would have stood.
        level.setBlock(middle.offset(0, 0, 14), Blocks.CHEST.defaultBlockState(), 2);
        Site second = Site.find(level, SCENE, anchor, 0.0f);
        h.assertTrue(second.free() && second.yaw() != 0.0f, Component.literal("it goes another way: " + second));

        for (int turn = 0; turn < 360; turn += 45) {
            Vec3 there = anchor.add(Vec3.directionFromRotation(0.0f, turn).scale(14.0));
            level.setBlock(BlockPos.containing(there), Blocks.TORCH.defaultBlockState(), 2);
        }
        Site third = Site.find(level, SCENE, anchor, 0.0f);
        h.assertTrue(!third.free(), Component.literal("nothing is built where there is no room: " + third));

        for (BlockPos at : BlockPos.betweenClosed(middle.offset(-WIDE, -3, -WIDE), middle.offset(WIDE, 1, WIDE))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
        }
        h.succeed();
    }
}
