package dev.halo3mc.mixin;

import dev.halo3mc.client.menu.Loading;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game starts behind the same ring of light as a world; it comes and goes as Minecraft's own screen would. */
@Mixin(LoadingOverlay.class)
abstract class LoadingOverlayMixin {
    @Shadow private float currentProgress;
    @Shadow private long fadeOutStart;
    @Shadow private long fadeInStart;
    @Shadow private boolean fadeIn;

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void halo3mc$drawHaloStartupLoadingRing(GuiGraphicsExtractor gui, int mouseX, int mouseY,
                                                    float partialTick, CallbackInfo ci) {
        long now = Util.getMillis();
        float fadeOut = this.fadeOutStart > -1L ? (float) (now - this.fadeOutStart) / 1000.0f : -1.0f;
        if (fadeOut >= 2.0f) {
            return;
        }
        float alpha;
        if (fadeOut >= 1.0f) {
            alpha = 1.0f - Mth.clamp(fadeOut - 1.0f, 0.0f, 1.0f);
        } else if (this.fadeIn && this.fadeInStart > -1L) {
            float fadeInFrac = (float) (now - this.fadeInStart) / 500.0f;
            alpha = Mth.clamp(fadeInFrac, 0.0f, 1.0f);
        } else {
            alpha = 1.0f;
        }
        Loading.startup(gui, this.currentProgress, alpha);
    }
}
