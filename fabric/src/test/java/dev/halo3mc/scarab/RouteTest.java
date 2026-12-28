package dev.halo3mc.scarab;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteTest {
    @Test
    void corridorUsesTheWidthAndDirectionOfTheApproach() {
        // The grade probe only samples the ground function and needs no animation data.
        var ridge = new ScarabWalk(null, (x, z) -> z > 20 ? 36 : -40);
        assertTrue(ridge.uphill(1, 42) > 32);
        assertEquals(0.0, ridge.uphill(-1, 34));
        var pillar = new ScarabWalk(null, (x, z) -> Math.abs(x) < 1 ? 48 : 0);
        assertEquals(0.0, pillar.uphill(1, 42));
        var unloaded = new ScarabWalk(null, (x, z) -> x > 10 ? Double.NaN : 0);
        assertTrue(Double.isInfinite(unloaded.uphill(1, 34)));
    }
}
