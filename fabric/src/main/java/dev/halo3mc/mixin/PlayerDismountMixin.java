package dev.halo3mc.mixin;

import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Halo vehicles leave through the door (E), never by tapping sneak — in Halo, Shift is the
 * boost button, so vanilla's sneak-to-dismount would dump the driver out of the cab on every
 * boost. Halo vehicles dismount through their own {@code E} action instead.
 */
@Mixin(Player.class)
public abstract class PlayerDismountMixin {

    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void halo3mc$boostNotDismount(CallbackInfoReturnable<Boolean> cir) {
        Player self = (Player) (Object) this;
        if (self.getVehicle() instanceof HaloVehicleEntity || self.getVehicle() instanceof dev.halo3mc.match.Pod) {
            cir.setReturnValue(false);
        }
    }
}
