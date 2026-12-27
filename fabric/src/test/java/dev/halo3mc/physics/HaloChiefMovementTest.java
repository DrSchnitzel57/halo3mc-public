package dev.halo3mc.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.physics.HaloChiefMovement.Pace;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** A Spartan moves as fast, as high and for as long as Halo 3's files say. */
class HaloChiefMovementTest {
    private static final double UNIT = 3.048;
    private static final Pace P = Pace.USUAL;

    private static Vec3 run(Vec3 from, int ticks, double ahead, double left, boolean ground, boolean sneaking, double haste, double slip) {
        Vec3 v = from;
        for (int i = 0; i < ticks; i++) {
            v = HaloChiefMovement.along(P, v, 0.0, ahead, left, ground, sneaking, haste, 1.0, 1.0, slip);
        }
        return v;
    }

    @Test
    void heReachesHalosSpeedsAndNoMore() {
        assertEquals(2.25 * UNIT, run(Vec3.ZERO, 20, 1, 0, true, false, 1, 0.6).z * 20, 1e-6);
        assertEquals(-2.0 * UNIT, run(Vec3.ZERO, 20, -1, 0, true, false, 1, 0.6).z * 20, 1e-6);
        assertEquals(2.0 * UNIT, run(Vec3.ZERO, 20, 0, 1, true, false, 1, 0.6).x * 20, 1e-6);
        assertEquals(0.9 * UNIT, run(Vec3.ZERO, 20, 1, 0, true, true, 1, 0.6).z * 20, 1e-6);
        assertEquals(2.25 * 1.3 * UNIT, run(Vec3.ZERO, 20, 1, 0, true, false, 1.3, 0.6).z * 20, 1e-6);
    }

    @Test
    void ittakesHimAMomentToStartAndToStop() {
        // 2.25 units a second at 9.6 a second every second is just under a quarter of one.
        assertTrue(run(Vec3.ZERO, 4, 1, 0, true, false, 1, 0.6).z * 20 < 2.25 * UNIT - 0.01);
        assertEquals(2.25 * UNIT, run(Vec3.ZERO, 5, 1, 0, true, false, 1, 0.6).z * 20, 1e-6);
        assertEquals(0.0, run(new Vec3(0, 0, P.forward()), 5, 0, 0, true, false, 1, 0.6).length(), 1e-9);
        assertTrue(run(new Vec3(0, 0, P.forward()), 5, 0, 0, true, false, 1, 0.98).z > P.forward() * 0.7, "ice");
    }

    @Test
    void inTheAirHeKeepsWhatHeHasAndCanOnlyLeanOnIt() {
        Vec3 thrown = new Vec3(0.0, 0.0, 1.0);
        assertEquals(1.0, run(thrown, 30, 0, 0, false, false, 1, 0.6).z, 1e-9);
        assertEquals(1.0, run(thrown, 30, 1, 0, false, false, 1, 0.6).z, 1e-9);
        assertEquals(1.0 - 30 * 1.05 * UNIT / 400, run(thrown, 30, -1, 0, false, false, 1, 0.6).z, 1e-6);
        assertTrue(run(Vec3.ZERO, 200, 1, 0, false, false, 1, 0.6).z <= P.forward() + 1e-9);
    }

    @Test
    void heJumpsAsHighAndAsLongAsInHalo() {
        double v = P.jump();
        double y = 0.0;
        double top = 0.0;
        int ticks = 0;
        do {
            y += v - P.gravity() * 0.5;
            v -= P.gravity();
            top = Math.max(top, y);
            ticks++;
        } while (y > 0.0);
        assertEquals(3.08 * 3.08 / (2 * 4.17) * UNIT, top, 0.03);
        assertEquals(2 * 3.08 / 4.17, ticks / 20.0, 0.06);
    }
}
