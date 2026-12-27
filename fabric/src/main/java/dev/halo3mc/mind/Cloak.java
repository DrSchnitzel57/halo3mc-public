package dev.halo3mc.mind;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.combat.HaloEquipment;
import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * How well active camouflage hides somebody from Halo's creatures. The files say how long a cloak lasts, not how well it
 * hides, so this is by feel: close by it hides nothing, and running makes it shimmer. Shooting shows some of him, and a
 * flare shows everybody.
 */
final class Cloak {
    /** How close somebody has to be to be seen all the same: the distance at which Halo's creatures are startled. */
    static final double CLOSE = 4.5 * Arms.BLOCKS;
    /** How much farther off he is seen while he runs. */
    static final double SHIMMER = 4.0 * Arms.BLOCKS;
    static final double WALK = 4.317;
    static final double SPRINT = 5.612;

    private Cloak() {
    }

    /** @param sight how far the one who looks sees @param speed how fast the cloaked one goes, blocks a second */
    static double seenFrom(double sight, double speed) {
        return Math.min(sight, CLOSE + Math.clamp((speed - WALK) / (SPRINT - WALK), 0.0, 1.0) * SHIMMER);
    }

    static boolean hides(LivingEntity who, HaloMobEntity from) {
        if (!worn(who)) {
            return false;
        }
        Vec3 v = who.getDeltaMovement();
        double sight = from.brain().mind.perception.getFirst().maxVisionDistance();
        double range = seenFrom(sight, Math.hypot(v.x, v.z) * 20.0);
        if (who instanceof Player p) {
            range += (sight - range) * HaloEquipment.shown(p, p.level().getGameTime());
        }
        return from.distanceToSqr(who) >= range * range;
    }

    private static boolean worn(LivingEntity who) {
        if (who.hasEffect(MobEffects.GLOWING)) {
            return false;
        }
        return who instanceof Player player ? HaloEquipment.isCloaked(player, who.level().getGameTime())
                : who instanceof HaloMobEntity && who.hasEffect(MobEffects.INVISIBILITY);
    }
}
