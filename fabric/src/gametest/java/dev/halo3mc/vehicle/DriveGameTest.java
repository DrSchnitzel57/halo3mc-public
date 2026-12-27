package dev.halo3mc.vehicle;

import com.mojang.authlib.GameProfile;
import dev.halo3mc.HaloNetworking;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.gametest.HaloSeatRider;
import dev.halo3mc.physics.vehicle.VehicleSim;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Driving: what a driver does with his hands is what the machine does, and nobody else's hands count. Every tick is made by hand here. */
public class DriveGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";
    private static final int WIDE = 12, LONG = 90;

    /** A long straight road of its own, high over everything, with a driver on it. */
    private static final class Road {
        final GameTestHelper helper;
        final BlockPos corner;
        final HaloVehicleEntity machine;
        final HaloSeatRider driver;

        Road(GameTestHelper helper, String id, int high) {
            this.helper = helper;
            corner = helper.absolutePos(new BlockPos(-WIDE / 2, high, 2));
            for (int x = 0; x <= WIDE; x++) {
                for (int z = 0; z <= LONG; z++) {
                    for (int y = 0; y <= 14; y++) {
                        put(x, y, z, y == 0 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                }
            }
            machine = HaloEntities.vehicles().get(id).create(helper.getLevel(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            machine.setPos(corner.getX() + WIDE / 2 + 0.5, corner.getY() + 1.05, corner.getZ() + 6.5);
            helper.getLevel().addFreshEntity(machine);
            driver = rider("driver");
            helper.assertTrue(machine.crew().take(driver, 0, HaloCrew.Act.SIT), "somebody must be able to drive the " + id);
        }

        void put(int x, int y, int z, BlockState what) {
            helper.getLevel().setBlock(corner.offset(x, y, z), what, 2);
        }

        HaloSeatRider rider(String name) {
            var p = new HaloSeatRider(helper.getLevel(), new GameProfile(UUID.randomUUID(), "road-" + name));
            p.setPos(machine.position());
            return p;
        }

        void does(HaloSeatRider who, float gas, float turn, float slide, boolean brake, boolean boost, float pitch) {
            HaloVehicleEntity.heed(who, new HaloNetworking.HelmPayload(machine.getId(), gas, turn, slide, brake, boost, false, 0.0f, pitch, Vec3.ZERO));
        }

        void tick() {
            machine.tickCount++;
            machine.tick();
        }

        /** Ticks with the gas down, looking along the road. */
        void drive(int ticks, float gas, boolean boost) {
            for (int i = 0; i < ticks; i++) {
                does(driver, gas, 0.0f, 0.0f, false, boost, 0.0f);
                tick();
            }
        }

        double fast() {
            return machine.getDeltaMovement().z * 20.0;
        }

        void over() {
            machine.discard();
            helper.succeed();
        }
    }

    private static void speed(GameTestHelper helper, String id, int high, int ticks, boolean boost, double least, double most) {
        Road road = new Road(helper, id, high);
        road.drive(ticks, 1.0f, boost);
        double fast = road.fast();
        helper.assertTrue(fast > least && fast < most, "a " + id + " must reach " + least + " to " + most + " blocks a second, not " + fast);
        helper.assertTrue(Math.abs(road.machine.getX() - road.corner.getX() - WIDE / 2 - 0.5) < 1.0, "and go straight: " + road.machine.position().subtract(Vec3.atLowerCornerOf(road.corner)));
        road.machine.discard();
    }

    @GameTest(structure = EMPTY, padding = 20)
    public void everyMachineGoesAsFastAsItShould(GameTestHelper helper) {
        speed(helper, "warthog", 20, 60, false, 18.0, 26.0);
        speed(helper, "ghost", 20, 40, false, 13.0, 17.0);
        speed(helper, "ghost", 20, 40, true, 19.0, 28.0);
        speed(helper, "scorpion", 20, 60, false, 7.5, 10.0);
        speed(helper, "elephant", 20, 60, false, 4.5, 6.6);
        helper.succeed();
    }

    @GameTest(structure = EMPTY, padding = 20)
    public void aHandOffTheWheelIsNoHand(GameTestHelper helper) {
        Road road = new Road(helper, "warthog", 20);
        road.drive(30, 1.0f, false);
        double had = road.fast();
        for (int i = 0; i <= Drive.SILENCE; i++) {
            road.tick();
        }
        helper.assertTrue(road.fast() > had * 0.9, "a late word must not stop it: " + road.fast() + " after " + had);
        for (int i = 0; i < 40; i++) {
            road.tick();
        }
        helper.assertTrue(!road.machine.steered() && road.fast() < had * 0.7, "it must run down once nothing is heard of him: " + road.fast() + " after " + had);
        // Somebody at the gun has no say in where it goes, nor has anybody on foot.
        HaloSeatRider gunner = road.rider("gunner");
        helper.assertTrue(road.machine.crew().take(gunner, 1, HaloCrew.Act.SIT), "there must be room at the gun");
        road.does(gunner, 1.0f, 0.0f, 0.0f, false, false, 0.0f);
        road.does(road.rider("stranger"), 1.0f, 0.0f, 0.0f, false, false, 0.0f);
        helper.assertTrue(!road.machine.steered(), "only the driver drives");
        // The next one behind the wheel is heard at once.
        road.driver.stopRiding();
        HaloSeatRider next = road.rider("next");
        helper.assertTrue(road.machine.crew().take(next, 0, HaloCrew.Act.SIT), "the seat must be free");
        double slow = road.fast();
        for (int i = 0; i < 20; i++) {
            road.does(next, 1.0f, 0.0f, 0.0f, false, false, 0.0f);
            road.tick();
        }
        helper.assertTrue(road.fast() > slow + 4.0, "it must obey whoever took over: " + road.fast() + " after " + slow);
        road.over();
    }

    @GameTest(structure = EMPTY, padding = 20)
    public void kerbsAreNoWallsAndWallsAre(GameTestHelper helper) {
        Road road = new Road(helper, "warthog", 20);
        for (int x = 0; x <= WIDE; x++) {
            for (int z = 30; z <= 60; z++) {
                road.put(x, 1, z, Blocks.STONE.defaultBlockState());
            }
            for (int y = 2; y < 10; y++) {
                road.put(x, y, 58, Blocks.OBSIDIAN.defaultBlockState());
            }
        }
        double top = 0.0;
        for (int i = 0; i < 100; i++) {
            road.drive(1, 1.0f, false);
            top = Math.max(top, road.machine.getY() - road.corner.getY());
        }
        double at = road.machine.getZ() - road.corner.getZ();
        helper.assertTrue(at > 45.0 && at < 58.0, "over the step and up to the wall, not to " + at);
        helper.assertTrue(top > 1.8 && top < 5.0, "it must climb it without flying off: " + top);
        road.over();
    }

    /** What slides goes sideways without turning; what does not, turns. */
    @GameTest(structure = EMPTY, padding = 20)
    public void sidewaysIsSideways(GameTestHelper helper) {
        for (String id : new String[] {"ghost", "wraith", "banshee"}) {
            Road road = new Road(helper, id, 20);
            for (int i = 0; i < 25; i++) {
                road.does(road.driver, 0.0f, 0.0f, 1.0f, false, false, 0.0f);
                road.tick();
            }
            double right = road.corner.getX() + WIDE / 2 + 0.5 - road.machine.getX(); // looking south, right is west
            helper.assertTrue(right > 2.0, "a " + id + " must slide to the right: " + right);
            helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(road.machine.getYRot())) < 12.0f, "and keep its nose where it was: " + road.machine.getYRot());
            road.machine.discard();
        }
        helper.succeed();
    }

    /** Once round about its nose and level again, having gone aside; then over backwards. */
    @GameTest(structure = EMPTY, padding = 20)
    public void aBansheeRollsAndLoops(GameTestHelper helper) {
        for (boolean loop : new boolean[] {false, true}) {
            Road road = new Road(helper, "banshee", 20);
            road.machine.setPos(road.machine.position().add(0.0, 7.0, 0.0));
            road.drive(20, 0.6f, false);
            double x = road.machine.getX();
            float least = 1.0f;
            for (int i = 0; i < 50; i++) {
                road.does(road.driver, loop ? -1.0f : 1.0f, 0.0f, loop ? 0.0f : 1.0f, i < 3, false, 0.0f);
                road.tick();
                least = Math.min(least, road.machine.attitude().transform(new org.joml.Vector3f(0.0f, 1.0f, 0.0f)).y);
                if (i == 2) {
                    helper.assertTrue(least < (loop ? 0.999f : 0.98f), "it must begin at once: " + least);
                }
            }
            float now = road.machine.attitude().transform(new org.joml.Vector3f(0.0f, 1.0f, 0.0f)).y;
            helper.assertTrue(road.machine.crew().at(0) == road.driver && !road.machine.isFlipped(), "nobody falls out of it");
            helper.assertTrue(least < -0.85f, "it must go all the way over: " + least);
            helper.assertTrue(now > 0.6f, "and come out of it level: " + now);
            helper.assertTrue(loop || x - road.machine.getX() > 3.0, "and get out of the way: " + (x - road.machine.getX()));
            road.machine.discard();
        }
        helper.succeed();
    }

    @GameTest(structure = EMPTY, padding = 20)
    public void aDeadEngineDoesNotPull(GameTestHelper helper) {
        Road road = new Road(helper, "warthog", 20);
        road.drive(30, 1.0f, false);
        double had = road.fast();
        road.machine.applyStun(60);
        road.drive(40, 1.0f, false);
        helper.assertTrue(road.fast() < had * 0.7, "it must run down: " + road.fast() + " after " + had);
        road.drive(60, 1.0f, false);
        helper.assertTrue(road.fast() > had * 0.7, "and pull again when that is over: " + road.fast());
        road.over();
    }

    /** One that rests costs nothing and moves no more; it falls when the ground goes, and so does a gun on its stand. */
    @GameTest(structure = EMPTY, padding = 20)
    public void whatRestsStillStandsOnSomething(GameTestHelper helper) {
        Road road = new Road(helper, "warthog", 20);
        road.driver.stopRiding();
        HaloVehicleEntity gun = HaloEntities.vehicles().get("warthog_turret").create(helper.getLevel(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        gun.setPos(road.corner.getX() + 2.5, road.corner.getY() + 1.4, road.corner.getZ() + 20.5);
        helper.getLevel().addFreshEntity(gun);
        for (int i = 0; i < 100; i++) {
            road.tick();
            gun.tickCount++;
            gun.tick();
        }
        Vec3 rests = road.machine.position(), stood = gun.position();
        helper.assertTrue(Math.abs(stood.y - road.corner.getY() - 1.0) < 0.05, "the gun must stand on the ground: " + (stood.y - road.corner.getY()));
        for (int i = 0; i < 100; i++) {
            road.tick();
            gun.tickCount++;
            gun.tick();
        }
        helper.assertTrue(road.machine.position().equals(rests) && gun.position().distanceTo(stood) < 0.05, "neither may move: " + road.machine.position().subtract(rests));
        for (int x = 0; x <= WIDE; x++) {
            for (int z = 0; z <= 30; z++) {
                road.put(x, 0, z, Blocks.AIR.defaultBlockState());
            }
        }
        for (int i = 0; i < 30; i++) {
            road.tick();
            gun.tickCount++;
            gun.tick();
        }
        helper.assertTrue(road.machine.getY() < rests.y - 3.0, "it must fall: " + (road.machine.getY() - rests.y));
        helper.assertTrue(gun.getY() < stood.y - 3.0, "and the gun with it: " + (gun.getY() - stood.y));
        gun.discard();
        road.over();
    }

    /** A server without anything of the client on it can make and move every one of them. */
    @GameTest(structure = EMPTY, padding = 20)
    public void allOfThemMoveOnAServer(GameTestHelper helper) {
        for (var each : HaloEntities.vehicles().entrySet()) {
            Road road = new Road(helper, each.getKey(), 20);
            road.drive(30, 1.0f, true);
            helper.assertTrue(Double.isFinite(road.machine.position().lengthSqr()) && road.machine.isAlive(), each.getKey() + " must live through it");
            helper.assertTrue(!VehicleSim.supports(each.getKey()) || road.machine.getZ() > road.corner.getZ() + 7.0, each.getKey() + " must move");
            road.machine.discard();
        }
        helper.succeed();
    }
}
