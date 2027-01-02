package dev.halo3mc.mixin;

import dev.halo3mc.client.film.Film;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Before the long lens of a scene every drop would be as thick as an arm. */
@Mixin(WeatherEffectRenderer.class)
abstract class FilmWeatherMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void halo3mc$dry(ClientLevel level, float partial, Vec3 eye, WeatherRenderState state, CallbackInfo ci) {
        if (Film.now() != null && Film.now().shows()) {
            ci.cancel();
        }
    }
}
