package dev.halo3mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.client.fx.FxImpact;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.fx.FxWorld;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.ScarabPose;
import dev.halo3mc.scarab.ScarabRig;
import dev.halo3mc.scarab.ScarabStance;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Draws a Scarab with its guns and shields, on the same bones people stand on. */
public class HaloScarabRenderer extends EntityRenderer<HaloScarab, HaloScarabRenderState> {
    /** What is kept for one Scarab between frames. */
    private static final class Machine {
        HaloAssembly body;
        ScarabPose pose;
        final BigLight light = new BigLight();
        long seen;
        Vec3 drawnAt;
        /** The frames its motions had got to when it was last drawn; NaN for one not playing. */
        float marched = Float.NaN, dropped = Float.NaN, buckled = Float.NaN, wobbled = Float.NaN;
        /** Its bones in the picture being drawn, worked out once for everything that hangs from them. */
        ScarabPose hooks;
        final ScarabStance stance = new ScarabStance();
        double posed = Double.NaN;
    }

    /** Where one of its markers is in the picture being drawn; null when it has none of that name. */
    static Matrix4f spot(HaloScarab scarab, String marker, float partial, double[] origin, Matrix4f out) {
        ScarabRig rig = ScarabRig.get();
        if (rig == null || !scarab.hullSolid()) {
            return null;
        }
        Machine m = MACHINES.computeIfAbsent(scarab, s -> new Machine());
        if (m.hooks == null) {
            m.hooks = new ScarabPose(rig);
        }
        double now = scarab.tickCount + (double) partial;
        if (now != m.posed) {
            m.posed = now;
            m.hooks.solve(scarab.shown(partial, m.stance));
        }
        origin[0] = m.stance.x;
        origin[1] = m.stance.y;
        origin[2] = m.stance.z;
        return m.hooks.marker(marker, out);
    }

    private static final String GUN = "gun";
    private static final Map<HaloScarab, Machine> MACHINES = new WeakHashMap<>();

    public HaloScarabRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.0f;
    }

    @Override
    protected boolean affectedByCulling(HaloScarab scarab) {
        return false;
    }

    @Override
    protected AABB getBoundingBoxForCulling(HaloScarab scarab, float partialTick) {
        return scarab.getBoundingBox().inflate(40.0);
    }

    @Override
    public HaloScarabRenderState createRenderState() {
        return new HaloScarabRenderState();
    }

    @Override
    public void extractRenderState(HaloScarab scarab, HaloScarabRenderState state, float partialTick) {
        super.extractRenderState(scarab, state, partialTick);
        state.scarab = scarab;
        scarab.shown(partialTick, state.stance);
        // Drawn from the stance itself, so the hull and whoever rides it move as one.
        state.x = state.stance.x;
        state.y = state.stance.y;
        state.z = state.stance.z;
    }

    @Override
    public void submit(HaloScarabRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        HaloScarab scarab = state.scarab;
        ScarabRig rig = ScarabRig.get();
        if (rig == null || !scarab.hullSolid()) {
            return;
        }
        Machine m = MACHINES.computeIfAbsent(scarab, s -> new Machine());
        if (m.body == null) {
            m.body = HaloAssembly.of("scarab");
            m.pose = new ScarabPose(rig);
            if (m.body == null) {
                return;
            }
        }
        m.body.wear(scarab.brokenRegions());
        long now = System.nanoTime();
        float dt = m.seen == 0 ? 0.0f : Math.min(0.1f, (now - m.seen) / 1.0e9f);
        m.seen = now;
        boolean alive = scarab.stage() != HaloScarab.Stage.WRECK;
        HaloInputs in = m.body.hull.machine.values;
        in.set("alive", alive ? 1.0f : 0.0f).set("body_vitality", alive ? 1.0f : 0.0f).set("one", 1.0f)
                .set("buckle", state.stance.buckle).set("phantom_on", alive ? 1.0f : 0.0f).set("phantom_power", alive ? 1.0f : 0.0f)
                .set("primary_charged", Math.min(1.0f, state.stance.beam))
                .set("primary_rate_of_fire", state.stance.beam > 1.0f ? 1.0f : 0.0f);
        HaloAssembly.Part gun = m.body.at(GUN);
        var bones = m.pose.solve(state.stance);
        org.joml.Matrix4f mount = gun == null ? null : m.pose.marker(GUN, new org.joml.Matrix4f());
        if (mount != null) {
            // Seen from its mount, which sways with the hull, or it would point past what it shoots at.
            var way = mount.invertAffine().transformDirection(Vec3.directionFromRotation(-state.stance.gunPitch, state.stance.yaw + state.stance.gunYaw).toVector3f()).normalize();
            gun.machine.aimYaw = (float) Math.atan2(-way.x, -way.z);
            gun.machine.aimPitch = (float) Math.asin(Math.clamp(way.y, -1.0f, 1.0f));
        }
        m.body.update(dt);
        m.body.place(bones);
        m.drawnAt = new Vec3(state.stance.x, state.stance.y, state.stance.z);
        announce(m, rig, scarab, state.stance);
        FxModels.begin(scarab.getId());
        m.body.draw(poseStack, collector, m.light.around(scarab.level(), m.drawnAt, 16.0, 30.0), part -> (alive || part == m.body.hull) && scarab.wears(part.mount));
        FxModels.end();
    }

    /** Steps, groans and alarms: what Halo's own motions announce, at the very frame they show it. */
    private static void announce(Machine m, ScarabRig rig, HaloScarab scarab, ScarabStance s) {
        boolean stands = s.drop <= 0.0f && s.buckle <= 0.0f && s.dead <= 0.0f;
        boolean turns = Math.abs(s.turn) > Math.abs(s.forward);
        m.marched = pass(m, scarab, s, turns ? rig.turning(s.turn > 0.0f) : rig.march(), m.marched,
                stands && s.march > 0.3f ? s.phase : Float.NaN, ScarabRig.CYCLE);
        m.dropped = pass(m, scarab, s, rig.drop(), m.dropped, s.drop > 0.5f ? s.fall : Float.NaN, 0.0f);
        m.buckled = pass(m, scarab, s, rig.buckle(), m.buckled, s.buckle > 0.0f ? s.buckle * (rig.buckle().frames - 1) : Float.NaN, 0.0f);
        float loop = rig.wobble().frames - 1;
        m.wobbled = pass(m, scarab, s, rig.wobble(), m.wobbled, s.wobble > 0.0f ? s.idle % loop : Float.NaN, loop);
    }

    /** @param loop frames until it starts over, or 0 */
    private static float pass(Machine m, HaloScarab scarab, ScarabStance s, HaloMotions.Motion motion, float from, float to, float loop) {
        if (!Float.isNaN(from) && !Float.isNaN(to) && from != to) {
            for (HaloMotions.Cue c : motion.sounds) {
                if (between(from, to, c.frame(), loop)) {
                    Vec3 at = spot(m, s, c.marker());
                    HaloSound.play(c.path(), HaloSound.at(at.x, at.y, at.z), 1.0f, false, scarab.getId());
                }
            }
            for (HaloMotions.Cue c : motion.effects) {
                if (between(from, to, c.frame(), loop)) {
                    FxWorld.INSTANCE.play(c.path(), new FxImpact(spot(m, s, c.marker()), new Vec3(0, 1, 0), Vec3.ZERO, 1.0f, 1.0f));
                }
            }
        }
        return to;
    }

    private static boolean between(float from, float to, float frame, float loop) {
        if (to >= from) {
            return to - from < 8.0f && frame > from && frame <= to;
        }
        return loop > 0.0f && from - to > loop * 0.5f && (frame > from || frame <= to);
    }

    private static Vec3 spot(Machine m, ScarabStance s, String marker) {
        Matrix4f at = m.pose.marker(marker, new Matrix4f());
        return at == null ? new Vec3(s.x, s.y + 14.0, s.z) : new Vec3(s.x + at.m30(), s.y + at.m31(), s.z + at.m32());
    }

    // ------------------------------------------------------------------ for shots at it

    /** Every piece of one as it was last drawn, or null. */
    static List<Bodies.Shell> shells(HaloScarab scarab, double[] origin) {
        Machine m = MACHINES.get(scarab);
        if (m == null || m.body == null || m.drawnAt == null || System.nanoTime() - m.seen > 500_000_000L) {
            return null;
        }
        origin[0] = m.drawnAt.x;
        origin[1] = m.drawnAt.y;
        origin[2] = m.drawnAt.z;
        return m.body.shells();
    }
}
