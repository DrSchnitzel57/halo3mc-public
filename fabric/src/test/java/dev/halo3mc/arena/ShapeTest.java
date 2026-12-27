package dev.halo3mc.arena;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class ShapeTest {
    /** However it is put down it is one of the known forms, and breaking it gives back what was put down. */
    @Test
    void everyShapeCanBePutDownEverywhereAndTakenBack() {
        Random random = new Random(7);
        for (Shape s : Shape.values()) {
            Set<Form> seen = new HashSet<>();
            for (int i = 0; i < 4000; i++) {
                Form f = s.form(Direction.values()[random.nextInt(6)], random.nextDouble(), random.nextDouble(), random.nextDouble(), random.nextFloat() * 720 - 360);
                assertEquals(s, Shape.of(f), s + " made form " + f.number);
                assertTrue(s == Shape.FULL || f != Form.FULL, s + " turned into a whole block");
                seen.add(f);
            }
            if (s != Shape.FULL) {
                assertTrue(seen.size() > 1, s + " can only be put down one way");
                assertNotSame(Form.FULL, s.shown());
            }
        }
    }

    /** Walking up to a slope and putting it down gives a way up, not a wall in the face. */
    @Test
    void aSlopeRisesAwayFromWhoeverBuildsIt() {
        for (int quarter = 0; quarter < 4; quarter++) {
            float yaw = quarter * 90;
            double turn = Math.toRadians(yaw), dx = -Math.sin(turn), dz = Math.cos(turn);
            for (Shape s : new Shape[] {Shape.SLOPE, Shape.LOW_SLOPE, Shape.HIGH_SLOPE, Shape.STAIRS}) {
                Form f = s.form(Direction.UP, 0.4, 0.0, 0.6, yaw);
                double near = top(f, 0.5 - dx * 0.4, 0.5 - dz * 0.4), far = top(f, 0.5 + dx * 0.4, 0.5 + dz * 0.4);
                assertTrue(far > near + 0.25, s + " towards " + yaw + ": " + near + " to " + far);
            }
        }
    }

    private static double top(Form f, double x, double z) {
        for (int i = 63; i >= 0; i--) {
            if (f.holds((float) x, (i + 0.5f) / 64.0f, (float) z)) {
                return (i + 1) / 64.0;
            }
        }
        return 0;
    }
}
