package dev.halo3mc.client;

import dev.halo3mc.client.hud.HaloVisor;
import org.junit.jupiter.api.Test;
import net.minecraft.world.phys.Vec3;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** From which side the player is jolted. */
class HaloHitReactionsTest {
    @Test
    void newBodyHasNoOldAttackerOrFalseShieldFlash() {
        HaloHitReactions.resetBody();
        HaloVisor.setShield(50, 70);
        HaloVisor.setShield(40, 70);
        HaloHitReactions.onImpactSynced(7, 10, 1, 20);
        org.junit.jupiter.api.Assertions.assertTrue(HaloVisor.sinceHurt() < 1.0f);
        HaloHitReactions.resetBody();
        HaloVisor.setShield(9, 70);
        org.junit.jupiter.api.Assertions.assertTrue(HaloVisor.sinceHurt() > 900.0f);
        assertEquals(9f, HaloVisor.shield());
        org.junit.jupiter.api.Assertions.assertNull(HaloHitReactions.lastSyncedImpact());
        HaloHitReactions.resetBody();
    }

    private static String dir(double yaw, double sx, double sz) {
        return HaloHitReactions.reactionDirection(0.0, 0.0, yaw, sx, sz);
    }

    @Test
    void hitInFrontIsFront() {
        assertEquals("front", dir(0.0, 0.0, 3.0));
    }

    @Test
    void hitBehindIsBack() {
        assertEquals("back", dir(0.0, 0.0, -3.0));
    }

    @Test
    void hitOnRightIsRight() {
        assertEquals("right", dir(0.0, -3.0, 0.0));
    }

    @Test
    void hitOnLeftIsLeft() {
        assertEquals("left", dir(0.0, 3.0, 0.0));
    }

    @Test
    void dominantAxisWinsOnDiagonal() {
        // Mostly in front, slightly to the right: front dominates.
        assertEquals("front", dir(0.0, -1.0, 4.0));
        // Mostly to the right, slightly in front: right dominates.
        assertEquals("right", dir(0.0, -4.0, 1.0));
    }

    @Test
    void directionFollowsFacing() {
        for (float yaw : new float[]{0, 37, 90, 180, 270, 359}) {
            Vec3 forward = Vec3.directionFromRotation(0, yaw);
            Vec3 right = forward.cross(new Vec3(0, 1, 0));
            assertEquals("front", dir(yaw, forward.x, forward.z));
            assertEquals("back", dir(yaw, -forward.x, -forward.z));
            assertEquals("right", dir(yaw, right.x, right.z));
            assertEquals("left", dir(yaw, -right.x, -right.z));
        }
    }

    @Test
    void clipNameIsTheAuthoredSping() {
        assertEquals("s_ping:front:gut:var0", HaloHitReactions.clipFor("front"));
        assertEquals("s_ping:left:gut:var0", HaloHitReactions.clipFor("left"));
    }

    @Test
    void syncedImpactIsRecorded() {
        // A real attacker (id >= 0) is recorded with its impact point for the client to face.
        HaloHitReactions.onImpactSynced(7, 10.0, 1.0, 20.0);
        double[] impact = HaloHitReactions.lastSyncedImpact();
        assertEquals(7.0, impact[0]);
        assertEquals(10.0, impact[1]);
        assertEquals(20.0, impact[3]);
    }

    @Test
    void environmentalImpactCarriesNoAttacker() {
        // Environmental damage (fall, fire, ...) syncs attackerId -1; the client must read that as
        // "no directional source" and suppress the flinch (the suppression itself is exercised by
        HaloHitReactions.onImpactSynced(-1, 0.0, 0.0, 0.0);
        double[] impact = HaloHitReactions.lastSyncedImpact();
        assertEquals(-1.0, impact[0]);
    }
}
