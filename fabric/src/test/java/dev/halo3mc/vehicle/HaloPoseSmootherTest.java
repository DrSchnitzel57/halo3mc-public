package dev.halo3mc.vehicle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A vehicle glides from tick to tick, whatever the news does. */
class HaloPoseSmootherTest {

    private static final double EPS = 1.0e-9;

    @Test
    void emptyStreamHasNoSample() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        assertFalse(smoother.hasStream());
        assertNull(smoother.sample(0, 0.5));
    }

    @Test
    void constantMotionSamplesExactlyOnTheLineBetweenStates() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        double v = 0.42; // blocks/tick — a Warthog near top speed
        for (long t = 0; t <= 60; t++) {
            smoother.record(t, v * t, 0.0, 7.0, (float) (t * 2.0), 0.0f);
        }
        // A frame at (tick 60, partial p) must draw the pose of tick 59 + p, i.e. vanilla's own
        // one-tick trail, and do it at a 240 Hz cadence without drift.
        double worst = 0.0;
        for (int f = 0; f < 240; f++) {
            double partial = f / 240.0;
            HaloPoseSmoother.Sample s = smoother.sample(60, partial);
            assertNotNull(s);
            worst = Math.max(worst, Math.abs(s.x() - v * (59.0 + partial)));
            worst = Math.max(worst, Math.abs(s.z() - 7.0));
            worst = Math.max(worst, Math.abs(HaloPoseSmoother.wrapDegrees(
                    s.yawDeg() - (float) (2.0 * (59.0 + partial)))));
        }
        assertTrue(worst < EPS, "linear replay must be exact, worst error " + worst);
    }

    @Test
    void acceleratingStreamReplaysVerticesExactlyAndOvershootsNowhere() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        // The default Jeep ramp: +0.045 b/t every tick from standstill, integrated to vertices.
        // Record and sample tick by tick: the smoother replays the LAST TWO states, so a vertex
        // is sampled right after it arrives (the way the renderer sees it), not retroactively.
        double previous = 0.0;
        smoother.record(0, 0.0, 0.0, 0.0, 0.0f, 0.0f);
        for (long t = 1; t <= 12; t++) {
            double current = 0.045 * t * (t + 1) / 2.0; // P(t) = sum_{i=1..t} 0.045 i
            smoother.record(t, current, 0.0, 0.0, 0.0f, 0.0f);
            // Frame edges land exactly on the vertices (vanilla's trail convention): partial 0
            // draws the previous state, partial 1 the newest.
            assertEquals(previous, smoother.sample(t, 0.0).x(), EPS,
                    "tick " + t + " partial 0 must draw the previous state");
            assertEquals(current, smoother.sample(t, 1.0).x(), EPS,
                    "tick " + t + " partial 1 must draw the newest state");
            // Every interior frame lies strictly between the vertices: no overshoot, no hop.
            for (int f = 1; f < 60; f++) {
                double x = smoother.sample(t, f / 60.0).x();
                assertTrue(x >= previous - EPS && x <= current + EPS,
                        "interior frame left the segment: " + x);
            }
            previous = current;
        }
    }

    @Test
    void stalledStreamExtrapolatesOneTickFadingToHold() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        smoother.record(9, 0.0, 0.0, 0.0, 0.0f, 0.0f);
        smoother.record(10, 0.4, 0.0, 0.0, 0.0f, 0.0f);
        // Half a tick of stall: still inside the interpolation segment.
        HaloPoseSmoother.Sample mid = smoother.sampleWithStall(10, 0.0, 0.5);
        assertEquals(0.2, mid.x(), EPS);
        // 1.2 ticks of stall: extrapolation caps at one tick and fades to a hold.
        HaloPoseSmoother.Sample past = smoother.sampleWithStall(10, 0.0, 1.2);
        assertTrue(past.x() > 0.4 && past.x() <= 0.4 + HaloPoseSmoother.EXTRAP_MAX_TICKS * 0.4
                        + EPS,
                "extrapolation must stay bounded by one tick of travel, got " + past.x());
        // Fully stalled: holds exactly at the newest state, never drifts on.
        HaloPoseSmoother.Sample held = smoother.sampleWithStall(10, 0.0, 7.0);
        assertEquals(0.4, held.x(), EPS);
    }

    @Test
    void parkedStreamDoesNotExtrapolate() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        smoother.record(9, 3.0, 0.0, 3.0, 0.0f, 0.0f);
        smoother.record(10, 3.0, 0.0, 3.0, 0.0f, 0.0f);
        HaloPoseSmoother.Sample held = smoother.sampleWithStall(10, 0.0, 5.0);
        assertEquals(3.0, held.x(), EPS); // a parked hull must not creep forward
    }

    @Test
    void bigCorrectionGlidesInInsteadOfHopping() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        for (long t = 0; t <= 5; t++) {
            smoother.record(t, 0.0, 0.0, 0.0, 0.0f, 0.0f);
        }
        smoother.record(6, 3.0, 0.0, 0.0, 0.0f, 0.0f); // a 3-block correction arrives
        // A correction bigger than one smooth step arrives: the frame at the END of that tick
        // (partial -> 1) may have moved at most MAX_SMOOTH_STEP from where it was drawn.
        HaloPoseSmoother.Sample right = smoother.sample(6, 1.0);
        assertTrue(right.x() <= HaloPoseSmoother.MAX_SMOOTH_STEP_BLOCKS + EPS,
                "a 3-block correction must not hop more than one smooth step, drew " + right.x());
        assertTrue(right.x() > 0.0, "the draw still moves towards the corrected pose");
        // And it closes on the truth: after enough settled ticks the residual has decayed away.
        for (long t = 7; t <= 26; t++) {
            smoother.record(t, 3.0, 0.0, 0.0, 0.0f, 0.0f);
        }
        HaloPoseSmoother.Sample settled = smoother.sample(26, 1.0);
        assertEquals(3.0, settled.x(), 0.02);
        assertTrue(smoother.residualLength() < 0.02,
                "residual must decay to nothing, got " + smoother.residualLength());
    }

    @Test
    void teleportLandsImmediately() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        smoother.record(3, 0.0, 0.0, 0.0, 0.0f, 0.0f);
        smoother.record(4, 40.0, 2.0, -12.0, 90.0f, 0.0f); // respawn / command move
        HaloPoseSmoother.Sample landed = smoother.sample(4, 1.0);
        assertEquals(40.0, landed.x(), EPS);
        assertEquals(2.0, landed.y(), EPS);
        assertEquals(-12.0, landed.z(), EPS);
        assertEquals(0.0, smoother.residualLength(), EPS);
    }

    @Test
    void yawInterpolatesTheShortWayAround() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        smoother.record(1, 0.0, 0.0, 0.0, 179.0f, 0.0f);
        smoother.record(2, 0.0, 0.0, 0.0, -179.0f, 0.0f); // a 2-degree right turn through 180
        HaloPoseSmoother.Sample half = smoother.sample(2, 0.5);
        assertEquals(-180.0f, HaloPoseSmoother.wrapDegrees(half.yawDeg()), 0.01f);
        // Yaw corrections bigger than the per-tick step also glide, never snap 180 degrees.
        HaloPoseSmoother snapped = new HaloPoseSmoother();
        snapped.record(1, 0.0, 0.0, 0.0, 0.0f, 0.0f);
        snapped.record(2, 0.0, 0.0, 0.0, 90.0f, 0.0f);
        HaloPoseSmoother.Sample right = snapped.sample(2, 1.0);
        assertTrue(Math.abs(right.yawDeg()) <= HaloPoseSmoother.MAX_SMOOTH_STEP_DEG + 0.001f,
                "a 90-degree correction must draw at most the capped step, got " + right.yawDeg());
    }

    @Test
    void sameTickRestatementIsNotASecondHistoryStep() {
        HaloPoseSmoother smoother = new HaloPoseSmoother();
        smoother.record(4, 1.0, 0.0, 0.0, 0.0f, 0.0f);
        smoother.record(5, 1.5, 0.0, 0.0, 0.0f, 0.0f);
        smoother.record(5, 1.55, 0.0, 0.0, 0.0f, 0.0f); // late correction for the SAME tick
        HaloPoseSmoother.Sample half = smoother.sample(5, 0.5);
        assertEquals(1.275, half.x(), EPS); // midpoint of tick 4 -> corrected tick 5, no stutter
    }
}
