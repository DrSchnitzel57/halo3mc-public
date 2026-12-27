package dev.halo3mc.client;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.combat.HaloWeaponItem;
import net.minecraft.world.item.ItemStack;

/** Turns the state of a gun into the values its counters, vents and needles read, by Halo's names. */
public final class HaloWeaponValues {
    private HaloWeaponValues() {
    }

    public static void read(HaloInputs values, ItemStack stack) {
        if (!(stack.getItem() instanceof HaloWeaponItem item)) {
            return;
        }
        HaloComponents.WeaponState state = dev.halo3mc.arms.Guns.state(stack);
        var gun = item.gun();
        int full = gun == null || gun.magazine() == null ? 0 : gun.magazine().loaded;
        int shown = Math.clamp(state.ammo(), 0, 99);
        float left = full > 0 ? Math.clamp(state.ammo() / (float) full, 0.0f, 1.0f) : 1.0f;
        values.set("primary_ammunition_ones", shown % 10 / 10.0f)
                .set("primary_ammunition_tens", shown / 10 / 10.0f)
                .set("primary_ammunition", left)
                .set("heat", Math.clamp(state.heat(), 0.0f, 1.0f))
                .set("overheated", state.heat() >= 1.0f ? 1.0f : 0.0f)
                .set("ready", 1.0f);
    }
}
