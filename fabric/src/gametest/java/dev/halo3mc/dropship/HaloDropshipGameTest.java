package dev.halo3mc.dropship;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.HaloScarabGameTest;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Phantoms and Pelicans bring what they are to bring, and Phantoms can be shot down. */
public class HaloDropshipGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static AABB field(BlockPos at) {
        return new AABB(Vec3.atCenterOf(at), Vec3.atCenterOf(at)).inflate(60.0, 60.0, 60.0);
    }

    private static List<HaloMobEntity> out(ServerLevel level, BlockPos at, Team side) {
        return level.getEntitiesOfClass(HaloMobEntity.class, field(at), m -> m.isAlive() && m.faction().team() == side && !aboard(m));
    }

    /** In a seat of a ship, or at a gun in its doorway. */
    private static boolean aboard(HaloMobEntity m) {
        return m.getVehicle() instanceof HaloDropship || m.getVehicle() instanceof HaloVehicleEntity v && v.hooked();
    }

    private static void clean(ServerLevel level, BlockPos at) {
        level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, new AABB(Vec3.atCenterOf(at), Vec3.atCenterOf(at)).inflate(180.0),
                e -> e instanceof HaloMobEntity || e instanceof HaloVehicleEntity).forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static HaloDropship send(ServerLevel level, BlockPos at, String ship, String load) {
        return Dropships.send(level, ship, ship.equals("pelican") ? Team.UNSC : Team.COVENANT, Vec3.atBottomCenterOf(at), 90.0f, Loads.of(ship, load), 20);
    }

    @GameTest(structure = EMPTY, maxTicks = 1400)
    public void aPhantomSetsDownItsSquadAndLeaves(GameTestHelper helper) {
        if (!Dropships.ready("phantom")) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = HaloScarabGameTest.arena(helper, 5);
        HaloDropship ship = send(level, at, "phantom", "troops");
        helper.assertTrue(ship != null, "a Phantom can be called");
        int troops = Loads.of("phantom", "troops").troops().size();
        int[] most = new int[1];
        helper.onEachTick(() -> most[0] = helper.getTick() % 10 != 0 ? most[0] : Math.max(most[0], out(level, at, Team.COVENANT).size()));
        helper.succeedWhen(() -> {
            helper.assertTrue(ship.isRemoved(), "it is " + ship.stage() + ", " + most[0] + " out");
            int there = most[0];
            float hurt = 0.0f;
            for (HaloMobEntity m : out(level, at, Team.COVENANT)) {
                hurt = Math.max(hurt, 1.0f - m.getHealth() / m.getMaxHealth());
            }
            clean(level, at);
            helper.assertTrue(there == troops, "all " + troops + " got out, got " + there);
            helper.assertTrue(hurt < 0.05f, "nobody got hurt by the jump, " + hurt);
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 1400)
    public void aPhantomBringsAMannedWraithAndAPelicanAWarthog(GameTestHelper helper) {
        if (!Dropships.ready("phantom") || !Dropships.ready("pelican")) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = HaloScarabGameTest.arena(helper, 6);
        BlockPos other = at.offset(0, 0, 48);
        HaloDropship phantom = send(level, at, "phantom", "wraith");
        HaloDropship[] pelican = new HaloDropship[1];
        helper.assertTrue(phantom != null, "a Phantom can be called");
        boolean[] tank = new boolean[1];
        helper.onEachTick(() -> {
            if (pelican[0] == null && phantom.isRemoved()) {
                for (HaloVehicleEntity v : level.getEntitiesOfClass(HaloVehicleEntity.class, field(at), v -> v.vehicleId().equals("wraith"))) {
                    tank[0] = !v.hooked() && v.crew().at(0) != null && v.crew().at(1) != null && v.getY() < at.getY() + 4.0 && !v.isFlipped();
                }
                clean(level, at);
                pelican[0] = send(level, other, "pelican", "warthog");
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(pelican[0] != null && pelican[0].isRemoved(), "they are on their way");
            boolean car = level.getEntitiesOfClass(HaloVehicleEntity.class, field(other), v -> v.vehicleId().equals("warthog") && !v.hooked()
                    && v.getY() < at.getY() + 4.0 && !v.isFlipped()).size() == 1;
            int marines = out(level, other, Team.UNSC).size();
            clean(level, at);
            helper.assertTrue(tank[0], "the Wraith stands on the ground with its crew in it");
            helper.assertTrue(car, "the Warthog stands on its wheels");
            helper.assertTrue(marines == Loads.of("pelican", "warthog").troops().size(), "the Marines got out, " + marines);
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 700)
    public void aPhantomWithoutAnEngineComesDownWithEverybody(GameTestHelper helper) {
        if (!Dropships.ready("phantom")) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = HaloScarabGameTest.arena(helper, 7);
        HaloDropship ship = send(level, at, "phantom", "troops");
        var shooter = dev.halo3mc.combat.HaloWeapons.spawnFaction(level, "marine", at.getX() + 30, at.getY() + 1, at.getZ());
        shooter.setNoAi(true);
        boolean[] fell = new boolean[1];
        helper.onEachTick(() -> {
            if (!fell[0] && ship.position().subtract(Vec3.atCenterOf(at)).horizontalDistance() < 40.0) {
                fell[0] = true;
                helper.assertTrue(ship.fights() && ship.weak().size() >= 2, "it can be aimed at, " + ship.weak().size());
                helper.assertTrue(shooter.foe(ship), "and Marines know it for an enemy");
                ship.hurtServer(level, level.damageSources().mobAttack(shooter), 5000.0f * Arms.HEALTH);
                helper.assertTrue(ship.stage() == HaloDropship.Stage.FALLING, "it falls, " + ship.stage());
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(fell[0] && ship.isRemoved(), "still " + ship.stage());
            int left = out(level, at, Team.COVENANT).size();
            clean(level, at);
            helper.assertTrue(left == 0, "nobody walks away from that, " + left);
        });
    }
}
