package dev.halo3mc.mixin;

import dev.halo3mc.client.arms.Hands;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The player's hands go on once a picture, before the camera takes its place. */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererHandsMixin {
    @Inject(method = "update", at = @At("HEAD"))
    private void halo3mc$hands(DeltaTracker delta, CallbackInfo ci) {
        Hands.INSTANCE.frame();
    }
}
