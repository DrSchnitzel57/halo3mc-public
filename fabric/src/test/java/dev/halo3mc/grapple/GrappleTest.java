package dev.halo3mc.grapple;

import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class GrappleTest {
    /** However fast he comes past, he is not swung round what he holds on to. */
    @Test
    void nobodyIsWhippedAboutOnAShortCable() {
        for (Grapple.Reel reel : Grapple.REELS) for (double aside : new double[] {0.0, 0.3, 0.8, 1.4}) {
            for (double far : new double[] {3.0, 6.0, 14.0, 30.0}) {
                Vec3 at = new Vec3(far, 0.0, 0.0), v = new Vec3(-0.2, 0.0, aside), before = at;
                double was = 1.0e9, turned = 0.0;
                int age = 0;
                while (true) {
                    v = Grapple.speed(reel, v, at.scale(-1.0), new Vec3(1.0, 0.0, 0.0), 0.0f, age == 0);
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
                assertTrue(turned < 1.7, "he goes about it by " + Math.toDegrees(turned) + " degrees, " + aside + " aside from " + far + ", after " + reel.bases() + " bases");
            }
        }
    }

    /** Every better one is better, and is come by with the bases it says. */
    @Test
    void basesBringBetterOnes() {
        for (int i = 1; i < Grapple.REELS.size(); i++) {
            Grapple.Reel before = Grapple.REELS.get(i - 1), now = Grapple.REELS.get(i);
            assertTrue(now.bases() > before.bases() && now.reach() >= before.reach() && now.most() >= before.most() && now.rest() <= before.rest() && now.held() >= before.held(), "step " + i);
            assertTrue(Grapple.step(now.bases()) == i && Grapple.step(now.bases() - 1) == i - 1, "after " + now.bases() + " bases");
        }
        assertTrue(Grapple.step(0) == 0 && Grapple.step(500) == Grapple.REELS.size() - 1);
    }

    /** A whole cable's length is a second, and quicker with the better ones. */
    @Test
    void itIsQuick() {
        double slowest = 23.0;
        for (Grapple.Reel reel : Grapple.REELS) {
            Vec3 at = new Vec3(30.0, 0.0, 0.0), v = Vec3.ZERO;
            int age = 0;
            while (at.x > 2.1 && age < 100) {
                v = Grapple.speed(reel, v, new Vec3(-at.x, 0.0, 0.0), Vec3.ZERO, 0.0f, age++ == 0);
                at = at.add(v.x, 0.0, 0.0);
            }
            assertTrue(at.x > -0.1 && age <= slowest, "30 blocks in " + age + " ticks after " + reel.bases() + " bases, stops at " + at.x);
            slowest = age;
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
