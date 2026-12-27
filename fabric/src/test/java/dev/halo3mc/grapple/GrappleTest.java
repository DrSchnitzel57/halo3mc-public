package dev.halo3mc.grapple;

import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class GrappleTest {
    /** However fast he comes past, he is not swung round what he holds on to. */
    @Test
    void nobodyIsWhippedAboutOnAShortCable() {
        for (double aside : new double[] {0.0, 0.3, 0.8, 1.4}) {
            for (double far : new double[] {3.0, 6.0, 14.0, 30.0}) {
                Vec3 at = new Vec3(far, 0.0, 0.0), v = new Vec3(-0.2, 0.0, aside), before = at;
                double was = 1.0e9, turned = 0.0;
                int age = 0;
                while (true) {
                    v = Grapple.speed(v, at.scale(-1.0), new Vec3(1.0, 0.0, 0.0), 0.0f, age == 0);
                    at = at.add(v.multiply(1.0, 0.0, 1.0));
                    age++;
                    double now = at.length();
                    if (now < Grapple.SHORT && before.length() < Grapple.SHORT) {
                        turned += Math.acos(Math.clamp(at.normalize().dot(before.normalize()), -1.0, 1.0));
                    }
                    if (now < 2.1 || Grapple.turns(now, was, age) || age > Grapple.LONGEST) {
                        break;
                    }
                    before = at;
                    was = now;
                }
                assertTrue(turned < 1.7, "he goes about it by " + Math.toDegrees(turned) + " degrees, " + aside + " aside from " + far);
            }
        }
    }

    /** Where the cable ends his speed is his, but for what goes into the ground or the wall. */
    @Test
    void whoGetsThereKeepsHisSpeed() {
        Vec3 along = Grapple.keeps(new Vec3(1.0, -0.4, 0.0), new Vec3(0.0, 1.0, 0.0));
        assertTrue(along.x > 0.9 && along.y == 0.0, "over the ground " + along);
        Vec3 up = Grapple.keeps(new Vec3(0.8, 0.8, 0.0), new Vec3(-1.0, 0.0, 0.0));
        assertTrue(up.y > 0.7 && up.x == 0.0, "up a wall " + up);
        Vec3 off = Grapple.keeps(new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, 1.0, 0.0));
        assertTrue(off.y > 0.9, "away from it " + off);
    }
}
