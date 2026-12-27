package dev.halo3mc.mixin;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.client.FrameLog;
import dev.halo3mc.client.fx.FxRenderer;
import dev.halo3mc.client.hud.HaloVisor;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the effects of the gun in the player's hands draw over it, the glow of everything over the picture, and Halo's HUD over that. */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererFxMixin {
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
        dev.halo3mc.client.map.Maps.seen(net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget());
        HaloVisor.draw();
        dev.halo3mc.client.match.LobbyScreen.paint(net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget());
        dev.halo3mc.client.menu.ListScreen.paint(net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget());
        FrameLog.end(FrameLog.Part.HUD);
    }
}
