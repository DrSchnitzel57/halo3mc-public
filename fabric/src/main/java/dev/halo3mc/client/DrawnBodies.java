package dev.halo3mc.client;

import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4fc;

/** Shots strike what is on screen: every body with the bones it was last drawn with. */
final class DrawnBodies implements Bodies.Poser {
    @Override
    public Function<String, Matrix4fc> bones(Entity entity, Body body, double[] origin) {
        return FxModels.bones(entity, body.model, origin);
    }

    @Override
    public List<Bodies.Shell> shells(Entity entity, double[] origin) {
        if (entity instanceof HaloScarab scarab) {
            return HaloScarabRenderer.shells(scarab, origin);
        }
        if (entity instanceof HaloVehicleEntity vehicle) {
            HaloRide ride = HaloVehicleRenderer.ride(vehicle, Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
            if (ride != null) {
                origin[0] = ride.x;
                origin[1] = ride.y;
                origin[2] = ride.z;
                return ride.body.shells();
            }
        }
        return null;
    }
}
