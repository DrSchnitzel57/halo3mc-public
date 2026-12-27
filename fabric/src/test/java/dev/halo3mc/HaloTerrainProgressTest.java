package dev.halo3mc;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HaloTerrainProgressTest {
    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void sameCoordinatesCannotShareProgressAcrossLevelsOrReplacement() {
        var a = new HaloDestruction.Progress();
        var b = new HaloDestruction.Progress();
        var p = new BlockPos(-5, 60, 10);
        var stone = Blocks.STONE.defaultBlockState();
        assertFalse(a.advance(p, stone, 0.6f, 10));
        assertFalse(b.advance(p, stone, 0.6f, 11));
        assertTrue(a.advance(p, stone, 0.6f, 11));
        b.forget(p);
        assertFalse(b.advance(p, stone, 0.6f, 12));
        assertFalse(b.advance(p, Blocks.DIRT.defaultBlockState(), 0.6f, 13));
        assertFalse(b.advance(p, stone, 0.6f, 14));
        assertFalse(b.advance(p, stone, 0.6f, 214));
        assertTrue(b.advance(p, stone, 0.6f, 215));
    }
}
