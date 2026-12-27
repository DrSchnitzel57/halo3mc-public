package dev.halo3mc.combat;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.HaloComponents.WeaponState;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.match.Pack;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Walking over a gun one has gives its rounds, and the gun stays where it is. */
public final class HaloRoundsGameTest {
    private static HaloGroundWeaponEntity lying(GameTestHelper h, ItemStack gun) {
        Vec3 at = h.absoluteVec(new Vec3(1.5, 1.0, 1.5));
        HaloGroundWeaponEntity e = HaloGroundWeaponEntity.create(h.getLevel(), at.x, at.y, at.z, gun, HaloGroundWeaponEntity.MODE_LOOT, "", 0.0f);
        e.setNoPickUpDelay();
        return e;
    }

    @GameTest
    public void anotherOfTheSameGivesItsRounds(GameTestHelper h) {
        ServerPlayer p = net.fabricmc.fabric.api.entity.FakePlayer.get(h.getLevel()); // the usual one for tests is always in creative
        p.setGameMode(GameType.SURVIVAL);
        ItemStack own = HaloGroundWeaponEntity.freshStack("assault_rifle");
        WeaponState a = Guns.state(own);
        own.set(HaloComponents.WEAPON_STATE, new WeaponState(a.ammo(), 0, 0f, 0, a.battery(), false, 0));
        p.getInventory().clearContent();
        p.getInventory().setItem(0, own);
        HaloGroundWeaponEntity e = lying(h, HaloGroundWeaponEntity.freshStack("assault_rifle"));
        WeaponState there = Guns.state(e.getItem());
        int all = there.ammo() + there.reserve();
        h.assertTrue(Pack.fills(p, e), Component.literal("it is taken for its rounds"));
        WeaponState now = Guns.state(p.getInventory().getItem(0)), left = Guns.state(e.getItem());
        h.assertTrue(now.reserve() > 0 && now.reserve() + left.ammo() + left.reserve() == all, Component.literal("none lost: " + now + " " + left));
        h.assertTrue(p.getInventory().getItem(1).isEmpty() && e.isAlive(), Component.literal("the gun stays"));
        p.setShiftKeyDown(true);
        p.setPose(net.minecraft.world.entity.Pose.CROUCHING);
        h.assertFalse(Pack.fills(p, e), Component.literal("who crouches takes the gun itself"));
        p.setShiftKeyDown(false);
        p.setPose(net.minecraft.world.entity.Pose.STANDING);
        h.assertFalse(Pack.fills(p, lying(h, HaloGroundWeaponEntity.freshStack("battle_rifle"))), Component.literal("one he lacks is picked up"));
        p.discard();
        h.succeed();
    }
}
