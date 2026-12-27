package dev.halo3mc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Vigour;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ShieldsTest {
    @AfterEach
    void stop() {
        HaloShields.clearAll();
    }

    /** What is left of the shield, and what of the body goes with it, both in Halo's points. */
    private static void hit(float shield, float points, float left, float through) {
        HaloShields.Absorb a = HaloShields.absorbPool(shield, points * Arms.HEALTH);
        assertEquals(left, a.shieldLeft(), 1e-3f);
        assertEquals(through * Arms.HEALTH, a.healthDamage(), 1e-3f);
    }

    @Test
    void aShieldPaysPointForPoint() {
        hit(45, 27, 18, 0);
        hit(27, 27, 0, 0);
        hit(10, 27, 0, 17);
        hit(0, 27, 0, 27);
        hit(45, 0, 45, 0);
        hit(45, -5, 45, 0);
    }

    @Test
    void itWaitsAndThenComesBackAsFastAsItsFileSays() {
        Vigour v = Vigour.player();
        UUID id = UUID.randomUUID();
        assertEquals(v.shield(), HaloShields.raw(id), "it starts full");
        HaloShields.absorbMinecraftDamage(id, 1000);
        int waits = Math.round(v.shieldAfter() * 20);
        for (int i = 0; i < waits; i++) {
            HaloShields.tick(id);
        }
        assertEquals(0, HaloShields.raw(id), "nothing before its time");
        HaloShields.tick(id);
        assertTrue(HaloShields.raw(id) > 0);
        for (int i = 0; i < Math.round(v.shieldSeconds() * 20); i++) {
            HaloShields.tick(id);
        }
        assertEquals(v.shield(), HaloShields.raw(id), 1e-3f);
    }

    @Test
    void aHitStartsTheWaitAgain() {
        UUID id = UUID.randomUUID();
        HaloShields.absorbMinecraftDamage(id, 10);
        for (int i = 0; i < 90; i++) {
            HaloShields.tick(id);
        }
        HaloShields.absorbMinecraftDamage(id, 1);
        float then = HaloShields.raw(id);
        for (int i = 0; i < 90; i++) {
            HaloShields.tick(id);
        }
        assertEquals(then, HaloShields.raw(id));
        HaloShields.mend(id);
        HaloShields.tick(id);
        assertTrue(HaloShields.raw(id) > then, "a regenerator does not wait");
    }

    @Test
    void anotherServerKnowsNothingOfThisOne() throws Exception {
        UUID id = UUID.randomUUID();
        float full = HaloShields.raw(id);
        HaloShields.setShield(id, 3);
        var other = new FutureTask<Float>(() -> HaloShields.raw(id));
        Thread.ofPlatform().start(other);
        assertEquals(full, other.get().floatValue());
        assertEquals(3, HaloShields.raw(id));
    }
}
