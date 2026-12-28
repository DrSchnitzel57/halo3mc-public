package dev.halo3mc.mixin;

import dev.halo3mc.client.story.CameraPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({Hud.class, ToastManager.class})
abstract class PreviewHudMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void halo3mc$preview(CallbackInfo ci) {
        if (Minecraft.getInstance().gui.screen() instanceof CameraPreview) {
            ci.cancel();
        }
    }
}
