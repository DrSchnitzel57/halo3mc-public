package dev.halo3mc.mixin.far;

import dev.halo3mc.far.Far;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** And their chunks do not wait for a level of its own that never comes. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.SharedApi", remap = false)
abstract class FarChunkMixin {
    @Inject(method = "applyChunkUpdate", at = @At("HEAD"), cancellable = true, require = 0)
    private void halo3mc$notOurs(@Coerce Object chunk, @Coerce Object wrapper, boolean all, CallbackInfo ci) {
        if (Far.ours(wrapper)) {
            ci.cancel();
        }
    }
}
