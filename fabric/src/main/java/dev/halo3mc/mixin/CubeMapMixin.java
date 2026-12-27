package dev.halo3mc.mixin;

import dev.halo3mc.client.menu.Stage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.CubeMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Behind every menu outside a world is Halo 3's menu scene rather than Minecraft's turning view. */
@Mixin(CubeMap.class)
public final class CubeMapMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void halo3mc$stage(float pitch, float yaw, CallbackInfo ci) {
        if (Stage.draw(Minecraft.getInstance().gameRenderer.mainRenderTarget())) {
            ci.cancel();
        }
    }
}
