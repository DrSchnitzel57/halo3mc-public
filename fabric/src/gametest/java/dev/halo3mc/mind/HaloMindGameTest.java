package dev.halo3mc.mind;

import dev.halo3mc.arms.ShotWatch;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Everybody fights the way his own file says. */
public class HaloMindGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static void keep(LivingEntity... all) {
        for (LivingEntity e : all) {
            e.setHealth(e.getMaxHealth());
        }
    }

    private static String enemyOf(HaloFactions f) {
        return f.team() == HaloFactions.Team.UNSC ? "brute" : f.team() == HaloFactions.Team.FORERUNNER ? "flood_combat_human" : "marine";
    }

    // ------------------------------------------------------------------ everybody

    private void fightsBack(GameTestHelper helper, int number, List<HaloFactions> kinds) {
        Arena arena = new Arena(helper, number);
        // A lane for each, with walls between them.
        int lanes = kinds.size();
        int wide = (Arena.SIZE - 1) / lanes;
        for (int i = 1; i < lanes; i++) {
            arena.wall(i * wide, 1, 1, Arena.TALL - 1, Arena.SIZE - 1);
        }
        List<HaloMobEntity> all = new ArrayList<>();
        List<HaloMobEntity> foes = new ArrayList<>();
        Set<HaloMobEntity> did = new HashSet<>();
        for (int i = 0; i < lanes; i++) {
            double x = i * wide + (wide + 1) * 0.5;
            HaloMobEntity one = arena.spawn(kinds.get(i).id(), x, 6.0, 0.0f);
            HaloMobEntity foe = arena.dummy(enemyOf(kinds.get(i)), x, 22.0);
            all.add(one);
            foes.add(foe);
        }
        helper.onEachTick(() -> {
            for (int i = 0; i < lanes; i++) {
                HaloMobEntity foe = foes.get(i);
                if (foe.isRemoved() || !foe.isAlive() || foe.getLastHurtByMob() == all.get(i) || foe.getHealth() < foe.getMaxHealth()
                        || foe.hasShield() && foe.shieldFraction() < 1.0f) {
                    did.add(all.get(i));
                }
            }
        });
        helper.succeedWhen(() -> {
            for (HaloMobEntity one : all) {
                helper.assertTrue(did.contains(one), one.faction().id() + " has not laid a hand on anybody yet: " + (one.isAlive() ? one.brain().describe() + ", " + one.shots() + " shots, runs " + one.faction().runs() + ", to " + one.brain().legs.to() : "dead")
                        + " at " + one.position().subtract(Vec3.atLowerCornerOf(arena.corner)));
            }
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 900)
    public void covenantInfantryFights(GameTestHelper helper) {
        fightsBack(helper, 0, List.of(HaloFactions.GRUNT, HaloFactions.GRUNT_HEAVY, HaloFactions.JACKAL, HaloFactions.JACKAL_SNIPER, HaloFactions.ELITE, HaloFactions.ELITE_SPECOPS_COMMANDER));
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 900)
    public void brutesHuntersAndDronesFight(GameTestHelper helper) {
        fightsBack(helper, 1, List.of(HaloFactions.BRUTE, HaloFactions.BRUTE_CAPTAIN, HaloFactions.BRUTE_CHIEFTAIN, HaloFactions.HUNTER, HaloFactions.DRONE));
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 900)
    public void theFloodFights(GameTestHelper helper) {
        fightsBack(helper, 2, List.of(HaloFactions.FLOOD_COMBAT_HUMAN, HaloFactions.FLOOD_COMBAT_ELITE, HaloFactions.FLOOD_CARRIER, HaloFactions.FLOOD_PURE_TANK,
                HaloFactions.FLOOD_PURE_STALKER, HaloFactions.FLOOD_PURE_RANGED));
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 900)
    public void marinesAndSentinelsFight(GameTestHelper helper) {
        fightsBack(helper, 3, List.of(HaloFactions.MARINE, HaloFactions.MARINE_SGT, HaloFactions.ODST, HaloFactions.ARBITER, HaloFactions.SENTINEL));
    }

    // ------------------------------------------------------------------ what they know

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 400)
    public void nobodySeesThroughWallsOrOutOfTheBackOfHisHead(GameTestHelper helper) {
        Arena arena = new Arena(helper, 4);
        arena.wall(1, 20, Arena.SIZE - 1, Arena.TALL - 1, 1);
        HaloMobEntity walled = arena.spawn("brute", 8.0, 10.0, 0.0f);
        HaloMobEntity turned = arena.spawn("grunt", 30.0, 16.0, 180.0f);
        turned.hold(turned.position());
        HaloMobEntity behind = arena.dummy("marine", 8.0, 30.0);
        HaloMobEntity back = arena.dummy("marine", 30.0, 2.0 + 16.0 + 1.0);
        back.setPos(arena.at(30.0, 34.0));
        helper.runAtTickTime(200, () -> {
            helper.assertTrue(walled.getTarget() == null && walled.brain().known(behind) == null, "a wall is a wall: " + walled.brain().describe());
            helper.assertTrue(turned.getTarget() == null, "nobody has eyes in the back of his head");
            behind.discard();
            back.discard();
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 700)
    public void nobodyFindsACloakedOneFromAfar(GameTestHelper helper) {
        Arena arena = new Arena(helper, 14);
        HaloMobEntity marine = arena.spawn("marine", 20.0, 6.0, 0.0f);
        marine.hold(marine.position());
        HaloMobEntity cloaked = arena.dummy("elite", 20.0, 34.0);
        cloaked.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.INVISIBILITY, 2000));
        helper.runAtTickTime(200, () -> {
            helper.assertTrue(marine.getTarget() == null, "from here he cannot see him: " + marine.brain().describe());
            cloaked.setPos(marine.position().add(marine.getLookAngle().multiply(1.6, 0.0, 1.6)));
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(helper.getTick() > 200 && marine.getTarget() == cloaked, "but right in front of him he does");
            cloaked.discard();
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 400)
    public void oneTellsTheOthersAndAShotIsHeard(GameTestHelper helper) {
        Arena arena = new Arena(helper, 5);
        arena.wall(12, 1, 1, Arena.TALL - 1, 24);
        HaloMobEntity sees = arena.spawn("brute", 6.0, 8.0, 0.0f);
        HaloMobEntity told = arena.spawn("grunt", 9.0, 5.0, 180.0f);
        HaloMobEntity hears = arena.spawn("jackal", 30.0, 6.0, 180.0f);
        HaloMobEntity marine = arena.target("marine", 6.0, 24.0);
        boolean[] heard = {false};
        helper.onEachTick(() -> {
            keep(marine);
            heard[0] |= hears.brain().status() != Brain.Status.IDLE;
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(sees.getTarget() == marine, "he sees him: " + sees.brain().describe());
            helper.assertTrue(told.getTarget() == marine, "and tells the one beside him: " + told.brain().describe());
            helper.assertTrue(heard[0], "whoever is behind the wall hears the shots: " + hears.brain().describe());
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 2400)
    public void whoeverIsLostIsLookedForAndThenForgotten(GameTestHelper helper) {
        Arena arena = new Arena(helper, 6);
        HaloMobEntity brute = arena.spawn("brute", 10.0, 10.0, 0.0f);
        HaloMobEntity marine = arena.target("marine", 10.0, 26.0);
        Set<String> did = new HashSet<>();
        int[] gone = {-1};
        helper.onEachTick(() -> {
            if (gone[0] < 0) {
                keep(marine);
                if (helper.getTick() == 1000) {
                    helper.fail("he never sees him: " + brute.brain().describe());
                }
                if (brute.getTarget() == marine && helper.getTick() > 60) {
                    // He slips out through the wall and stands on the roof.
                    marine.setPos(arena.at(10.0, 26.0).add(0.0, Arena.TALL + 0.1, 0.0));
                    gone[0] = (int) helper.getTick();
                }
                return;
            }
            did.add(brute.brain().doing());
            if (helper.getTick() == 2390) {
                helper.fail("he never gives up: " + brute.brain().describe() + " " + did + " since " + gone[0]);
            }
            if (brute.getTarget() == null) {
                helper.assertTrue(did.contains("presearch"), "first he keeps his gun on the place: " + did);
                helper.assertTrue(did.contains("uncover") || did.contains("search"), "then he goes to look: " + did);
                helper.assertTrue(helper.getTick() - gone[0] > 100, "he does not give up at once");
                marine.discard();
                helper.succeed();
            }
        });
    }

    // ------------------------------------------------------------------ courage

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 900)
    public void gruntsRunWhenTheirLeaderFalls(GameTestHelper helper) {
        Arena arena = new Arena(helper, 7);
        HaloMobEntity brute = arena.spawn("brute", 20.0, 12.0, 0.0f);
        List<HaloMobEntity> grunts = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            grunts.add(arena.spawn("grunt", 13.0 + i % 8 * 2.0, 9.0 - i / 8 * 3.0, 0.0f));
        }
        HaloMobEntity marine = arena.target("marine", 20.0, 32.0);
        Set<String> did = new HashSet<>();
        helper.onEachTick(() -> {
            keep(marine);
            if (helper.getTick() == 80) {
                helper.assertTrue(grunts.stream().allMatch(g -> g.brain().leader() == brute), "the Brute leads them: " + brute.brain().describe() + grunts.stream().filter(g -> g.brain().leader() != brute).map(g -> g.isAlive() + " " + g.brain().leader() + " " + g.position().subtract(brute.position())).toList());
                brute.kill(arena.level);
            }
            if (helper.getTick() > 80) {
                grunts.forEach(g -> did.add(g.brain().doing()));
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(helper.getTick() > 80 && (did.contains("retreat") || did.contains("kamikaze")), "some of them lose their nerve: " + did);
            marine.discard();
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 700)
    public void anEliteWithoutHisShieldGetsOutOfTheWay(GameTestHelper helper) {
        Arena arena = new Arena(helper, 8);
        arena.wall(16, 14, 8, 4, 1);
        HaloMobEntity elite = arena.spawn("elite", 20.0, 18.0, 0.0f);
        HaloMobEntity marine = arena.target("marine", 20.0, 34.0);
        Set<String> did = new HashSet<>();
        helper.onEachTick(() -> {
            keep(marine, elite);
            if (helper.getTick() > 40 && elite.hasShield()) {
                elite.hurtServer(arena.level, arena.level.damageSources().mobAttack(marine), 4.0f);
            }
            did.add(elite.brain().doing());
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(did.contains("cover") || did.contains("retreat"), "he takes cover or runs: " + did + " " + elite.brain().describe());
            marine.discard();
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 1200)
    public void bruteLosesHisHeadWithHisArmour(GameTestHelper helper) {
        Arena arena = new Arena(helper, 9);
        HaloMobEntity[] brutes = new HaloMobEntity[6];
        HaloMobEntity marine = arena.target("marine", 20.0, 34.0);
        for (int i = 0; i < brutes.length; i++) {
            brutes[i] = arena.spawn("brute", 8.0 + i * 5.0, 12.0, 0.0f);
        }
        boolean[] raged = {false};
        helper.onEachTick(() -> {
            keep(marine);
            for (HaloMobEntity b : brutes) {
                raged[0] |= b.isBerserk();
                if (helper.getTick() > 60 && helper.getTick() % 40 == b.getId() % 40 && b.isAlive()) {
                    b.setHealth(b.getMaxHealth());
                    b.fillShield();
                    b.hurtServer(arena.level, arena.level.damageSources().mobAttack(marine), b.shieldEnergy() * dev.halo3mc.arms.Arms.HEALTH + 1.0f);
                }
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(raged[0], "one of six loses his head sooner or later");
            marine.discard();
        });
    }

    /** Somebody in trouble hides round a corner in Halo's own stance and leans out of it to shoot. */
    @GameTest(structure = EMPTY, padding = 48, maxTicks = 1600)
    public void coverIsTakenRoundCornersAndLeft(GameTestHelper helper) {
        Arena arena = new Arena(helper, 21);
        for (int i = 0; i < 4; i++) {
            arena.wall(6 + i * 8, 17, 2, 4, 1);
        }
        arena.wall(9, 14, 24, 1, 1);
        HaloMobEntity[] all = new HaloMobEntity[4];
        net.minecraft.world.phys.Vec3[] home = new net.minecraft.world.phys.Vec3[4];
        HaloMobEntity marine = arena.target("marine", 20.0, 34.0);
        for (int i = 0; i < all.length; i++) {
            all[i] = arena.spawn("elite", 8.0 + i * 8.0, 15.5, 0.0f);
            home[i] = all[i].position();
        }
        Set<String> seen = new HashSet<>();
        int[] hidden = new int[2];
        helper.onEachTick(() -> {
            keep(marine);
            for (int i = 0; i < all.length; i++) {
                HaloMobEntity e = all[i];
                if (e.position().distanceTo(home[i]) > 12.0) {
                    e.teleportTo(home[i].x, home[i].y, home[i].z); // not behind what belongs to another test
                }
                if (helper.getTick() > 40 && helper.getTick() % 90 == 0 && !e.stance().contains("_cover")) {
                    e.fillShield();
                    e.setHealth(e.getMaxHealth());
                    e.hurtServer(arena.level, arena.level.damageSources().mobAttack(marine), e.shieldEnergy() * dev.halo3mc.arms.Arms.HEALTH + 1.0f);
                }
                String stance = e.stance();
                if (stance.contains("_cover") || stance.contains("_open")) {
                    seen.add(stance.contains("_cover") ? "hides" : "peeks");
                }
                if (stance.startsWith("corner_cover")) {
                    hidden[dev.halo3mc.arms.Paths.clear(arena.level, marine.getEyePosition(), e.position().add(0.0, 1.2, 0.0)) ? 1 : 0]++;
                }
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(seen.size() == 2, "hides and looks out: " + seen + " " + all[0].brain().describe() + " " + all[1].brain().describe());
            helper.assertTrue(hidden[0] > hidden[1] * 2, "and is hidden while he hides: " + hidden[0] + " to " + hidden[1]);
            for (HaloMobEntity e : all) {
                e.discard();
            }
            marine.discard();
        });
    }

    // ------------------------------------------------------------------ the Flood

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 900)
    public void anInfectionFormMakesAMarineOneOfThem(GameTestHelper helper) {
        Arena arena = new Arena(helper, 10);
        HaloMobEntity marine = arena.dummy("marine", 20.0, 24.0);
        marine.setNoAi(false);
        marine.removeFreeWill();
        arena.spawn("flood_infection", 20.0, 14.0, 0.0f);
        boolean[] held = {false};
        helper.onEachTick(() -> held[0] |= marine.eaten());
        helper.succeedWhen(() -> {
            List<HaloMobEntity> forms = arena.level.getEntitiesOfClass(HaloMobEntity.class, marine.getBoundingBox().inflate(12.0), e -> e.faction() == HaloFactions.FLOOD_COMBAT_HUMAN);
            helper.assertTrue(held[0], "it gets hold of him");
            helper.assertTrue(forms.size() == 1, "one Combat Form stands where he stood, not " + forms.size());
            helper.assertTrue(marine.isRemoved(), "and he is gone");
            helper.assertTrue(arena.level.getEntitiesOfClass(HaloMobEntity.class, marine.getBoundingBox().inflate(12.0), e -> e.faction() == HaloFactions.FLOOD_INFECTION).isEmpty(),
                    "with the one that did it");
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 600)
    public void aShieldZapsAnInfectionForm(GameTestHelper helper) {
        Arena arena = new Arena(helper, 11);
        HaloMobEntity elite = arena.dummy("elite", 20.0, 24.0);
        elite.setNoAi(false);
        elite.removeFreeWill();
        HaloMobEntity form = arena.spawn("flood_infection", 20.0, 14.0, 0.0f);
        float[] least = {1.0f};
        helper.onEachTick(() -> least[0] = Math.min(least[0], elite.shieldFraction()));
        helper.succeedWhen(() -> {
            helper.assertTrue(!form.isAlive(), "it does not survive a shield: " + form.brain().describe());
            helper.assertTrue(least[0] < 1.0f && elite.isAlive() && !elite.eaten(), "and the shield pays a little for it");
        });
    }

    /** Every pure form turns into another when its file says it should, and stays as badly hurt as it was. */
    @GameTest(structure = EMPTY, padding = 48, maxTicks = 900)
    public void pureFormsChangeTheirShape(GameTestHelper helper) {
        Arena arena = new Arena(helper, 16);
        arena.wall(13, 1, 1, 6, 38);
        arena.wall(27, 1, 1, 6, 38);
        // One with somebody right in front of it, one with a marksman at its feet, one shot at from the far end of the hall.
        HaloMobEntity[] bait = {arena.target("marine", 6.0, 14.0), arena.target("marine", 20.0, 12.0), arena.target("marine", 34.0, 37.0)};
        HaloMobEntity[] forms = {arena.spawn("flood_pure_stalker", 6.0, 6.0, 0.0f), arena.spawn("flood_pure_ranged", 20.0, 6.0, 0.0f),
                arena.spawn("flood_pure_tank", 34.0, 4.0, 0.0f)};
        Set<String> changed = new HashSet<>();
        float[] health = {1.0f};
        helper.onEachTick(() -> {
            keep(bait);
            if (forms[2].isAlive() && forms[2].faction() == HaloFactions.FLOOD_PURE_TANK) {
                forms[2].snapTo(arena.at(34.0, 4.0));
                if (helper.getTick() > 40 && helper.getTick() % 10 == 0) {
                    forms[2].setHealth(forms[2].getMaxHealth() * 0.6f);
                    forms[2].hurtServer(arena.level, arena.level.damageSources().mobAttack(bait[2]), 0.5f);
                    health[0] = forms[2].getHealth() / forms[2].getMaxHealth();
                }
            }
            for (int i = 0; i < forms.length; i++) {
                String doing = forms[i].brain().doing();
                if (doing.equals("morph")) {
                    changed.add(i + " morphs");
                }
                if (forms[i].isRemoved() && !changed.contains(i + " is another")) {
                    int lane = i;
                    arena.level.getEntitiesOfClass(HaloMobEntity.class, forms[i].getBoundingBox().inflate(6.0), e -> e.isAlive() && e != forms[lane]
                            && e.faction().id().startsWith("flood_pure") && e.entityTags().stream().anyMatch(t -> t.startsWith("hall"))).stream().findFirst().ifPresent(e -> {
                                changed.add(lane + " is another");
                                if (lane == 2 && Math.abs(e.getHealth() / e.getMaxHealth() - health[0]) > 0.12f) {
                                    changed.add("but healed: " + e.getHealth() / e.getMaxHealth() + " after " + health[0]);
                                }
                                e.discard();
                            });
                }
            }
        });
        helper.succeedWhen(() -> {
            for (int i = 0; i < forms.length; i++) {
                helper.assertTrue(changed.contains(i + " is another"), i + " has not changed: " + changed + " " + forms[i].brain().describe());
            }
            helper.assertTrue(changed.stream().noneMatch(c -> c.startsWith("but")), changed.toString());
            for (HaloMobEntity b : bait) {
                b.discard();
            }
        });
    }

    /** A Tank that cannot reach anybody sends Infection Forms instead. */
    @GameTest(structure = EMPTY, padding = 48, maxTicks = 2400)
    public void aTankSpewsInfectionForms(GameTestHelper helper) {
        Arena arena = new Arena(helper, 17);
        HaloMobEntity marine = arena.target("marine", 20.0, 32.0);
        HaloMobEntity tank = arena.spawn("flood_pure_tank", 20.0, 6.0, 0.0f);
        int[] most = {0};
        helper.onEachTick(() -> {
            keep(marine);
            if (tank.isAlive()) {
                tank.snapTo(arena.at(20.0, 6.0));
            }
            most[0] = Math.max(most[0], arena.level.getEntitiesOfClass(HaloMobEntity.class, tank.getBoundingBox().inflate(20.0),
                    e -> e.faction() == HaloFactions.FLOOD_INFECTION).size());
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(most[0] >= 4, "it brings up some of them, not " + most[0] + ": " + tank.brain().describe());
            helper.assertTrue(most[0] <= 20, "but not a flood of them: " + most[0]);
            arena.level.getEntitiesOfClass(HaloMobEntity.class, tank.getBoundingBox().inflate(30.0), e -> e.faction() == HaloFactions.FLOOD_INFECTION)
                    .forEach(net.minecraft.world.entity.Entity::discard);
            tank.discard();
            marine.discard();
        });
    }

    /** Of two Hunters the one that is left takes it personally. */
    @GameTest(structure = EMPTY, padding = 48, maxTicks = 300)
    public void theLastHunterComesForYou(GameTestHelper helper) {
        Arena arena = new Arena(helper, 18);
        HaloMobEntity one = arena.spawn("hunter", 17.0, 8.0, 0.0f);
        HaloMobEntity other = arena.spawn("hunter", 23.0, 8.0, 0.0f);
        HaloMobEntity marine = arena.target("marine", 20.0, 36.0);
        HaloMobEntity[] leads = new HaloMobEntity[2];
        helper.onEachTick(() -> keep(marine));
        helper.runAtTickTime(60, () -> {
            leads[0] = one.brain().leader();
            leads[1] = other.brain().leader();
            helper.assertTrue((leads[0] == other) != (leads[1] == one), "one of the two leads the other");
            helper.assertTrue(one.brain().attitude != Minds.Attitude.AGGRESSIVE, "calm as long as there are two");
            other.hurtServer(arena.level, arena.level.damageSources().generic(), 100000.0f);
        });
        helper.runAtTickTime(80, () -> {
            helper.assertTrue(one.brain().attitude == Minds.Attitude.AGGRESSIVE, "the other one is dead: " + one.brain().describe());
            one.discard();
            marine.discard();
            helper.succeed();
        });
    }

    /** A sleeping Grunt sees nobody, but wakes up when something goes off. */
    @GameTest(structure = EMPTY, padding = 48, maxTicks = 400)
    public void aSleepingGruntWakesWithAStart(GameTestHelper helper) {
        Arena arena = new Arena(helper, 19);
        HaloMobEntity grunt = arena.spawn("grunt", 20.0, 10.0, 0.0f);
        helper.runAtTickTime(20, () -> {
            grunt.stance(Habits.ASLEEP);
            grunt.brain().asleep = true;
        });
        HaloMobEntity[] marine = new HaloMobEntity[1];
        helper.runAtTickTime(25, () -> marine[0] = arena.target("marine", 20.0, 24.0));
        helper.runAtTickTime(90, () -> {
            helper.assertTrue(grunt.brain().target == null, "he sees nobody in his sleep: " + grunt.brain().describe());
            Field.of(arena.level).noise(marine[0], arena.at(20.0, 20.0), 1.0f);
        });
        boolean[] hears = new boolean[1];
        helper.onEachTick(() -> hears[0] |= helper.getTick() > 90 && (grunt.brain().heard() != null || grunt.brain().target != null));
        helper.runAtTickTime(110, () -> {
            helper.assertTrue(hears[0], "but he hears that: " + grunt.brain().describe());
            grunt.discard();
            marine[0].discard();
            helper.succeed();
        });
    }

    /** Whoever has a plasma grenade on him knows it; a Brute makes the most of the time he has left. */
    @GameTest(structure = EMPTY, padding = 48, maxTicks = 200)
    public void aBruteWithAGrenadeOnHimRuns(GameTestHelper helper) {
        Arena arena = new Arena(helper, 20);
        HaloMobEntity brute = arena.spawn("brute", 20.0, 10.0, 0.0f);
        HaloMobEntity marine = arena.target("marine", 20.0, 30.0);
        helper.runAtTickTime(40, () -> brute.brain().stuck(marine));
        helper.runAtTickTime(50, () -> {
            helper.assertTrue(brute.isBerserk(), "he goes berserk: " + brute.brain().describe());
            brute.discard();
            marine.discard();
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ feet

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 400)
    public void everybodyRunsAsFastAsHisMotionsSay(GameTestHelper helper) {
        Arena arena = new Arena(helper, 12);
        for (int z = 20; z < 23; z++) {
            for (int x = 1; x < Arena.SIZE; x++) {
                arena.level.setBlock(arena.corner.offset(x, 1, z), Blocks.OBSIDIAN.defaultBlockState(), 2);
            }
        }
        String[] kinds = {"grunt", "jackal", "elite", "brute", "marine", "flood_combat_human", "hunter"};
        HaloMobEntity[] all = new HaloMobEntity[kinds.length];
        double[][] was = new double[kinds.length][];
        for (int i = 0; i < kinds.length; i++) {
            all[i] = arena.spawn(kinds[i], 3.0 + i * 5.0, 4.0, 0.0f);
            all[i].removeFreeWill();
        }
        for (int tick = 5; tick < 60; tick += 5) {
            helper.runAtTickTime(tick, () -> {
                for (HaloMobEntity m : all) {
                    if (m.getNavigation().isDone()) {
                        m.getNavigation().moveTo(m.getX(), m.getY(), m.getZ() + 30.0, 1.0);
                    }
                }
            });
        }
        helper.runAtTickTime(60, () -> {
            for (int i = 0; i < kinds.length; i++) {
                was[i] = new double[] {all[i].getZ()};
            }
        });
        helper.runAtTickTime(70, () -> {
            for (int i = 0; i < kinds.length; i++) {
                double speed = (all[i].getZ() - was[i][0]) * 2.0;
                float want = all[i].faction().runs();
                helper.assertTrue(Math.abs(speed - want) < want * 0.12, kinds[i] + " makes " + speed + " blocks a second, not " + want);
            }
        });
        helper.succeedWhen(() -> {
            for (int i = 0; i < kinds.length; i++) {
                helper.assertTrue(all[i].getZ() > arena.corner.getZ() + 24.0, kinds[i] + " gets over the step: " + (all[i].getZ() - arena.corner.getZ()));
            }
        });
    }

    // ------------------------------------------------------------------ all together

    /** Two squads and some cover: they move, use it, throw things, and it comes to an end. */
    @GameTest(structure = EMPTY, padding = 48, maxTicks = 3000)
    public void aSkirmishIsAlive(GameTestHelper helper) {
        Arena arena = new Arena(helper, 15);
        for (int[] c : new int[][] {{8, 14, 5, 2, 1}, {22, 12, 6, 3, 1}, {15, 20, 4, 2, 2}, {28, 21, 5, 2, 1}, {6, 26, 6, 3, 1}, {20, 28, 5, 2, 1}}) {
            arena.wall(c[0], c[1], c[2], c[3], c[4]);
        }
        List<HaloMobEntity> all = new ArrayList<>();
        String[] ours = {"marine", "marine", "marine_sgt", "odst", "marine"};
        String[] theirs = {"brute", "grunt", "grunt", "grunt", "jackal", "elite"};
        for (int i = 0; i < ours.length; i++) {
            all.add(arena.spawn(ours[i], 8.0 + i * 5.0, 36.0, 180.0f));
        }
        for (int i = 0; i < theirs.length; i++) {
            all.add(arena.spawn(theirs[i], 7.0 + i * 5.0, 4.0, 0.0f));
        }
        java.util.Map<String, Integer> did = new java.util.TreeMap<>();
        java.util.Map<String, Integer> acted = new java.util.TreeMap<>();
        java.util.Map<String, int[]> aim = new java.util.TreeMap<>();
        java.util.Map<String, java.util.Map<String, Integer>> each = new java.util.TreeMap<>();
        java.util.Map<String, Integer> hands = new java.util.TreeMap<>();
        java.util.Map<String, int[]> why = new java.util.TreeMap<>();
        @SuppressWarnings("unchecked")
        java.util.Map<HaloMobEntity, LivingEntity>[] before = new java.util.Map[] {new java.util.HashMap<>()};
        java.util.Map<Integer, String> names = new java.util.HashMap<>();
        all.forEach(m -> names.put(m.getId(), m.faction().id()));
        dev.halo3mc.arms.Shots.of(arena.level).listen(e -> {
            if (e instanceof dev.halo3mc.arms.ShotEvents.Fired f && names.containsKey(f.volley().owner())) {
                aim.computeIfAbsent(names.get(f.volley().owner()), k -> new int[3])[0]++;
            } else if (e instanceof dev.halo3mc.arms.ShotEvents.Met m && names.containsKey(m.owner())) {
                aim.computeIfAbsent(names.get(m.owner()), k -> new int[3])[m.entity() >= 0 ? 1 : 2]++;
            }
        });
        Vec3[] was = new Vec3[all.size()];
        double[] went = new double[all.size()];
        int[] lived = new int[all.size()];
        int[] moved = {0, 0};
        String[] last = new String[all.size()];
        helper.onEachTick(() -> {
            for (int i = 0; i < was.length; i++) {
                HaloMobEntity m = all.get(i);
                if (!m.isAlive()) {
                    continue;
                }
                lived[i]++;
                did.merge(m.brain().doing(), 1, Integer::sum);
                if (i >= ours.length) {
                    each.computeIfAbsent(m.faction().id(), k -> new java.util.TreeMap<>()).merge(m.brain().doing(), 1, Integer::sum);
                }
                if (m.brain().target != null && m.brain().doing().equals("fight")) {
                    int[] n = why.computeIfAbsent(m.faction().id(), k -> new int[8]);
                    n[0]++;
                    n[1] += m.brain().target.seen ? 1 : 0;
                    n[2] += m.busyHands() ? 1 : 0;
                    if (m.busyHands()) {
                        hands.merge(m.faction().id() + " " + m.stage().doing(), 1, Integer::sum);
                    }
                    n[3] += m.brain().fired ? 1 : 0;
                    n[4] += m.gun() != null && m.gun().bursting() ? 1 : 0;
                    n[5] += m.gun() != null && m.gun().reloading() ? 1 : 0;
                    n[6] += m.brain().target.living() != before[0].put(m, m.brain().target.living()) ? 1 : 0;
                    n[7] += m.brain().legs.to() != null ? 1 : 0;
                }
                String act = m.stage().doing();
                if (!act.isEmpty() && !act.equals(last[i])) {
                    acted.merge(act.substring(act.lastIndexOf(':', act.lastIndexOf(':')) + 1).startsWith("var") ? act.substring(act.indexOf(':', act.indexOf(':') + 1) + 1) : act.substring(act.lastIndexOf(':') + 1), 1, Integer::sum);
                }
                last[i] = act;
                if (was[i] != null) {
                    double step = m.position().distanceTo(was[i]);
                    went[i] += step;
                    moved[step > 0.05 ? 1 : 0]++;
                }
                was[i] = m.position();
            }
        });
        helper.succeedWhen(() -> {
            long a = all.subList(0, ours.length).stream().filter(LivingEntity::isAlive).count();
            long b = all.subList(ours.length, all.size()).stream().filter(LivingEntity::isAlive).count();
            helper.assertTrue(a == 0 || b == 0, "it goes on and on: " + a + " against " + b + " " + aim.entrySet().stream().map(x -> x.getKey() + java.util.Arrays.toString(x.getValue())).toList() + did + acted);
            helper.assertTrue(moved[1] * 100 / Math.max(1, moved[0] + moved[1]) >= 20, "they stand about: " + moved[0] + " to " + moved[1]);
            all.forEach(net.minecraft.world.entity.Entity::discard);
        });
    }

    // ------------------------------------------------------------------ guns

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 700)
    public void burstsComeAndGoAsTheFilesSay(GameTestHelper helper) {
        Arena arena = new Arena(helper, 13);
        HaloMobEntity marine = arena.spawn("marine", 20.0, 10.0, 0.0f);
        HaloMobEntity stand = arena.dummy("brute", 20.0, 22.0);
        net.minecraft.world.phys.Vec3 place = stand.position();
        ShotWatch watch = ShotWatch.in(arena.level);
        java.util.Map<String, Integer> did = new java.util.TreeMap<>();
        helper.onEachTick(() -> {
            keep(marine, stand);
            stand.setPos(place); // no grenade throws it out of his sight
            did.merge(marine.brain().doing() + (marine.busyHands() ? " " + marine.stage().doing() : "") + (marine.gun().reloading() ? " reloading" : ""), 1, Integer::sum);
        });
        helper.runAtTickTime(600, () -> {
            List<Long> at = watch.by(marine).stream().map(ShotWatch.Shot::tick).toList();
            watch.close();
            helper.assertTrue(at.size() > 40, "thirty seconds of fire are more than " + at.size() + " rounds: " + did);
            int breaks = 0;
            for (int i = 1; i < at.size(); i++) {
                breaks += at.get(i) - at.get(i - 1) >= 16 ? 1 : 0;
            }
            helper.assertTrue(breaks >= 4, "he pauses between bursts, not only " + breaks + " times");
            stand.discard();
            helper.succeed();
        });
    }
}
