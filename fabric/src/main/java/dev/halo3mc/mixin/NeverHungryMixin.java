package dev.halo3mc.mixin;

import dev.halo3mc.HaloHealth;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Whoever has Halo's health does not get hungry, and food does not heal him. */
@Mixin(FoodData.class)
abstract class NeverHungryMixin {
    @Shadow private int foodLevel;
    @Shadow private float saturationLevel;
    @Shadow private float exhaustionLevel;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void halo3mc$neverHungry(ServerPlayer player, CallbackInfo ci) {
        if (HaloHealth.on(player)) {
            foodLevel = HaloHealth.NEVER_HUNGRY;
            saturationLevel = 0.0f;
            exhaustionLevel = 0.0f;
            ci.cancel();
        }
    }
}
