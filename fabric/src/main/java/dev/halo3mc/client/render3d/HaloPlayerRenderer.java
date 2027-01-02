package dev.halo3mc.client.render3d;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.HaloComponents;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.HaloActor;
import dev.halo3mc.client.match.MatchClient;
import dev.halo3mc.client.HaloHitReactions;
import dev.halo3mc.client.HaloRide;
import dev.halo3mc.client.HaloVehicleRenderer;
import dev.halo3mc.client.HaloWeaponValues;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.motion.HaloBody;
import dev.halo3mc.combat.HaloDual;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/**
 * Players as Spartans, Elites or Flood: Halo's body and motions in place of vanilla's. Shadow, name tag and
 * hitbox stay vanilla's own.
 */
public final class HaloPlayerRenderer extends AvatarRenderer<AbstractClientPlayer> {
    private static final float PER_SECOND = 20.0f;

    private final String model;
    private final Halo3Mesh mesh;
    private final HaloAnimPlayers<HaloActor> actors = new HaloAnimPlayers<>();
    private final Matrix4f hand = new Matrix4f();

    public HaloPlayerRenderer(EntityRendererProvider.Context context, HaloSpartanMode.Appearance appearance) {
        super(context, false);
        this.mesh = Halo3Models.avatar(appearance);
        this.model = Halo3Models.player(appearance, MatchClient.plays());
        shadowRadius = 0.0f;
    }

    /** The player does not see himself, but he sees his shadow. */
    public static void ownShadow(PoseStack poseStack, SubmitNodeCollector collector) {
        Minecraft mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.mainCamera();
        if (mc.player == null || camera.isDetached() || camera.entity() != mc.player || mc.player.isSpectator() || mc.player.isPassenger()
                || !(mc.getEntityRenderDispatcher().getRenderer(mc.player) instanceof HaloPlayerRenderer own) || own.mesh == null) {
            return;
        }
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var state = own.createRenderState(mc.player, partial);
        dev.halo3mc.client.model.Shadows.INSTANCE.alone(() -> {
            poseStack.pushPose();
            poseStack.translate(state.x - camera.position().x, state.y - camera.position().y, state.z - camera.position().z);
            own.submit(state, poseStack, collector, mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState);
            poseStack.popPose();
        });
    }

    public boolean usesBody(Halo3Mesh mesh) {
        return this.mesh == mesh;
    }

    private static final class State extends AvatarRenderState {
        /** The vehicle under this player, or null on foot. */
        HaloRide ride;
        int seat;
        float aimYaw;
        float aimPitch;
        double vx;
        double vy;
        double vz;
        dev.halo3mc.vehicle.HaloCrew.Rider doing;
        boolean ground;
        boolean dual;
        boolean light;
        float health;
        float shield;
    }

    @Override
    public AvatarRenderState createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(AbstractClientPlayer player, AvatarRenderState into, float partialTick) {
        super.extractRenderState(player, into, partialTick);
        if (!(into instanceof State state)) {
            return;
        }
        state.aimYaw = player.getViewYRot(partialTick);
        state.aimPitch = -player.getViewXRot(partialTick);
        state.vx = (player.getX() - player.xo) * PER_SECOND;
        state.vy = (player.getY() - player.yo) * PER_SECOND;
        state.vz = (player.getZ() - player.zo) * PER_SECOND;
        state.ground = player.onGround() || player.isPassenger() || player.getAbilities().flying;
        state.dual = HaloDual.isDualWielding(player);
        state.light = dev.halo3mc.combat.Flashlight.on(player);
        state.shield = dev.halo3mc.HaloShields.seen(player);
        state.health = player.getHealth() / Math.max(1.0f, player.getMaxHealth());
        state.ride = null;
        if (player.getVehicle() instanceof HaloVehicleEntity vehicle) {
            state.seat = vehicle.seatIndexOf(player);
            state.doing = vehicle.crew().of(player);
            state.ride = state.seat < 0 ? null : HaloVehicleRenderer.ride(vehicle, partialTick);
        }
        if (state.ride != null) {
            // Drawn from the vehicle as it is drawn, not from where the last tick left both.
            state.x = state.ride.x;
            state.y = state.ride.y;
            state.z = state.ride.z;
        }
    }

    @Override
    protected boolean shouldRenderLayers(AvatarRenderState state) {
        return false;
    }

    @Override
    public Identifier getTextureLocation(AvatarRenderState state) {
        return state.skin.body().texturePath();
    }

    @Override
    public void submit(AvatarRenderState into, PoseStack poseStack, SubmitNodeCollector collector,
                       CameraRenderState camera) {
        Minecraft mc = Minecraft.getInstance();
        actors.bindLevel(mc.level);
        // In the inventory stands a second one of him, who looks at the pointer.
        boolean figure = dev.halo3mc.client.item.Showcase.on();
        if (figure && into instanceof State s) {
            s.aimYaw = s.bodyRot + s.yRot;
            s.aimPitch = -s.xRot;
            s.ride = null;
            s.ground = true;
            s.vx = s.vy = s.vz = 0.0;
        }
        HaloActor actor = !(into instanceof State) ? null : actors.acquire(figure ? -1 - into.id : into.id,
                mc.level != null ? mc.level.getGameTime() : 0L, () -> HaloActor.of(model));
        if (actor == null) {
            super.submit(into, poseStack, collector, camera);
            return;
        }
        State state = (State) into;
        float hidden = figure ? 0.0f : dev.halo3mc.client.model.Camo.INSTANCE.over(state.id, state.isInvisible);
        pose(actor, state, mc);
        poseStack.pushPose();
        if (state.ride == null && state.hasPose(Pose.SLEEPING) && state.bedOrientation != null) {
            float back = state.eyeHeight - 0.1f;
            poseStack.translate(-state.bedOrientation.getStepX() * back, 0.0, -state.bedOrientation.getStepZ() * back);
            poseStack.mulPose(new Matrix4f().rotateY((float) Math.toRadians(180.0f - state.bedOrientation.toYRot()))
                    .rotateX((float) (Math.PI / 2.0)).rotateY((float) Math.toRadians(state.bedOrientation.toYRot() - 180.0f)));
        }
        poseStack.scale(state.scale, state.scale, state.scale);
        boolean shadow = dev.halo3mc.client.model.Shadows.INSTANCE.lone();
        if (!figure && !shadow) {
            FxModels.begin(state.id);
        }
        float near = figure || shadow ? 1.0f : near(state, mc);
        int team = MatchClient.paint(state.id);
        actor.burden = MatchClient.burden(state.id);
        Runnable draw = () -> dev.halo3mc.client.model.Camo.INSTANCE.under(hidden, () -> actor.draw(poseStack, collector, state.lightCoords,
                HaloAnimClock.frameSeconds(mc), state.id, shadow ? 1.0f - hidden : near, HaloActor.painted(team), HaloActor.paint(team)));
        if (near <= 0.0f) {
            FxModels.end();
            poseStack.popPose();
            return; // the camera is where he is
        }
        if (figure || shadow) {
            draw.run();
        } else {
            dev.halo3mc.client.model.Shimmer.INSTANCE.around(state.id, actor.object, state.shield, false, draw);
        }
        if (!figure && !shadow) {
            FxModels.end();
        }
        if (!shadow && actor.weapon == null && (actor.body.seat == null || actor.body.mode.contains("_p"))) {
            item(actor, state, poseStack, collector);
        }
        poseStack.popPose();
        if (figure || shadow) {
            return;
        }
        actor.sound(state.id, state.x, state.y, state.z, 0.7f);
        if (MatchClient.view() == null) {
            submitNameDisplay(state, poseStack, collector, camera); // the visor has names of its own in a match
        }
    }

    /** How much of himself he sees over his shoulder: with a wall at his back the camera comes so close that it would look out of his own chest. */
    private static float near(State state, Minecraft mc) {
        var camera = mc.gameRenderer.mainCamera();
        if (mc.player == null || state.id != mc.player.getId() || state.ride != null || !camera.isDetached() || dev.halo3mc.client.story.LiveCamera.now() != null) {
            return 1.0f;
        }
        double x = state.x - camera.position().x, z = state.z - camera.position().z, y = Math.max(0.0, Math.abs(state.y + state.eyeHeight * 0.75 - camera.position().y) - 0.6);
        return Math.clamp((float) (Math.sqrt(x * x + y * y + z * z) - 0.62) / 0.3f, 0.0f, 1.0f);
    }

    /** Ordinary Minecraft things in the hand: tools, blocks, food. */
    private void item(HaloActor actor, State state, PoseStack poseStack, SubmitNodeCollector collector) {
        if (state.getMainHandItemState().isEmpty() || actor.body.marker("right_hand", hand) == null) {
            return;
        }
        poseStack.pushPose();
        poseStack.mulPose(hand);
        poseStack.scale(-1.0f, -1.0f, 1.0f);
        poseStack.mulPose(new Matrix4f().rotateX((float) (-Math.PI / 2.0)).rotateY((float) Math.PI));
        poseStack.translate(0.0, 0.0, 0.0);
        state.getMainHandItemState().submit(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY,
                state.outlineColor);
        poseStack.popPose();
    }

    private static void pose(HaloActor actor, State state, Minecraft mc) {
        HaloBody body = actor.body;
        ItemStack stack = state.getMainHandItemStack();
        body.mode = state.isCrouching ? "crouch" : "combat";
        boolean seated = actor.sit(state.ride, state.seat, state.doing, state.scale);
        actor.hold(seated && !body.mode.contains("_p") ? null : Halo3Models.modelId(stack), state.dual);
        HaloWeaponValues.read(actor.weaponValues, stack);
        body.relaxed = false;
        body.aimYaw = state.aimYaw;
        body.aimPitch = state.aimPitch;
        body.vx = state.vx;
        body.vy = state.vy;
        body.vz = state.vz;
        body.ground = state.ground;
        actor.values.set("integrated_light_power", state.light ? 1.0f : 0.0f).set("flashlight", state.light ? 1.0f : 0.0f).set("body_vitality", state.health).set("alive", state.deathTime > 0.0f ? 0.0f : 1.0f);
        if (seated && (actor.weapon == null || state.doing != null && !state.doing.ready())) {
            return;
        }

        float roll = Mth.frac(state.ageInTicks * 0.618034f);
        if (stack.getItem() instanceof HaloWeaponItem item) {
            HaloComponents.WeaponState gun = dev.halo3mc.arms.Guns.state(stack);
            if (actor.shotSince(gun.ammo(), gun.heat())) {
                body.act("fire_1", 0.0f, roll);
                actor.fired();
            }
            boolean reloads = gun.reloadTicks() > 0;
            if (reloads && !actor.reloading) {
                body.act("reload_1", gun.reloadTicks() / PER_SECOND, roll);
            } else if (!reloads && actor.reloading) {
                body.stop("reload_1");
            }
            actor.reloading = reloads;
        }
        if (state.swingAnimation > 0.0f && !actor.swinging) {
            if (body.act(roll < 0.5f ? "melee_strike_1" : "melee_strike_2", 0.0f, roll) == null) {
                body.act("melee", 0.0f, roll);
            }
        }
        actor.swinging = state.swingAnimation > 0.0f;
        boolean[] fresh = new boolean[1];
        String hit = HaloHitReactions.activeClip(state.id, mc.level == null ? 0L : mc.level.getGameTime(), fresh);
        if (hit != null && fresh[0]) {
            int way = hit.contains(":left:") ? 1 : hit.contains(":right:") ? 2 : hit.contains(":back:") ? 3 : 0;
            HaloMotions.Motion flinch = body.graph.hurt(body.mode, body.held, body.kind, "s_ping", way);
            if (flinch != null) {
                body.start(HaloMotions.variant(flinch, roll), "flinch", 0.0f);
            }
        }
    }
}
