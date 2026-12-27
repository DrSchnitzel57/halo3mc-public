package dev.halo3mc.client.render3d;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HaloFPProjectionTest {
    @Test
    void referenceScaleConvertsTheHandProjectionWithoutMovingTheWorld() {
        double halfHeight = Math.tan(Math.toRadians(35.0)) / (16.0 / 9.0);
        float referenceVertical = (float) Math.toDegrees(2.0 * Math.atan(halfHeight));
        assertEquals(1.0f, HaloFPRenderer.referenceProjectionScale(referenceVertical), 1e-5f);
        assertTrue(HaloFPRenderer.referenceProjectionScale(70.0f) > 1.7f);
        assertEquals(1.0f, HaloFPRenderer.referenceProjectionScale(Float.NaN));
        assertEquals(1.0f, HaloFPRenderer.referenceProjectionScale(0));
        assertEquals(1.0f, HaloFPRenderer.referenceProjectionScale(180));
    }

    @Test
    void visualAngleStaysStableAcrossWorldFovAndAspect() {
        for (float aspect : new float[]{4.0f / 3.0f, 16.0f / 9.0f}) {
            for (float worldFov : new float[]{50.0f, 70.0f, 110.0f}) {
                double perspectiveY = 1.0 / Math.tan(Math.toRadians(worldFov / 2.0));
                double correctedY = perspectiveY * HaloFPRenderer.referenceProjectionScale(worldFov);
                double expected = (16.0 / 9.0) / Math.tan(Math.toRadians(35.0));
                assertEquals(expected, correctedY, 1e-5);
                assertEquals(expected / aspect, correctedY / aspect, 1e-5);
            }
        }
    }
}
