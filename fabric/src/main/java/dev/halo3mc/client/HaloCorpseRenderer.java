package dev.halo3mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Wounds;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.loose.Fallen;
import dev.halo3mc.client.loose.Loose;
import dev.halo3mc.client.render3d.HaloAnimClock;
import dev.halo3mc.entity.HaloCorpse;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Halo's dead, lying wherever they came to rest in this player's game. */
public final class HaloCorpseRenderer extends EntityRenderer<HaloCorpse, HaloCorpseRenderer.State> {
    public static final class State extends EntityRenderState {
        Fallen fallen;
        int id;
        int whose;
        float size;
        Vec3 off = Vec3.ZERO;
        Vec3 at = Vec3.ZERO;
        String stateKey = "";
        Map<String, String> states;
        float raised;
        double now;
    }

    public HaloCorpseRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.0f;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    protected boolean affectedByCulling(HaloCorpse corpse) {
        return true;
    }

    @Override
    protected AABB getBoundingBoxForCulling(HaloCorpse corpse, float partialTick) {
        Vec3 at = Loose.INSTANCE.of(corpse).where(corpse.position());
        double reach = corpse.faction() == dev.halo3mc.entity.HaloFactions.HUNTER ? 3.5 : 2.4;
        return new AABB(at, at).inflate(reach);
    }

    @Override
    public void extractRenderState(HaloCorpse corpse, State state, float partialTick) {
        super.extractRenderState(corpse, state, partialTick);
        state.id = corpse.getId();
        state.whose = corpse.whose();
        state.size = corpse.size();
        state.fallen = Loose.INSTANCE.of(corpse);
        if (state.fallen.actor == null) {
            return;
        }
        Vec3 at = corpse.getPosition(partialTick);
        state.now = HaloAnimClock.frameSeconds(Minecraft.getInstance());
        state.at = state.fallen.pose(at, state.now);
        state.off = state.at.subtract(at);
        BlockPos light = BlockPos.containing(state.at.x, state.at.y + 0.3, state.at.z);
        state.lightCoords = LightCoordsUtil.pack(corpse.level().getBrightness(LightLayer.BLOCK, light),
                corpse.level().getBrightness(LightLayer.SKY, light));
        var made = Arms.get().body(corpse.model());
        state.raised = made == null ? 0.0f : made.raised;
        Map<String, String> states = new HashMap<>(Wounds.read(corpse.broken()));
        states.putAll(HaloMobRenderer.NO_SHIELD);
        state.states = states;
        state.stateKey = new TreeMap<>(states).toString();
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.fallen == null || state.fallen.actor == null) {
            return;
        }
        HaloActor actor = state.fallen.actor;
        actor.values.set("shield_vitality", 0.0f).set("body_vitality", 0.0f).set("shield_depleted", 1.0f).set("alive", 0.0f);
        poseStack.pushPose();
        poseStack.translate(state.off.x, state.off.y, state.off.z);
        poseStack.scale(state.size, state.size, state.size);
        poseStack.translate(0.0f, state.raised, 0.0f);
        FxModels.begin(state.id);
        actor.drawPosed(poseStack, collector, state.lightCoords, state.now, state.whose, 1.0f, state.stateKey, state.states);
        FxModels.end();
        poseStack.popPose();
        if (!state.fallen.limp()) {
            actor.sound(state.id, state.at.x, state.at.y, state.at.z, 0.7f);
        }
    }
}
