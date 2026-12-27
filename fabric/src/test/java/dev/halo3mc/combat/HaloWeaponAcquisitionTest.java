package dev.halo3mc.combat;

import dev.halo3mc.HaloComponents;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guns that lie about: what is in them, how long until they are back, and where they are. */
class HaloWeaponAcquisitionTest {

    /** What a magazine holds, and how many rounds there are with it, by Bungie's files. */
    private static final Map<String, int[]> BUNDLES = Map.ofEntries(
            Map.entry("assault_rifle", new int[]{32, 96}),
            Map.entry("battle_rifle", new int[]{36, 108}),
            Map.entry("smg", new int[]{60, 180}),
            Map.entry("magnum", new int[]{8, 32}),
            Map.entry("shotgun", new int[]{6, 18}),
            Map.entry("sniper_rifle", new int[]{4, 12}),
            Map.entry("carbine", new int[]{18, 54}),
            Map.entry("spiker", new int[]{40, 120}),
            Map.entry("mauler", new int[]{5, 10}),
            Map.entry("needler", new int[]{19, 76}),
            Map.entry("missile_pod", new int[]{8, 8}),
            Map.entry("rocket_launcher", new int[]{2, 4}),
            Map.entry("brute_shot", new int[]{6, 18}));

    /** As long as Bungie most often made them on their maps. */
    @Test
    void theyAreBackAfterAsLongAsOnHalosMaps() {
        Map<String, Integer> ladder = Map.ofEntries(
                Map.entry("plasma_rifle", 15), Map.entry("assault_rifle", 15),
                Map.entry("battle_rifle", 15), Map.entry("magnum", 20),
                Map.entry("smg", 30), Map.entry("spiker", 30), Map.entry("carbine", 30),
                Map.entry("mauler", 45), Map.entry("needler", 85),
                Map.entry("plasma_pistol", 90), Map.entry("shotgun", 90),
                Map.entry("brute_shot", 120), Map.entry("flamethrower", 120),
                Map.entry("beam_rifle", 150),
                Map.entry("sniper_rifle", 180), Map.entry("rocket_launcher", 180),
                Map.entry("spartan_laser", 180), Map.entry("missile_pod", 180),
                Map.entry("energy_sword", 180), Map.entry("gravity_hammer", 180),
                Map.entry("fuel_rod_gun", 30), Map.entry("sentinel_beam", 30),
                Map.entry("detached_turret", 30));
        ladder.forEach((id, seconds) -> {
            assertEquals(seconds.intValue(), HaloPickups.respawnSeconds(id), id + " respawn tier");
            assertEquals(seconds * 20L, HaloPickups.respawnTicks(id));
        });
    }

    /** Deterministic per world seed, sparse (~5 % of chunks), stable across calls. */
    @Test
    void wildernessScatterIsDeterministicAndSparse() {
        assertEquals(HaloPickups.wildernessHit(1234L, 7, -3), HaloPickups.wildernessHit(1234L, 7, -3),
                "the same chunk must decide the same way every time");
        int hits = 0;
        int total = 0;
        Set<Long> hitsSeedA = new HashSet<>();
        for (int cx = -60; cx < 60; cx++) {
            for (int cz = -60; cz < 60; cz++) {
                boolean hit = HaloPickups.wildernessHit(1234L, cx, cz);
                if (hit) {
                    hits++;
                    hitsSeedA.add(((long) cx << 32) | (cz & 0xffffffffL));
                }
                total++;
            }
        }
        double density = (double) hits / total;
        // 50/997 ≈ 5.0 % expected; a generous band keeps the statistical check honest,
        // the LABELLED target lives in the design note.
        assertTrue(density > 0.025 && density < 0.085,
                "wilderness density must stay near the labelled ~5 % default, was " + density);
        // Different worlds, different scatter: at least some chunks differ between seeds.
        int differing = 0;
        for (long key : hitsSeedA) {
            int cx = (int) (key >> 32);
            int cz = (int) key;
            if (!HaloPickups.wildernessHit(4321L, cx, cz)) {
                differing++;
            }
        }
        assertNotEquals(0, differing, "a different seed must scatter differently");
    }

    /** Heavies never come from the wilderness table; per-structure cap is honoured. */
    @Test
    void heavyWeaponsStayOutOfTheWildernessAndCappedInStructures() {
        Random rng = new Random(7);
        for (int i = 0; i < 500; i++) {
            String gun = HaloPickups.chooseGun(rng, HaloPickups.wildernessTable(), false);
            assertTrue(!HaloPickups.HEAVY.contains(gun),
                    "wilderness rolled a heavy: " + gun);
        }
        for (int i = 0; i < 500; i++) {
            String gun = HaloPickups.chooseGun(rng, HaloPickups.tableFor(HaloPickups.Category.TEMPLE),
                    true);
            assertTrue(!HaloPickups.HEAVY.contains(gun),
                    "second+ structure spot rolled a heavy after the cap: " + gun);
        }
        // A category's own table still CONTAINS heavies (the cap is per instance, not global).
        assertTrue(HaloPickups.HEAVY.stream()
                .anyMatch(HaloPickups.tableFor(HaloPickups.Category.TEMPLE).keySet()::contains));
    }

    /** Structure categories: the vetted buckets only; unknown structures place nothing. */
    @Test
    void structureCategoriesAreVetted() {
        assertEquals(HaloPickups.Category.VILLAGE, HaloPickups.categoryOf("village_plains"));
        assertEquals(HaloPickups.Category.RARE, HaloPickups.categoryOf("ancient_city"));
        assertEquals(HaloPickups.Category.RUINS, HaloPickups.categoryOf("stronghold"));
        assertEquals(HaloPickups.Category.NETHER, HaloPickups.categoryOf("bastion_remnant"));
        assertEquals(null, HaloPickups.categoryOf("desert_well"));
        assertEquals(null, HaloPickups.categoryOf(""));
        assertEquals(HaloPickups.Category.TEMPLE, HaloPickups.categoryOf("ocean_monument"));
    }

    /** The spot yaw is deterministic (a respawned gun lies exactly as before). */
    @Test
    void spotYawIsDeterministicAndInRange() {
        var pos = new net.minecraft.core.BlockPos(12, -43, 7);
        float a = HaloWeaponBundles.yawFromSpot(pos, 99);
        float b = HaloWeaponBundles.yawFromSpot(pos, 99);
        assertEquals(a, b, 0f);
        assertTrue(a >= 0f && a < 360f);
    }
}