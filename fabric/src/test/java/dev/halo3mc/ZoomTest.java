package dev.halo3mc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ZoomTest {
    @Test
    void everyScopeHasItsSteps() {
        assertArrayEquals(new float[] {1, 2}, HaloZoom.cycle(1, 2, 2), 1e-4f, "battle rifle");
        assertArrayEquals(new float[] {1, 4, 9}, HaloZoom.cycle(2, 4, 9), 1e-4f, "sniper");
        assertArrayEquals(new float[] {1, HaloZoom.SMART_ZOOM}, HaloZoom.cycle(0, 0, 0), 1e-4f, "without a scope there is still a little");
    }

    @Test
    void pressingOnComesBackToNothing() {
        float[] sniper = HaloZoom.cycle(2, 4, 9);
        int at = 0;
        for (float wanted : new float[] {4, 9, 1}) {
            at = HaloZoom.nextIndex(sniper, at);
            assertEquals(wanted, HaloZoom.factorAt(sniper, at), 1e-4f);
        }
        assertEquals(1, HaloZoom.factorAt(sniper, 9), 1e-4f, "there is no such step");
    }

    @Test
    void theViewNarrowsAndTheMouseSlowsAsMuch() {
        assertEquals(70, HaloZoom.fovFor(70, 1), 1e-4f);
        assertEquals(17.5f, HaloZoom.fovFor(70, 4), 1e-4f);
        assertEquals(HaloZoom.MIN_FOV, HaloZoom.fovFor(70, 100), 1e-4f);
        assertEquals(0.5f, HaloZoom.sensitivityScale(2), 1e-6f);
    }

    @Test
    void itPullsInWithoutGoingTooFar() {
        float at = 1;
        for (int i = 0; i < 40; i++) {
            float next = HaloZoom.ease(at, 9, 0.016f);
            assertTrue(next >= at && next <= 9);
            at = next;
        }
        assertEquals(9, at, 1e-3f);
    }
}
