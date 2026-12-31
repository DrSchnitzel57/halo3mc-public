package dev.halo3mc.client.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class CopiesTest {
    private static final long TICK = 50_000_000L;
    private static final Vec3 FIRST = new Vec3(0.0, 64.0, 0.0), SECOND = new Vec3(1.5, 64.0, 0.0);
    private final Copies copies = new Copies();

    /** Two stand side by side and fire at once: that is two shots, though each of them hears of both. */
    @Test
    void twoShotsAreTwo() {
        int heard = 0;
        // each fires his own at once, and hears of the other's a tick later
        heard += copies.again("shot", FIRST, "here", 0, 0L) ? 0 : 1;
        heard += copies.again("shot", SECOND, "here", 1, 0L) ? 0 : 1;
        heard += copies.again("shot", SECOND, "here", 0, TICK) ? 0 : 1;
        heard += copies.again("shot", FIRST, "here", 1, TICK) ? 0 : 1;
        assertEquals(2, heard);
    }

    @Test
    void oneShotIsHeardOnce() {
        assertFalse(copies.again("shot", FIRST, "here", 0, 0L));
        assertTrue(copies.again("shot", FIRST.add(0.4, -0.2, 0.0), "here", 1, TICK));
        assertFalse(copies.again("shot", FIRST, "here", 0, 2 * TICK), "the next one of his is another");
        assertTrue(copies.again("shot", FIRST, "here", 1, 3 * TICK));
    }

    @Test
    void farAwayLaterOrInAnotherWorldIsAnother() {
        assertFalse(copies.again("shot", FIRST, "here", 0, 0L));
        assertFalse(copies.again("shot", new Vec3(20.0, 64.0, 0.0), "here", 1, 0L));
        assertFalse(copies.again("shot", FIRST, "there", 2, 0L));
        assertFalse(copies.again("bang", FIRST, "here", 3, 0L));
        assertFalse(copies.again("shot", FIRST, "here", 4, 20 * TICK));
    }

    @Test
    void whoIsAloneHearsEverything() {
        for (int i = 0; i < 20; i++) {
            assertFalse(copies.again("shot", FIRST, "here", 0, i * 1000L));
        }
    }
}
