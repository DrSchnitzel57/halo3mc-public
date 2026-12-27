package dev.halo3mc.client;

import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;

/** Where the hooks and mounts of big machines are in the picture being drawn, for what hangs from them. */
public final class Hooks {
    private Hooks() {
    }

    /**
     * @param origin gets the point {@code out} is counted from
     * @return null when it is not drawn or has no marker of that name
     */
    public static Matrix4f spot(Entity carrier, String marker, float partial, double[] origin, Matrix4f out) {
        if (carrier instanceof HaloScarab scarab) {
            return HaloScarabRenderer.spot(scarab, marker, partial, origin, out);
        }
        HaloRide ride = carrier instanceof HaloVehicleEntity vehicle && !vehicle.hooked() ? HaloVehicleRenderer.ride(vehicle, partial) : null;
        if (ride == null) {
            return null;
        }
        origin[0] = ride.x;
        origin[1] = ride.y;
        origin[2] = ride.z;
        return ride.body.hull.machine.marker(marker, out);
    }
}
