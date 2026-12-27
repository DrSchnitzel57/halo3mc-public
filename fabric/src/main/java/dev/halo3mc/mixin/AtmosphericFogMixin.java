package dev.halo3mc.mixin;

import dev.halo3mc.client.sky.HaloSky;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Far land fades into the same air the sky is made of. */
@Mixin(AtmosphericFogEnvironment.class)
public final class AtmosphericFogMixin {
    @Shadow
    private float rainFogMultiplier;

    /** After a picture that took long Minecraft overshoots here, and the world goes white for a while. */
    @Inject(method = "updateRainFogState", at = @At("TAIL"))
    private void halo3mc$steady(CallbackInfo info) {
        rainFogMultiplier = Math.clamp(rainFogMultiplier, 0.0f, 1.0f);
    }

    @Inject(method = "getBaseColor", at = @At("HEAD"), cancellable = true)
    private void halo3mc$haze(ClientLevel level, Camera camera, int distance, float partial, CallbackInfoReturnable<Vector3fc> cir) {
        Vector3f colour = new Vector3f();
        if (HaloSky.haze(level, colour)) {
            cir.setReturnValue(colour);
        }
    }
}
