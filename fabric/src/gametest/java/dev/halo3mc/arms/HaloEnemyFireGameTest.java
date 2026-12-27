package dev.halo3mc.arms;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mind.Minds;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** How Halo's creatures handle their guns: they take a moment, they miss a little and they pause between bursts. */
public class HaloEnemyFireGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";
    /** The shortest time a Marine needs before he fires at somebody new, by his file. */
    private static final int QUICKEST = 3;

    private static void range(GameTestHelper helper) {
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 9; z++) {
                helper.setBlock(x, 1, z, Blocks.OBSIDIAN);
            }
        }
    }

    private static HaloMobEntity unit(GameTestHelper helper, String kind, double x, double z) {
        return HaloWeapons.spawnFaction(helper.getLevel(), kind, helper.absoluteVec(new Vec3(x, 2, z)));
    }

    private static HaloMobEntity dummy(GameTestHelper helper, String kind, double x, double z) {
        HaloMobEntity m = helper.spawnWithNoFreeWill(HaloEntities.mob(kind), new Vec3(x, 2, z));
        m.setNoAi(true);
        return m;
    }

    private static void keep(LivingEntity... all) {
        for (LivingEntity e : all) {
            e.setHealth(e.getMaxHealth());
        }
    }

    private static double off(Volley v, LivingEntity target) {
        Vec3 want = target.position().add(0.0, Bodies.middle(target), 0.0).subtract(v.from()).normalize();
        return Math.acos(Math.clamp(v.way().normalize().dot(want), -1.0, 1.0));
    }

    @GameTest(structure = EMPTY, maxTicks = 700)
    public void theySweepTheirTargetAndGetBetterAtIt(GameTestHelper helper) {
        dev.halo3mc.gametest.Awake.around(helper);
        range(helper);
        HaloMobEntity marine = unit(helper, "marine", 1.5, 4.5);
        HaloMobEntity stand = dummy(helper, "flood_combat_human", 7.5, 4.5);
        marine.setNoAi(true);
        marine.turnTo(-90.0f);
        Arms.Weapon rifle = Arms.get().weapon(HaloWeaponItem.kitId(marine.rangedWeaponId()));
        BotGun gun = new BotGun(rifle, Minds.get().mind("marine"), helper.getLevel().getRandom());
        ShotWatch watch = ShotWatch.in(helper.getLevel());
        float[] skill = {gun.trigger.skill(HaloDifficulty.NORMAL), 0.0f};
        helper.onEachTick(() -> {
            keep(marine, stand);
            gun.tick(helper.getLevel(), marine, HaloDifficulty.NORMAL, true, stand, marine.getEyePosition());
            skill[1] = Math.max(skill[1], gun.trigger.skill(HaloDifficulty.NORMAL));
        });
        helper.runAfterDelay(600, () -> {
            List<Volley> shots = watch.by(marine).stream().map(ShotWatch.Shot::volley).toList();
            watch.close();
            helper.assertTrue(shots.size() >= 30, "thirty seconds of fire are more than " + shots.size() + " rounds");
            Minds.Pattern worst = Minds.get().mind("marine").firing(rifle.path).getFirst();
            double far = marine.distanceTo(stand);
            double allowed = Math.atan((worst.burstOriginRadius() + worst.burstReturnLength().high()) / far) + worst.maximumErrorAngle() + 0.02;
            List<Double> off = shots.stream().map(v -> off(v, stand)).sorted().toList();
            helper.assertTrue(off.getLast() <= allowed, "nobody strays further than " + Math.toDegrees(allowed) + " degrees: " + Math.toDegrees(off.getLast()));
            helper.assertTrue(off.get(off.size() / 2) > 0.005, "but nobody aims like a machine");
            helper.assertTrue(skill[1] > skill[0] + 0.2f, "and his hand gets better the longer he fires: " + skill[0] + " to " + skill[1]);
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 700)
    public void theyTakeAMomentBeforeTheFirstShotAndForEveryNewTarget(GameTestHelper helper) {
        dev.halo3mc.gametest.Awake.around(helper);
        range(helper);
        HaloMobEntity grunt = unit(helper, "marine", 1.5, 4.5);
        grunt.setYRot(-90.0f);
        grunt.setYHeadRot(-90.0f);
        HaloMobEntity[] foe = {dummy(helper, "flood_combat_human", 7.5, 2.5)};
        ShotWatch watch = ShotWatch.in(helper.getLevel());
        long[] seen = {-1};
        int[] turn = {0};
        helper.onEachTick(() -> {
            keep(grunt, foe[0]);
            if (helper.getTick() == 690) {
                helper.fail("target " + (turn[0] + 1) + " is left alone: " + grunt.brain().describe() + " at " + grunt.position().subtract(foe[0].position()));
            }
            if (seen[0] < 0) {
                if (grunt.getTarget() == null) {
                    grunt.setTarget(foe[0]);
                }
                if (grunt.getTarget() == foe[0]) {
                    seen[0] = helper.getLevel().getGameTime();
                    watch.shots.clear();
                }
                return;
            }
            List<ShotWatch.Shot> shots = watch.by(grunt);
            if (shots.isEmpty()) {
                return;
            }
            long took = shots.getFirst().tick() - seen[0];
            helper.assertTrue(took >= QUICKEST, "target " + (turn[0] + 1) + " was shot at after " + took + " ticks, sooner than "
                    + QUICKEST);
            if (++turn[0] == 3) {
                watch.close();
                helper.succeed();
                return;
            }
            foe[0].discard();
            grunt.setTarget(null);
            foe[0] = dummy(helper, "flood_combat_human", 7.5, turn[0] == 1 ? 6.5 : 2.5);
            seen[0] = -1;
        });
    }

    /** Nobody small ends a Spartan with one blow. */
    @GameTest(structure = EMPTY, maxTicks = 100)
    public void smallOnesHitLikeSmallOnes(GameTestHelper helper) {
        dev.halo3mc.gametest.Awake.around(helper);
        range(helper);
        float before = -1.0f;
        for (String kind : List.of("flood_infection", "grunt", "jackal", "drone", "elite", "brute", "hunter")) {
            HaloMobEntity one = dummy(helper, kind, 2.5, 4.5);
            var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            player.setPos(helper.absoluteVec(new Vec3(3.5, 2, 4.5)));
            Blows.claw(helper.getLevel(), one, player);
            float lost = player.getMaxHealth() - player.getHealth();
            helper.assertTrue(lost > 0.0f, kind + " hurts by hand");
            if (kind.equals("flood_infection")) {
                helper.assertTrue(lost < 3.0f, "it only nips, and not by " + lost);
            } else if (!kind.equals("hunter")) {
                helper.assertTrue(player.isAlive() || kind.equals("brute"), kind + " needs more than one blow, even without a shield");
                helper.assertTrue(kind.equals("grunt") || lost >= before - 0.01f || kind.equals("drone") || kind.equals("jackal"),
                        kind + " hits no weaker than smaller ones");
            }
            before = Math.max(before, lost);
            one.discard();
        }
        helper.succeed();
    }
}
