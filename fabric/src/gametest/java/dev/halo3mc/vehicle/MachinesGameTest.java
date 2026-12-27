package dev.halo3mc.vehicle;

import com.mojang.authlib.GameProfile;
import dev.halo3mc.combat.HaloEquipment;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.gametest.HaloSeatRider;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** What happens to machines: blasts, boarding, running people over, getting in and out. */
public class MachinesGameTest {

    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static int[] chunkAnchor(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new int[]{-Math.floorMod(origin.getX(), 16), -Math.floorMod(origin.getZ(), 16)};
    }

    private static int[] flatChunkPad(GameTestHelper helper) {
        int[] anchor = chunkAnchor(helper);
        int ax = anchor[0];
        int az = anchor[1];
        for (int x = ax; x <= ax + 15; x++) {
            for (int z = az; z <= az + 15; z++) {
                helper.setBlock(x, 1, z, Blocks.STONE);
                for (int y = 2; y <= 10; y++) {
                    var s = helper.getBlockState(new BlockPos(x, y, z));
                    if (s.is(Blocks.BARRIER) || s.is(Blocks.STRUCTURE_VOID)) {
                        helper.setBlock(x, y, z, Blocks.AIR);
                    }
                }
            }
        }
        return anchor;
    }

    private static HaloSeatRider player(GameTestHelper helper, String tag, double x, double y, double z) {
        var p = new HaloSeatRider(helper.getLevel(), new GameProfile(UUID.randomUUID(), "halo3mc-6dof-" + tag));
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        p.setPos(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
        return p;
    }

    @GameTest(structure = EMPTY, padding = 30, maxTicks = 320)
    public void blastRolloverEjectsRiderAndFlipRestoresUpright(GameTestHelper helper) {
        int[] a = flatChunkPad(helper);
        int ax = a[0];
        int az = a[1];
        HaloVehicleEntity hog = helper.spawn(HaloEntities.vehicles().get("warthog"), ax + 12, 2, az + 8);
        HaloSeatRider driver = player(helper, "flip", ax + 12, 2, az + 8);
        helper.assertTrue(driver.startRiding(hog, true, true), "driver must board warthog");

        // Close, low, off-center blast flips a Warthog past 105° and launches -X onto the same chunk.
        // Where it comes down is up to the ground, so keep hitting it until it lies on its roof.
        blastUntilOver(helper, hog, 0, () -> {
            helper.assertTrue(hog.getPassengers().isEmpty(),
                    "inverted warthog must eject its rider once overturned");
            helper.assertTrue(hog.flipVehicle(driver), "flipVehicle must right an overturned hull");
            helper.assertFalse(hog.isFlipped(), "flipped flag must clear immediately on righting");
            helper.runAfterDelay(30, () -> {
                helper.assertTrue(upright(hog) > 0.99f && !hog.isFlipped(),
                        "warthog must settle upright after flip (" + upright(hog) + ")");
                helper.succeed();
            });
        });
    }

    /** 1 on its wheels, -1 on its roof. */
    private static float upright(HaloVehicleEntity machine) {
        return machine.attitude().transform(new org.joml.Vector3f(0.0f, 1.0f, 0.0f)).y;
    }

    private static void blastUntilOver(GameTestHelper helper, HaloVehicleEntity hog, int tries, Runnable then) {
        BlockPos pad = helper.absolutePos(BlockPos.ZERO);
        // Always from the side nearer the edge, so it stays on the pad.
        double side = Math.floorMod((int) Math.floor(hog.getX()), 16) > 8 ? 1.4 : -1.4;
        hog.blown(helper.getLevel(), hog.position().add(side, -0.5, 0.0), 6.0f, 3.5f);
        helper.runAfterDelay(50, () -> {
            if (hog.isFlipped()) {
                then.run();
                return;
            }
            helper.assertTrue(tries < 4, "warthog never turned over (" + upright(hog) + ", at "
                    + hog.position().subtract(Vec3.atLowerCornerOf(pad)) + ")");
            blastUntilOver(helper, hog, tries + 1, then);
        });
    }

    @GameTest(structure = EMPTY, padding = 30, maxTicks = 120)
    public void powerDrainerEmpsNearbyVehicle(GameTestHelper helper) {
        dev.halo3mc.gametest.Awake.around(helper);
        int[] a = flatChunkPad(helper);
        int ax = a[0];
        int az = a[1];
        HaloVehicleEntity hog = helper.spawn(HaloEntities.vehicles().get("warthog"), ax + 8, 2, az + 8);
        HaloSeatRider user = player(helper, "emp", ax + 11, 2, az + 1);
        helper.assertTrue(HaloEquipment.use(helper.getLevel(), user, "power_drainer"),
                "power_drainer must deploy");

        helper.runAtTickTime(75, () -> {
            helper.assertTrue(hog.stunTicks() > 0,
                    "power_drainer pulse must EMP nearby warthog (stunTicks=" + hog.stunTicks() + ")");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, padding = 30, maxTicks = 100)
    public void gravLiftLaunchesNearbyVehicle(GameTestHelper helper) {
        int[] a = flatChunkPad(helper);
        int ax = a[0];
        int az = a[1];
        HaloSeatRider user = player(helper, "grav", ax + 8, 2, az + 8);
        var lift = dev.halo3mc.combat.HaloGear.toss(helper.getLevel(), user, "grav_lift");
        HaloVehicleEntity[] mongoose = new HaloVehicleEntity[1];
        double[] from = new double[1];
        double[] top = new double[1];
        helper.runAtTickTime(40, () -> {
            helper.assertTrue(lift.down(), "it must have landed");
            Vec3 at = lift.position().subtract(helper.absoluteVec(Vec3.ZERO));
            mongoose[0] = helper.spawn(HaloEntities.vehicles().get("mongoose"), (float) at.x, 2.5f, (float) at.z);
            from[0] = mongoose[0].getY();
        });
        helper.onEachTick(() -> top[0] = mongoose[0] == null ? 0.0 : Math.max(top[0], mongoose[0].getY()));
        helper.runAtTickTime(75, () -> {
            helper.assertTrue(top[0] > from[0] + 1.0, "it must throw a Mongoose up: " + (top[0] - from[0]));
            helper.succeed();
        });
    }

    /** Halo's own way: he grabs hold, throws the driver out at the mark of the motion, and ends in the seat. */
    @GameTest(structure = EMPTY, padding = 30, maxTicks = 140)
    public void boardingThrowsTheDriverOut(GameTestHelper helper) {
        int[] a = flatChunkPad(helper);
        int ax = a[0];
        int az = a[1];
        HaloVehicleEntity ghost = helper.spawn(HaloEntities.vehicles().get("ghost"), ax + 8, 2, az + 8);
        HaloMobEntity grunt = helper.spawn(HaloEntities.mobs().get("grunt"), ax + 8, 2, az + 8);
        helper.assertTrue(ghost.crew().take(grunt, 0, HaloCrew.Act.SIT), "a Grunt must sit in it");
        HaloSeatRider spartan = player(helper, "hijack", ax + 7, 2, az + 9);
        HaloCrew.Offer offer = ghost.crew().offer(spartan);
        helper.assertTrue(offer != null && offer.grab(), "the way in must be over its driver");
        helper.assertTrue(ghost.interact(spartan, InteractionHand.MAIN_HAND, ghost.position()).consumesAction(), "he must grab hold");
        helper.assertTrue(ghost.seatIndexOf(spartan) >= HaloCrew.GRAB && ghost.crew().at(0) == grunt, "both are on it at first");
        helper.assertTrue(ghost.getControllingPassenger() == null, "whoever hangs on does not drive");
        helper.succeedWhen(() -> {
            helper.assertFalse(grunt.isPassenger(), "the Grunt must be thrown out");
            helper.assertTrue(ghost.crew().at(0) == spartan && ghost.crew().of(spartan).ready(), "and the Spartan must drive");
            helper.assertTrue(ghost.getControllingPassenger() == spartan, "it obeys him now");
        });
    }

    /** On a tank he hangs on, beats at it, pushes a grenade in and jumps off before it blows. */
    @GameTest(structure = EMPTY, padding = 30, maxTicks = 260)
    public void boardingATankPlantsAGrenade(GameTestHelper helper) {
        int[] a = flatChunkPad(helper);
        int ax = a[0];
        int az = a[1];
        HaloVehicleEntity wraith = helper.spawn(HaloEntities.vehicles().get("wraith"), ax + 8, 2, az + 8);
        HaloMobEntity brute = helper.spawn(HaloEntities.mobs().get("brute"), ax + 8, 2, az + 8);
        helper.assertTrue(wraith.crew().take(brute, 0, HaloCrew.Act.SIT), "a Brute must sit in it");
        HaloSeatRider spartan = player(helper, "tanker", ax + 8, 2, az + 12);
        spartan.getAbilities().instabuild = true;
        helper.assertTrue(wraith.crew().climb(spartan), "he must grab hold");
        float whole = wraith.health();
        float[] beaten = {0.0f};
        int[] state = {0};
        helper.onEachTick(() -> {
            HaloCrew.Rider me = wraith.crew().of(spartan);
            if (state[0] < 2 && me != null && me.act == HaloCrew.Act.HOLD) {
                wraith.crew().strike(spartan, state[0]++ == 0 ? "" : "frag_grenade");
                beaten[0] = wraith.health();
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(state[0] == 2, "he must get to beat at it and to plant a grenade");
            helper.assertTrue(beaten[0] < whole, "his fist must hurt it: " + beaten[0] + " of " + whole);
            helper.assertFalse(spartan.isPassenger(), "he must jump off");
            helper.assertTrue(wraith.health() < beaten[0] - 20.0f, "the grenade must go off inside: " + wraith.health() + " after " + beaten[0]);
        });
    }

    /** Halo's tables: a Warthog at speed is the end of a Grunt, one that rolls just nudges him. */
    @GameTest(structure = EMPTY, padding = 30, maxTicks = 60)
    public void runningOverFollowsHalosTables(GameTestHelper helper) {
        int[] a = flatChunkPad(helper);
        int ax = a[0];
        int az = a[1];
        HaloVehicleEntity fast = helper.spawn(HaloEntities.vehicles().get("warthog"), ax + 4, 2, az + 3);
        HaloVehicleEntity slow = helper.spawn(HaloEntities.vehicles().get("warthog"), ax + 11, 2, az + 3);
        HaloMobEntity first = helper.spawn(HaloEntities.mobs().get("grunt"), ax + 4, 2, az + 11);
        HaloMobEntity second = helper.spawn(HaloEntities.mobs().get("grunt"), ax + 11, 2, az + 8);
        first.setNoAi(true);
        second.setNoAi(true);
        float whole = second.getHealth() + second.getAbsorptionAmount();
        helper.runAfterDelay(10, () -> {
            fast.shove(new Vec3(0.0, 0.0, 22.0));
            slow.shove(new Vec3(0.0, 0.0, 4.0));
        });
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(!first.isAlive(), "it must be the end of him: " + first.getHealth() + " at " + fast.position());
            helper.assertTrue(second.isAlive() && second.getHealth() + second.getAbsorptionAmount() > whole - 1.0f, "a nudge must not hurt: " + second.getHealth());
            helper.succeed();
        });
    }

    /** A boosting Chopper goes through a Warthog; the same speed without the boost does not. */
    @GameTest(structure = EMPTY, padding = 30, maxTicks = 5)
    public void aBoostingChopperHitsHardest(GameTestHelper helper) {
        var bodies = dev.halo3mc.arms.Arms.get().bodies;
        var hog = bodies.get("objects/vehicles/warthog/warthog.vehicle");
        var chopper = bodies.get("objects/vehicles/brute_chopper/brute_chopper.vehicle");
        var hurt = dev.halo3mc.arms.Arms.get().hurts.get("globals/collision_damage/collision");
        float boosted = HaloCrash.points(hurt, hog.knock, chopper.boostKnock, false, 8.0f);
        float rolling = HaloCrash.points(hurt, hog.knock, chopper.knock, false, 8.0f);
        helper.assertTrue(boosted > hog.vitality && rolling < hog.vitality * 0.3f, "boosted " + boosted + ", rolling " + rolling + " of " + hog.vitality);
        helper.assertTrue(HaloCrash.points(hurt, hog.knock, null, false, 5.0f) == 0.0f, "an ordinary bump must not hurt it");
        helper.succeed();
    }

    /** Who gets out leaves the others where they are, and a seat is taken by the door next to it. */
    @GameTest(structure = EMPTY, padding = 30, maxTicks = 100)
    public void everybodyKeepsHisSeat(GameTestHelper helper) {
        int[] a = flatChunkPad(helper);
        int ax = a[0];
        int az = a[1];
        HaloVehicleEntity hog = helper.spawn(HaloEntities.vehicles().get("warthog"), ax + 8, 2, az + 8);
        HaloSeatRider one = player(helper, "one", ax + 6, 2, az + 8);
        HaloSeatRider two = player(helper, "two", ax + 8, 2, az + 5);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(hog.crew().climb(two), "there must be room at the gun");
            helper.assertTrue(hog.seatIndexOf(two) == 1, "from behind one gets to the gun, not to seat " + hog.seatIndexOf(two));
            helper.assertTrue(hog.crew().take(one, 0, HaloCrew.Act.SIT) && hog.getControllingPassenger() == one, "one must drive");
            hog.crew().leave(one);
        });
        helper.runAfterDelay(60, () -> {
            helper.assertFalse(one.isPassenger(), "he must be out");
            helper.assertTrue(one.onGround() || one.getY() < hog.getY() + 2.0, "and down on the ground");
            helper.assertTrue(hog.seatIndexOf(two) == 1 && hog.getControllingPassenger() == null, "the gunner must not slide behind the wheel");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, padding = 30, maxTicks = 20)
    public void elephantSpawnerAlwaysDeploysOverWaterObstaclesAndPlayer(GameTestHelper helper) {
        int[] a = flatChunkPad(helper);
        int ax = a[0];
        int az = a[1];
        var level = helper.getLevel();
        BlockPos clickFloor = helper.absolutePos(new BlockPos(ax + 8, 1, az + 8));
        // Put water and a stone pillar right inside the Elephant's giant footprint.
        level.setBlock(clickFloor.above(), Blocks.WATER.defaultBlockState(), 3);
        level.setBlock(clickFloor.offset(1, 1, 0), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(clickFloor.offset(1, 2, 0), Blocks.STONE.defaultBlockState(), 3);
        HaloSeatRider player = player(helper, "elephant", ax + 8.5, 2.0, az + 8.5);
        player.getAbilities().mayBuild = true;
        player.getAbilities().instabuild = true;
        var item = dev.halo3mc.combat.HaloWeapons.get("elephant_spawner");
        helper.assertTrue(item instanceof HaloVehicleItem, "elephant spawner item must exist");
        var stack = new net.minecraft.world.item.ItemStack(item);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var hit = new net.minecraft.world.phys.BlockHitResult(
                Vec3.atCenterOf(clickFloor), net.minecraft.core.Direction.UP, clickFloor, false);
        var ctx = new net.minecraft.world.item.context.UseOnContext(
                player, InteractionHand.MAIN_HAND, hit);
        var res = item.useOn(ctx);
        helper.assertTrue(res.consumesAction(),
                "elephant spawner item MUST deploy even overlapping player, water, and stone");
        helper.assertTrue(level.getBlockState(clickFloor).is(Blocks.STONE),
                "elephant deploy must NOT delete the clicked floor block");
        helper.assertTrue(level.getBlockState(clickFloor.offset(1, 1, 0)).isAir(),
                "elephant deploy must clear obstructing stone above floor");
        var spawned = level.getEntitiesOfClass(HaloVehicleEntity.class,
                new net.minecraft.world.phys.AABB(clickFloor).inflate(8.0),
                v -> "elephant".equals(v.vehicleId()));
        helper.assertTrue(!spawned.isEmpty(), "elephant entity must be present in world after deploy");
        helper.succeed();
    }
}
