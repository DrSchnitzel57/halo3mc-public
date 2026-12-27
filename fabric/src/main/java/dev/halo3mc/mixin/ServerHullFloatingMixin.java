package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.halo3mc.physics.hull.Hulls;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla kicks players who hang in the air; standing on a Scarab or riding its lift is not that. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerHullFloatingMixin {
    @ModifyReturnValue(method = "noBlocksAround", at = @At("RETURN"))
    private boolean halo3mc$hullsHoldPeopleUp(boolean nothing, Entity entity) {
        return nothing && !Hulls.supports(entity);
    }

    /** Nor are there blocks missing below him, which would be sent again and again. */
    @Inject(method = "forceSendPlayerSupportBlocks", at = @At("HEAD"), cancellable = true)
    private void halo3mc$nothingIsMissing(CallbackInfo ci) {
        if (Hulls.supports(((ServerGamePacketListenerImpl) (Object) this).player)) {
            ci.cancel();
        }
    }
}
