package dev.halo3mc.mixin;

import dev.halo3mc.arena.Wilds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** On the land of a match nothing comes by itself. */
@Mixin(ServerLevel.class)
abstract class WildsMixin {
    @Inject(method = "canSpawnEntitiesInChunk", at = @At("HEAD"), cancellable = true)
    private void halo3mc$nobody(ChunkPos pos, CallbackInfoReturnable<Boolean> info) {
        if (Wilds.is((ServerLevel) (Object) this)) {
            info.setReturnValue(false);
        }
    }
}
