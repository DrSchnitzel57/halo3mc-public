package dev.halo3mc.mixin;

import dev.halo3mc.client.HaloInputHandler;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Halo 3 has no view bob at all — the weapon sits rock steady while the Chief runs. Vanilla's
 * walk sway is applied in {@code GameRenderer.bobView}, so it is cancelled exactly while Halo
 * owns the viewmodel; with a vanilla sword in hand the sway comes back untouched.
 */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererBobMixin {

    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void halo3mc$steadyView(CameraRenderState cameraRenderState, PoseStack poseStack,
                                    CallbackInfo ci) {
        if (HaloInputHandler.suppressViewBob(Minecraft.getInstance())) {
            ci.cancel();
        }
    }
}
