package dev.halo3mc.physics.hull;

import dev.halo3mc.physics.jolt.HaloJoltNative;
import dev.halo3mc.support.Library;
import org.joml.Vector3d;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** People on Bungie's own hulls. Skipped unless the player's converted files are here. */
class HaloHullTest {
    private HullWorld world;
    private HullMover mover;
    private final double[] moved = new double[3];
    private double fall;

    @BeforeEach
    void open() {
        assumeTrue(Library.open() && HaloJoltNative.isAvailable());
        world = new HullWorld();
        mover = world.mover(0.6f, 1.8f);
    }

    @AfterEach
    void close() {
        if (world != null) world.close();
    }

    private HullWorld.Body place(String id, double y, float yaw) {
        HullWorld.Body body = world.add(id, new HullPose().setYaw(0, y + HullLibrary.get(id).lift(), 0, yaw));
        assertNotNull(body, id);
        world.commitPoses();
        return body;
    }

    /** One tick of walking under Minecraft gravity. */
    private void walk(Vector3d feet, double dx, double dz) {
        fall = mover.standing() != null ? -0.0784 : (fall - 0.08) * 0.98;
        mover.move(feet.x, feet.y, feet.z, dx, fall, dz, mover.standing() != null, 0.6f, moved);
        feet.add(moved[0], moved[1], moved[2]);
    }

    /** Falls from a point given in model space until it lands or 60 ticks pass. */
    private Vector3d drop(HullWorld.Body body, double x, double y, double z) {
        Vector3d feet = body.pose.toWorld(new Vector3d(x, y, z));
        fall = 0;
        mover.unsettle();
        for (int tick = 0; tick < 60 && mover.standing() == null; tick++) walk(feet, 0, 0);
        return feet;
    }

    @Test
    void theElephantHasAFloorAndRoomToWalk() {
        HullWorld.Body elephant = place("elephant", 64, 70);
        Vector3d feet = drop(elephant, 0, 3.5, -1);
        assertSame(elephant, mover.standing(), "fell out of the Elephant");
        Vector3d inside = elephant.pose.toLocal(new Vector3d(feet));
        assertTrue(inside.y > 0.3 && inside.y < 5, "floor at " + inside.y);
        assertTrue(elephant.insideCarryZone(feet.x, feet.y + 0.9, feet.z));
        assertFalse(world.blocked(feet.x, feet.y, feet.z, 0.6f, 1.8f), "standing inside something");
        double farthest = 0;
        for (int tick = 0; tick < 40; tick++) {
            Vector3d step = elephant.pose.turn.transform(new Vector3d(0, 0, 0.2));
            walk(feet, step.x, step.z);
            farthest = Math.max(farthest, elephant.pose.toLocal(new Vector3d(feet)).z - inside.z);
        }
        assertTrue(farthest > 3, "walked only " + farthest + " blocks through the hold");
    }

    @Test
    void ridersStayPutWhileTheScarabWalksAndTurns() {
        HullWorld.Body scarab = place("scarab", 64, 0);
        Vector3d feet = drop(scarab, 0, 22, 6);
        assertSame(scarab, mover.standing());
        for (int tick = 0; tick < 10; tick++) walk(feet, 0, 0);
        Vector3d start = scarab.pose.toLocal(new Vector3d(feet));
        for (int tick = 1; tick <= 120; tick++) {
            HullPose next = new HullPose().setYaw(tick * 0.2, 65.496 + Math.sin(tick * 0.2) * 0.4, -tick * 0.15, tick * 2.2f);
            Vector3d local = scarab.pose.toLocal(new Vector3d(feet));
            scarab.moveTo(next);
            feet.set(scarab.next.toWorld(local));
            world.commitPoses();
            walk(feet, 0, 0);
            assertSame(scarab, mover.standing(), "lost the deck at tick " + tick);
        }
        assertEquals(0, start.distance(scarab.pose.toLocal(new Vector3d(feet))), 0.15, "slid across the deck");
    }

    @Test
    void aParkedWarthogIsAWarthogNotABox() {
        HullWorld.Body hog = place("warthog", 64, 45);
        Vector3d on = drop(hog, 0, 4, -1.6);
        assertSame(hog, mover.standing(), "cannot stand on the bonnet");
        assertTrue(on.y > 64.6 && on.y < 66.6, "bonnet at " + on.y);
        // The corner of the old upright box: empty air beside a car parked at an angle.
        assertFalse(world.blocked(2.6, 64.2, 2.6, 0.6f, 1.6f));
        float[] normal = new float[3];
        Vector3d side = hog.pose.toWorld(new Vector3d(6, 1.2, 0));
        Vector3d through = hog.pose.turn.transform(new Vector3d(-12, 0, 0));
        double hit = world.clip(side.x, side.y, side.z, through.x, through.y, through.z, normal, null);
        assertEquals(6 - 1.26, hit * 12, 0.35, "shots must stop at the door");
    }

    @Test
    void sixtyPeopleOnAScarabAreCheap() {
        HullWorld.Body scarab = place("scarab", 64, 30);
        HullMover[] crowd = new HullMover[60];
        Vector3d[] feet = new Vector3d[60];
        for (int i = 0; i < crowd.length; i++) {
            crowd[i] = world.mover(0.6f, 1.8f);
            feet[i] = scarab.pose.toWorld(new Vector3d(i % 6 - 3, 22, i / 6 - 2));
        }
        double best = Double.MAX_VALUE;
        for (int tick = 0; tick < 400; tick++) {
            long began = System.nanoTime();
            for (int i = 0; i < crowd.length; i++) {
                boolean on = crowd[i].standing() != null;
                double turn = tick * 0.05 + i;
                crowd[i].move(feet[i].x, feet[i].y, feet[i].z, Math.cos(turn) * 0.15, on ? -0.0784 : -0.4,
                        Math.sin(turn) * 0.15, on, 0.6f, moved);
                feet[i].add(moved[0], moved[1], moved[2]);
            }
            best = Math.min(best, (System.nanoTime() - began) / 1.0e6);
        }
        long standing = java.util.Arrays.stream(crowd).filter(m -> m.standing() != null).count();
        System.out.printf("60 people on a Scarab: %.2f ms per tick at best, %d standing%n", best, standing);
        assertTrue(standing > 40, "only " + standing + " still aboard");
        assertTrue(best < 2.5, best + " ms");
    }
}
