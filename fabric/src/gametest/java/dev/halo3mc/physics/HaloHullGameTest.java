package dev.halo3mc.physics;

import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Living things in a real world, on real hulls. */
public final class HaloHullGameTest {
    private static HaloVehicleEntity park(GameTestHelper helper, String id, Vec3 at, float yaw) {
        HaloVehicleEntity vehicle = HaloEntities.vehicles().get(id).create(helper.getLevel(), EntitySpawnReason.COMMAND);
        vehicle.setPos(at.x, at.y, at.z);
        vehicle.setYRot(yaw);
        helper.getLevel().addFreshEntity(vehicle);
        return vehicle;
    }

    private static Mob pig(GameTestHelper helper, Vec3 at) {
        Mob pig = net.minecraft.world.entity.EntityTypes.PIG.create(helper.getLevel(), EntitySpawnReason.COMMAND);
        pig.setPos(at.x, at.y, at.z);
        pig.removeAllGoals(goal -> true);
        helper.getLevel().addFreshEntity(pig);
        return pig;
    }

    /** Well above the others, whose explosions would push the car. */
    private static final int UP = 60;

    @GameTest(maxTicks = 100, skyAccess = true, padding = 24)
    public void aPigStandsOnAWarthogsBonnet(GameTestHelper helper) {
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 8; z++) helper.setBlock(new BlockPos(x, UP, z), Blocks.STONE);
        }
        Vec3 floor = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, UP + 1, 0)));
        HaloVehicleEntity hog = park(helper, "warthog", floor.add(0, 0.2, 0), 0);
        if (!Hulls.hasHull("warthog")) {
            helper.succeed();
            return;
        }
        Mob[] pig = new Mob[1];
        helper.runAfterDelay(40, () -> {
            // Model forward is -z and the car looks along +z at yaw 0.
            Vec3 bonnet = hog.position().add(new Vec3(0, 0, 1.6).yRot(-hog.getYRot() * (float) Math.PI / 180));
            pig[0] = pig(helper, bonnet.add(0, 3, 0));
        });
        helper.runAfterDelay(80, () -> {
            double height = pig[0].getY() - hog.getY();
            helper.assertTrue(pig[0].onGround() && height > 0.9 && height < 2.3,
                    "pig at " + height + " above the car, onGround=" + pig[0].onGround() + ", car " + hog.position().subtract(floor)
                            + ", pig " + pig[0].position().subtract(floor) + ", yaw " + hog.getYRot());
            hog.discard();
            pig[0].discard();
            helper.succeed();
        });
    }
}
