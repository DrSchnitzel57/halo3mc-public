package dev.halo3mc.client.input;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies CouchCraft gamepad radial deadzone and nonlinear Halo stick response curve. */
class GamepadTest {
    @Test
    void innerDeadzoneZerosSmallDrift() {
        float[] zero = Gamepad.shapeStick(0.08f, -0.09f);
        assertEquals(0.0f, zero[0], 1e-6f);
        assertEquals(0.0f, zero[1], 1e-6f);
    }

    @Test
    void outerEdgeClampsCleanlyAndResponseIsMonotonic() {
        float prev = 0.0f;
        for (int i = 2; i <= 10; i++) {
            float raw = i * 0.1f;
            float[] shaped = Gamepad.shapeStick(raw, 0.0f);
            assertTrue(shaped[0] >= prev, "response must be monotonic at raw=" + raw);
            assertTrue(shaped[0] <= 1.0001f, "response must clamp at 1.0");
            prev = shaped[0];
        }
        assertEquals(1.0f, Gamepad.shapeStick(1.0f, 0.0f)[0], 1e-5f);
        float[] diag = Gamepad.shapeStick(1.0f, 1.0f);
        assertEquals(1.0f, (float) Math.hypot(diag[0], diag[1]), 1e-5f);
    }
}
