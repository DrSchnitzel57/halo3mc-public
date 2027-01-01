package dev.halo3mc.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.map.Maps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps Halo's steady camera: a Spartan's view never sways with his steps, whatever he holds. Minecraft's own things still sway in his hand, if the
 * player has that switched on. Also syncs the sky's projection with the final one of the level, which shakes when he is hurt.
 */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererBobMixin {
    /** Whether it is about what he holds, and not about what he sees. */
    @Unique
    private boolean halo3mc$hands;

    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void halo3mc$steadyView(CameraRenderState cameraRenderState, PoseStack poseStack,
                                    CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (!halo3mc$hands && player != null && dev.halo3mc.HaloSpartanMode.isOn(player) || Maps.entering() || HaloInputHandler.suppressViewBob(Minecraft.getInstance())) {
            ci.cancel();
        }
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"))
    private void halo3mc$handsBegin(CallbackInfo ci) {
        halo3mc$hands = true;
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void halo3mc$handsEnd(CallbackInfo ci) {
        halo3mc$hands = false;
    }

    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"),
            index = 0)
    private Matrix4f halo3mc$levelProjection(Matrix4f projection) {
        Maps.levelProjection(projection);
        return projection;
    }
}
