package dev.halo3mc.combat;

import com.mojang.authlib.GameProfile;
import dev.halo3mc.HaloShields;
import dev.halo3mc.arms.Vigour;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.gametest.HaloSeatRider;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Deployed equipment as Halo's own files have it. */
public final class HaloGearGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** Entities only move in the chunk a test keeps awake, so all of it happens in that one: its corner, seen from the cell. */
    private static Vec3 corner(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new Vec3(-Math.floorMod(origin.getX(), 16), 0.0, -Math.floorMod(origin.getZ(), 16));
    }

    private static Vec3 in(GameTestHelper helper, double x, double z) {
        return corner(helper).add(x, 2.0, z);
    }

    private static void floor(GameTestHelper helper) {
        BlockPos from = BlockPos.containing(corner(helper));
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                helper.setBlock(from.offset(x, 1, z), Blocks.STONE);
                for (int y = 2; y <= 9; y++) {
                    if (!helper.getBlockState(from.offset(x, y, z)).isAir()) {
                        helper.setBlock(from.offset(x, y, z), Blocks.AIR);
                    }
                }
            }
        }
    }

    private static HaloSeatRider user(GameTestHelper helper) {
        HaloSeatRider who = new HaloSeatRider(helper.getLevel(), new GameProfile(UUID.randomUUID(), "halo3mc-gear"));
        Vec3 at = helper.absoluteVec(in(helper, 8.0, 2.5));
        who.setPos(at.x, at.y, at.z);
        who.setYRot(0.0f);
        who.setXRot(0.0f);
        return who;
    }

    private static HaloGear toss(GameTestHelper helper, HaloSeatRider who, String kind) {
        HaloGear gear = HaloGear.toss(helper.getLevel(), who, kind);
        helper.assertTrue(gear != null, kind + " must have a body of its own");
        return gear;
    }

    /** Its dome stops shots from both sides, whoever fires them, and goes when its time is up. */
    @GameTest(structure = EMPTY, padding = 40, maxTicks = 470)
    public void aBubbleShieldKeepsShotsOutAndIn(GameTestHelper helper) {
        floor(helper);
        HaloSeatRider who = user(helper);
        HaloGear bubble = toss(helper, who, "bubble_shield");
        helper.runAtTickTime(40, () -> {
            helper.assertTrue(bubble.down(), "it must have landed");
            Vec3 middle = bubble.position().add(0.0, 1.5, 0.0);
            Vec3 out = middle.add(9.0, 0.0, 0.0);
            var in = Bodies.meet(bubble, out, middle, 0.0f);
            var back = Bodies.meet(bubble, middle, out, 0.0f);
            helper.assertTrue(in != null && Math.abs(in.at().distanceTo(bubble.position()) - 4.8) < 0.6, "from outside: " + in);
            helper.assertTrue(back != null && back.at().distanceTo(in.at()) < 0.2, "from inside: " + back);
            helper.assertTrue(in.material().name.startsWith("energy_shield"), "it must be energy: " + in.material().name);
            helper.assertTrue(Bodies.meet(bubble, middle, middle.add(1.5, 0.0, 0.0), 0.0f) == null, "inside it one may shoot");
            helper.assertTrue(HaloGear.between(helper.getLevel(), out, middle), "blasts must stay outside");
            helper.assertTrue(Math.abs(bubble.lasts() - 20.0f) < 0.1f, "it lasts as long as its files say: " + bubble.lasts());
        });
        helper.runAtTickTime(425, () -> {
            helper.assertTrue(bubble.isRemoved(), "its time must be up");
            helper.succeed();
        });
    }

    /** Whoever stands next to it gets his shield back at once, friend or foe, and nobody else does. */
    @GameTest(structure = EMPTY, padding = 40, maxTicks = 120)
    public void aRegeneratorBringsShieldsBack(GameTestHelper helper) {
        floor(helper);
        HaloSeatRider who = user(helper);
        HaloGear gear = toss(helper, who, "regenerator");
        HaloShields.setShield(who.getUUID(), 0.0f);
        var near = helper.spawnWithNoFreeWill(HaloEntities.mob("elite"), in(helper, 9.5, 5.0));
        var far = helper.spawnWithNoFreeWill(HaloEntities.mob("elite"), in(helper, 0.6, 15.2));
        near.drainShield();
        far.drainShield();
        helper.runAtTickTime(55, () -> {
            helper.assertTrue(gear.busy(), "somebody is next to it");
            helper.assertTrue(near.shieldFraction() > 0.3f && far.shieldFraction() < near.shieldFraction(),
                    "near " + near.shieldFraction() + ", far " + far.shieldFraction());
            helper.succeed();
        });
    }

    /** It hums for a second, then eats shields around it, and blows up when it is spent. */
    @GameTest(structure = EMPTY, padding = 40, maxTicks = 200)
    public void aPowerDrainerEatsShields(GameTestHelper helper) {
        floor(helper);
        HaloSeatRider who = user(helper);
        HaloGear gear = toss(helper, who, "power_drainer");
        var victim = helper.spawnWithNoFreeWill(HaloEntities.mob("elite"), in(helper, 8.0, 11.5));
        victim.fillShield();
        helper.runAtTickTime(110, () -> helper.assertTrue(victim.shieldFraction() < 0.35f || !victim.isAlive(),
                "its shield must be nearly gone: " + victim.shieldFraction() + " at " + victim.position().distanceTo(gear.position())));
        helper.runAtTickTime(160, () -> {
            helper.assertTrue(gear.isRemoved(), "and it must be spent");
            helper.succeed();
        });
    }

    /** Nothing happens while it is not armed yet, nor to somebody who stands still; then it goes off under his feet. */
    @GameTest(structure = EMPTY, padding = 40, maxTicks = 140)
    public void aTripMineWaitsForSomebodyToMove(GameTestHelper helper) {
        floor(helper);
        HaloSeatRider who = user(helper);
        HaloGear mine = toss(helper, who, "trip_mine");
        var victim = new dev.halo3mc.entity.HaloMobEntity[1];
        helper.runAtTickTime(30, () -> {
            Vec3 beside = mine.position().add(1.2, 0.0, 0.0).subtract(helper.absoluteVec(Vec3.ZERO));
            victim[0] = helper.spawnWithNoFreeWill(HaloEntities.mob("grunt"), beside);
            victim[0].xo = victim[0].getX();
            victim[0].yo = victim[0].getY();
            victim[0].zo = victim[0].getZ();
        });
        helper.runAtTickTime(60, () -> {
            helper.assertTrue(!mine.isRemoved() && victim[0].isAlive(), "it must wait while he stands still");
            victim[0].setPos(mine.getX() - 0.9, mine.getY(), mine.getZ());
        });
        helper.runAtTickTime(67, () -> {
            helper.assertTrue(mine.isRemoved() && !victim[0].isAlive(), "it must go off under him: " + victim[0].getHealth());
            helper.succeed();
        });
    }

    /** Its panels unfold into a wall nobody walks or shoots through until it is shot down; then it grows back. */
    @GameTest(structure = EMPTY, padding = 40, maxTicks = 260)
    public void deployableCoverIsAWallWithAShieldOfItsOwn(GameTestHelper helper) {
        floor(helper);
        HaloSeatRider who = user(helper);
        HaloGear cover = toss(helper, who, "deployable_cover");
        helper.runAtTickTime(50, () -> {
            helper.assertTrue(cover.covers(), "it must be up");
            Vec3 here = who.getEyePosition();
            Vec3 there = here.add(0.0, 0.0, 9.0);
            helper.assertTrue(Bodies.meet(cover, here, there, 0.0f) != null && Bodies.meet(cover, there, here, 0.0f) != null, "no shot goes through");
            var hulls = dev.halo3mc.physics.hull.Hulls.of(helper.getLevel());
            helper.assertTrue(hulls != null && hulls.bodyOf(cover) != null, "nobody walks through");
            var hit = Bodies.meet(cover, there, here, 0.0f);
            var arms = dev.halo3mc.arms.Arms.get();
            var bullet = arms.hurts.get(arms.rounds.get(arms.weapon("assault_rifle").barrels.getFirst().round).impactHurt);
            var plasma = arms.hurts.get(arms.rounds.get(arms.weapon("plasma_rifle").barrels.getFirst().round).impactHurt);
            for (int i = 0; i < 60; i++) {
                dev.halo3mc.arms.Blows.strike(helper.getLevel(), who, who, bullet, 1.0f, 1.0f, hit, here.subtract(there));
            }
            helper.assertTrue(cover.covers() && cover.shieldLeft() > 199.0f, "bullets do nothing to it");
            for (int i = 0; i < 60 && cover.covers(); i++) {
                dev.halo3mc.arms.Blows.strike(helper.getLevel(), who, who, plasma, 1.0f, 1.0f, hit, here.subtract(there));
            }
            helper.assertTrue(!cover.covers() && !cover.isRemoved(), "plasma takes the shield down, not the thing: " + cover.shieldLeft());
        });
        helper.runAtTickTime(175, () -> {
            helper.assertTrue(cover.covers(), "five seconds later it is back: " + cover.shieldLeft());
            helper.succeed();
        });
    }

    /** It throws up whoever steps in, at the speed its files give. */
    @GameTest(structure = EMPTY, padding = 40, maxTicks = 90)
    public void aGravityLiftThrowsUpWhateverStepsIn(GameTestHelper helper) {
        floor(helper);
        HaloSeatRider who = user(helper);
        HaloGear lift = toss(helper, who, "grav_lift");
        var grunt = new dev.halo3mc.entity.HaloMobEntity[1];
        double[] top = {0.0};
        helper.runAtTickTime(40, () -> {
            grunt[0] = helper.spawn(HaloEntities.mob("grunt"), BlockPos.containing(in(helper, 8, 5)));
            grunt[0].setPos(lift.getX(), lift.getY() + 0.1, lift.getZ());
        });
        helper.onEachTick(() -> top[0] = grunt[0] == null ? 0.0 : Math.max(top[0], grunt[0].getY() - lift.getY()));
        helper.runAtTickTime(78, () -> {
            helper.assertTrue(top[0] > 6.0 && top[0] < 16.0, "he must fly: " + top[0]);
            helper.succeed();
        });
    }

    /** It hangs in the air, finds an enemy by itself, burns him, and can be shot down. */
    @GameTest(structure = EMPTY, padding = 40, maxTicks = 220)
    public void aSentryBurnsWhoeverComesNear(GameTestHelper helper) {
        floor(helper);
        HaloSeatRider who = user(helper);
        HaloGear sentry = toss(helper, who, "auto_turret");
        var grunt = helper.spawnWithNoFreeWill(HaloEntities.mob("grunt"), in(helper, 8.5, 13.0));
        float whole = grunt.getHealth();
        helper.runAtTickTime(120, () -> {
            helper.assertTrue(sentry.down() && sentry.getY() > helper.absoluteVec(new Vec3(0, 2.6, 0)).y, "it must hang: " + sentry.getY());
            helper.assertTrue(sentry.shots() > 0 && (!grunt.isAlive() || grunt.getHealth() < whole), "it must burn him: " + sentry.shots() + " shots");
            helper.assertTrue(Paths.clear(helper.getLevel(), sentry.position(), sentry.position().add(0, 0.5, 0)), "and be in the open");
            sentry.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 1000.0f);
            helper.assertTrue(sentry.isRemoved(), "it can be shot down");
            helper.succeed();
        });
    }

    /** Every piece can be used, and what is worn works on whoever wears it. */
    @GameTest(structure = EMPTY, padding = 40, maxTicks = 40)
    public void allElevenPiecesDoSomething(GameTestHelper helper) {
        floor(helper);
        HaloSeatRider who = user(helper);
        helper.assertTrue(HaloEquipment.IDS.size() == 11, "Halo 3 has eleven");
        HaloShields.setShield(who.getUUID(), 10.0f);
        for (String id : HaloEquipment.IDS) {
            helper.assertTrue(HaloEquipment.use(helper.getLevel(), who, id), id + " must work");
            helper.assertTrue(id.equals("deployable_cover") || id.equals("auto_turret") || HaloEquipment.lasts(id) > 1.0f, id + " lasts " + HaloEquipment.lasts(id));
            if (id.equals("active_camo")) {
                helper.assertTrue(HaloEquipment.isCloaked(who, helper.getLevel().getGameTime()), "it must hide him");
            }
        }
        helper.assertTrue(HaloShields.raw(who.getUUID()) >= Vigour.player().shield() - 0.01f, "invincibility fills his shield");
        helper.assertTrue(!HaloEquipment.use(helper.getLevel(), who, "nothing_like_that"), "and nothing else is equipment");
        var all = helper.getLevel().getEntitiesOfClass(HaloGear.class, new AABB(who.position(), who.position()).inflate(20.0));
        helper.assertTrue(all.size() == 9, "nine of them are let go of: " + all.size());
        all.forEach(HaloGear::discard);
        helper.succeed();
    }
}
