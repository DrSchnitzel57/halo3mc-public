package dev.halo3mc.mixin;

import dev.halo3mc.entity.Follows;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Other people in the same world run as evenly as bots do, across the couch and across the net. */
@Mixin(LivingEntity.class)
public abstract class OthersTrailMixin {
    @Inject(method = "createInterpolationHandler", at = @At("HEAD"), cancellable = true)
    private void halo3mc$follows(CallbackInfoReturnable<InterpolationHandler> info) {
        if ((Object) this instanceof RemotePlayer who) {
            info.setReturnValue(new Follows(who, who.getType().updateInterval()));
        }
    }
}
