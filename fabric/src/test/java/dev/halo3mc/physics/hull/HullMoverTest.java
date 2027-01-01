package dev.halo3mc.physics.hull;

import dev.halo3mc.physics.jolt.HaloJoltNative;
import dev.halo3mc.support.Library;
import org.joml.Vector3d;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** People against moving hulls, on simple made-up shapes so it needs no game files. */
class HullMoverTest {
    @TempDir Path files;
    private Path hulls;
    private HullWorld world;
    private HullMover mover;
    private final double[] moved = new double[3];

    @BeforeEach
    void open() throws java.io.IOException {
        assumeTrue(HaloJoltNative.isAvailable());
        hulls = Files.createDirectories(files.resolve("hulls"));
        Library.from(files);
        world = new HullWorld();
        mover = world.mover(0.6f, 1.8f);
    }

    @AfterEach
    void close() {
        if (world != null) world.close();
    }

    /** x, y, z ranges of solid boxes. */
    private HullWorld.Body boxes(String id, double x, double y, double z, float yaw, double[]... ranges) throws Exception {
        StringBuilder parts = new StringBuilder();
        for (double[] r : ranges) {
            if (!parts.isEmpty()) parts.append(',');
            parts.append("{\"node\":\"hull\",\"name\":\"box\",\"region\":\"hull\",\"permutation\":\"base\",\"material\":\"m\",\"zone\":\"solid\",\"points\":[");
            for (int i = 0; i < 8; i++) {
                parts.append(i == 0 ? "" : ",").append('[').append(r[i & 1]).append(',').append(r[2 + (i >> 1 & 1)])
                        .append(',').append(r[4 + (i >> 2 & 1)]).append(']');
            }
            parts.append("]}");
        }
        return hull(id, x, y, z, yaw, parts.toString());
    }

    private HullWorld.Body hull(String id, double x, double y, double z, float yaw, String parts) throws Exception {
        Files.writeString(hulls.resolve(id + ".json"), "{\"schema\":1,\"id\":\"" + id + "\",\"lift\":0,\"parts\":[" + parts + "]}");
        HullWorld.Body body = world.add(id, new HullPose().setYaw(x, y, z, yaw));
        world.commitPoses();
        return body;
    }

    private boolean go(Vector3d feet, double dx, double dy, double dz, boolean grounded) {
        boolean touched = mover.move(feet.x, feet.y, feet.z, dx, dy, dz, grounded, 0.6f, moved);
        feet.add(moved[0], moved[1], moved[2]);
        return touched;
    }

    @Test
    void standsOnADeckWithoutSinkingOrSliding() throws Exception {
        var deck = boxes("deck", 0, 64, 0, 180, new double[]{-4, 4, 0, 1, -4, 4});
        Vector3d feet = new Vector3d(1, 66, 1);
        double speed = 0;
        for (int tick = 0; tick < 200; tick++) {
            speed = (speed - 0.08) * 0.98;
            go(feet, 0, speed, 0, false);
            if (mover.standing() != null) speed = 0;
        }
        assertSame(deck, mover.standing());
        assertEquals(65, feet.y, 0.03);
        assertEquals(1, feet.x, 1e-3);
        assertEquals(1, feet.z, 1e-3);
    }

    @Test
    void aFastFallNeverPassesThroughAThinPlate() throws Exception {
        boxes("plate", 0, 64, 0, 0, new double[]{-4, 4, 0, 0.1, -4, 4});
        Vector3d feet = new Vector3d(0, 80, 0);
        go(feet, 0, -40, 0, false);
        assertEquals(64.1, feet.y, 0.05);
    }

    @Test
    void wallsFollowTheHullNotTheWorldAxes() throws Exception {
        // A long thin wall turned 45 degrees: an axis-aligned box would block all of its corners.
        boxes("wall", 0, 64, 0, 45, new double[]{-0.5, 0.5, 0, 4, -10, 10});
        Vector3d clear = new Vector3d(5, 64, 5);
        assertFalse(go(clear, 0.2, 0, 0.2, true), "open air beside the wall");
        Vector3d feet = new Vector3d(0, 64, 5);
        for (int tick = 0; tick < 60; tick++) go(feet, 0, 0, -0.2, true);
        // Either it slid along the wall or it stopped, but it is still on its own side.
        Vector3d local = world.all().getFirst().pose.toLocal(new Vector3d(feet));
        assertTrue(Math.abs(local.x) >= 0.78, "went into the wall: " + local);
    }

    @Test
    void walksUpARampAtFullSpeedAndStaysDownOnTheWayBack() throws Exception {
        // 30 degree ramp rising towards -z.
        hull("ramp", 0, 64, 0, 180, "{\"node\":\"hull\",\"name\":\"ramp\",\"region\":\"hull\",\"permutation\":\"base\","
                + "\"material\":\"m\",\"zone\":\"solid\",\"points\":[[-3,0,0],[3,0,0],[-3,0,10],[3,0,10],[-3,5.77,10],[3,5.77,10]]}");
        // Model +z is world +z at yaw 180.
        Vector3d feet = new Vector3d(0, 64, -1);
        boolean grounded = true;
        for (int tick = 0; tick < 40; tick++) {
            // The ground outside the ramp is flat at 64.
            double dy = feet.y <= 64.0001 ? 0 : -0.0784;
            go(feet, 0, dy, 0.2, grounded);
        }
        assertEquals(7, feet.z, 0.3);
        assertTrue(feet.y > 67.5, "climbed to " + feet.y);
        double slope = 5.77 / 10;
        for (int tick = 0; tick < 25; tick++) {
            go(feet, 0, -0.0784, -0.2, true);
            assertNotNull(mover.standing(), "left the ramp at tick " + tick);
            assertEquals(64 + feet.z * slope, feet.y, 0.12);
        }
        Vector3d rests = new Vector3d(feet);
        for (int tick = 0; tick < 400; tick++) {
            go(feet, 0, -0.0784, 0, true);
            assertNotNull(mover.standing(), "not on the ramp any more at tick " + tick);
        }
        assertEquals(0, feet.distance(rests), 0.03, "crept down while standing still");
    }

    @Test
    void stepsOverALipButNotOverAWall() throws Exception {
        boxes("steps", 0, 64, 0, 180, new double[]{-3, 3, 0, 0.5, 0, 3}, new double[]{-3, 3, 0, 2, 3, 6});
        Vector3d feet = new Vector3d(0, 64, -1);
        for (int tick = 0; tick < 40; tick++) {
            double dy = feet.y <= 64.0001 ? 0 : -0.0784;
            go(feet, 0, dy, 0.2, true);
        }
        assertEquals(64.5, feet.y, 0.05);
        assertEquals(2.68, feet.z, 0.05);
    }

    @Test
    void aHullThatDrivesIntoSomeonePushesThemOut() throws Exception {
        var body = boxes("ram", 0, 64, 0, 180, new double[]{-1, 1, 0, 2, -2, 2});
        Vector3d feet = new Vector3d(0, 64, 2.4);
        go(feet, 0, 0, 0, true);
        body.moveTo(new HullPose().setYaw(0, 64, 0.5, 180));
        world.commitPoses();
        for (int tick = 0; tick < 3; tick++) go(feet, 0, 0, 0, true);
        assertTrue(feet.z >= 2.75, "still inside at " + feet.z);
    }

    @Test
    void forgetsAHullThatIsGone() throws Exception {
        var deck = boxes("gone", 0, 64, 0, 0, new double[]{-4, 4, 0, 1, -4, 4});
        Vector3d feet = new Vector3d(0, 65.1, 0);
        go(feet, 0, -0.2, 0, false);
        assertSame(deck, mover.standing());
        world.remove(deck);
        world.commitPoses();
        assertNull(mover.standing());
        assertFalse(go(feet, 0, -0.2, 0, false));
    }

    @Test
    void movingAllDayAllocatesNothingNative() throws Exception {
        boxes("busy", 0, 64, 0, 30, new double[]{-4, 4, 0, 1, -4, 4}, new double[]{-4, 4, 1, 1.4, 0, 4});
        Vector3d feet = new Vector3d();
        for (int i = 0; i < 10_000; i++) wander(feet, i);
        System.gc();
        long before = residentKb();
        long began = System.nanoTime();
        for (int i = 0; i < 80_000; i++) wander(feet, i);
        double each = (System.nanoTime() - began) / 80_000 / 1000.0;
        System.gc();
        long grown = residentKb() - before;
        System.out.printf("80000 moves: %.1f us each, process grew %d KB%n", each, grown);
        assertTrue(grown < 24_000, "grew by " + grown + " KB");
    }

    private void wander(Vector3d feet, int i) {
        if (i % 200 == 0) feet.set(-2 + i % 5, 65.2, -2);
        go(feet, 0.05, -0.0784, 0.1, true);
    }

    private static long residentKb() throws Exception {
        assumeTrue(Files.exists(Path.of("/proc/self/status")));
        for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
            if (line.startsWith("VmRSS:")) return Long.parseLong(line.replaceAll("\\D", ""));
        }
        return 0;
    }
}
