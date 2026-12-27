package dev.halo3mc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloFactions.Ability;
import dev.halo3mc.entity.HaloFactions.AttackMode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Who there is, whose side he is on and what he fights with. */
class HaloRosterTest {
    /** Saved worlds, spawn eggs and commands go by these names, in this order. */
    private static final List<String> EVERYBODY = List.of(
            "grunt", "grunt_major", "grunt_ultra", "grunt_heavy",
            "jackal", "jackal_major", "jackal_sniper",
            "elite", "elite_major", "elite_specops", "elite_stealth", "elite_specops_commander",
            "arbiter", "spartan",
            "brute", "brute_major", "brute_ultra", "brute_captain", "brute_captain_major",
            "brute_captain_ultra", "brute_stalker", "brute_bodyguard", "brute_jumppack",
            "brute_chieftain", "hunter", "drone",
            "marine", "marine_sgt", "odst",
            "flood", "flood_combat_human", "flood_combat_elite",
            "flood_combat_elite_shielded", "flood_combat_brute",
            "flood_infection", "flood_carrier", "flood_pure_stalker", "flood_pure_ranged",
            "flood_pure_tank", "sentinel", "monitor", "guilty_spark");

    @Test
    void everybodyIsThereUnderHisName() {
        assertEquals(EVERYBODY, HaloFactions.ids());
        assertEquals(EVERYBODY.size(), new HashSet<>(EVERYBODY).size());
        for (String id : EVERYBODY) {
            assertTrue(HaloFactions.isKnown(id), id);
            assertEquals(id, HaloFactions.byId(id).id());
        }
        assertFalse(HaloFactions.isKnown("master_chief"), "the player is nobody to spawn");
    }

    @Test
    void swordsAndHammersAreNotGuns() {
        assertEquals(AttackMode.MELEE_LUNGER, HaloFactions.ARBITER.attackMode());
        assertEquals("energy_sword", HaloFactions.ARBITER.weaponId());
        assertEquals(AttackMode.MELEE_LUNGER, HaloFactions.ELITE_SPECOPS_COMMANDER.attackMode());
        assertEquals(AttackMode.MELEE_SMASHER, HaloFactions.BRUTE_CHIEFTAIN.attackMode());
        assertEquals("gravity_hammer", HaloFactions.BRUTE_CHIEFTAIN.weaponId());
        for (HaloFactions f : List.of(HaloFactions.GRUNT, HaloFactions.JACKAL_SNIPER, HaloFactions.MARINE, HaloFactions.FLOOD_COMBAT_ELITE)) {
            assertEquals(AttackMode.RANGED, f.attackMode(), f.id());
        }
    }

    @Test
    void aGunThatIsPartOfSomebodyIsNotInHisHands() {
        Set<HaloFactions> grown = Set.of(HaloFactions.HUNTER, HaloFactions.SENTINEL, HaloFactions.FLOOD_PURE_RANGED, HaloFactions.GRUNT_HEAVY);
        Set<HaloFactions> claws = Set.of(HaloFactions.FLOOD_INFECTION, HaloFactions.FLOOD_CARRIER, HaloFactions.FLOOD_PURE_STALKER,
                HaloFactions.FLOOD_PURE_TANK, HaloFactions.MONITOR, HaloFactions.GUILTY_SPARK);
        for (HaloFactions f : HaloFactions.values()) {
            String gun = f.weaponId() == null ? f.builtInWeaponId() : f.weaponId();
            assertEquals(grown.contains(f), f.builtInWeaponId() != null, f.id());
            assertEquals(claws.contains(f), gun == null, f.id());
            if (grown.contains(f)) {
                assertNull(f.weaponId(), f.id());
                assertEquals(AttackMode.BUILT_IN_RANGED, f.attackMode(), f.id());
            } else if (claws.contains(f)) {
                assertEquals(AttackMode.MELEE, f.attackMode(), f.id());
            }
            assertTrue(gun == null || HaloWeapons.allWeaponIds().contains(gun), f.id() + " fights with " + gun + ", which nobody makes");
        }
    }

    @Test
    void whoFliesFlies() {
        for (HaloFactions f : HaloFactions.values()) {
            assertEquals(Set.of("drone", "sentinel", "monitor", "guilty_spark").contains(f.id()), f.has(Ability.FLYING), f.id());
        }
    }
}
