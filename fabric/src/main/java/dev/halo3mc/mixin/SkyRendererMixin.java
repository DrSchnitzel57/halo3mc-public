package dev.halo3mc.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.halo3mc.client.sky.Behind;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Over the overworld hangs Halo's sky, sun, planet, stars and ring in place of Minecraft's. */
@Mixin(SkyRenderer.class)
public final class SkyRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void halo3mc$sky(GpuBufferSlice fog, SkyRenderState state, CallbackInfo ci) {
        if (Behind.ready(state.skybox == DimensionType.Skybox.OVERWORLD)) {
            ci.cancel();
        }
    }
}
