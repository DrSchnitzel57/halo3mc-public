package dev.halo3mc.mixin;

import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.map.Maps;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep the world and the sky steady together, including empty-handed map visits. */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererBobMixin {

    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void halo3mc$steadyView(CameraRenderState cameraRenderState, PoseStack poseStack,
                                    CallbackInfo ci) {
        if (Maps.entering() || HaloInputHandler.suppressViewBob(Minecraft.getInstance())) {
            ci.cancel();
        }
    }
}
