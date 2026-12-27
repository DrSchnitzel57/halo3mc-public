package dev.halo3mc;

import dev.halo3mc.arms.Vigour;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;

/** Whom the Flood can use, and what becomes of him. */
public final class HaloFloodBehaviour {
    private HaloFloodBehaviour() {
    }

    /** What somebody gets up as again; null for those the Flood has no use for. */
    public static HaloFactions floodReanimationFormFor(HaloFactions dead) {
        if (dead == null) {
            return null;
        }
        return switch (dead) {
            case MARINE, MARINE_SGT, ODST -> HaloFactions.FLOOD_COMBAT_HUMAN;
            case ELITE, ELITE_MAJOR, ELITE_SPECOPS, ELITE_STEALTH, ELITE_SPECOPS_COMMANDER ->
                    Vigour.of(dead, HaloDifficulty.NORMAL).shield() > 0f ? HaloFactions.FLOOD_COMBAT_ELITE_SHIELDED : HaloFactions.FLOOD_COMBAT_ELITE;
            case BRUTE, BRUTE_MAJOR, BRUTE_ULTRA, BRUTE_CAPTAIN, BRUTE_CAPTAIN_MAJOR, BRUTE_CAPTAIN_ULTRA, BRUTE_STALKER, BRUTE_BODYGUARD,
                 BRUTE_JUMPPACK, BRUTE_CHIEFTAIN -> HaloFactions.FLOOD_COMBAT_BRUTE;
            default -> null;
        };
    }

    /** Gets somebody the Flood has killed up again as one of them. False when it was not the Flood, or has no use for him. */
    public static boolean rises(ServerLevel level, HaloMobEntity dead, DamageSource killed) {
        HaloFactions form = floodReanimationFormFor(dead.faction());
        if (form == null || dead.bound() || !(killed != null && killed.getEntity() instanceof HaloMobEntity by && by.faction().isFlood())) {
            return false;
        }
        HaloMobEntity reborn = HaloWeapons.spawnFaction(level, form.id(), dead.position());
        if (reborn == null) {
            return false;
        }
        reborn.turnTo(dead.yBodyRot);
        reborn.perform(false, null, "resurrect_front", "morph_arrival");
        return true;
    }
}
