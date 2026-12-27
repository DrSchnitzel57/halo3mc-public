package dev.halo3mc.mixin;

import dev.halo3mc.arena.Wilds;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The land of a match is never written down: it would fill the disk, and nobody comes to the same place twice. */
@Mixin(ChunkMap.class)
abstract class WildsChunkMixin {
    @Shadow @Final private ServerLevel level;

    @Inject(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z", at = @At("HEAD"), cancellable = true)
    private void halo3mc$never(ChunkAccess chunk, CallbackInfoReturnable<Boolean> info) {
        if (Wilds.is(level)) {
            info.setReturnValue(false);
        }
    }
}
