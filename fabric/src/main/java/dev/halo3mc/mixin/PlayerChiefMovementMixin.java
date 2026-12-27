package dev.halo3mc.mixin;

import dev.halo3mc.grapple.Grapple;
import dev.halo3mc.physics.HaloChiefMovement;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hands a Spartan's walking, jumping and falling to {@link HaloChiefMovement}. */
@Mixin(LivingEntity.class)
public abstract class PlayerChiefMovementMixin {
    /** Whoever hangs on a cable goes where that goes, in water and air alike. */
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void halo3mc$pulled(Vec3 keys, CallbackInfo ci) {
        if (Grapple.pulls(this)) {
            Grapple.mine.travel(keys);
            ci.cancel();
        }
    }

    @Inject(method = "travelInAir", at = @At("HEAD"), cancellable = true)
    private void halo3mc$run(Vec3 keys, CallbackInfo ci) {
        if ((Object) this instanceof Player player && HaloChiefMovement.appliesTo(player)) {
            HaloChiefMovement.travel(player, keys);
            ci.cancel();
        }
    }

    @Inject(method = "getJumpPower()F", at = @At("RETURN"), cancellable = true)
    private void halo3mc$jump(CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof Player player && HaloChiefMovement.appliesTo(player)) {
            cir.setReturnValue(HaloChiefMovement.jump(cir.getReturnValueF()));
        }
    }

    @Inject(method = "maxUpStep", at = @At("RETURN"), cancellable = true)
    private void halo3mc$step(CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof Player player) {
            cir.setReturnValue(HaloChiefMovement.stride(player, cir.getReturnValueF()));
        }
    }

    /** Nothing slows him in the air, so a jump must not hurl him forward as it does everybody else. */
    @Redirect(method = "jumpFromGround", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isSprinting()Z"))
    private boolean halo3mc$leap(LivingEntity self) {
        return self.isSprinting() && !(self instanceof Player player && HaloChiefMovement.appliesTo(player));
    }
}
