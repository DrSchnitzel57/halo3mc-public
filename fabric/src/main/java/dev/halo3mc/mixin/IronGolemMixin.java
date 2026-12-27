package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A village's golem knows Marines from monsters. */
@Mixin(IronGolem.class)
public abstract class IronGolemMixin {
    @ModifyReturnValue(method = "canAttack", at = @At("RETURN"))
    private boolean halo3mc$friends(boolean may, LivingEntity who) {
        return may && !(who instanceof HaloMobEntity m && m.team() == Team.UNSC && !m.engagesPlayer());
    }
}
