package dev.halo3mc.mixin;

import dev.halo3mc.client.HaloHullView;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class HullViewMixin {
    @Inject(method = "handleAccumulatedMovement", at = @At("HEAD"))
    private void halo3mc$turnWithTheHull(CallbackInfo ci) {
        HaloHullView.beforeFrame();
    }
}
