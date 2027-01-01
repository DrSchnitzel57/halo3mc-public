package dev.halo3mc.mixin;

import dev.halo3mc.client.map.Maps;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.material.FogType;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Halo's maps have a haze of their own and are all there however few chunks are: Minecraft's fog only counts under water and when blinded. */
@Mixin(FogRenderer.class)
public class MapFogMixin {
    @Inject(method = "setupFog", at = @At("RETURN"))
    private void halo3mc$clear(CallbackInfoReturnable<FogData> info) {
        FogData fog = info.getReturnValue();
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player != null && player.getVehicle() instanceof dev.halo3mc.match.Pod
                && !dev.halo3mc.client.Compat.distantHorizonsIn(player.level())) {
            // Whoever falls out of the sky sees the land below him, however few chunks he has.
            float high = (float) player.getY() - 40.0f;
            fog.renderDistanceStart = Math.max(fog.renderDistanceStart, high);
            fog.renderDistanceEnd = Math.max(fog.renderDistanceEnd, high * 1.25f);
        }
        if (!Maps.entering()) {
            dev.halo3mc.client.vista.Vista.air(fog);
            return;
        }
        if (dev.halo3mc.client.story.FallView.buried()) {
            fog.color.set(0.0f, 0.0f, 0.0f, 1.0f);
        }
        var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
        if (camera.getFogType() == FogType.NONE && player != null
                && !player.hasEffect(MobEffects.BLINDNESS) && !player.hasEffect(MobEffects.DARKNESS)) {
            fog.skyEnd = 1.1e6f;
            fog.cloudEnd = 1.1e6f;
            fog.environmentalStart = 1.0e6f;
            fog.environmentalEnd = 1.1e6f;
        }
        fog.renderDistanceStart = 1.0e6f;
        fog.renderDistanceEnd = 1.1e6f;
    }
}
