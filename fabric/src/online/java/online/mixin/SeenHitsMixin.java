package online.mixin;

import dev.halo3mc.arms.Claims;
import dev.halo3mc.client.fx.FxShots;
import online.Words;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Counts the shots that a player saw strike somebody. */
@Mixin(FxShots.class)
abstract class SeenHitsMixin {
    @Inject(method = "fire", at = @At("RETURN"))
    private void online$struck(CallbackInfoReturnable<Claims> cir) {
        if (!cir.getReturnValue().all().isEmpty()) {
            Words.struck++;
        }
    }
}
