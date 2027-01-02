package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.halo3mc.story.Cutscene;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Who watches a scene far away is sent the land where it plays, while he himself stays where he is. */
@Mixin(ChunkMap.class)
abstract class SceneEyesMixin {
    @ModifyExpressionValue(method = "updateChunkTracking", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;chunkPosition()Lnet/minecraft/world/level/ChunkPos;"))
    private ChunkPos halo3mc$eyes(ChunkPos his, ServerPlayer player) {
        ChunkPos there = Cutscene.eyes(player);
        return there == null ? his : there;
    }
}
