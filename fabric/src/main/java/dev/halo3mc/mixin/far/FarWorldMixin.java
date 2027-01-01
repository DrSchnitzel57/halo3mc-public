package dev.halo3mc.mixin.far;

import dev.halo3mc.far.Far;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Distant Horizons does not get to know of Halo's own places, see {@link Far}. */
@Pseudo
@Mixin(targets = {"com.seibel.distanthorizons.core.world.DhClientServerWorld", "com.seibel.distanthorizons.core.world.DhServerWorld", "com.seibel.distanthorizons.core.world.DhClientWorld"},
        remap = false)
abstract class FarWorldMixin {
    @Inject(method = "getOrLoadLevel*", at = @At("HEAD"), cancellable = true, require = 0)
    private void halo3mc$notOurs(@Coerce Object wrapper, CallbackInfoReturnable<Object> ci) {
        if (Far.ours(wrapper)) {
            ci.setReturnValue(null);
        }
    }
}
