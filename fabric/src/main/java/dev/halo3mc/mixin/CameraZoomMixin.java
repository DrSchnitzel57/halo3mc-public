package dev.halo3mc.mixin;

import dev.halo3mc.HaloZoom;
import dev.halo3mc.client.HaloInputHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Real field-of-view zoom (not the fake FOV trick of shrinking the render distance) and Halo's
 * wide vehicle chase camera.
 *
 * <p>{@code Camera.calculateFov} is the single place 26.3 turns the FOV option into the
 * projection angle, so dividing its result by the scope magnification zooms the world exactly
 * like Halo. {@code Camera.getMaxZoom} already limited vanilla's third-person distance by wall
 * collision, so scaling that value keeps walls working while Halo pulls further back.</p>
 */
@Mixin(net.minecraft.client.Camera.class)
public abstract class CameraZoomMixin {

    /**
     * Divides the FOV {@code calculateFov} actually computed. The injected parameter is the
     * frame's partial tick, NOT an angle: dividing that instead of the return value produced
     * {@code max(MIN_FOV, 0.5 / 2.0)} = 6.0 deg, i.e. a tunnel instead of Halo's 2x scope. The
     * client gametest now asserts the scoped FOV is the wide FOV over the magnification.
     */
    @Inject(method = "calculateFov", at = @At("TAIL"), cancellable = true)
    private void halo3mc$scopeFov(float partialTick, CallbackInfoReturnable<Float> cir) {
        Minecraft mc = Minecraft.getInstance();
        var preview = dev.halo3mc.client.story.LiveCamera.now();
        if (preview != null) {
            cir.setReturnValue(Float.isNaN(preview.fov()) ? cir.getReturnValueF() * preview.fovScale() : preview.fov());
            return;
        }
        float factor = HaloInputHandler.activeZoom(mc);
        if (factor <= 1.001f) {
            return;
        }
        cir.setReturnValue(HaloZoom.fovFor(cir.getReturnValueF(), factor));
    }
}
