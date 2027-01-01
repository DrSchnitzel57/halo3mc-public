package dev.halo3mc.mixin;

import dev.halo3mc.client.menu.Loading;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Entering a world waits behind Halo's ring of light. Going through a portal stays as it is. */
@Mixin(LevelLoadingScreen.class)
abstract class LevelLoadingScreenMixin extends net.minecraft.client.gui.screens.Screen {
    @Shadow
    private float smoothedProgress;
    @Shadow
    private LevelLoadingScreen.Reason reason;

    private LevelLoadingScreenMixin() {
        super(net.minecraft.network.chat.Component.empty());
    }

    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void halo3mc$ring(GuiGraphicsExtractor gui, CallbackInfo ci) {
        if (dev.halo3mc.client.story.FallView.blind()) {
            gui.fill(0, 0, width, height, dev.halo3mc.client.story.FallView.blinding());
            ci.cancel();
            return;
        }
        if (reason == LevelLoadingScreen.Reason.OTHER) {
            Loading.at(smoothedProgress);
            extractPanorama(gui);
            ci.cancel();
        }
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void halo3mc$nothingElse(GuiGraphicsExtractor gui, CallbackInfo ci) {
        if (reason == LevelLoadingScreen.Reason.OTHER || dev.halo3mc.client.story.FallView.blind()) {
            ci.cancel();
        }
    }
}
