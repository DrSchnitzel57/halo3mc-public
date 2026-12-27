package dev.halo3mc.client.sky;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The colours of the air at any hour. */
class AirTest {
    private static float[] sky(double sunDegrees, double up, double turn) {
        float[] out = new float[3];
        Air.sky(up, turn, Math.sin(Math.toRadians(sunDegrees)), out);
        return out;
    }

    private static float bright(float[] c) {
        return c[0] * 0.2126f + c[1] * 0.7152f + c[2] * 0.0722f;
    }

    @Test
    void theDayIsBlueAndDuskIsRed() {
        float[] noon = sky(60, 0.9, 1.5);
        assertTrue(noon[2] > noon[1] && noon[1] > noon[0] * 1.5f, "blue overhead");
        float[] dusk = sky(1, 0.03, 0.0);
        assertTrue(dusk[0] > dusk[1] && dusk[1] > dusk[2] * 2.0f, "red where the sun goes down");
        assertTrue(bright(sky(60, 0.03, 1.5)) > bright(noon), "brighter low down than overhead");
    }

    @Test
    void itGetsDarkerAsTheSunGoesDown() {
        float before = Float.MAX_VALUE;
        for (double sun : new double[] {30, 10, 2, -3, -7, -12}) {
            float now = bright(sky(sun, 0.7, 1.0));
            assertTrue(now < before, "at " + sun);
            assertTrue(now >= 0.0f && Float.isFinite(now));
            before = now;
        }
        assertTrue(before < 0.001f, "and dark in the end, " + before);
    }

    @Test
    void theTableSaysWhatTheSkyIs() {
        Air air = new Air();
        assertTrue(air.follow(0.5, 4), "a first look is worked out at once");
        float[] c = new float[3];
        float[] exact = new float[3];
        for (double up : new double[] {0.02, 0.2, 0.6, 0.98}) {
            for (double turn : new double[] {0.7, 2.0, 3.0}) {
                air.look(up, turn, c);
                Air.sky(up, turn, 0.5, exact);
                for (int i = 0; i < 3; i++) {
                    assertEquals(exact[i], c[i], 0.05f + exact[i] * 0.05f, "up " + up + " turn " + turn);
                }
            }
        }
    }

    @Test
    void itFollowsTheSunALittleAtATimeAndJumpsWhenTheSunDoes() {
        Air air = new Air();
        air.follow(0.5, 4);
        assertFalse(air.follow(0.5005, 16), "too little to matter");
        assertFalse(air.follow(0.51, 16), "begins");
        int calls = 0;
        while (!air.follow(0.51, 16)) {
            assertTrue(++calls < 10, "done after a few pictures");
        }
        assertEquals(3, calls);
        assertTrue(air.follow(-0.4, 1), "night falls at once when somebody turns the clock");
    }

    @Test
    void theEyeOpensAtDuskButNotWithoutEnd() {
        assertTrue(HaloSky.exposure(0.02f) > HaloSky.exposure(0.6f) * 3.0f);
        assertTrue(HaloSky.exposure(0.0f) < 15.0f);
        assertEquals(0.0f, HaloSky.shown(0.0f));
        assertTrue(HaloSky.shown(50.0f) <= 1.0f);
    }
}
