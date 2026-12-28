package dev.halo3mc.mixin;

import dev.halo3mc.client.map.Maps;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The camera's cached projection predates the walk and hurt transforms applied in renderLevel. */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererBobMixin {
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"),
            index = 0)
    private Matrix4f halo3mc$levelProjection(Matrix4f projection) {
        Maps.levelProjection(projection);
        return projection;
    }
}
