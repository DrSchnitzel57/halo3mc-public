package dev.halo3mc.mixin;

import dev.halo3mc.client.film.Film;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CampfireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** People sit round a fire in a scene, and the camera among them: it would see nothing but smoke. */
@Mixin(CampfireBlock.class)
abstract class FireSmokeMixin {
    @Inject(method = "makeParticles", at = @At("HEAD"), cancellable = true)
    private static void halo3mc$clear(Level level, BlockPos fire, boolean signal, boolean smoking, CallbackInfo ci) {
        if (Film.clears(fire)) {
            ci.cancel();
        }
    }
}
