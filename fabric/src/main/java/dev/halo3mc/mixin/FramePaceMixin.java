package dev.halo3mc.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.halo3mc.client.FramePace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The screen and a limit do not both set the pace. */
@Mixin(FramerateLimitTracker.class)
abstract class FramePaceMixin {
    @Shadow private int framerateLimit;

    @Shadow public abstract FramerateLimitTracker.FramerateThrottleReason getThrottleReason();

    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void halo3mc$pace(CallbackInfoReturnable<Integer> cir) {
        boolean title = getThrottleReason() == FramerateLimitTracker.FramerateThrottleReason.OUT_OF_LEVEL_MENU;
        int limit = FramePace.limit(cir.getReturnValueI(), framerateLimit, title);
        if (limit != cir.getReturnValueI()) {
            cir.setReturnValue(limit);
        }
    }
}
