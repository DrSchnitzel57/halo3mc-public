package dev.halo3mc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.Test;

class HaloDifficultyTest {
    @Test
    void legendaryDoesNotFollowTheNextServerOrOverridePeaceful() throws Exception {
        try {
            HaloDifficulty.setLegendary(true);
            assertEquals(HaloDifficulty.LEGENDARY, HaloDifficulty.current(Difficulty.NORMAL));
            assertEquals(HaloDifficulty.EASY, HaloDifficulty.current(Difficulty.PEACEFUL));
            var other = new java.util.concurrent.FutureTask<>(() -> HaloDifficulty.current(Difficulty.NORMAL));
            Thread.ofPlatform().start(other);
            assertEquals(HaloDifficulty.NORMAL, other.get());
            assertEquals(HaloDifficulty.LEGENDARY, HaloDifficulty.current(Difficulty.HARD));
        } finally {
            HaloDifficulty.resetSession();
        }
        assertEquals(HaloDifficulty.HEROIC, HaloDifficulty.current(Difficulty.HARD));
    }

    @Test
    void minecraftDifficultyMapsToHaloTiers() {
        assertEquals(HaloDifficulty.EASY, HaloDifficulty.of(Difficulty.PEACEFUL, false));
        assertEquals(HaloDifficulty.EASY, HaloDifficulty.of(Difficulty.EASY, false));
        assertEquals(HaloDifficulty.NORMAL, HaloDifficulty.of(Difficulty.NORMAL, false));
        assertEquals(HaloDifficulty.HEROIC, HaloDifficulty.of(Difficulty.HARD, false));
    }

    @Test
    void legendaryToggleLiftsNormalAndHardButNotEasy() {
        assertEquals(HaloDifficulty.LEGENDARY, HaloDifficulty.of(Difficulty.NORMAL, true));
        assertEquals(HaloDifficulty.LEGENDARY, HaloDifficulty.of(Difficulty.HARD, true));
        assertEquals(HaloDifficulty.EASY, HaloDifficulty.of(Difficulty.PEACEFUL, true));
        assertEquals(HaloDifficulty.EASY, HaloDifficulty.of(Difficulty.EASY, true));
    }

    /** Bungie's numbers, out of the globals of their game. */
    @Test
    void theNumbersAreBungies() {
        assertEquals(0.10f, HaloDifficulty.EASY.damage, 1e-6f);
        assertEquals(0.775f, HaloDifficulty.NORMAL.damage, 1e-6f);
        assertEquals(1.0f, HaloDifficulty.HEROIC.damage, 1e-6f);
        assertEquals(1.6f, HaloDifficulty.LEGENDARY.damage, 1e-6f);

        assertEquals(1.4f, HaloDifficulty.EASY.rechargeTime, 1e-6f);
        assertEquals(1.0f, HaloDifficulty.NORMAL.rechargeTime, 1e-6f);
        assertEquals(0.7f, HaloDifficulty.HEROIC.rechargeTime, 1e-6f);
        assertEquals(0.3f, HaloDifficulty.LEGENDARY.rechargeTime, 1e-6f);

        assertEquals(4.0f, HaloDifficulty.EASY.meleeDelay, 1e-6f);
        assertEquals(2.0f, HaloDifficulty.NORMAL.meleeDelay, 1e-6f);
        assertEquals(1.0f, HaloDifficulty.HEROIC.meleeDelay, 1e-6f);
        assertEquals(0.25f, HaloDifficulty.LEGENDARY.meleeDelay, 1e-6f);
    }

    /** Harder means quicker and deadlier, not that everybody takes more: only Legendary has strengths of its own. */
    @Test
    void deadlinessRisesWithoutTouchingPools() {
        HaloDifficulty[] tiers = HaloDifficulty.values();
        for (int i = 1; i < tiers.length; i++) {
            assertTrue(tiers[i].damage > tiers[i - 1].damage);
            assertTrue(tiers[i].rechargeTime < tiers[i - 1].rechargeTime);
            assertTrue(tiers[i].meleeDelay < tiers[i - 1].meleeDelay);
        }
    }
}
