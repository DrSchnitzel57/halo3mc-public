package dev.halo3mc.entity;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloPickups;
import dev.halo3mc.combat.HaloWeapons;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class HaloWeaponAcquisitionGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    @GameTest(structure = EMPTY, maxTicks = 200)
    public void oneOwnerOneTransfer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos local = new BlockPos(2, 2, 2);
        BlockPos pos = helper.absolutePos(local);
        helper.setBlock(local.below(), Blocks.STONE);
        helper.setBlock(local, Blocks.AIR);
        helper.setBlock(local.above(), Blocks.AIR);
        var first = helper.makeMockPlayer(GameType.SURVIVAL);
        var second = helper.makeMockPlayer(GameType.SURVIVAL);
        var inventory = first.getInventory();
        for (int i = 0; i < 36; i++) inventory.setItem(i, new ItemStack(Items.STONE, 64));
        String key = "test:" + first.getUUID();
        seed(level, key, pos);
        seed(level, key + ":unrelated", pos);
        helper.runAfterDelay(45, () -> {
            var gun = only(level, key, pos);
            var state = gun.getItem().get(HaloComponents.WEAPON_STATE);
            gun.playerTouch(first);
            if (gun.isRemoved() || row(level, key).state() != HaloPickups.STATE_SPAWNED) {
                helper.fail("full inventory consumed the pickup");
                return;
            }
            inventory.setItem(9, ItemStack.EMPTY);
            gun.playerTouch(first);
            gun.playerTouch(second);
            var item = HaloWeapons.weaponItem("magnum");
            var taken = row(level, key);
            if (!gun.isRemoved() || inventory.countItem(item) != 1 || second.getInventory().countItem(item) != 0
                    || state == null || !state.equals(inventory.getItem(9).get(HaloComponents.WEAPON_STATE))
                    || !first.getMainHandItem().is(Items.STONE)
                    || taken.state() != HaloPickups.STATE_TAKEN
                    || taken.dueGameTime() != level.getGameTime() + HaloPickups.respawnTicks("magnum")) {
                helper.fail("same-tick transfer or countdown mismatch: " + taken);
                return;
            }
            seed(level, key, pos);
            helper.runAfterDelay(45, () -> {
                var replacement = only(level, key, pos);
                if (replacement == gun || !replacement.getUUID().equals(gun.getUUID())
                        || only(level, key + ":unrelated", pos).isRemoved()) {
                    helper.fail("wrong replacement identity");
                    return;
                }
                helper.succeed();
            });
        });
    }

    private static void seed(ServerLevel level, String key, BlockPos pos) {
        HaloPickups.putRowForTests(level, new HaloPickups.Row(key, pos, "magnum",
                HaloPickups.STATE_TAKEN, level.getGameTime()));
    }

    private static HaloPickups.Row row(ServerLevel level, String key) {
        return level.getDataStorage().get(HaloPickups.PickupData.TYPE).find(key);
    }

    private static HaloGroundWeaponEntity only(ServerLevel level, String key, BlockPos pos) {
        var guns = level.getEntitiesOfClass(HaloGroundWeaponEntity.class,
                new AABB(pos).inflate(2), gun -> key.equals(gun.spotKey()));
        if (guns.size() != 1) throw new AssertionError(key + " live pickups: " + guns.size());
        return guns.getFirst();
    }

    @GameTest(structure = EMPTY)
    public void carriedClipSurvivesDeathButIntrinsicDoesNotDrop(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos pos = new BlockPos(2, 2, 2);
        var area = new AABB(helper.absolutePos(pos)).inflate(4);
        var existing = level.getEntitiesOfClass(HaloGroundWeaponEntity.class, area);
        var jackal = helper.spawn(HaloEntities.mob("jackal"), pos);
        var hunter = helper.spawn(HaloEntities.mob("hunter"), pos);
        int full = dev.halo3mc.arms.Arms.get().weapon("carbine").magazine().loaded;
        var marine = helper.spawnWithNoFreeWill(HaloEntities.mob("marine"), new Vec3(6, 2, 2));
        jackal.setTarget(marine);
        for (int t = 0; t < 200 && jackal.shots() == 0; t++) {
            jackal.fire(level, jackal.gun(), true, marine, marine.getBoundingBox().getCenter());
        }
        int remaining = jackal.roundsLeft();
        if (jackal.shots() == 0 || remaining != full - jackal.shots()) {
            helper.fail("each shot costs its gun a round: " + jackal.shots() + " fired, " + remaining + " of " + full + " left");
            return;
        }
        marine.discard();
        jackal.die(level.damageSources().generic());
        hunter.die(level.damageSources().generic());
        helper.runAfterDelay(2, () -> {
            List<HaloGroundWeaponEntity> drops = level.getEntitiesOfClass(HaloGroundWeaponEntity.class,
                    area, e -> e.mode() == HaloGroundWeaponEntity.MODE_LOOT && !existing.contains(e));
            if (drops.size() != 1 || !"carbine".equals(drops.getFirst().weaponId())
                    || drops.getFirst().getItem().get(HaloComponents.WEAPON_STATE).ammo() != remaining) {
                helper.fail("expected exactly one partially used carried item, got " + drops);
                return;
            }
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY)
    public void aDroppedGunHoldsWhatWasLeftInIt(GameTestHelper helper) {
        var five = dev.halo3mc.combat.HaloWeaponBundles.dropState("assault_rifle", 5);
        helper.assertTrue(five.ammo() == 5 && five.reserve() == 96 - 32, "the rounds it had, and the spare ones as ever: " + five);
        helper.assertTrue(dev.halo3mc.combat.HaloWeaponBundles.dropState("assault_rifle", 999).ammo() == 32, "never more than fit");
        helper.assertTrue(dev.halo3mc.combat.HaloWeaponBundles.dropState("assault_rifle", -1).ammo() == 32, "full when nobody fired it");
        var plasma = dev.halo3mc.combat.HaloWeaponBundles.dropState("plasma_rifle", 7);
        helper.assertTrue(plasma.battery() >= 0.5f && plasma.battery() <= 1.0f, "guns without a magazine have some charge left: " + plasma);
        helper.succeed();
    }
}
