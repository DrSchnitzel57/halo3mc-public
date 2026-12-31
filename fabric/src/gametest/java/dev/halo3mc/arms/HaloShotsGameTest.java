package dev.halo3mc.arms;

import dev.halo3mc.HaloComponents.WeaponState;
import dev.halo3mc.HaloComponents;
import dev.halo3mc.arms.Arms.Round;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.combat.HaloEquipment;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** What shots, grenades and blasts do in a running world. The numbers are the ones in the player's own Halo files. */
public class HaloShotsGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";
    private static final Vec3 EAST = new Vec3(1.0, 0.0, 0.0);

    // ------------------------------------------------------------------ means

    private static Weapon gun(String id) {
        Weapon w = Guns.of(new ItemStack(HaloWeapons.get(id)));
        if (w == null || w.barrels.isEmpty()) {
            throw new IllegalStateException("no " + id + " in the armoury: run the converter first");
        }
        return w;
    }

    private static void floor(GameTestHelper helper, int y) {
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 9; z++) {
                helper.setBlock(x, y, z, Blocks.OBSIDIAN);
            }
        }
    }

    private static void wall(GameTestHelper helper, int x) {
        for (int y = 1; y < 8; y++) {
            for (int z = 0; z < 9; z++) {
                helper.setBlock(x, y, z, Blocks.OBSIDIAN);
            }
        }
    }

    private static HaloMobEntity dummy(GameTestHelper helper, String kind, double x, double y, double z) {
        HaloMobEntity m = helper.spawnWithNoFreeWill(HaloEntities.mob(kind), new Vec3(x, y, z));
        m.setNoGravity(true);
        m.setNoAi(true);
        return m;
    }

    private static Player shooter(GameTestHelper helper, double x, double y, double z) {
        Player p = helper.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(helper.absoluteVec(new Vec3(x, y, z)));
        return p;
    }

    /** One shot straight at a point, as a perfectly still gun would fire it. */
    private static Volley shoot(GameTestHelper helper, Entity who, String id, Vec3 from, Vec3 to) {
        return Shots.of(helper.getLevel()).fire(who, null, gun(id), 0, 0, from, to.subtract(from), 0.0f, 0.0f, null);
    }

    private static float hurtBy(LivingEntity e, float healthBefore, float shieldBefore) {
        float shield = e instanceof HaloMobEntity m ? m.shieldFraction() : 0.0f;
        return healthBefore - e.getHealth() + Math.max(0.0f, shieldBefore - shield);
    }

    private static Vec3 body(Entity e) {
        return e.position().add(0.0, e.getBbHeight() * 0.55, 0.0);
    }

    /** The middle of what a level line along x finds of some part of him. */
    private static Vec3 part(HaloMobEntity e, java.util.function.Predicate<Flight.Contact> which) {
        List<Vec3> found = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.TreeSet<>();
        for (double y = e.getBbHeight() * 1.25; y > 0.0; y -= 0.04) {
            for (double z = -1.2; z <= 1.2; z += 0.04) {
                Vec3 from = e.position().add(-4.0, y, z);
                Flight.Contact c = Bodies.meet(e, from, from.add(8.0, 0.0, 0.0), 0.0f);
                if (c != null) {
                    seen.add(c.skin() + "/" + c.region() + "/" + c.material());
                    if (which.test(c)) {
                        found.add(c.at());
                    }
                }
            }
        }
        if (found.isEmpty()) {
            throw new IllegalStateException("no such part of him, only " + seen);
        }
        Vec3 sum = found.stream().reduce(Vec3.ZERO, Vec3::add).scale(1.0 / found.size());
        return found.stream().min(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(sum))).orElseThrow();
    }

    private static Vec3 head(HaloMobEntity e) {
        return part(e, c -> {
            Arms.Section s = Bodies.of(e).section(Bodies.skin(e, c.skin()).section());
            return s != null && s.headshots();
        });
    }

    // ------------------------------------------------------------------ hits

    @GameTest(structure = EMPTY)
    public void aBareHeadEndsItButOnlyForGunsMadeForIt(GameTestHelper helper) {
        Player player = shooter(helper, 1, 4, 4);
        HaloMobEntity[] elite = {dummy(helper, "elite", 7, 3, 1.5), dummy(helper, "elite", 7, 3, 6)};
        String[] guns = {"assault_rifle", "battle_rifle"};
        for (int i = 0; i < 2; i++) {
            elite[i].drainShield();
            Vec3 head = head(elite[i]);
            shoot(helper, player, guns[i], head.subtract(3.0, 0.0, 0.0), head);
        }
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(elite[0].isAlive() && elite[0].getHealth() < elite[0].getMaxHealth(), "a rifle round only hurts there: "
                    + elite[0].getHealth());
            helper.assertTrue(!elite[1].isAlive(), "a battle rifle round ends it");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY)
    public void aShieldTakesTheHeadShot(GameTestHelper helper) {
        Player player = shooter(helper, 1, 4, 4);
        HaloMobEntity elite = dummy(helper, "elite", 7, 3, 4);
        float shield = elite.shieldFraction();
        Vec3 head = head(elite);
        shoot(helper, player, "battle_rifle", head.subtract(3.0, 0.0, 0.0), head);
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(shield > 0.0f && elite.shieldFraction() < shield && elite.getHealth() == elite.getMaxHealth(),
                    "while the shield is up it takes the round: " + shield + " to " + elite.shieldFraction() + ", health " + elite.getHealth());
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, padding = 24, maxTicks = 100)
    public void everyGunHurtsWhatItIsFiredAt(GameTestHelper helper) {
        Player player = shooter(helper, 0.5, 3, 4);
        List<String> guns = HaloWeapons.allWeaponIds().stream().filter(id -> {
            Weapon w = Guns.of(new ItemStack(HaloWeapons.get(id)));
            return w != null && !w.barrels.isEmpty() && !w.held.equals("hammer") && !w.blade();
        }).toList();
        helper.assertTrue(guns.size() >= 18, "nearly all of them shoot: " + guns);
        fireNext(helper, player, guns, 0);
    }

    private static void fireNext(GameTestHelper helper, Player player, List<String> guns, int at) {
        if (at >= guns.size()) {
            helper.succeed();
            return;
        }
        String id = guns.get(at);
        HaloMobEntity brute = dummy(helper, "brute", 6, 3, 4);
        float before = brute.getHealth() + brute.shieldFraction();
        Vec3 aim = body(brute);
        Weapon w = gun(id);
        // The barrel that does the harm: a charge or a laser's painter may come first.
        for (int b = 0; b < w.barrels.size(); b++) {
            Shots.of(helper.getLevel()).fire(player, null, w, b, 0, aim.subtract(4.0, 0.0, 0.0), EAST, 0.0f, 0.0f, brute);
        }
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(!brute.isAlive() || brute.getHealth() + brute.shieldFraction() < before, id + " did nothing to a brute");
            brute.discard();
            fireNext(helper, player, guns, at + 1);
        });
    }

    /** What shots strike turns with the body and not with the head. */
    @GameTest(structure = EMPTY)
    public void whatShotsStrikeTurnsWithHisBody(GameTestHelper helper) {
        HaloMobEntity jackal = dummy(helper, "jackal", 5, 3, 4);
        java.util.function.Function<Float, Vec3> shield = yaw -> {
            jackal.setYRot(yaw);
            jackal.yBodyRot = jackal.yBodyRotO = yaw;
            jackal.yHeadRot = jackal.yHeadRotO = yaw + 60.0f;
            return part(jackal, c -> c.skin().startsWith("shield")).subtract(jackal.position());
        };
        Vec3 one = shield.apply(-90.0f); // towards where the line comes to an end
        Vec3 other = shield.apply(90.0f);
        helper.assertTrue(one.x > 0.1 && other.x < -0.1, "his shield arm is ahead of him either way: " + one + " and " + other);
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void aJackalsShieldTakesWhatStrikesIt(GameTestHelper helper) {
        Player player = shooter(helper, 1, 4, 4);
        HaloMobEntity jackal = dummy(helper, "jackal", 7, 3, 4);
        Vec3 flesh = part(jackal, c -> c.skin().equals("armored") || c.skin().equals("unarmored"));
        shoot(helper, player, "assault_rifle", flesh.subtract(2.0, 0.0, 0.0), flesh);
        helper.runAfterDelay(3, () -> {
            float hurt = jackal.getHealth();
            helper.assertTrue(hurt < jackal.getMaxHealth(), "a round into him hurts");
            Vec3 shield = part(jackal, c -> c.skin().startsWith("shield"));
            for (int i = 0; i < 3; i++) {
                shoot(helper, player, "assault_rifle", shield.subtract(2.0, 0.0, 0.0), shield);
            }
            helper.runAfterDelay(3, () -> {
                helper.assertTrue(jackal.getHealth() == hurt, "once hit he raises his shield, and rounds into that do not");
                helper.succeed();
            });
        });
    }

    @GameTest(structure = EMPTY)
    public void aNearerWallSavesWhoStandsBehindIt(GameTestHelper helper) {
        Player player = shooter(helper, 1, 3, 4);
        wall(helper, 4);
        HaloMobEntity grunt = dummy(helper, "grunt", 6, 3, 4);
        Vec3 at = body(grunt);
        for (int i = 0; i < 10; i++) {
            shoot(helper, player, "assault_rifle", at.subtract(4.0, 0.0, 0.0), at);
        }
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(grunt.getHealth() == grunt.getMaxHealth(), "nothing passes obsidian");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY)
    public void bulletsEndWhereTheirFileSaysTheyDo(GameTestHelper helper) {
        // Too far for a real lane, so the space here is made up; the flight is the game's own.
        Round round = Arms.get().rounds.get(gun("shotgun").barrels.getFirst().round);
        double[] gone = {0.0};
        Flight f = new Flight(round, 5, Vec3.ZERO, EAST);
        f.rush(new Flight.Space() {
            @Override
            public Flight.Contact meet(Flight flight, Vec3 from, Vec3 to) {
                gone[0] = Math.max(gone[0], to.x);
                return null;
            }

            @Override
            public boolean wet(Vec3 at) {
                return false;
            }
        }, Shots.of(helper.getLevel()));
        helper.assertTrue(f.over && Math.abs(gone[0] - round.reach) < 0.5, "a pellet goes " + round.reach + " blocks, not " + gone[0]);
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void plasmaTakesItsTimeAndArrives(GameTestHelper helper) {
        Player player = shooter(helper, 1, 3, 4);
        HaloMobEntity grunt = dummy(helper, "grunt", 7, 3, 4);
        Vec3 at = body(grunt);
        shoot(helper, player, "plasma_rifle", at.subtract(5.5, 0.0, 0.0), at);
        helper.assertTrue(grunt.getHealth() == grunt.getMaxHealth(), "a bolt has to fly there first");
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(!grunt.isAlive() || grunt.getHealth() < grunt.getMaxHealth(), "and then it hurts");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 60)
    public void needlesTurnAfterWhomTheyWereFiredAt(GameTestHelper helper) {
        Player player = shooter(helper, -8, 30, 1);
        HaloMobEntity brute = dummy(helper, "brute", 6, 30, 4);
        Vec3 from = body(brute).add(-14.0, 0.0, -2.5);
        Vec3 past = body(brute).add(0.0, 0.0, -2.5);
        ShotWatch watch = ShotWatch.in(helper.getLevel());
        Shots.of(helper.getLevel()).fire(player, null, gun("needler"), 0, 0, from, past.subtract(from), 0.0f, 0.0f, brute);
        Shots.of(helper.getLevel()).fire(player, null, gun("needler"), 0, 0, from, past.subtract(from), 0.0f, 0.0f, null);
        helper.runAfterDelay(30, () -> {
            long struck = watch.met.stream().filter(m -> m.owner() == player.getId() && m.entity() == brute.getId()).count();
            watch.close();
            helper.assertTrue(struck >= 1, "the needle that knows whom it is for must reach him; met " + watch.met.stream().filter(m -> m.owner() == player.getId()).toList());
            helper.assertTrue(struck == 1, "the one that does not must fly past");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, padding = 24, maxTicks = 100)
    public void enoughNeedlesInOneBodyGoUpTogether(GameTestHelper helper) {
        Player player = shooter(helper, 0.5, 3, 4);
        HaloMobEntity hunter = dummy(helper, "brute", 6, 3, 4);
        hunter.drainShield();
        hunter.setHealth(hunter.getMaxHealth());
        Round needle = Arms.get().rounds.get(gun("needler").barrels.getFirst().round);
        helper.assertTrue(needle.combines > 2, "needles combine");
        Vec3 at = body(hunter);
        ShotWatch watch = ShotWatch.in(helper.getLevel());
        for (int i = 0; i < needle.combines; i++) {
            shoot(helper, player, "needler", at.subtract(4.0, 0.0, 0.0), at.add(0.0, i * 0.03, 0.0));
        }
        helper.runAfterDelay(40, () -> {
            boolean together = watch.bursts.stream().anyMatch(b -> b.owner() == player.getId() && b.combined());
            watch.close();
            helper.assertTrue(together, needle.combines + " needles in a body must combine");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ grenades and blasts

    @GameTest(structure = EMPTY, padding = 24, maxTicks = 120)
    public void aFragBouncesAndGoesOffWhenItsFuseIsDone(GameTestHelper helper) {
        floor(helper, 1);
        Player player = shooter(helper, 1, 2, 4);
        Round frag = Grenades.round("frag_grenade");
        ShotWatch watch = ShotWatch.in(helper.getLevel());
        long start = helper.getLevel().getGameTime();
        Shots.of(helper.getLevel()).launch(player, frag, helper.absoluteVec(new Vec3(4, 4.0, 4)), new Vec3(0.15, -0.2, 0.0), 4.0);
        long[] burst = {-1};
        helper.onEachTick(() -> {
            if (burst[0] < 0 && watch.bursts.stream().anyMatch(b -> b.round() == frag && b.owner() == player.getId())) {
                burst[0] = helper.getLevel().getGameTime() - start;
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(burst[0] >= 0, "it must go off");
            long bounces = watch.met.stream().filter(m -> m.owner() == player.getId()).count();
            helper.assertTrue(bounces >= 2, "it must bounce first, not " + bounces + " times");
            float fuse = Math.max(frag.timerHigh, frag.timerLow);
            helper.assertTrue(burst[0] >= frag.timerLow * 20 - 2 && burst[0] <= fuse * 20 + 40,
                    "a fuse of " + frag.timerLow + " to " + fuse + " s does not end after " + burst[0] + " ticks");
            watch.close();
        });
    }

    @GameTest(structure = EMPTY, padding = 24, maxTicks = 160)
    public void plasmaGrenadesStickAndGoAlong(GameTestHelper helper) {
        Player player = shooter(helper, 1, 3, 4);
        HaloMobEntity brute = dummy(helper, "brute", 5, 3, 4);
        Vec3 at = body(brute);
        Round plasma = Grenades.round("plasma_grenade");
        Shots shots = Shots.of(helper.getLevel());
        shots.launch(player, plasma, at.subtract(2.5, 0.0, 0.0), EAST, 20.0);
        helper.runAfterDelay(6, () -> {
            Flight f = shots.going().stream().filter(g -> g.owner == player && g.round == plasma).findFirst().orElse(null);
            helper.assertTrue(f != null && f.stuck == brute, "it must stick to him");
            Vec3 before = f.at;
            brute.setPos(brute.position().add(0.0, 0.0, 2.0));
            helper.runAfterDelay(2, () -> {
                helper.assertTrue(Math.abs(f.at.z - before.z - 2.0) < 0.35, "and go where he goes: " + before + " to " + f.at);
                float health = brute.getHealth() + brute.shieldFraction();
                helper.runAfterDelay(100, () -> {
                    helper.assertTrue(f.over, "then go off");
                    helper.assertTrue(!brute.isAlive() || brute.getHealth() + brute.shieldFraction() < health, "and hurt him");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(structure = EMPTY, padding = 24, maxTicks = 60)
    public void fireBreaksOnTheFirstThingItMeets(GameTestHelper helper) {
        floor(helper, 1);
        wall(helper, 7);
        Player player = shooter(helper, 1, 3, 4);
        Round fire = Grenades.round("firebomb_grenade");
        ShotWatch watch = ShotWatch.in(helper.getLevel());
        Shots.of(helper.getLevel()).launch(player, fire, helper.absoluteVec(new Vec3(3, 4, 4)), EAST, 20.0);
        helper.runAfterDelay(10, () -> {
            var burst = watch.bursts.stream().filter(b -> b.owner() == player.getId()).findFirst().orElse(null);
            watch.close();
            double wall = helper.absoluteVec(new Vec3(7, 0, 0)).x;
            helper.assertTrue(burst != null && Math.abs(burst.at().x - wall) < 1.2, "it breaks at the wall, not " + (burst == null ? "at all" : burst.at().x - wall + " from it"));
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, padding = 24, maxTicks = 60)
    public void rocketsReachAroundWhatTheyHitButNotThroughWalls(GameTestHelper helper) {
        floor(helper, 1);
        wall(helper, 5);
        Player player = shooter(helper, 0.5, 2, 1);
        HaloMobEntity near = dummy(helper, "brute", 3.6, 2, 5.5);
        HaloMobEntity behind = dummy(helper, "brute", 7, 2, 4);
        float nearBefore = near.getHealth() + near.shieldFraction();
        float behindBefore = behind.getHealth() + behind.shieldFraction();
        Vec3 from = helper.absoluteVec(new Vec3(2, 3.2, 3));
        shoot(helper, player, "rocket_launcher", from, helper.absoluteVec(new Vec3(5, 3.2, 3.6)));
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(!near.isAlive() || near.getHealth() + near.shieldFraction() < nearBefore, "the blast must reach who stands beside it");
            helper.assertTrue(behind.isAlive() && behind.getHealth() + behind.shieldFraction() == behindBefore, "and not who has a wall between");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ bubble shields

    @GameTest(structure = EMPTY, padding = 24, maxTicks = 100)
    public void nothingPassesABubbleShield(GameTestHelper helper) {
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 12; z++) {
                helper.setBlock(x, 3, z, net.minecraft.world.level.block.Blocks.STONE);
            }
        }
        Player owner = shooter(helper, 5, 4, 4);
        owner.setYRot(0);
        owner.setXRot(0);
        var bubble = dev.halo3mc.combat.HaloGear.toss(helper.getLevel(), owner, "bubble_shield");
        helper.runAfterDelay(40, () -> shootAtBubble(helper, bubble));
    }

    private void shootAtBubble(GameTestHelper helper, dev.halo3mc.combat.HaloGear bubble) {
        helper.assertTrue(bubble.down(), "it has landed");
        Vec3 centre = bubble.position().add(0.0, 1.2, 0.0);
        Vec3 near = centre.subtract(helper.absoluteVec(Vec3.ZERO));
        HaloMobEntity inside = dummy(helper, "grunt", near.x, 4, near.z);
        Player player = shooter(helper, near.x - 10.0, 4, near.z);
        ShotWatch watch = ShotWatch.in(helper.getLevel());
        Vec3 from = centre.subtract(9.0, 0.0, 0.0);
        shoot(helper, player, "assault_rifle", from, centre);
        shoot(helper, player, "plasma_rifle", from, centre);
        shoot(helper, player, "rocket_launcher", from, centre);
        Shots.of(helper.getLevel()).launch(player, Grenades.round("spike_grenade"), from, EAST, 30.0);
        helper.runAfterDelay(25, () -> {
            List<Vec3> at = new java.util.ArrayList<>();
            watch.met.stream().filter(m -> m.owner() == player.getId()).forEach(m -> at.add(m.at()));
            watch.bursts.stream().filter(b -> b.owner() == player.getId()).forEach(b -> at.add(b.at()));
            watch.close();
            bubble.discard();
            helper.assertTrue(at.size() >= 4, "everything must have met something: " + at);
            for (Vec3 p : at) {
                helper.assertTrue(p.x < centre.x - 2.5, "nothing gets further than the shield, and " + p + " is inside " + centre);
            }
            helper.assertTrue(!(inside.getLastDamageSource() instanceof dev.halo3mc.arms.Blow), "and whoever is inside is safe");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ what others notice

    @GameTest(structure = EMPTY, maxTicks = 80)
    public void firingShowsSomeOfWhoeverIsCamouflaged(GameTestHelper helper) {
        Player player = shooter(helper, 2, 3, 2);
        ServerLevel level = helper.getLevel();
        helper.assertTrue(HaloEquipment.use(level, player, "active_camo"), "it must work");
        MobEffectInstance cloak = player.getEffect(MobEffects.INVISIBILITY);
        helper.assertTrue(cloak != null && cloak.getDuration() == 200, "for the 10 seconds its tag gives, not " + cloak);
        helper.assertTrue(HaloEquipment.isCloaked(player, level.getGameTime()) && HaloEquipment.shown(player, level.getGameTime()) == 0.0f, "and be known of");
        shoot(helper, player, "assault_rifle", player.getEyePosition(), player.getEyePosition().add(1.0, 0.0, 0.0));
        float shown = HaloEquipment.shown(player, level.getGameTime());
        helper.assertTrue(Math.abs(shown - Arms.get().weapon("assault_rifle").shows) < 0.01f, "a round shows as much as its gun's file says: " + shown);
        shoot(helper, player, "shotgun", player.getEyePosition(), player.getEyePosition().add(1.0, 0.0, 0.0));
        helper.assertTrue(HaloEquipment.shown(player, level.getGameTime()) == 1.0f, "a shotgun all of him");
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(HaloEquipment.isCloaked(player, level.getGameTime()) && HaloEquipment.shown(player, level.getGameTime()) == 0.0f, "and it heals");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ guns on machines

    @GameTest(structure = EMPTY)
    public void theWarthogsGunSpinsUpToItsOwnRate(GameTestHelper helper) {
        HaloMobEntity gunner = dummy(helper, "marine", 2, 3, 4);
        Mounted gun = Mounted.on("warthog", 0, 0, helper.getLevel().getRandom());
        helper.assertTrue(gun != null, "a Warthog carries one");
        Arms.Barrel barrel = gun.gun.def.barrels.getFirst();
        int first = 0;
        int last = 0;
        for (int t = 0; t < 100; t++) {
            int shots = gun.tick(helper.getLevel(), gunner, null, true, Mounted.Aim.fixed(gunner.getEyePosition(), new Vec3(0.0, 1.0, 0.0)), null);
            first += t < 10 ? shots : 0;
            last += t >= 80 ? shots : 0;
        }
        helper.assertTrue(Math.abs(last - barrel.rateHigh) <= 2.0f, "at full speed it fires " + barrel.rateHigh + " a second, not " + last);
        helper.assertTrue(first < last / 2.0f || barrel.spinUp <= 0.0f, "but not at once: " + first + " in its first half second");
        int idle = 0;
        for (int t = 0; t < 20; t++) {
            idle += gun.tick(helper.getLevel(), gunner, null, false, Mounted.Aim.fixed(gunner.getEyePosition(), new Vec3(0.0, 1.0, 0.0)), null);
        }
        helper.assertTrue(idle == 0, "let go of, it stops");
        helper.succeed();
    }

    @GameTest(structure = EMPTY, padding = 12)
    public void missilesLockOnToWhatTheFilesSayTheyCan(GameTestHelper helper) {
        Player player = shooter(helper, 1, 2, 1);
        Arms.Weapon pod = Arms.get().weapon("missile_pod"), pistol = Arms.get().weapon("plasma_pistol");
        HaloMobEntity brute = dummy(helper, "brute", 1, 2, 5);
        helper.assertTrue(Locks.on(player, pod, player.getEyePosition(), to(player, brute)) == null, "a missile pod does not lock on to a Brute");
        var ghost = helper.spawn(HaloEntities.vehicles().get("ghost"), new Vec3(4, 2, 6));
        var hog = helper.spawn(HaloEntities.vehicles().get("warthog"), new Vec3(6, 2, 2));
        helper.assertTrue(locked(player, pod, ghost) && locked(player, pistol, ghost), "but to a Ghost, and a plasma pistol does too");
        helper.assertTrue(locked(player, pod, hog) && !locked(player, pistol, hog), "a plasma bolt does not chase a Warthog");
        helper.assertTrue(!locked(player, Arms.get().weapon("rocket_launcher"), ghost), "and a rocket goes straight");
        HaloMobEntity marine = dummy(helper, "marine", 4, 2, 6);
        marine.startRiding(ghost, true, false);
        helper.assertTrue(marine.getVehicle() != ghost || !locked(player, pod, ghost), "nobody locks on to a machine with a marine in it");
        brute.discard();
        marine.discard();
        ghost.discard();
        hog.discard();
        helper.succeed();
    }

    private static Vec3 to(Player from, net.minecraft.world.entity.Entity at) {
        return at.position().add(0.0, Bodies.middle(at), 0.0).subtract(from.getEyePosition()).normalize();
    }

    private static boolean locked(Player player, Arms.Weapon gun, net.minecraft.world.entity.Entity on) {
        return Locks.on(player, gun, player.getEyePosition(), to(player, on)) == on;
    }

    // ------------------------------------------------------------------ guns in players' hands

    private static ServerPlayer armed(GameTestHelper helper, String id, int loaded, int spare, GameType mode) {
        ServerPlayer p = (ServerPlayer) helper.makeMockServerPlayer(mode);
        p.getAbilities().instabuild = mode == GameType.CREATIVE;
        p.setPos(helper.absoluteVec(new Vec3(2, 3, 4)));
        ItemStack stack = new ItemStack(HaloWeapons.get(id));
        stack.set(HaloComponents.WEAPON_STATE, new WeaponState(loaded, spare, 0.0f, 0));
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        Guns.tick(p);
        return p;
    }

    private static Volley pull(ServerPlayer p, int number) {
        Weapon w = Guns.of(p.getMainHandItem());
        Volley v = new Volley(w, 0, Arms.get().rounds.get(w.barrels.getFirst().round), p.getId(), number, 0, p.getEyePosition(),
                new Vec3(0.0, 1.0, 0.0), 0.0f, 0.0f, number, 1.0f, -1, 0.0f);
        Guns.receive(p, HandMessage.fire(false, v, new Claims(List.of()), 0.0f));
        return v;
    }

    @GameTest(structure = EMPTY)
    public void everyShotCostsARoundAndNobodyFiresFasterThanHisGun(GameTestHelper helper) {
        ServerPlayer p = armed(helper, "assault_rifle", 32, 60, GameType.SURVIVAL);
        for (int i = 1; i <= 200; i++) {
            pull(p, i);
        }
        int left = Guns.state(p.getMainHandItem()).ammo();
        helper.assertTrue(left < 32, "firing costs rounds");
        helper.assertTrue(left >= 22, "two hundred shots at once are not a rifle's: " + (32 - left) + " were let through");
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void anEmptyGunFiresNothing(GameTestHelper helper) {
        ServerPlayer p = armed(helper, "battle_rifle", 0, 0, GameType.SURVIVAL);
        ShotWatch watch = ShotWatch.in(helper.getLevel());
        pull(p, 1);
        helper.runAfterDelay(2, () -> {
            boolean none = watch.by(p).isEmpty();
            watch.close();
            helper.assertTrue(none, "without rounds nothing leaves");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY)
    public void inCreativeThereIsAlwaysAnotherMagazine(GameTestHelper helper) {
        ServerPlayer p = armed(helper, "sniper_rifle", 4, 0, GameType.CREATIVE);
        pull(p, 1);
        helper.assertTrue(Guns.state(p.getMainHandItem()).ammo() == 3, "the magazine empties as ever");
        helper.assertTrue(Guns.startReload(p, false), "but there is always another");
        for (int t = 0; t < 200 && Guns.state(p.getMainHandItem()).reloadTicks() > 0; t++) {
            Guns.tick(p);
        }
        helper.assertTrue(Guns.state(p.getMainHandItem()).ammo() == 4 && Guns.state(p.getMainHandItem()).reserve() == 0, "a full one");
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void nobodyFiresAGunHeDoesNotHoldOrFromSomewhereElse(GameTestHelper helper) {
        ServerPlayer p = armed(helper, "assault_rifle", 32, 0, GameType.SURVIVAL);
        Weapon rockets = gun("rocket_launcher");
        Round rocket = Arms.get().rounds.get(rockets.barrels.getFirst().round);
        Guns.receive(p, HandMessage.fire(false, new Volley(rockets, 0, rocket, p.getId(), 1, 0, p.getEyePosition(), EAST, 0.0f, 0.0f, 1, 1.0f,
                -1, 0.0f), new Claims(List.of()), 0.0f));
        Weapon own = Guns.of(p.getMainHandItem());
        Guns.receive(p, HandMessage.fire(false, new Volley(own, 0, Arms.get().rounds.get(own.barrels.getFirst().round), p.getId(), 2, 0,
                p.getEyePosition().add(30.0, 0.0, 0.0), EAST, 0.0f, 0.0f, 1, 1.0f, -1, 0.0f), new Claims(List.of()), 0.0f));
        helper.assertTrue(Guns.state(p.getMainHandItem()).ammo() == 32 && Shots.of(helper.getLevel()).going().stream().noneMatch(f -> f.owner == p),
                "neither may count");
        helper.succeed();
    }

    /** Over a slow line he sees somebody where he was; that counts, and what nobody ever saw does not. */
    @GameTest(structure = EMPTY, maxTicks = 60)
    public void aSlowLineStillHitsWhoRuns(GameTestHelper helper) {
        HaloMobEntity runner = dummy(helper, "brute", 6.5, 2.0, 1.5);
        Vec3 start = runner.position(), middle = new Vec3(0.0, runner.getBbHeight() * 0.55, 0.0);
        ServerPlayer near = armed(helper, "battle_rifle", 36, 0, GameType.SURVIVAL), wrong = armed(helper, "battle_rifle", 36, 0, GameType.SURVIVAL);
        near.setPos(helper.absoluteVec(new Vec3(0.5, 2.0, 1.5)));
        wrong.setPos(near.position());
        for (int t = 1; t <= 14; t++) {
            int gone = t;
            helper.runAfterDelay(t, () -> runner.setPos(start.add(0.0, 0.0, gone * 0.4)));
        }
        helper.runAfterDelay(16, () -> {
            float health = runner.getHealth(), shield = runner.shieldFraction();
            Vec3 seen = start.add(middle).add(0.0, 0.0, 0.4 * 2.0); // fourteen ticks ago
            claims(wrong, runner, seen.add(0.0, 0.0, -9.0), runner.position().add(middle));
            helper.assertTrue(hurtBy(runner, health, shield) <= 0.0f, "nine blocks from wherever he was is no hit");
            claims(near, runner, seen, runner.position().add(middle));
            helper.assertTrue(hurtBy(runner, health, shield) > 0.0f, "he was there when it was fired, " + runner.position().distanceTo(start) + " blocks ago");
            helper.succeed();
        });
    }

    /** He fires at a point, and says it met somebody at a spot of him. */
    private static void claims(ServerPlayer p, HaloMobEntity whom, Vec3 at, Vec3 spot) {
        Weapon own = Guns.of(p.getMainHandItem());
        Volley v = new Volley(own, 0, Arms.get().rounds.get(own.barrels.getFirst().round), p.getId(), 1, 0, p.getEyePosition(),
                at.subtract(p.getEyePosition()).normalize(), 0.0f, 0.0f, 1, 1.0f, -1, 0.0f);
        Guns.receive(p, HandMessage.fire(false, v, new Claims(List.of(new Claims.Claim(0, whom.getId(), Bodies.hold(whom, spot), new Vec3(-1.0, 0.0, 0.0), "", "", ""))), 0.0f));
    }

    @GameTest(structure = EMPTY)
    public void aReloadPutsTheRoundsInWhenTheHandsDo(GameTestHelper helper) {
        ServerPlayer p = armed(helper, "assault_rifle", 5, 40, GameType.SURVIVAL);
        Weapon w = Guns.of(p.getMainHandItem());
        helper.assertTrue(Guns.startReload(p, false), "there is something to reload");
        helper.assertTrue(!Guns.startReload(p, false), "but not twice");
        int in = -1;
        int done = -1;
        for (int t = 1; t < 200 && done < 0; t++) {
            Guns.tick(p);
            WeaponState s = Guns.state(p.getMainHandItem());
            if (in < 0 && s.ammo() > 5) {
                in = t;
            }
            if (s.reloadTicks() == 0) {
                done = t;
            }
        }
        WeaponState after = Guns.state(p.getMainHandItem());
        helper.assertTrue(after.ammo() == 32 && after.reserve() == 40 - 27, "a full magazine and what is left: " + after);
        helper.assertTrue(Math.abs(in - Moves.roundsIn(w, false, false) * 20.0f) <= 2, "the rounds count from tick " + in + ", when the magazine clicks in");
        helper.assertTrue(Math.abs(done - Moves.reloadSeconds(w, false, false) * 20.0f) <= 2 && done >= in, "it is over at tick " + done);
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void shellsGoInOneByOneAndAShotBreaksItOff(GameTestHelper helper) {
        ServerPlayer p = armed(helper, "shotgun", 1, 20, GameType.SURVIVAL);
        helper.assertTrue(Guns.startReload(p, false), "there is something to reload");
        int before = 1;
        for (int t = 0; t < 400 && Guns.state(p.getMainHandItem()).ammo() < 4; t++) {
            Guns.tick(p);
            int now = Guns.state(p.getMainHandItem()).ammo();
            helper.assertTrue(now - before <= 1, "one at a time");
            before = now;
        }
        helper.assertTrue(before == 4, "it goes on by itself");
        pull(p, 1);
        WeaponState s = Guns.state(p.getMainHandItem());
        helper.assertTrue(s.ammo() == 3 && s.reloadTicks() == 0, "a shot ends it at once: " + s);
        for (int t = 0; t < 60; t++) {
            Guns.tick(p);
        }
        helper.assertTrue(Guns.state(p.getMainHandItem()).ammo() == 3, "and it does not start again by itself");
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void aSwordLosesPowerWithEveryBodyAndNotWithEmptyAir(GameTestHelper helper) {
        ServerPlayer p = armed(helper, "energy_sword", 0, 0, GameType.SURVIVAL);
        HaloMobEntity grunt = dummy(helper, "grunt", 3.2, 3, 4);
        Vec3 way = body(grunt).subtract(p.getEyePosition()).normalize();
        Guns.receive(p, HandMessage.strike(HandMessage.What.LUNGE, 0, -1, "", p.getEyePosition(), way));
        helper.assertTrue(Guns.state(p.getMainHandItem()).battery() == 1.0f, "air costs nothing");
        helper.runAfterDelay(10, () -> {
            Guns.receive(p, HandMessage.strike(HandMessage.What.LUNGE, 0, grunt.getId(), "", body(grunt), way));
            helper.assertTrue(!grunt.isAlive(), "a lunge ends a grunt");
            helper.assertTrue(Math.abs(Guns.state(p.getMainHandItem()).battery() - 0.9f) < 0.001f, "and costs a tenth");
            helper.succeed();
        });
    }

    /** How many blows somebody of a rank takes. */
    private static void count(GameTestHelper helper, ServerPlayer p, HaloMobEntity who, HandMessage.What what, int blows, java.util.function.IntConsumer then) {
        Vec3 way = body(who).subtract(p.getEyePosition()).normalize();
        Vec3 at = who.getBoundingBox().inflate(-0.25).clip(p.getEyePosition(), body(who)).orElse(body(who));
        Guns.receive(p, HandMessage.strike(what, 0, who.getId(), "", at, way));
        if (!who.isAlive() || blows > 8) {
            who.discard();
            then.accept(blows + 1);
        } else {
            helper.runAfterDelay(12, () -> count(helper, p, who, what, blows + 1, then));
        }
    }

    @GameTest(structure = EMPTY, maxTicks = 800)
    public void aHammerAndASwordAreTheEndOfABrute(GameTestHelper helper) {
        String[] ranks = {"brute", "brute_major", "brute_ultra", "brute_captain", "brute_captain_major", "brute_chieftain"};
        java.util.ArrayDeque<Runnable> next = new java.util.ArrayDeque<>();
        for (String gun : new String[] {"gravity_hammer", "energy_sword"}) {
            for (HandMessage.What what : new HandMessage.What[] {HandMessage.What.LUNGE, HandMessage.What.STRIKE}) {
                for (String rank : ranks) {
                    next.add(() -> {
                        ServerPlayer p = armed(helper, gun, 0, 0, GameType.SURVIVAL);
                        HaloMobEntity who = dummy(helper, rank, 3.4, 3, 4);
                        helper.runAfterDelay(1, () -> count(helper, p, who, what, 0, n -> {
                            System.out.println("BLOWS " + gun + " " + what + " " + rank + " " + n);
                            boolean hard = rank.contains("chieftain") || rank.contains("captain") && gun.equals("energy_sword");
                            helper.assertTrue(what != HandMessage.What.LUNGE || n <= (hard ? 2 : 1), rank + " takes " + n + " blows with " + gun);
                            if (next.isEmpty()) {
                                helper.succeed();
                            } else {
                                next.poll().run();
                            }
                        }));
                    });
                }
            }
        }
        next.poll().run();
    }

    @GameTest(structure = EMPTY)
    public void aGrenadeNeedsAGrenade(GameTestHelper helper) {
        ServerPlayer p = (ServerPlayer) helper.makeMockServerPlayer(GameType.SURVIVAL);
        p.setPos(helper.absoluteVec(new Vec3(2, 3, 4)));
        Round frag = Grenades.round("frag_grenade");
        Volley v = new Volley(null, 0, frag, p.getId(), 1, 0, p.getEyePosition(), EAST, 0.0f, 0.0f, 1, 25.0f, -1, 0.0f);
        Shots shots = Shots.of(helper.getLevel());
        Guns.receive(p, HandMessage.fire(false, v, new Claims(List.of()), 0.0f));
        helper.assertTrue(shots.going().stream().noneMatch(f -> f.owner == p), "nobody throws what he has not got");
        p.getInventory().add(new ItemStack(HaloWeapons.get("frag_grenade"), 2));
        Guns.receive(p, HandMessage.fire(false, v, new Claims(List.of()), 0.0f));
        helper.assertTrue(shots.going().stream().filter(f -> f.owner == p).count() == 1, "with one he does");
        helper.assertTrue(Grenades.count(p, "frag_grenade") == 1, "and has one less");
        Guns.receive(p, HandMessage.fire(false, v, new Claims(List.of()), 0.0f));
        helper.assertTrue(Grenades.count(p, "frag_grenade") == 1, "but not another in the same moment");
        shots.vanish(f -> f.owner == p);
        helper.succeed();
    }
}
