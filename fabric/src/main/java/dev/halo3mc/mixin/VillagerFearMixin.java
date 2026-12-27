package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.sensing.VillagerHostilesSensor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Villagers run from the Covenant and the Flood as they do from zombies. */
@Mixin(VillagerHostilesSensor.class)
public abstract class VillagerFearMixin {
    @ModifyReturnValue(method = "isMatchingEntity", at = @At("RETURN"))
    private boolean halo3mc$runs(boolean fears, ServerLevel level, LivingEntity villager, LivingEntity who) {
        return fears || who instanceof HaloMobEntity m && (m.team() == Team.COVENANT || m.team() == Team.FLOOD) && m.distanceToSqr(villager) < 14.0 * 14.0;
    }
}
