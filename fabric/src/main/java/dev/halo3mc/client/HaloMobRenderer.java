package dev.halo3mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.motion.HaloBody;
import dev.halo3mc.client.render3d.HaloAnimClock;
import dev.halo3mc.client.render3d.HaloAnimPlayers;
import dev.halo3mc.client.render3d.HaloFallbackBox;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;

/**
 * Draws the Covenant, Flood, Sentinels and Marines: Bungie's models moving by Bungie's animation graphs
 * ({@link HaloBody}). The server says what each one is doing; this turns it into Halo's names for it.
 */
public class HaloMobRenderer extends EntityRenderer<HaloMobEntity, HaloMobRenderState> {
    static final Map<String, String> NO_SHIELD = Map.of("shield", "drained");

    /** How far somebody is tipped over whom another one has on his shoulder, and how high his hip is. */
    private static final float SLUNG = -98.0f, HIP = 3.05f;

    private final HaloAnimPlayers<HaloActor> actors = new HaloAnimPlayers<>();

    public HaloMobRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0f;
    }

    @Override
    public HaloMobRenderState createRenderState() {
        return new HaloMobRenderState();
    }

    @Override
    public void extractRenderState(HaloMobEntity mob, HaloMobRenderState state, float partialTick) {
        super.extractRenderState(mob, state, partialTick);
        state.faction = mob.faction().id();
        state.guise = mob.guise();
        state.weapon = mob.weaponId().isEmpty() ? null : mob.weaponId();
        state.entityId = mob.getId();
        state.act = mob.act();
        state.stance = mob.stance();
        state.ping = mob.ping();
        state.shots = mob.shots();
        state.berserk = mob.isBerserk();
        state.ready = mob.ready();
        state.alive = mob.isAlive();
        state.friend = !mob.hostileToPlayer();
        state.named = mob.getCustomName() == null ? "" : dev.halo3mc.story.Script.who(mob.getCustomName().getString());
        state.shieldUp = mob.hasShield();
        state.shield = mob.shieldFraction();
        state.health = mob.getHealth() / Math.max(1.0f, mob.getMaxHealth());
        state.aimYaw = mob.getViewYRot(partialTick);
        state.aimPitch = -Mth.lerp(partialTick, mob.xRotO, mob.getXRot());
        state.vx = (mob.getX() - mob.xo) * 20.0;
        state.vy = (mob.getY() - mob.yo) * 20.0;
        state.vz = (mob.getZ() - mob.zo) * 20.0;
        state.ground = mob.onGround() || mob.isPassenger() || mob.isNoGravity() || Math.abs(mob.getY() - mob.yo) < 1.0e-3;
        state.scale = mob.getScale();
        state.suppressVisual = mob.isVisualSuppressed();
        state.broken = mob.brokenRegions();
        state.ride = null;
        state.y += mob.drawnOff(partialTick);
        if (mob.getVehicle() instanceof HaloVehicleEntity vehicle) {
            state.seat = vehicle.seatIndexOf(mob);
            state.doing = vehicle.crew().of(mob);
            state.ride = state.seat < 0 ? null : HaloVehicleRenderer.ride(vehicle, partialTick);
        }
        state.slung = mob.getVehicle() instanceof HaloMobEntity;
        if (mob.getVehicle() instanceof HaloMobEntity by) {
            // Over somebody's shoulder, with the head behind him.
            state.slungYaw = Mth.rotLerp(partialTick, by.yBodyRotO, by.yBodyRot);
            state.aimYaw = state.slungYaw + 180.0f;
            state.aimPitch = 0.0f;
            state.vx = state.vy = state.vz = 0.0;
        }
        if (state.ride != null) {
            state.x = state.ride.x;
            state.y = state.ride.y;
            state.z = state.ride.z;
        }
    }

    @Override
    public void submit(HaloMobRenderState state, PoseStack poseStack, SubmitNodeCollector collector,
                       CameraRenderState camera) {
        if (state.suppressVisual) {
            return;
        }
        HaloFactions faction = HaloFactions.isKnown(state.faction)
                ? HaloFactions.byId(state.faction) : HaloFactions.byId("grunt");
        Minecraft mc = Minecraft.getInstance();
        actors.bindLevel(mc.level);
        long tick = mc.level != null ? mc.level.getGameTime() : 0L;
        HaloActor actor = actors.acquire(state.entityId, tick, () -> HaloActor.of(state.guise, faction.modelId()));
        if (actor == null) {
            HaloFallbackBox.submit(poseStack, collector, Math.max(0.5f, state.boundingBoxWidth * 0.9f),
                    Math.max(0.8f, state.boundingBoxHeight), Math.max(0.5f, state.boundingBoxWidth * 0.9f), 0xFF8090A0);
            return;
        }
        pose(actor, state, faction);
        actor.body.face = !actor.face.isEmpty() && state.alive ? p -> dev.halo3mc.client.film.act.InPlay.face(state.entityId, p, HaloAnimClock.frameSeconds(mc)) : null;
        if (!actor.coloured) {
            // A black figure is nobody: he is there when his pictures are, which takes a moment the first time.
            double now = HaloAnimClock.frameSeconds(mc);
            actor.seenFirst = Double.isNaN(actor.seenFirst) ? now : actor.seenFirst;
            actor.coloured = actor.mesh.look().prepare() || now - actor.seenFirst > 2.5;
            if (!actor.coloured) {
                return;
            }
        }
        poseStack.pushPose();
        poseStack.scale(state.scale, state.scale, state.scale);
        if (state.slung) {
            float turn = (float) Math.toRadians(state.slungYaw);
            poseStack.mulPose(new org.joml.Matrix4f().rotateY(-turn).rotateX((float) Math.toRadians(SLUNG)).rotateY(turn).translate(0.0f, -HIP, 0.0f));
        }
        var made = dev.halo3mc.arms.Arms.get().body(faction.modelId());
        if (made != null && made.raised > 0.0f) {
            poseStack.translate(0.0f, made.raised, 0.0f);
        }
        if (state.alive && state.ride == null && !state.slung && mc.player != null) {
            double now = HaloAnimClock.frameSeconds(mc);
            actor.body.update(now);
            String who = state.named.isEmpty() ? state.faction : state.named;
            actor.waves = dev.halo3mc.client.film.act.InPlay.acts(new dev.halo3mc.client.film.act.InPlay.State(state.entityId, who, actor.face, actor.body.held, state.friend, !state.ready && state.act.isEmpty() && !state.berserk, state.vx * state.vx + state.vz * state.vz < 0.1, new net.minecraft.world.phys.Vec3(state.x, state.y, state.z),
                    state.scale, made == null ? 0.0f : made.raised, actor.body.facing), actor.body.skeleton, actor.body.graph, actor.body.bones, mc.player.getEyePosition(), now);
        } else {
            actor.waves = 0.0f;
        }
        boolean bare = !state.shieldUp;
        if (actor.broken != state.broken || actor.bare != bare) {
            actor.broken = state.broken;
            actor.bare = bare;
            Map<String, String> states = new java.util.HashMap<>(state.broken);
            if (bare) {
                states.putAll(NO_SHIELD);
            }
            actor.states = states.isEmpty() ? null : states;
            actor.stateKey = states.isEmpty() ? "" : new java.util.TreeMap<>(states).toString();
        }
        FxModels.begin(state.entityId);
        actor.size = state.scale;
        actor.lifted = made == null ? 0.0f : made.raised;
        actor.drawnFrom = new net.minecraft.world.phys.Vec3(state.x, state.y, state.z);
        dev.halo3mc.client.loose.Fallen.saw(state.entityId, actor);
        float hidden = dev.halo3mc.client.model.Camo.INSTANCE.over(state.entityId, state.isInvisible);
        Runnable draw = () -> dev.halo3mc.client.model.Camo.INSTANCE.under(hidden, () -> actor.draw(poseStack, collector, state.lightCoords,
                HaloAnimClock.frameSeconds(mc), state.entityId, 1.0f, actor.stateKey, actor.states));
        if (made != null && made.shield > 0.0f) {
            dev.halo3mc.client.model.Shimmer.INSTANCE.around(state.entityId, actor.object, state.shield, false, draw);
        } else {
            draw.run();
        }
        FxModels.end();
        poseStack.popPose();
        actor.sound(state.entityId, state.x, state.y, state.z, 0.7f);
    }

    /** Tells a body what its creature is doing. */
    private static void pose(HaloActor actor, HaloMobRenderState state, HaloFactions faction) {
        HaloBody body = actor.body;
        String stance = !state.stance.isEmpty() && body.graph.modes().contains(state.stance) ? state.stance
                : state.berserk && body.graph.modes().contains("berserk") ? "berserk"
                : !state.ready && body.graph.holds("patrol", body.held) ? "patrol" : "combat";
        body.mode = stance;
        boolean seated = actor.sit(state.ride, state.seat, state.doing, state.scale);
        actor.hold(seated && !body.mode.contains("_p") ? null : state.weapon, false);
        body.relaxed = !state.ready;
        body.aimYaw = state.aimYaw;
        body.aimPitch = state.aimPitch;
        body.vx = state.vx;
        body.vy = state.vy;
        body.vz = state.vz;
        body.ground = state.ground;
        actor.values.set("shield_vitality", state.shield).set("body_vitality", state.health)
                .set("shield_depleted", state.shieldUp ? 0.0f : 1.0f).set("alive", state.alive ? 1.0f : 0.0f);

        float roll = Mth.frac(state.shots * 0.618034f + state.entityId * 0.37f);
        if (actor.lastShots >= 0 && state.shots != actor.lastShots) {
            body.act("fire_1", 0.0f, roll);
            actor.fired();
        }
        actor.lastShots = state.shots;
        if (state.ping != actor.lastPing) {
            if (actor.lastPing >= 0 && state.alive) {
                HaloMotions.Motion wince = body.graph.hurt(stance, body.held, body.kind, "s_ping", state.ping % 8);
                if (wince != null) {
                    body.start(HaloMotions.variant(wince, roll), "wince", 0.0f);
                }
            }
            actor.lastPing = state.ping;
        }
        if (!state.act.equals(actor.lastAct)) {
            HaloMotions.Motion m = state.act.isEmpty() ? null : body.graph.named(state.act.substring(0, state.act.lastIndexOf('#')));
            if (m != null) {
                body.start(m, "act", 0.0f);
            }
            actor.lastAct = state.act;
        }
    }
}
