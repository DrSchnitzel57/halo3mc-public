package dev.halo3mc.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FramePaceTest {
    @Test
    void aLimitNextToTheScreensPaceIsLeftToTheScreen() {
        assertEquals(FramePace.NONE, FramePace.limit(100, 100, false, true, 100.0f));
        assertEquals(FramePace.NONE, FramePace.limit(100, 100, false, true, 60.0f));
        assertEquals(FramePace.NONE, FramePace.limit(60, 60, false, true, 59.94f));
        assertEquals(140, FramePace.limit(140, 140, false, true, 144.0f)); // what the player set is never gone beyond
    }

    @Test
    void aLowerLimitStays() {
        assertEquals(30, FramePace.limit(30, 30, false, true, 60.0f));
        assertEquals(60, FramePace.limit(60, 60, false, true, 120.0f)); // every picture stands there for two of the screen's
        assertEquals(60, FramePace.limit(60, 60, false, true, 100.0f));
        assertEquals(60, FramePace.limit(60, 60, true, true, 100.0f));
        assertEquals(10, FramePace.limit(10, 100, false, true, 60.0f)); // nobody is there
        assertEquals(100, FramePace.limit(100, 100, false, false, 100.0f)); // pictures do not wait for the screen
        assertEquals(100, FramePace.limit(100, 100, false, true, 0.0f));
    }

    @Test
    void theTitleIsAsSmoothAsTheWorld() {
        assertEquals(FramePace.NONE, FramePace.limit(60, 100, true, true, 60.0f));
        assertEquals(FramePace.NONE, FramePace.limit(60, 260, true, true, 144.0f));
        assertEquals(144, FramePace.limit(60, 260, true, false, 144.0f)); // but not more than can be seen
        assertEquals(30, FramePace.limit(60, 30, true, true, 60.0f));
    }

    @Test
    void aFlightIsDrawnForWhenItIsShown() {
        java.util.Random random = new java.util.Random(4);
        double real = 0.0, shown = 0.0, least = 1.0, most = 0.0;
        double late = 0.0;
        for (int i = 0; i < 3000; i++) {
            double next = random.nextDouble() * 0.004, dt = 1.0 / 60.0 + next - late;
            late = next;
            float even = FramePace.even((float) dt, 60.0f);
            real += dt;
            shown += even;
            least = Math.min(least, even);
            most = Math.max(most, even);
        }
        assertTrue(Math.abs(real - shown) < 0.03, real + " " + shown);
        assertTrue(most - least < 0.001, least + " to " + most);
    }
}
