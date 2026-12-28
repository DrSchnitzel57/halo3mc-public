package dev.halo3mc.scarab;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.arms.ShotWatch;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.physics.hull.HullPose;
import dev.halo3mc.physics.hull.HullWorld;
import dev.halo3mc.physics.hull.Hulls;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.Machines;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/** Real Scarabs on real ground: they stand on it, carry people, get hurt where they are hit, and arrive. */
public class HaloScarabGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** Where the first of them began: every test stands somewhere else, their lanes must not. */
    private static BlockPos origin;

    /** Far from everything else, level, and with a few steps and pits where feet go. */
    public static BlockPos arena(GameTestHelper helper, int lane) {
        ServerLevel level = helper.getLevel();
        origin = origin == null ? helper.absolutePos(new BlockPos(0, 30, 0)) : origin;
        BlockPos at = origin.offset(3000 + lane * 400, 0, 3000);
        for (int x = at.getX() - 72 >> 4; x <= at.getX() + 72 >> 4; x++) {
            for (int z = at.getZ() - 72 >> 4; z <= at.getZ() + 72 >> 4; z++) {
                level.getChunk(x, z);
                level.setChunkForced(x, z, true);
            }
        }
        for (int dx = -64; dx <= 64; dx++) {
            for (int dz = -64; dz <= 64; dz++) {
                int up = Math.floorMod(dx * 7 + dz * 13, 11) == 0 ? 1 : 0;
                for (int dy = -3; dy <= up - 1; dy++) {
                    level.setBlock(at.offset(dx, dy, dz), Blocks.STONE.defaultBlockState(), 2);
                }
            }
        }
        return at;
    }

    public static boolean ready(GameTestHelper helper) {
        if (Scarabs.missing().isEmpty()) {
            return true;
        }
        helper.succeed(); // a machine without the player's own Halo files
        return false;
    }

    public static void clear(ServerLevel level, HaloScarab scarab) {
        for (var id : scarab.crew) {
            if (level.getEntity(id) != null) {
                level.getEntity(id).discard();
            }
        }
        scarab.discard();
    }

    @GameTest(structure = EMPTY, maxTicks = 400)
    public void feetStayOnTheGroundAndRidersStayOnTheDeck(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = arena(helper, 0);
        HaloScarab scarab = Scarabs.stand(level, at.getX(), at.getZ() + 40, 180.0f);
        helper.assertTrue(scarab != null, "a Scarab can be stood up");
        scarab.setQuiet(true);
        LivingEntity[] rider = new LivingEntity[1];
        Vector3d[] place = new Vector3d[1];
        double[] worst = new double[2];
        helper.runAtTickTime(20, () -> {
            Vec3 from = scarab.place(0.0f, 40.0f, 4.0f);
            HullWorld.Hit deck = Hulls.of(level).world().hit(from.x, from.y, from.z, 0, -30, 0, b -> b.owner() == scarab);
            helper.assertTrue(deck != null, "there is a hull under open sky");
            var pig = EntityTypes.PIG.create(level, EntitySpawnReason.COMMAND);
            pig.removeAllGoals(g -> true);
            pig.setPos(from.x, from.y - 30 * deck.at() + 0.02, from.z);
            level.addFreshEntity(pig);
            rider[0] = pig;
        });
        helper.runAtTickTime(40, () -> scarab.lead(0.55f, 0.4f));
        helper.onEachTick(() -> {
            long t = helper.getTick();
            if (t < 38 || t > 260 || rider[0] == null) {
                return;
            }
            HullPose pose = new HullPose();
            scarab.hullPose(null, pose);
            Vector3d on = pose.toLocal(new Vector3d(rider[0].getX(), rider[0].getY(), rider[0].getZ()));
            if (t == 39) {
                place[0] = on;
            } else if (t > 40 && place[0] != null) {
                worst[0] = Math.max(worst[0], on.distance(place[0]));
            }
            ScarabWalk walk = scarab.walk();
            for (int i = 0; i < ScarabRig.LEGS; i++) {
                if (!walk.inAir(i)) {
                    worst[1] = Math.max(worst[1], Math.abs(walk.footY(i)
                            - ScarabGround.footing(level, walk.footX(i), walk.footZ(i), 0)));
                }
            }
        });
        helper.runAtTickTime(262, () -> {
            double way = Math.hypot(scarab.getX() - at.getX(), scarab.getZ() - at.getZ() - 40);
            double slip = worst[0], off = worst[1];
            rider[0].discard();
            clear(level, scarab);
            helper.assertTrue(way > 24.0, "it should have walked, got only " + way);
            helper.assertTrue(off < 0.05, "a standing foot is off the ground by " + off);
            helper.assertTrue(slip < 1.2, "the rider slid " + slip + " blocks over the deck");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 900)
    public void aBrokenLegBucklesItAndTheEngineKillsIt(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = arena(helper, 1);
        HaloScarab scarab = Scarabs.stand(level, at.getX(), at.getZ(), 180.0f);
        scarab.setQuiet(true);
        var shooter = HaloWeapons.spawnFaction(level, "marine", at.getX() + 40, at.getY() + 1, at.getZ());
        shooter.setNoAi(true);
        var source = level.damageSources().mobAttack(shooter);
        helper.runAtTickTime(10, () -> {
            HaloScarab.Section section = HaloScarab.Section.LEFT_FRONT_LEG;
            scarab.hurt(level, source, 100.0f * Arms.HEALTH, section);
            helper.assertTrue(scarab.left(section) < 1.0f && scarab.left(section) > 0.4f, "some of it, left " + scarab.left(section));
            helper.assertTrue(scarab.stage() == HaloScarab.Stage.WALKING, "it stands on");
            scarab.hurt(level, source, 1000.0f, section);
            helper.assertTrue(scarab.stage() == HaloScarab.Stage.BUCKLING, "a ruined leg makes it buckle, got " + scarab.stage());
        });
        helper.runAtTickTime(185, () -> {
            helper.assertTrue(scarab.stage() == HaloScarab.Stage.DOWN, "it lies down, got " + scarab.stage());
            double belly = scarab.place(0, 9.9f, 0).y - at.getY();
            helper.assertTrue(belly > -1.0 && belly < 3.0, "its belly rests on the ground, " + belly + " above it");
            scarab.hurt(level, source, 1000.0f, HaloScarab.Section.ENGINE);
            helper.assertTrue(scarab.stage() == HaloScarab.Stage.DYING, "the engine kills it, got " + scarab.stage());
        });
        helper.runAtTickTime(500, () -> {
            helper.assertTrue(scarab.stage() == HaloScarab.Stage.WRECK, "it blows up into a wreck, got " + scarab.stage());
            helper.assertTrue(!scarab.hurt(level, source, 50.0f, HaloScarab.Section.ENGINE), "a wreck is past hurting");
            clear(level, scarab);
            shooter.discard();
            helper.succeed();
        });
    }

    /** The first thing a line to a point meets, as every shot does it. */
    private static Flight.Contact aimed(ServerLevel level, LivingEntity by, Vec3 from, Vec3 to) {
        return Paths.of(level, by).meet(null, from, from.lerp(to, 1.3));
    }

    @GameTest(structure = EMPTY, maxTicks = 700)
    public void everyLegAndTheEngineTakeShots(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = arena(helper, 3);
        HaloScarab scarab = Scarabs.stand(level, at.getX(), at.getZ(), 180.0f);
        scarab.setQuiet(true);
        var shooter = HaloWeapons.spawnFaction(level, "marine", at.getX() + 40, at.getY() + 1, at.getZ());
        shooter.setNoAi(true);
        ShotWatch watch = ShotWatch.in(level);
        var rifle = Arms.get().weapon("battle_rifle");
        String[] legs = {"lf", "rf", "lb", "rb"};
        helper.runAtTickTime(10, () -> {
            for (String leg : legs) {
                for (String part : new String[] {"shin", "knee", "ankle"}) {
                    Vec3 mark = scarab.marker("indirect_" + leg + "_" + part);
                    Vec3 out = mark.subtract(scarab.place(0, 0, 0)).multiply(1, 0, 1).normalize();
                    for (Vec3 from : new Vec3[] {mark.add(out.scale(25.0)), mark.add(out.yRot(1.0f).scale(25.0)), mark.add(out.yRot(-1.0f).scale(25.0))}) {
                        Flight.Contact c = aimed(level, shooter, from.add(0, 2, 0), mark);
                        helper.assertTrue(c != null && c.entity() == scarab && c.skin().startsWith(leg + "_"),
                                "a line to the " + leg + " " + part + " meets that leg, got " + c);
                    }
                }
                Vec3 shin = scarab.marker("indirect_" + leg + "_shin");
                Vec3 from = shin.add(shin.subtract(scarab.place(0, 0, 0)).multiply(1, 0, 1).normalize().scale(30.0));
                Shots.of(level).fire(shooter, null, rifle, 0, 0, from, shin.subtract(from).normalize(), 0.0f, 0.0f, null);
            }
        });
        helper.runAtTickTime(20, () -> {
            for (int i = 0; i < 4; i++) {
                HaloScarab.Section leg = HaloScarab.Section.values()[i];
                String name = legs[i];
                helper.assertTrue(watch.met.stream().anyMatch(m -> m.entity() == scarab.getId() && m.skin().startsWith(name + "_")),
                        "a real shot strikes the " + leg);
            }
            // Its own armour shrugs rifles off; what the marines carry against tanks does not.
            var rocket = Arms.get().weapon("rocket_launcher");
            Vec3 shin = scarab.marker("indirect_rb_shin");
            Vec3 from = shin.add(shin.subtract(scarab.place(0, 0, 0)).multiply(1, 0, 1).normalize().scale(20.0));
            Shots.of(level).fire(shooter, null, rocket, 0, 0, from, shin.subtract(from).normalize(), 0.0f, 0.0f, null);
        });
        helper.runAtTickTime(60, () -> {
            float left = scarab.left(HaloScarab.Section.RIGHT_BACK_LEG);
            helper.assertTrue(left < 1.0f, "a rocket hurts the leg, left " + left);
            // From inside, in front of the engine: first the shield, then the engine.
            Vec3 engine = scarab.marker("indirect_engine");
            Vec3 shield = scarab.marker(HaloScarab.INNER);
            Flight.Contact seen = null;
            for (int i = 0; i < 24 && seen == null; i++) {
                Vec3 from = engine.add(new Vec3(0, 0, 6).yRot((float) (i * Math.PI / 12)).add(0, 0.5, 0));
                Flight.Contact c = aimed(level, shooter, from, engine);
                seen = c != null && c.entity() == scarab && Bodies.mount(c.skin()).equals(HaloScarab.INNER) ? c : null;
            }
            helper.assertTrue(seen != null, "the panels stand before the engine at " + engine + ", they hang at " + shield);
            scarab.blast(level, shooter, shooter, Arms.get().hurts.get(Arms.get().rounds.get(
                    Arms.get().weapon("rocket_launcher").barrels.getFirst().round).burstHurt), engine.add(0, 1.5, 0), 1.0f);
        });
        helper.runAtTickTime(80, () -> {
            for (int i = 0; i < 8; i++) {
                scarab.blast(level, shooter, shooter, Arms.get().hurts.get(Arms.get().rounds.get(
                        Arms.get().weapon("rocket_launcher").barrels.getFirst().round).burstHurt), scarab.marker("indirect_engine").add(0, 1.5, 0), 1.0f);
            }
            helper.assertTrue(!scarab.wears(HaloScarab.INNER), "the panels give way");
            helper.assertTrue(scarab.stage() == HaloScarab.Stage.DYING, "and then the engine does, got " + scarab.stage()
                    + " with " + scarab.left(HaloScarab.Section.ENGINE) + " of it left");
            watch.close();
            shooter.discard();
            clear(level, scarab);
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 500)
    public void itComesDownFromOrbitDigsInAndStandsUpManned(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = arena(helper, 2);
        level.setBlock(at.offset(1, 0, 1), Blocks.OAK_LOG.defaultBlockState(), 2);
        level.setBlock(at.offset(2, -2, 2), Blocks.BEDROCK.defaultBlockState(), 2);
        String refused = Scarabs.drop(level, Vec3.atBottomCenterOf(at), 180.0f);
        helper.assertTrue(refused.isEmpty(), "it can be called down, got: " + refused);
        HaloScarab scarab = Scarabs.standing(level);
        for (HaloScarab s : Scarabs.in(level)) {
            scarab = s.blockPosition().distSqr(at) < 400 ? s : scarab;
        }
        HaloScarab it = scarab;
        helper.runAtTickTime(20, () -> helper.assertTrue(it.marker("belly").y > at.getY() + 120, "it is still high up"));
        helper.runAtTickTime(Scarabs.FALL_TICKS + 12, () -> {
            helper.assertTrue(level.getBlockState(at.offset(1, 0, 1)).isAir(), "it flattens what is under it");
            helper.assertTrue(level.getBlockState(at.offset(2, -2, 2)).is(Blocks.BEDROCK), "but never bedrock");
            helper.assertTrue(it.marker("belly").y < at.getY() + 8, "and lies in the hole it made");
        });
        helper.runAtTickTime(Scarabs.ARRIVAL_TICKS + 20, () -> {
            helper.assertTrue(it.stage() == HaloScarab.Stage.WALKING, "it gets up, got " + it.stage());
            helper.assertTrue(it.crew.size() >= 3, "with a crew aboard, got " + it.crew.size());
            clear(level, it);
            helper.assertTrue(it.isRemoved(), "and can be sent away"); // another test may have one standing near
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 700)
    public void itsCrewStaysAboardWhileItWalks(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = arena(helper, 4);
        HaloScarab scarab = Scarabs.stand(level, at.getX(), at.getZ() + 40, 180.0f);
        int[] manned = new int[2];
        helper.runAtTickTime(5, () -> {
            scarab.setQuiet(true);
            helper.assertTrue(scarab.guns.size() == 3, "three guns stand on its decks, got " + scarab.guns.size());
            scarab.wake();
            manned[0] = scarab.crew.size();
            manned[1] = (int) scarab.guns.stream().filter(g -> !g.getPassengers().isEmpty()).count();
            scarab.setQuiet(true);
            scarab.lead(0.6f, 0.3f);
        });
        helper.runAtTickTime(420, () -> {
            int aboard = 0;
            for (var id : scarab.crew) {
                if (level.getEntity(id) instanceof LivingEntity one && one.isAlive() && one.getY() > scarab.getY() + 8.0) {
                    aboard++;
                }
            }
            double way = Math.hypot(scarab.getX() - at.getX(), scarab.getZ() - at.getZ() - 40);
            int before = manned[0], guns = manned[1];
            clear(level, scarab);
            helper.assertTrue(guns == 3, "somebody mans every one of them, got " + guns);
            helper.assertTrue(way > 30.0, "it walked, " + way);
            helper.assertTrue(before >= 8 && aboard >= before - 1, "of a crew of " + before + " there are " + aboard + " left aboard");
            helper.succeed();
        });
    }

    /** Without its crew it belongs to whoever takes the controls: he walks it, turns its head and burns with it, and gets out where he stood. */
    @SuppressWarnings("removal")
    @GameTest(structure = EMPTY, maxTicks = 1000)
    public void whoeverClearsItsCrewDrivesIt(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = arena(helper, 23);
        HaloScarab scarab = Scarabs.stand(level, at.getX(), at.getZ() + 40, 180.0f);
        scarab.setQuiet(true);
        ServerPlayer who = helper.makeMockServerPlayerInLevel();
        dev.halo3mc.entity.HaloMobEntity[] grunt = new dev.halo3mc.entity.HaloMobEntity[1];
        HaloVehicleEntity[] helm = new HaloVehicleEntity[1];
        double[] from = new double[2];
        float[] beam = new float[2];
        dev.halo3mc.entity.HaloMobEntity[] foe = new dev.halo3mc.entity.HaloMobEntity[1];
        helper.runAtTickTime(20, () -> {
            helm[0] = level.getEntitiesOfClass(HaloVehicleEntity.class, new AABB(scarab.position(), scarab.position()).inflate(40.0), v -> Machines.isHelm(v.vehicleId()))
                    .stream().findFirst().orElse(null);
            helper.assertTrue(helm[0] != null, "there is a place to drive it from");
            Vec3 floor = scarab.place(0.0f, 11.6f, -10.5f);
            who.teleportTo(floor.x, floor.y, floor.z);
            Vec3 post = scarab.place(2.5f, 11.6f, -8.0f);
            grunt[0] = HaloWeapons.spawnFaction(level, "grunt", post.x, post.y, post.z);
            grunt[0].setNoAi(true);
            scarab.crew.add(grunt[0].getUUID());
        });
        helper.runAtTickTime(45, () -> {
            helper.assertTrue(scarab.crewed() == 1, "its crew is counted, " + scarab.crewed());
            helper.assertTrue(!helm[0].crew().climb(who), "nobody takes it while they live");
            grunt[0].discard();
        });
        helper.runAtTickTime(60, () -> {
            helper.assertTrue(helm[0].crew().climb(who), "and then somebody does, " + who.position() + " " + helm[0].position());
            helper.assertTrue(who.getVehicle() == helm[0], "he is at the controls");
            from[0] = scarab.getX();
            from[1] = scarab.getZ();
        });
        helper.runAtTickTime(300, () -> {
            Vec3 there = scarab.position().add(Vec3.directionFromRotation(0.0f, scarab.getYRot()).scale(50.0));
            foe[0] = HaloWeapons.spawnFaction(level, "brute", there.x, there.y, there.z);
            foe[0].setNoAi(true);
        });
        helper.onEachTick(() -> {
            long t = helper.getTick();
            if (t <= 60 || t >= 900 || who.getVehicle() == null) {
                return;
            }
            Vec3 aim = foe[0] == null ? scarab.position().add(0.0, 0.0, -60.0) : foe[0].position().add(0.0, 1.0, 0.0);
            HaloVehicleEntity.heed(who, new dev.halo3mc.HaloNetworking.HelmPayload(helm[0].getId(), t < 260 ? 1.0f : 0.0f, 0.0f, 0.0f, false, false, (t > 340 && t < 590) || t > 620, false, 180.0f, 0.0f, aim));
            beam[0] = Math.max(beam[0], scarab.stance.beam);
            if (t == 595) {
                beam[1] = scarab.stance.beam;
            }
        });
        helper.runAtTickTime(300, () -> {
            helper.assertTrue(scarab.taken() && scarab.side() == dev.halo3mc.entity.HaloFactions.Team.UNSC, "it is his");
            double gone = Math.hypot(scarab.getX() - from[0], scarab.getZ() - from[1]);
            helper.assertTrue(gone > 12.0, "it walks for him, " + gone);
        });
        helper.runAtTickTime(596, () -> {
            helper.assertTrue(beam[0] >= 2.0f, "its head burns, " + beam[0]);
            helper.assertTrue(!foe[0].isAlive(), "whoever stands in that is gone");
            helper.assertTrue(scarab.autoTurret(), "the pilot starts on the main cannon");
            HaloVehicleEntity.handleVehicleAction(who, new dev.halo3mc.HaloNetworking.VehicleActionPayload("scarab_swap", helm[0].getId()));
            helper.assertTrue(!scarab.autoTurret(), "selecting the top gun disables automation immediately");
            // Behind it and far down, where only the gun on its back reaches.
            Vec3 there = scarab.position().add(Vec3.directionFromRotation(0.0f, scarab.getYRot() + 172.0f).scale(46.0));
            foe[0] = HaloWeapons.spawnFaction(level, "brute", there.x, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, net.minecraft.util.Mth.floor(there.x), net.minecraft.util.Mth.floor(there.z)), there.z);
            foe[0].setNoAi(true);
        });
        helper.runAtTickTime(620, () -> {
            helper.assertTrue(!scarab.autoTurret(), "the top turret remains manual while the trigger is released");
        });
        helper.runAtTickTime(760, () -> {
            Vec3 gun = Vec3.directionFromRotation(-scarab.stance.gunPitch, scarab.stance.yaw + scarab.stance.gunYaw), to = foe[0].position().subtract(scarab.marker("gun")).normalize();
            helper.assertTrue(gun.dot(to) > 0.97, "the gun on its back points where he aims, " + gun + " and not " + to);
            org.joml.Matrix4f barrel = scarab.frame(new double[3]).muzzles("primary_trigger", 1).getFirst();
            Vec3 along = new Vec3(-barrel.m20(), -barrel.m21(), -barrel.m22()).normalize();
            helper.assertTrue(along.dot(gun) > 0.97, "and its barrel does as well, " + along + " and not " + gun);
        });
        helper.runAtTickTime(898, () -> {
            helper.assertTrue(!foe[0].isAlive(), "and hits it, " + foe[0].getHealth() + " " + foe[0].shieldLeft());
            HaloVehicleEntity.handleVehicleAction(who, new dev.halo3mc.HaloNetworking.VehicleActionPayload("scarab_swap", helm[0].getId()));
            helper.assertTrue(scarab.autoTurret(), "switching back restores automatic defense");
            helm[0].crew().leave(who);
        });
        helper.runAtTickTime(960, () -> {
            helper.assertTrue(who.getVehicle() == null, "he gets out");
            Vec3 stands = who.position();
            double off = stands.distanceTo(scarab.place(0.0f, 11.31f, -12.7f));
            clear(level, scarab);
            level.getServer().getPlayerList().remove(who);
            helper.assertTrue(off < 4.0, "and is still aboard, " + off);
            helper.succeed();
        });
    }
}
