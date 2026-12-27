package dev.halo3mc.combat;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** A gun in each hand: the right one on the fire key, the left one on the use key. Halo's own files say which guns are small enough. */
public final class HaloDual {
    private HaloDual() {
    }

    public static boolean isDualWieldable(ItemStack stack) {
        return stack != null && stack.getItem() instanceof HaloWeaponItem item && item.gun() != null && item.gun().canPair();
    }

    /** Whether he holds such a gun in both hands. */
    public static boolean isDualWielding(Player player) {
        return player != null && isDualWieldable(player.getMainHandItem()) && isDualWieldable(player.getOffhandItem());
    }
}
