package dev.halo3mc.mixin;

import dev.halo3mc.HaloStarterKit;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.ValueInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 26.3 PrepareSpawnTask.Ready.spawn calls Entity.load only for existing profiles, before JOIN. */
@Mixin(ServerPlayer.class)
abstract class StarterProfileMixin {
    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void halo3mc$loadedProfile(ValueInput input, CallbackInfo ci) {
        HaloStarterKit.markLoaded((ServerPlayer) (Object) this);
    }
}
