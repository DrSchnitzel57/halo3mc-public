package dev.halo3mc.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;

/** Keeps the chunks around a test ticking: whoever walks over the edge of its own would stand still for ever. */
public final class Awake {
    private Awake() {
    }

    public static void around(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(new BlockPos(4, 0, 4));
        int cx = SectionPos.blockToSectionCoord(at.getX());
        int cz = SectionPos.blockToSectionCoord(at.getZ());
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                helper.getLevel().setChunkForced(cx + x, cz + z, true); // the world is thrown away afterwards
            }
        }
    }
}
