package dev.halo3mc.mixin;

import dev.halo3mc.client.sky.HaloSky;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Halo's sky has clouds of its own. */
@Mixin(CloudRenderer.class)
public final class CloudRendererMixin {
    @Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", at = @At("HEAD"), cancellable = true)
    private void halo3mc$none(CallbackInfo ci) {
        if (dev.halo3mc.client.Compat.irisShaderPackActive() && !dev.halo3mc.client.map.Maps.entering()) {
            return;
        }
        if (dev.halo3mc.client.map.Maps.entering() || HaloSky.over(Minecraft.getInstance().level)) {
            ci.cancel();
        }
    }
}
