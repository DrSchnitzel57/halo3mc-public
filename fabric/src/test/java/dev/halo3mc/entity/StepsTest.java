package dev.halo3mc.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StepsTest {
    /** The most he is seen to rise in a tick while his place goes through these heights. */
    private static double most(double went, double... heights) {
        Steps steps = new Steps();
        for (int i = 0; i < 6; i++) {
            steps.tick(0.0, went, true);
        }
        double drawn = heights[0], most = 0.0;
        for (int i = 1; i < heights.length; i++) {
            steps.tick(heights[i] - heights[i - 1], went, true);
            double now = heights[i] + steps.off(1.0f);
            most = Math.max(most, Math.abs(now - drawn));
            drawn = now;
        }
        return most;
    }

    @Test
    void aStepIsClimbedNotJumped() {
        assertTrue(most(0.34, 0, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5) < 0.42);
        assertTrue(most(0.1, 0, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5) < 0.3);
        assertTrue(most(0.34, 0, -0.5, -0.5, -0.5, -0.5, -0.5) < 0.42);
    }

    @Test
    void onSlopesHeIsWhereHeIs() {
        Steps steps = new Steps();
        for (int i = 0; i < 20; i++) {
            steps.tick(0.25, 0.34, true);
            assertEquals(0.0f, steps.off(1.0f), 1.0e-6f);
        }
    }

    @Test
    void comesUpToItSoon() {
        Steps steps = new Steps();
        for (int i = 0; i < 6; i++) {
            steps.tick(0.0, 0.3, true);
        }
        steps.tick(0.6, 0.3, true);
        assertTrue(steps.off(1.0f) < -0.1f);
        assertEquals(0.0f, steps.off(0.0f), 1.0e-6f);
        for (int i = 0; i < 4; i++) {
            steps.tick(0.0, 0.3, true);
        }
        assertEquals(0.0f, steps.off(1.0f), 0.01f);
    }

    @Test
    void aJumpIsAJump() {
        Steps steps = new Steps();
        for (int i = 0; i < 10; i++) {
            steps.tick(0.4, 0.3, false);
            assertEquals(0.0f, steps.off(1.0f), 1.0e-6f);
        }
    }
}
