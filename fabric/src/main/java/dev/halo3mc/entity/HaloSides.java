package dev.halo3mc.entity;

import dev.halo3mc.HaloSettings;
import dev.halo3mc.entity.HaloFactions.Team;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

/** Who is whose enemy, for machines that fight with nobody at their guns. */
public final class HaloSides {
    private HaloSides() {
    }

    /** The Forerunners' machines are out for the Flood alone. */
    public static boolean foes(Team one, Team other) {
        return one != other && (one != Team.FORERUNNER || other == Team.FLOOD) && (other != Team.FORERUNNER || one == Team.FLOOD);
    }

    public static boolean foe(Team side, LivingEntity who) {
        if (who == null || !who.isAlive() || who.isRemoved()) {
            return false;
        }
        if (who instanceof Player player) {
            return side != Team.UNSC && !player.isSpectator() && (!player.isCreative() || HaloSettings.creativeAggro());
        }
        if (who instanceof HaloMobEntity mob) {
            return foes(side, mob.team());
        }
        return who instanceof Enemy && !who.isInvulnerable();
    }
}
