package dev.halo3mc.story;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FallTest {
    @Test
    void theCorridorGoesLengthByLength() {
        assertTrue(Fall.front(0) < -100.0);
        assertEquals(Fall.END - (Fall.LENGTHS - 1) * Fall.RIB, Fall.front(Fall.FIRST), 1e-6);
        double last = Double.NEGATIVE_INFINITY;
        for (int t = 0; t < 2000; t++) {
            assertTrue(Fall.front(t) >= last);
            last = Fall.front(t);
        }
        assertEquals(Fall.END, last, 1e-6);
    }

    /** Whoever runs as soon as he can, and no faster than a Spartan walks, is never caught; whoever stands still is. */
    @Test
    void oneCanGetAway() {
        double at = -56.0;
        for (int t = 0; t < 600; t++) {
            if (t > 40) {
                at += 0.215;
            }
            assertTrue(at > Fall.front(t) - 1.0, "caught after " + t);
        }
        assertTrue(Fall.front(Fall.FIRST + 8 * Fall.NEXT) > -56.0 + 1.0);
    }

    @Test
    void everybodyHasATube() {
        assertEquals(4, Fall.TUBES.length);
        for (int i = 1; i < 4; i++) {
            assertTrue(Fall.TUBES[i] - Fall.TUBES[i - 1] > 2.4);
        }
    }
}
