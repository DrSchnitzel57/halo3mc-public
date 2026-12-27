package dev.halo3mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.render3d.HaloAnimClock;
import dev.halo3mc.client.render3d.HaloAnimPlayers;
import dev.halo3mc.combat.HaloGear;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/** Equipment that was let go of: Halo's own model with its motions; its glow, light and hum come with the model. */
public final class HaloGearRenderer extends EntityRenderer<HaloGear, HaloGearRenderer.State> {
    /** One piece as it is drawn. */
    private static final class Shown {
        final HaloAssembly body;
        double clock = Double.NaN;
        boolean unfolded;
        double unfolds;
        int shots;

        Shown(HaloAssembly body) {
            this.body = body;
        }
    }

    public static final class State extends EntityRenderState {
        int id;
        Shown shown;
    }

    private static final HaloAnimPlayers<Shown> SHOWN = new HaloAnimPlayers<>();
    private final Matrix4f root = new Matrix4f();

    public HaloGearRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.0f;
    }

    public static void clear() {
        SHOWN.clear();
    }

    @Override
    protected AABB getBoundingBoxForCulling(HaloGear entity, float partialTick) {
        return entity.getBoundingBox().inflate(entity.kind().equals("bubble_shield") ? 6.0 : 3.0);
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(HaloGear gear, State state, float partialTick) {
        super.extractRenderState(gear, state, partialTick);
        state.id = gear.getId();
        SHOWN.bindLevel(gear.level());
        String kind = gear.kind();
        Shown s = kind.isEmpty() ? null : SHOWN.acquire(gear.getId(), gear.level().getGameTime(), () -> {
            HaloAssembly body = HaloAssembly.of(gear.hullId());
            return body == null ? null : new Shown(body);
        });
        state.shown = s;
        if (s == null) {
            return;
        }
        double now = HaloAnimClock.frameSeconds(Minecraft.getInstance());
        float dt = Double.isNaN(s.clock) ? 0.0f : (float) Math.clamp(now - s.clock, 0.0, 0.25);
        s.clock = now;
        var machine = s.body.hull.machine;
        if (gear.down() && !s.unfolded) {
            s.unfolded = true;
            s.unfolds = gear.rested < 6 ? machine.act("deploy", false) : 0.0;
        } else if (gear.down() && s.unfolds >= 0.0 && (s.unfolds -= dt) < 0.0) {
            machine.act("emitting", true);
        }
        float age = Math.clamp((gear.tickCount + partialTick) / (gear.lasts() * 20.0f), 0.0f, 1.0f);
        float left = gear.lasts() - (gear.tickCount + partialTick) / 20.0f;
        boolean cover = kind.equals("deployable_cover");
        machine.values.set("age", age).set("alive", 1.0f).set("body_vitality", 1.0f).set("death", left < 1.5f ? 1.0f : 0.0f)
                .set("phantom_power", gear.busy() ? 1.0f : 0.0f).set("phantom_on", gear.busy() ? 1.0f : 0.0f)
                .set("shield_depleted", cover && gear.covers() ? 0.0f : 1.0f)
                .set("shield_vitality", cover && gear.covers() ? 1.0f : 0.0f);
        s.body.update(dt);
        root.translation(0.0f, (float) gear.stands(), 0.0f).rotateY((float) Math.toRadians(180.0f - gear.getYRot(partialTick)))
                .rotateX((float) Math.toRadians(-gear.getXRot(partialTick)));
        s.body.place(root);
        if (cover) {
            s.body.wear(gear.covers() ? UP : DOWN);
        }
    }

    private static final java.util.Map<String, String> UP = java.util.Map.of("shield", "minor");
    private static final java.util.Map<String, String> DOWN = java.util.Map.of("shield", "drained");

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.shown == null) {
            return;
        }
        FxModels.begin(state.id);
        state.shown.body.draw(poseStack, collector, state.lightCoords);
        FxModels.end();
    }
}
