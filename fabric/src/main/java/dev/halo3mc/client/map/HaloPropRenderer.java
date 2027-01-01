package dev.halo3mc.client.map;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.render3d.HaloAnimClock;
import dev.halo3mc.client.render3d.HaloAnimPlayers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/** What stands about in Halo's maps, with its lights, hums and beams, which come with the model. */
public final class HaloPropRenderer extends EntityRenderer<HaloProp, HaloPropRenderer.State> {
    private static final class Shown {
        final HaloAssembly body;
        final String what;
        final dev.halo3mc.arena.Machine machine;
        final dev.halo3mc.arms.Frame.Device device;
        double clock = Double.NaN;
        /** Its power, 0 to 1, and the value of its own: both take their time. */
        float power = -1.0f;
        float value = Float.NaN;
        /** Which way the gate went last; null before it was first seen. */
        Boolean open;

        Shown(HaloAssembly body, String what, HaloProp of) {
            this.body = body;
            this.what = what;
            machine = of.machine();
            device = of.device();
        }
    }

    public static final class State extends EntityRenderState {
        int id;
        Shown shown;
    }

    private static final HaloAnimPlayers<Shown> SHOWN = new HaloAnimPlayers<>();
    private final Matrix4f root = new Matrix4f();

    public HaloPropRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.0f;
    }

    @Override
    protected AABB getBoundingBoxForCulling(HaloProp entity, float partialTick) {
        String id = entity.what();
        double pad = id.contains("frigate") ? 320.0
                : (id.contains("pelican") || id.contains("phantom") || id.contains("forerunner_door")) ? 36.0 : 6.0;
        AABB box = entity.getBoundingBox().inflate(pad);
        // A lift is where it has gone to, not where it was put.
        return box.minmax(box.move(entity.moved(partialTick)));
    }

    /** Something large stands in the light that is around it, not in that of the one block its middle is in. */
    @Override
    protected int getSkyLightLevel(HaloProp prop, net.minecraft.core.BlockPos at) {
        int light = super.getSkyLightLevel(prop, at);
        if (light < 15 && prop.what().contains("/tower/")) {
            for (int i = 0; i < 4; i++) {
                light = Math.max(light, super.getSkyLightLevel(prop, at.offset((i & 1) == 0 ? i * 40 - 40 : 0, 40, (i & 1) == 1 ? i * 40 - 80 : 0)));
            }
        }
        return light;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(HaloProp prop, State state, float partialTick) {
        super.extractRenderState(prop, state, partialTick);
        state.id = prop.getId();
        SHOWN.bindLevel(prop.level());
        String what = prop.what();
        Shown s = what.isEmpty() ? null : SHOWN.acquire(prop.getId(), prop.level().getGameTime(), () -> {
            HaloAssembly body = HaloAssembly.of(prop.look());
            return body == null ? null : new Shown(body, what, prop);
        });
        state.shown = s;
        if (s == null) {
            return;
        }
        double now = HaloAnimClock.frameSeconds(Minecraft.getInstance());
        float dt = Double.isNaN(s.clock) ? 0.0f : (float) Math.clamp(now - s.clock, 0.0, 0.25);
        s.clock = now;
        s.body.hull.machine.values.set("alive", 1.0f).set("body_vitality", 1.0f).set("phantom_on", 1.0f);
        s.power = s.power < 0.0f || Float.isNaN(s.power) ? prop.dead() ? 0.0f : 1.0f : Math.clamp(s.power + (prop.dead() ? -dt : dt) / 0.5f, 0.0f, 1.0f);
        s.body.hull.machine.values.set("power", s.power);
        if (!prop.value().isEmpty()) {
            String[] set = prop.value().split(" ");
            float to = Float.parseFloat(set[1]), step = dt * 20.0f / Math.max(1.0f, Float.parseFloat(set[2]));
            s.value = Float.isNaN(s.value) ? to : s.value + Math.clamp(to - s.value, -step, step);
            s.body.hull.machine.values.set(set[0], s.value);
        }
        if (s.device != null) {
            s.body.hull.machine.values.set("position", prop.position(partialTick));
        }
        s.body.wear(prop.broken());
        s.body.update(dt);
        dev.halo3mc.arena.Machine machine = s.machine;
        // The hangar has no baked level lighting in an Overworld. A low fill keeps the deck legible.
        if (prop.offset().lengthSquared() != 0) {
            state.lightCoords = net.minecraft.util.LightCoordsUtil.lightCoordsWithEmission(state.lightCoords, 11);
        }
        root.translation(prop.offset());
        if (Minecraft.getInstance().gui.screen() instanceof dev.halo3mc.client.story.CutsceneScreen screen) {
            var move = screen.propOffset(prop);
            root.translate((float) move.x, (float) move.y, (float) move.z);
        }
        root.rotate(prop.turn());
        if (machine != null && s.body.hull.machine.graph != null) {
            s.body.hull.machine.stand(machine.motion, prop.position(partialTick));
        }
        s.body.place(root);
        dev.halo3mc.arms.Frame.Device device = s.device;
        if (device != null) {
            if (s.open != null && s.open != prop.open()) {
                String own = prop.open() ? device.opens() : device.shuts();
                String sound = !own.isEmpty() ? own : machine != null && machine.motion.sounds.length > 0 ? machine.motion.sounds[0].path() : "";
                if (!sound.isEmpty()) {
                    dev.halo3mc.client.sound.HaloSound.play(sound, dev.halo3mc.client.sound.HaloSound.at(prop.getX(), prop.getY(), prop.getZ()), 1.0f, false, prop.getId());
                }
            }
            s.open = prop.open();
        }
    }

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
