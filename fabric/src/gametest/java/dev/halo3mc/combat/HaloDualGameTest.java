package dev.halo3mc.combat;

import com.mojang.authlib.GameProfile;
import dev.halo3mc.gametest.HaloSeatRider;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Which guns go in pairs. */
public class HaloDualGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    @GameTest(structure = EMPTY, padding = 10, maxTicks = 30)
    public void onlyGunsForOneHandGoInPairs(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        HaloSeatRider player = new HaloSeatRider(level,
                new GameProfile(UUID.randomUUID(), "halo3mc-dual-grenade"));
        player.setPos(origin.getX() + 2.5, origin.getY() + 2.0, origin.getZ() + 2.5);

        ItemStack smg = new ItemStack(HaloWeapons.get("smg"));
        ItemStack pp = new ItemStack(HaloWeapons.get("plasma_pistol"));
        ItemStack needler = new ItemStack(HaloWeapons.get("needler"));

        helper.assertTrue(HaloDual.isDualWieldable(smg), "SMG must be dual-wieldable");
        helper.assertTrue(HaloDual.isDualWieldable(pp), "Plasma Pistol must be dual-wieldable");
        helper.assertFalse(HaloDual.isDualWieldable(needler), "Needler must NOT be dual-wieldable");

        player.setItemInHand(InteractionHand.MAIN_HAND, smg);
        player.setItemInHand(InteractionHand.OFF_HAND, pp);

        helper.assertTrue(HaloDual.isDualWielding(player),
                "SMG + Plasma Pistol must count as dual-wielding");
        helper.succeed();
    }
}
