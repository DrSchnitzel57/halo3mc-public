package dev.halo3mc.mixin;

import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Frightened villagers call a golem every half minute. Zombies are gone by morning; the Flood and the Covenant stay, and a whole night of them would fill the village with iron. */
@Mixin(Villager.class)
public abstract class VillagerGolemMixin {
    private static final int ENOUGH = 3;

    @Inject(method = "spawnGolemIfNeeded", at = @At("HEAD"), cancellable = true)
    private void halo3mc$enough(ServerLevel level, long now, int agree, CallbackInfo ci) {
        Villager me = (Villager) (Object) this;
        if (level.getEntitiesOfClass(IronGolem.class, me.getBoundingBox().inflate(48.0)).size() >= ENOUGH
                && !level.getEntitiesOfClass(HaloMobEntity.class, me.getBoundingBox().inflate(48.0), m -> m.team() == Team.COVENANT || m.team() == Team.FLOOD).isEmpty()) {
            ci.cancel();
        }
    }
}
