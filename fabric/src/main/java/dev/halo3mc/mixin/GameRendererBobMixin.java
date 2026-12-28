package dev.halo3mc.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.map.Maps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps Halo's steady camera (no Minecraft head bob) with Halo gear or on Halo maps, while syncing
 * the sky projection with the final level projection for hurt shake and vanilla items.
 */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererBobMixin {
    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void halo3mc$steadyView(CameraRenderState cameraRenderState, PoseStack poseStack,
                                    CallbackInfo ci) {
        if (Maps.entering() || HaloInputHandler.suppressViewBob(Minecraft.getInstance())) {
            ci.cancel();
        }
    }

    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"),
            index = 0)
    private Matrix4f halo3mc$levelProjection(Matrix4f projection) {
        Maps.levelProjection(projection);
        return projection;
    }
}
