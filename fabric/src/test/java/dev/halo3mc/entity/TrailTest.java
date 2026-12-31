package dev.halo3mc.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class TrailTest {
    private static final double PACE = 0.25;

    private static Trail.Place at(double x) {
        return new Trail.Place(x, 64.0, 0.0, 0.0f, 0.0f);
    }

    /**
     * Somebody runs straight on. The server is done with a tick between 5 and 45 milliseconds after it began; the game that draws
     * ticks {@code phase} milliseconds after that.
     *
     * @param newest whether he is simply put where he was last heard of
     * @return the slowest and the quickest he is seen to go, as a share of what he really goes
     */
    private static double[] run(double phase, int every, boolean newest) {
        Random random = new Random(7);
        Trail trail = new Trail();
        double[] comes = new double[600];
        for (int i = 0; i < comes.length; i++) {
            comes[i] = i * 50.0 + 5.0 + random.nextDouble() * 40.0;
        }
        double x = 0.0, slow = 9.0, quick = 0.0;
        int told = 0;
        for (int tick = 0; tick < 590; tick++) {
            double now = tick * 50.0 + phase, was = x;
            while (told < comes.length && comes[told] <= now) {
                told++;
                if (told % every == 0) {
                    if (!trail.goes()) {
                        trail.begin(at(x));
                    }
                    trail.add(at(told * PACE), every);
                }
            }
            if (newest) {
                x = told * PACE;
            } else if (trail.goes()) {
                x = trail.next(1.0f).x();
            }
            if (tick > 40) {
                slow = Math.min(slow, (x - was) / PACE);
                quick = Math.max(quick, (x - was) / PACE);
            }
        }
        assertEquals(590 * PACE, x, PACE * (3 + every * 2), "he stays with it");
        return new double[] {slow, quick};
    }

    @Test
    void runsOnEvenlyHoweverTheTicksOfTheTwoGamesFall() {
        for (double phase = 0.0; phase < 50.0; phase += 2.5) {
            double[] seen = run(phase, 1, false);
            assertTrue(seen[0] > 0.6 && seen[1] < 1.45, "phase " + phase + ": between " + seen[0] + " and " + seen[1]);
        }
    }

    /** What it was like before: whoever is put where he was last heard of stands still and jumps. */
    @Test
    void theNewestPlaceAloneStutters() {
        double[] seen = run(25.0, 1, true);
        assertEquals(0.0, seen[0], 1.0e-9);
        assertTrue(seen[1] >= 2.0 - 1.0e-9);
    }

    @Test
    void alsoWhenNewsComesOnlyEverySecondTick() {
        for (double phase = 0.0; phase < 50.0; phase += 5.0) {
            double[] seen = run(phase, 2, false);
            assertTrue(seen[0] > 0.45 && seen[1] < 1.6, "phase " + phase + ": between " + seen[0] + " and " + seen[1]);
        }
    }

    @Test
    void comesToAStandWhereHeIs() {
        Trail trail = new Trail();
        trail.begin(at(0.0));
        trail.add(at(0.25), 1);
        trail.add(at(0.5), 1);
        double x = 0.0;
        int ticks = 0;
        while (trail.goes() && ticks < 20) {
            double now = trail.next(1.0f).x();
            assertTrue(now > x);
            x = now;
            ticks++;
        }
        assertEquals(0.5, x, 1.0e-9);
        assertTrue(ticks <= 5, "it took him " + ticks);
    }

    @Test
    void catchesUpAfterTheServerHasHungForASecond() {
        Trail trail = new Trail();
        trail.begin(at(0.0));
        for (int i = 1; i <= 20; i++) {
            trail.add(at(i * PACE), 1);
        }
        int ticks = 0;
        while (trail.goes() && ticks < 60) {
            trail.next(1.0f);
            ticks++;
        }
        assertTrue(ticks < 14, "it took him " + ticks);
    }

    @Test
    void whoeverIsPutSomewhereElseIsThereAtOnce() {
        Trail trail = new Trail();
        trail.begin(at(0.0));
        trail.add(at(0.25), 1);
        trail.add(at(100.0), 1);
        trail.add(at(100.25), 1);
        boolean put = false;
        for (int i = 0; i < 8 && trail.goes(); i++) {
            double x = trail.next(1.0f).x();
            assertTrue(x <= 0.25 || x >= 100.0, "seen on the way at " + x);
            put |= trail.put();
        }
        assertTrue(put);
        assertFalse(trail.goes());
    }

    @Test
    void turnsTheShortWay() {
        Trail trail = new Trail();
        trail.begin(new Trail.Place(0.0, 0.0, 0.0, 170.0f, 0.0f));
        trail.add(new Trail.Place(0.0, 0.0, 0.0, -170.0f, 10.0f), 2);
        float yaw = trail.next(1.0f).yaw();
        assertTrue(yaw > 170.0f && yaw < 190.0f, "looks to " + yaw);
    }

    @Test
    void movesAlongWithWhatHeStandsOn() {
        Trail trail = new Trail();
        trail.begin(at(0.0));
        trail.add(at(0.25), 1);
        trail.shift(5.0, 1.0, 0.0);
        Trail.Place last = at(0.0);
        while (trail.goes()) {
            last = trail.next(1.0f);
        }
        assertEquals(5.25, last.x(), 1.0e-6);
        assertEquals(65.0, last.y(), 1.0e-6);
    }
}
