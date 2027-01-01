package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.client.Compat;
import dev.halo3mc.client.FrameLog;
import dev.halo3mc.client.fx.FxRenderer;
import dev.halo3mc.client.hud.HaloVisor;
import dev.halo3mc.client.map.Maps;
import dev.halo3mc.client.model.HaloModelFeature;
import dev.halo3mc.client.render3d.HaloFPRenderer;
import dev.halo3mc.client.sky.HaloSky;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Composites Halo 3 world models, ring sky, effects, first-person weapon rigs, bloom, and HUD cleanly onto
 * the finished frame (both on vanilla Vulkan and on top of Iris shader packs like Complementary Unbound).
 */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererFxMixin {
    @Shadow
    @Final
    private SubmitNodeStorage handAndScreenSubmitNodeStorage;

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void halo3mc$suspendIrisInHaloMap(CallbackInfo ci) {
        Compat.syncIrisForDimension(Minecraft.getInstance().level);
    }

    @Inject(method = "render3dHud", at = @At("HEAD"))
    private void halo3mc$compositeAfterIris(CameraRenderState camera, PlayerRenderState player,
                                            OptionsRenderState options, boolean postEffects, CallbackInfo ci) {
        if (!Compat.irisShaderPackActive() || Maps.entering()) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.mul(camera.viewRotationMatrix);
        try {
            HaloSky.drawRingOverlay(main);
            HaloModelFeature.flushDeferredWorld(main);
            FrameLog.begin(FrameLog.Part.EFFECTS);
            FxRenderer.INSTANCE.world();
            FrameLog.count(FrameLog.Part.EFFECTS, FxRenderer.INSTANCE.lastDraws);
            FrameLog.end(FrameLog.Part.EFFECTS);
        } finally {
            stack.popMatrix();
        }
    }

    @Inject(method = "renderItemInHand",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;prepareFrame(Lnet/minecraft/client/renderer/SubmitNodeStorage;)Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;"))
    private void halo3mc$irisFirstPersonRig(CameraRenderState camera, PlayerRenderState player, GpuTextureView depth,
                                            CallbackInfo ci, @Local PoseStack poseStack) {
        if (!Compat.irisShaderPackActive() || player.firstPersonHandsAndItems == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof dev.halo3mc.client.story.LiveCamera) {
            return;
        }
        if (!HaloFPRenderer.render(mc, poseStack, this.handAndScreenSubmitNodeStorage,
                camera.cameraEntityPartialTicks, player, player.firstPersonHandsAndItems)) {
            HaloFPRenderer.renderGrip(mc, poseStack, this.handAndScreenSubmitNodeStorage,
                    camera.cameraEntityPartialTicks, player, player.firstPersonHandsAndItems);
        }
    }

    @Inject(method = "renderItemInHand",
            at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;"))
    private void halo3mc$handEffects(CameraRenderState camera, PlayerRenderState player, GpuTextureView depth,
                                     CallbackInfo ci) {
        FxRenderer.INSTANCE.hand(depth);
    }

    @Inject(method = "render3dHud", at = @At("RETURN"))
    private void halo3mc$glow(CallbackInfo ci) {
        FrameLog.begin(FrameLog.Part.GLOW);
        FxRenderer.INSTANCE.finish();
        FrameLog.end(FrameLog.Part.GLOW);
        FrameLog.begin(FrameLog.Part.HUD);
        Maps.seen(Minecraft.getInstance().gameRenderer.mainRenderTarget());
        HaloVisor.draw();
        dev.halo3mc.client.film.Title.paint(Minecraft.getInstance().gameRenderer.mainRenderTarget());
        dev.halo3mc.client.match.LobbyScreen.paint(Minecraft.getInstance().gameRenderer.mainRenderTarget());
        dev.halo3mc.client.menu.ListScreen.paint(Minecraft.getInstance().gameRenderer.mainRenderTarget());
        FrameLog.end(FrameLog.Part.HUD);
    }
}
