package dev.halo3mc.mixin;

import dev.halo3mc.combat.HaloGroundWeaponEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Guns fall like guns, whoever lets go of them. */
@Mixin(ServerLevel.class)
abstract class ThrownGunMixin {
    @ModifyVariable(method = "addFreshEntity", at = @At("HEAD"), argsOnly = true)
    private Entity halo3mc$gun(Entity entity) {
        return HaloGroundWeaponEntity.adopt(entity, (ServerLevel) (Object) this);
    }
}
