package dev.halo3mc.combat;

import dev.halo3mc.HaloComponents;
import net.minecraft.core.BlockPos;

/** What is in a gun that lies on the ground, and how it lies; apart from {@link HaloGroundWeaponEntity}, which needs a running game. */
public final class HaloWeaponBundles {
    private HaloWeaponBundles() {}

    /**
     * What is in a gun lying on the ground.
     *
     * @param left rounds in the magazine of whoever dropped it; -1 for one nobody has fired
     */
    public static HaloComponents.WeaponState dropState(String weaponId, int left) {
        var w = dev.halo3mc.arms.Arms.get().weapon(HaloWeaponItem.kitId(weaponId));
        var m = w == null ? null : w.magazine();
        if (m == null) {
            float battery = left < 0 ? 1f : 0.5f + 0.5f * ((left * 37 + weaponId.hashCode() & 0xFF) / 255f);
            return new HaloComponents.WeaponState(0, 0, 0f, 0, battery, false, 0);
        }
        return new HaloComponents.WeaponState(left < 0 ? m.loaded : Math.min(m.loaded, left), m.spareAtFirst, 0f, 0);
    }

    /** Always the same for a place, so that the next gun lies as the last one did. */
    public static float yawFromSpot(BlockPos pos, long salt) {
        long h = pos.asLong() * 31 + salt;
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        return (float) Math.floorMod(h, 360L);
    }
}
