package dev.halo3mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.loose.Loose;
import dev.halo3mc.client.loose.LyingGun;
import dev.halo3mc.client.render3d.Halo3Models;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Guns on the ground, lying the way they fell. */
public final class HaloGroundWeaponRenderer extends EntityRenderer<HaloGroundWeaponEntity, HaloGroundWeaponRenderer.State> {
    public static final class State extends EntityRenderState {
        HaloGroundWeaponEntity entity;
        LyingGun gun;
        Vec3 at = Vec3.ZERO;
    }

    public HaloGroundWeaponRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    private static LyingGun gun(HaloGroundWeaponEntity entity) {
        return Loose.INSTANCE.of(entity, entity.getItem().getItem() instanceof dev.halo3mc.combat.HaloEquipmentItem gear ? "equipment_" + gear.equipmentId()
                : Halo3Models.modelId(entity.getItem()));
    }

    @Override
    protected AABB getBoundingBoxForCulling(HaloGroundWeaponEntity entity, float partialTick) {
        LyingGun gun = gun(entity);
        Vec3 at = gun == null ? entity.position() : gun.where(entity.position());
        return new AABB(at, at).inflate(1.3);
    }

    @Override
    public void extractRenderState(HaloGroundWeaponEntity entity, State state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.entity = entity;
        state.at = entity.getPosition(partialTick);
        state.gun = gun(entity);
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        super.submit(state, poseStack, collector, camera);
        if (state.gun != null) {
            state.gun.draw(state.entity, state.at, poseStack, collector, state.lightCoords);
        }
    }
}
