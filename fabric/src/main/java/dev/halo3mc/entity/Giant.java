package dev.halo3mc.entity;

import dev.halo3mc.arms.Arms;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** A machine so big that people shoot at it rather than at whoever is inside: a Scarab, a Phantom. */
public interface Giant {
    HaloFactions.Team side();

    /** Whether there is any sense in shooting at it now. */
    boolean fights();

    /** The places its own file has people aim at, the way it stands now. */
    List<Vec3> weak();

    /** What somebody at a place does best to aim at: the nearest weak place, or its middle when it has none. */
    default Vec3 weak(Vec3 from) {
        Vec3 best = null;
        double least = Double.MAX_VALUE;
        for (Vec3 at : weak()) {
            double far = at.distanceToSqr(from);
            if (far < least) {
                least = far;
                best = at;
            }
        }
        return best != null ? best : ((Entity) this).getBoundingBox().getCenter();
    }

    /** Whether a weapon is meant for things this big: it goes off with a blast, or burns through armour. */
    static boolean minds(Arms.Weapon weapon) {
        if (weapon == null || weapon.barrels.isEmpty()) {
            return false;
        }
        return weapon.path.matches(".*(rocket|missile|spartan_laser|scorpion|cannon|fuel_rod|flak|gauss|hornet|wraith|banshee|bomb).*");
    }
}
