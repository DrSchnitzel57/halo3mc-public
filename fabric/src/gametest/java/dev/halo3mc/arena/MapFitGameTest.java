package dev.halo3mc.arena;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

public final class MapFitGameTest {
    /** A world that has a map from before it was made anew gets the new one, and keeps what somebody has built there. */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aMapMadeAnewFitsIntoAnOldWorld(GameTestHelper h) {
        ServerLevel level = Arenas.level(h.getLevel().getServer(), "guardian");
        if (level == null) {
            h.succeed(); // nobody has converted it
            return;
        }
        Vec3 start = MapThings.get("guardian").starts.getFirst().at();
        MapGround map = Terrain.mapOf(level);
        BlockPos on = BlockPos.containing(start);
        LevelChunk chunk = level.getChunkAt(on);
        while (map.block(on.getX(), on.getY(), on.getZ()) == null) {
            on = on.below();
        }
        BlockState own = map.block(on.getX(), on.getY(), on.getZ());
        BlockPos high = on.atY(on.getY() + 40), built = on.atY(on.getY() + 41);
        // As an older layout had it: a block missing here, another in the air there.
        write(chunk, on, Blocks.AIR.defaultBlockState());
        write(chunk, high, own);
        level.setBlockAndUpdate(built, Blocks.OAK_PLANKS.defaultBlockState());
        int done = MapFit.lay(level, map, chunk);
        h.assertTrue(done == 2, Component.literal("two are laid anew: " + done));
        h.assertTrue(level.getBlockState(on) == own && level.getBlockState(high).isAir(), Component.literal("as the map has them"));
        h.assertTrue(level.getBlockState(built).is(Blocks.OAK_PLANKS), Component.literal("what somebody has built stays"));
        h.assertTrue(MapFit.lay(level, map, chunk) == 0, Component.literal("and then it fits"));
        level.setBlockAndUpdate(built, Blocks.AIR.defaultBlockState());
        h.succeed();
    }

    /** Past everything that watches. */
    private static void write(LevelChunk chunk, BlockPos at, BlockState state) {
        chunk.getSection(chunk.getSectionIndex(at.getY())).setBlockState(at.getX() & 15, at.getY() & 15, at.getZ() & 15, state);
    }
}
