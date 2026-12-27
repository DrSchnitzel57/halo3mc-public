package dev.halo3mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.render3d.HaloAnimPlayers;
import dev.halo3mc.client.render3d.HaloFallbackBox;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;

/** Draws Halo's vehicles. All the work of posing one is in {@link HaloRide}. */
public class HaloVehicleRenderer extends EntityRenderer<HaloVehicleEntity, HaloVehicleRenderState> {
    private static final HaloAnimPlayers<HaloRide> RIDES = new HaloAnimPlayers<>();

    public HaloVehicleRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0f;
    }

    /**
     * The vehicle as it is drawn this frame. Riders ask too, and whoever comes first poses it for all.
     *
     * @return null while the resource packs lack it
     */
    public static HaloRide ride(HaloVehicleEntity vehicle, float partialTick) {
        RIDES.bindLevel(vehicle.level());
        HaloRide ride = RIDES.acquire(vehicle.getId(), vehicle.level().getGameTime(), () -> HaloRide.of(vehicle.vehicleId()));
        if (ride == null) {
            RIDES.release(vehicle.getId());
            return null;
        }
        ride.update(vehicle, partialTick);
        return ride;
    }

    /** Forgets every posed vehicle; their models may be about to change. */
    public static void clear() {
        RIDES.clear();
    }

    @Override
    protected AABB getBoundingBoxForCulling(HaloVehicleEntity entity, float partialTick) {
        double wide = entity.spread();
        return entity.getBoundingBox().inflate(wide, Math.max(8.0, wide * 0.6), wide);
    }

    @Override
    public HaloVehicleRenderState createRenderState() {
        return new HaloVehicleRenderState();
    }

    @Override
    public void extractRenderState(HaloVehicleEntity entity, HaloVehicleRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.entity = entity.getId();
        state.ride = ride(entity, partialTick);
        if (state.ride != null) {
            state.x = state.ride.x;
            state.y = state.ride.y;
            state.z = state.ride.z;
            state.lightCoords = state.ride.light.around(entity.level(), entity.position(), entity.getBbWidth() * 0.6,
                    entity.getBbHeight() + 0.6);
        }
    }

    @Override
    public void submit(HaloVehicleRenderState state, PoseStack poseStack, SubmitNodeCollector collector,
                       CameraRenderState camera) {
        if (state.ride == null) {
            HaloFallbackBox.submit(poseStack, collector, Math.max(1.2f, state.boundingBoxWidth),
                    Math.max(0.9f, state.boundingBoxHeight), Math.max(1.2f, state.boundingBoxWidth * 1.5f), 0xFF8894A8);
            return;
        }
        if (state.isInvisible) {
            return;
        }
        FxModels.begin(state.entity);
        state.ride.draw(poseStack, collector, state.lightCoords);
        FxModels.end();
    }
}
