package dev.halo3mc.physics.vehicle;

import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.jolt.HaloJoltChunkBridge;
import dev.halo3mc.physics.jolt.HaloJoltNative;
import dev.halo3mc.support.Library;
import dev.halo3mc.physics.jolt.HaloJoltWorld;
import dev.halo3mc.physics.vehicle.VehicleSim.Controls;
import dev.halo3mc.physics.vehicle.VehicleSim.Snapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Every vehicle on block terrain, using the converted Halo vehicle data. */
class VehicleSimTest {
    private HaloJoltWorld world;
    private HaloJoltChunkBridge blocks;
    private HaloJoltChunkBridge.BlockSolidity terrain = (x, y, z) -> y < 64;
    private long tick;

    @BeforeEach
    void open() {
        assumeTrue(HaloJoltNative.isAvailable());
        assumeTrue(Library.open(), "converted Halo assets required");
        world = new HaloJoltWorld();
        blocks = new HaloJoltChunkBridge(world);
    }

    @AfterEach
    void close() {
        if (world != null) world.close();
    }

    private VehicleSim make(String id, double y) {
        load(0, 64, 0);
        return new VehicleSim(world, id, new TerrainGround(blocks, () -> null, () -> null, null), 0, y, 0, 0);
    }

    private void load(double x, double y, double z) {
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        blocks.ensureRegion(terrain, tick, bx - 16, by - 8, bz - 16, bx + 16, by + 8, bz + 16);
    }

    private Snapshot run(VehicleSim sim, Controls controls, int ticks) {
        Snapshot now = sim.snapshot();
        for (int i = 0; i < ticks; i++) {
            tick++;
            load(now.x(), now.y(), now.z());
            sim.control(controls);
            world.stepMinecraftTick();
            now = sim.snapshot();
        }
        return now;
    }

    private static Controls drive(double throttle, double steer) {
        return new Controls((float) throttle, (float) steer, 0, (float) steer, 0, false, false, true);
    }

    private static double speed(Snapshot s) {
        return Math.hypot(s.vx(), s.vz());
    }

    @ParameterizedTest
    @ValueSource(strings = {"warthog", "mongoose", "chopper", "ghost", "wraith", "prowler", "scorpion", "banshee", "hornet", "elephant"})
    void parkedMeansParked(String id) {
        try (VehicleSim sim = make(id, 65)) {
            Snapshot settled = run(sim, Controls.NONE, 200);
            assertTrue(sim.asleep(), id + " never came to rest: " + settled);
            assertFalse(settled.flipped());
            assertTrue(Math.abs(settled.pitchDeg()) < 12 && Math.abs(settled.rollDeg()) < 12, "leaning " + settled);
            assertEquals(0, settled.x(), 1.2, id + " wandered off");
            assertEquals(0, settled.z(), 1.2, id + " wandered off");
            assertTrue(settled.y() > 63.6 && settled.y() < 65.6, id + " stands at " + settled.y());
            Snapshot later = run(sim, Controls.NONE, 100);
            assertEquals(settled.x(), later.x(), 0);
            assertEquals(settled.y(), later.y(), 0);
            assertEquals(settled.z(), later.z(), 0);
            assertEquals(settled.yawDeg(), later.yawDeg(), 0);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"warthog", "mongoose", "chopper", "ghost", "wraith", "prowler", "scorpion"})
    void drivesStraightAndGetsUpToSpeed(String id) {
        try (VehicleSim sim = make(id, 64.3)) {
            run(sim, Controls.NONE, 30);
            Snapshot two = run(sim, drive(1, 0), 40);
            Snapshot six = run(sim, drive(1, 0), 80);
            System.out.printf("%-9s after 2 s %.1f, after 6 s %.1f blocks/s, height %.2f, pitch %.1f%n", id, speed(two),
                    speed(six), six.y() - 64, six.pitchDeg());
            // Yaw 0 looks along +z.
            assertTrue(six.z() > 20 && Math.abs(six.x()) < 2, "went to " + six);
            assertTrue(speed(six) > speed(two) * 0.95 && speed(six) > 7, "speed " + speed(six));
            assertTrue(Math.abs(six.pitchDeg()) < 14 && Math.abs(six.rollDeg()) < 6, "leaning " + six);
        }
    }

    @Test
    void steeringLeftGoesLeft() {
        for (String id : new String[]{"warthog", "mongoose", "chopper", "ghost", "wraith", "scorpion", "banshee"}) {
            try (VehicleSim sim = make(id, 64.5)) {
                run(sim, Controls.NONE, 10);
                Snapshot end = run(sim, drive(0.8, 1), 20);
                // Looking along +z, left is +x; Minecraft yaw goes down turning left.
                assertTrue(end.x() > 0.5 && end.yawDeg() < -15, id + " turned the wrong way: " + end);
                System.out.printf("%-9s full left for 1 s: yaw %.0f, roll %.1f, speed %.1f%n", id, end.yawDeg(), end.rollDeg(), speed(end));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"warthog", "mongoose", "chopper", "ghost", "wraith", "scorpion"})
    void climbsAHillsideOfSingleBlocks(String id) {
        // One block up every three, for twelve blocks, then flat.
        terrain = (x, y, z) -> y < 64 + Math.clamp((z - 12) / 3, 0, 12);
        try (VehicleSim sim = make(id, 64.3)) {
            run(sim, Controls.NONE, 20);
            Snapshot end = sim.snapshot();
            double worst = 0;
            for (int i = 0; i < 200 && end.z() < 56; i++) {
                end = run(sim, drive(id.equals("scorpion") ? 1 : 0.6, 0), 1);
                worst = Math.max(worst, Math.abs(end.rollDeg()));
            }
            assertTrue(end.z() > 50, id + " got stuck at " + end);
            assertTrue(end.y() > 74, id + " height " + end.y());
            assertTrue(worst < 15, id + " rolled " + worst);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"warthog", "mongoose", "chopper", "ghost", "wraith", "prowler"})
    void aHillThrowsWhoeverIsFastEnough(String id) {
        // Up one block in two for eight blocks, and down again on the other side.
        terrain = (x, y, z) -> y < 64 + Math.max(0, Math.min((z - 90) / 2, 8 - (z - 108) / 2));
        try (VehicleSim sim = make(id, 64.3)) {
            run(sim, Controls.NONE, 20);
            Snapshot end = sim.snapshot();
            double nose = 0, high = 0;
            int air = 0, longest = 0;
            for (int i = 0; i < 400 && end.z() < 190; i++) {
                end = run(sim, drive(1, 0), 1);
                air = end.groundedCount() == 0 && end.z() > 100 ? air + 1 : 0;
                longest = Math.max(longest, air);
                nose = air > 0 ? Math.max(nose, end.pitchDeg()) : nose;
                high = Math.max(high, end.y());
            }
            System.out.printf("%-9s flies %.1f s, up to %.1f, its nose %.0f down%n", id, longest / 20.0, high - 64, nose);
            assertTrue(longest >= 20, id + " was in the air for " + longest);
            assertTrue(high > 73, id + " only got up to " + high);
            assertTrue(nose < 14, id + " went over the top nose first: " + nose);
            assertTrue(!end.flipped() && Math.abs(end.pitchDeg()) < 15 && Math.abs(end.rollDeg()) < 10, id + " came down as " + end);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"warthog", "mongoose"})
    void aFastTurnSettlesIntoASlide(String id) {
        try (VehicleSim sim = make(id, 64.3)) {
            run(sim, Controls.NONE, 20);
            Snapshot now = run(sim, drive(1, 0), 80);
            double before = now.yawDeg(), least = 999, most = 0, far = 0;
            for (int i = 0; i < 40; i++) {
                Snapshot last = now;
                now = run(sim, new Controls(1, 0, 0, 2.0f, 0, false, false, true, true), 1);
                double turns = Math.abs(now.yawDeg() - last.yawDeg()) * 20;
                far = Math.max(far, Math.toDegrees(Math.atan2(-now.vx(), now.vz())) - now.yawDeg());
                if (i >= 24) {
                    least = Math.min(least, turns);
                    most = Math.max(most, turns);
                }
            }
            System.out.printf("%-9s slides %.0f degrees out, turning %.0f to %.0f a second%n", id, far, least, most);
            assertTrue(before - now.yawDeg() > 90, id + " turned only " + (before - now.yawDeg()));
            assertTrue(far > 22 && far < 38, id + " slides " + far);
            assertTrue(most < least * 1.4, id + " jerks round: " + least + " to " + most);
        }
    }

    @Test
    void aWallStopsAWarthog() {
        terrain = (x, y, z) -> y < 64 || z >= 24 && y < 68;
        try (VehicleSim sim = make("warthog", 64.3)) {
            run(sim, Controls.NONE, 20);
            Snapshot end = run(sim, drive(1, 0), 80);
            assertTrue(end.z() < 22.5 && end.z() > 18, "nose through the wall: " + end);
            assertTrue(end.y() < 65.5, "climbed the wall: " + end);
        }
    }

    @Test
    void theHandbrakeSwingsTheTail() {
        double[] turned = new double[2];
        for (int brake = 0; brake < 2; brake++) {
            try (VehicleSim sim = make("warthog", 64.3)) {
                run(sim, drive(1, 0), 70);
                Snapshot end = run(sim, new Controls(1, 1, 0, 1, 0, brake == 1, false, true), 20);
                turned[brake] = -end.yawDeg();
                assertFalse(end.flipped());
            }
        }
        System.out.printf("one second of full lock: %.0f degrees gripping, %.0f with the handbrake%n", turned[0], turned[1]);
        assertTrue(turned[1] > turned[0] * 1.25, turned[0] + " vs " + turned[1]);
    }

    @Test
    void aCarInTheAirKeepsItsHeading() {
        try (VehicleSim sim = make("warthog", 64.3)) {
            run(sim, drive(1, 0), 60);
            sim.kick(0, 9, 0);
            run(sim, drive(1, 0), 3);
            float before = sim.snapshot().yawDeg();
            Snapshot end = run(sim, drive(1, 1), 12);
            assertTrue(end.y() > 65, "not airborne");
            assertEquals(before, end.yawDeg(), 4);
        }
    }

    @Test
    void aFlippedCarLiesOnItsRoofUntilSomeoneRightsIt() {
        try (VehicleSim sim = make("warthog", 64.3)) {
            run(sim, Controls.NONE, 20);
            sim.kick(0, 7.2, 0);
            sim.roll(3);
            Snapshot over = run(sim, Controls.NONE, 120);
            System.out.println("flipped: " + over);
            assertTrue(over.flipped(), "landed on its wheels: " + over);
            sim.setUpright(over.yawDeg());
            Snapshot up = run(sim, Controls.NONE, 40);
            assertFalse(up.flipped());
            assertEquals(0, up.rollDeg(), 4);
            assertEquals(64, up.y(), 0.15);
        }
    }

    @Test
    void aTankShovesACarAside() {
        try (VehicleSim tank = make("scorpion", 64.2);
             VehicleSim car = new VehicleSim(world, "warthog", new TerrainGround(blocks, () -> null, () -> null, null), 0, 64.2, 14, 90)) {
            run(tank, drive(1, 0), 60);
            Snapshot hit = car.snapshot();
            assertTrue(hit.z() > 16, "the car did not budge: " + hit);
            assertTrue(tank.snapshot().vz() > 3, "the tank was stopped dead");
        }
    }

    @Test
    void ghostsSkimWater() {
        terrain = (x, y, z) -> y < 55;
        try (VehicleSim sim = make("ghost", 64.6)) {
            sim.setWater(63.9);
            Snapshot end = run(sim, drive(1, 0), 40);
            assertTrue(end.y() > 63.6 && end.z() > 12, "sank: " + end);
        }
    }

    @Test
    void flyersGoWhereTheyAreAimed() {
        terrain = (x, y, z) -> y < 40;
        for (String id : new String[]{"banshee", "hornet"}) {
            try (VehicleSim sim = make(id, 80)) {
                Snapshot level = run(sim, drive(1, 0), 60);
                assertTrue(level.z() > 25 && Math.abs(level.y() - 80) < 8, id + " level flight: " + level);
                Snapshot up = id.equals("banshee")
                        ? run(sim, new Controls(1, 0, 0, 0, 0.7f, false, false, true), 40)
                        : run(sim, new Controls(0, 0, 0, 0, 0, true, false, true), 40);
                assertTrue(up.y() > level.y() + 8, id + " did not climb: " + up);
            }
        }
        try (VehicleSim sim = make("banshee", 80)) {
            Snapshot cruise = run(sim, drive(1, 0), 60);
            Snapshot fast = run(sim, new Controls(1, 0, 0, 0, 0, false, true, true), 40);
            assertTrue(speed(fast) > speed(cruise) * 1.5, speed(cruise) + " boosted to " + speed(fast));
        }
    }

    @Test
    void twentyVehiclesFitInATick() {
        String[] ids = {"warthog", "ghost", "scorpion", "wraith", "chopper"};
        load(0, 64, 0);
        VehicleSim[] fleet = new VehicleSim[20];
        for (int i = 0; i < fleet.length; i++) {
            fleet[i] = new VehicleSim(world, ids[i % ids.length], new TerrainGround(blocks, () -> null, () -> null, null),
                    -12 + i % 5 * 6, 64.5, -9 + i / 5 * 6, 0);
        }
        long best = Long.MAX_VALUE;
        for (int t = 0; t < 120; t++) {
            for (VehicleSim sim : fleet) sim.control(drive(0.3, 1));
            long began = System.nanoTime();
            world.stepMinecraftTick();
            best = Math.min(best, System.nanoTime() - began);
        }
        System.out.printf("20 driven vehicles: %.2f ms a tick at best%n", best / 1e6);
        assertTrue(best < 6_000_000, best / 1e6 + " ms");
        for (VehicleSim sim : fleet) sim.close();
    }
}
