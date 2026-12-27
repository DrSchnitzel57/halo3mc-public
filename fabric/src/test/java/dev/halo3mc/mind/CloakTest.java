package dev.halo3mc.mind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.arms.Arms;
import org.junit.jupiter.api.Test;

/** How far off a cloaked enemy is seen. */
class CloakTest {
    /** How far an Elite sees. */
    private static final double SIGHT = 30.0 * Arms.BLOCKS;

    @Test
    void standingStillHidesBestButNeverCloseBy() {
        assertEquals(Cloak.CLOSE, Cloak.seenFrom(SIGHT, 0.0), 1e-9);
        assertEquals(Cloak.CLOSE, Cloak.seenFrom(SIGHT, Cloak.WALK), 1e-9);
        assertTrue(Cloak.CLOSE > 1.25 * Arms.BLOCKS * 2.0, "nobody walks up to an Elite's blade unseen");
    }

    @Test
    void theFasterTheFartherUpToASprint() {
        double before = Cloak.CLOSE;
        for (double speed = Cloak.WALK; speed <= Cloak.SPRINT; speed += 0.1) {
            double now = Cloak.seenFrom(SIGHT, speed);
            assertTrue(now >= before);
            before = now;
        }
        assertEquals(Cloak.CLOSE + Cloak.SHIMMER, Cloak.seenFrom(SIGHT, Cloak.SPRINT), 1e-9);
        assertEquals(Cloak.CLOSE + Cloak.SHIMMER, Cloak.seenFrom(SIGHT, 20.0), 1e-9);
        assertTrue(Cloak.seenFrom(SIGHT, 20.0) < SIGHT, "it hides something even then");
    }

    @Test
    void nobodySeesFartherForIt() {
        assertEquals(5.0, Cloak.seenFrom(5.0, 0.0), 1e-9);
        assertEquals(5.0, Cloak.seenFrom(5.0, Cloak.SPRINT), 1e-9);
    }
}
