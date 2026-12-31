package dev.halo3mc.client;

import dev.halo3mc.arms.Perch;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import dev.halo3mc.vehicle.Machines;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The camera behind whatever the player drives, hung where Halo's own camera paths have it: high above a tank,
 * low behind a Warthog, and at another height for every angle one looks at. It eases out of the driver's eyes when he
 * gets in and back when he leaves.
 */
public final class HaloVehicleCameraController {
    public static final float ENTER_SECONDS = 0.6f;
    public static final float EXIT_SECONDS = 0.35f;
    /** Game ticks the mount / dismount clip keeps playing after the state change. */
    public static final int MOUNT_CLIP_TICKS = 34;
    public static final int DISMOUNT_CLIP_TICKS = 14;
    /** Half of what Halo shows from top to bottom of a wide screen, seventy degrees across, as a slope. */
    private static final double HALO_VIEW = Math.tan(Math.toRadians(35.0)) * 9.0 / 16.0;
    /** How close the camera comes to a wall. */
    private static final double CLEAR = 0.3;

    private static boolean riding;
    private static boolean seen;
    private static long changed = Long.MIN_VALUE;
    /** How far it trails, along the machine's own axes. */
    private static float[] trail = new float[3];
    private static long lastNanos;
    /** Where it hung when he got out, seen from his eyes. */
    private static Vec3 left = Vec3.ZERO;
    /** The share of the way out that walls leave it; it slides back out slowly. */
    private static double reach = 1.0;
    /** Smooth 0..1 blend toward the selected weapon's optic scope. */
    private static float cannonBlend;
    /** Smooth 0..1 blend between forward head optic (0) and dorsal top-turret optic (1). */
    private static float opticMode;
    private static long cannonNanos;
    private static Boolean lastAutoTurret;
    private static boolean scoped;

    public static void toggleScope() {
        scoped = !scoped;
        if (scoped) {
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.halo3mc.HaloNetworking.VehicleActionPayload("scope", 0));
        }
    }

    /** True while the Scarab pilot is actively looking through a mounted weapon optic. */
    public static boolean scarabScoped() {
        return riding && cannonZoom() > 0.55f;
    }

    private HaloVehicleCameraController() {
    }

    /** Ease in/out (Halo's camera never snaps). */
    public static float smoothstep(float t) {
        float x = Math.clamp(t, 0.0f, 1.0f);
        return x * x * (3.0f - 2.0f * x);
    }

    public static void reset() {
        riding = false;
        seen = false;
        changed = Long.MIN_VALUE;
        reach = 1.0;
        left = Vec3.ZERO;
        cannonBlend = 0.0f;
        opticMode = 0.0f;
        cannonNanos = 0L;
        scoped = false;
        lastAutoTurret = null;
        HaloClientState.seatIndex = -1;
    }

    /** Notices boarding and leaving. That the view is from behind is the camera owner's business. */
    public static void onClientTick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            reset();
            return;
        }
        boolean now = HaloInputHandler.riddenVehicle(mc) != null;
        if (now) {
            HaloClientState.seatIndex = HaloInputHandler.seatIndex(mc);
            HaloVehicleEntity machine = HaloInputHandler.riddenVehicle(mc);
            if (Machines.isHelm(machine.vehicleId()) && machine.carrier() instanceof dev.halo3mc.scarab.HaloScarab scarab) {
                boolean auto = scarab.autoTurret();
                if (lastAutoTurret == null || lastAutoTurret != auto) {
                    dev.halo3mc.client.hud.HudWords.news(auto ? "Focus cannon  /  Top turret automatic" : "Top plasma turret  /  Manual");
                }
                lastAutoTurret = auto;
            } else {
                lastAutoTurret = null;
            }
        } else {
            lastAutoTurret = null;
        }
        if (lastAutoTurret == null) {
            scoped = false;
            cannonBlend = 0;
            opticMode = 0;
            cannonNanos = 0;
        }
        if (!seen) {
            // joining a game while already seated: no transition
            seen = true;
            riding = now;
            return;
        }
        if (now == riding) {
            return;
        }
        riding = now;
        changed = System.nanoTime();
        long time = mc.level.getGameTime();
        if (now) {
            HaloVehicleEntity machine = HaloInputHandler.riddenVehicle(mc);
            if (Machines.isHelm(machine.vehicleId())) {
                var o = mc.options;
                dev.halo3mc.client.hud.HudWords.news(o.keyAttack.getTranslatedKeyMessage().getString() + " fire   "
                        + o.keyUse.getTranslatedKeyMessage().getString() + " scope   Wheel / "
                        + Halo3Client.RELOAD_KEY.getTranslatedKeyMessage().getString() + " swap");
                dev.halo3mc.client.hud.HudWords.news(o.keyJump.getTranslatedKeyMessage().getString() + ": stand taller.  " + o.keyShift.getTranslatedKeyMessage().getString() + ": lower.");
            }
            HaloClientState.mountAnimUntil = time + MOUNT_CLIP_TICKS;
        } else {
            cannonBlend = 0.0f;
            HaloClientState.dismountAnimUntil = time + DISMOUNT_CLIP_TICKS;
            HaloClientState.seatIndex = -1;
        }
    }

    private static float since() {
        return changed == Long.MIN_VALUE ? 1.0e6f : (System.nanoTime() - changed) / 1.0e9f;
    }

    /** True while the camera is still on its way back into the player's head. */
    public static boolean exitingChase() {
        return !riding && since() < EXIT_SECONDS;
    }

    /**
     * Where the camera belongs this frame, or null to leave it alone.
     *
     * @param eye where the player's eyes are
     */
    public static Vec3 place(Minecraft mc, Vec3 eye, float yaw, float pitch, float partialTick) {
        if (mc.player.getVehicle() instanceof dev.halo3mc.match.Pod pod) {
            // High enough above it to see the land one falls onto.
            Vec3 top = pod.getPosition(partialTick).add(0.0, 4.5, 0.0);
            return clear(mc, top, top.subtract(Vec3.directionFromRotation(pitch, yaw).scale(11.0)));
        }
        HaloVehicleEntity machine = HaloInputHandler.riddenVehicle(mc);
        if (machine == null) {
            return exitingChase() ? clear(mc, eye, eye.add(left.scale(1.0 - smoothstep(since() / EXIT_SECONDS)))) : lugging(mc, eye, yaw, pitch);
        }
        if (Machines.isHelm(machine.vehicleId())) {
            return over(mc, machine, eye, yaw, pitch, partialTick);
        }
        Vec3 behind = behind(machine, HaloInputHandler.seatIndex(mc), yaw, pitch, partialTick);
        if (behind == null) {
            return null;
        }
        Vec3 out = behind.subtract(eye).scale(riding ? smoothstep(since() / ENTER_SECONDS) : 0.0);
        left = out;
        return clear(mc, eye, eye.add(out));
    }

    /** Which way the Scarab stood in the last picture, and when that was. */
    private static float stood;
    private static long stoodAt;

    /** Whoever drives it turns with it, and looks where he likes besides. */
    private static void swing(Minecraft mc, float now) {
        long time = System.nanoTime();
        float by = time - stoodAt > 1_000_000_000L ? 0.0f : net.minecraft.util.Mth.wrapDegrees(stood - now);
        stood = now;
        stoodAt = time;
        if (by != 0.0f && Math.abs(by) < 20.0f && mc.player != null) {
            mc.player.setYRot(mc.player.getYRot() + by);
            mc.player.yRotO += by;
            mc.player.setYHeadRot(mc.player.getYHeadRot() + by);
            mc.player.yHeadRotO += by;
        }
    }

    /** Current 0..1 smoothstep blend into the selected weapon's aim view. */
    public static float cannonZoom() {
        return smoothstep(cannonBlend);
    }

    /**
     * Third-person command overview when unscoped; when scoped, glides cleanly into an exterior
     * weapon optic (forward head brow optic for the Focus Cannon, dorsal crown optic for the Top
     * Plasma Turret or rear look-back) with zero hull clipping.
     */
    private static Vec3 over(Minecraft mc, HaloVehicleEntity helm, Vec3 eye, float yaw, float pitch, float partialTick) {
        double[] origin = new double[3];
        Matrix4f at = Hooks.spot(helm.carrier(), helm.hookedAt(), partialTick, origin, new Matrix4f());
        if (at == null) {
            return null;
        }
        swing(mc, (float) Math.toDegrees(Math.atan2(at.m20(), at.m22())));
        long now = System.nanoTime();
        float dt = cannonNanos == 0L ? 0.0f : Math.clamp((now - cannonNanos) / 1.0e9f, 0.0f, 0.1f);
        cannonNanos = now;
        boolean wantZoom = riding && scoped && mc.gui.screen() == null;
        cannonBlend = Math.clamp(cannonBlend + (wantZoom ? dt * 4.5f : -dt * 4.5f), 0.0f, 1.0f);

        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        float zoom = cannonZoom();
        Vec3 top = new Vec3(origin[0], origin[1] + 40.0, origin[2]);
        Vec3 overview = top.subtract(look.scale(52.0));

        Vec3 target = overview;
        Vec3 clearFrom = top;
        if (zoom > 0.001f && helm.carrier() instanceof dev.halo3mc.scarab.HaloScarab scarab) {
            // Dorsal crown optic perched cleanly above the top turret (360-degree unobstructed skyline).
            double[] gunOrigin = new double[3];
            Matrix4f gunM = Hooks.spot(scarab, "gun", partialTick, gunOrigin, new Matrix4f());
            Vec3 gunBase = gunM != null
                    ? new Vec3(gunOrigin[0] + gunM.m30(), gunOrigin[1] + gunM.m31(), gunOrigin[2] + gunM.m32())
                    : new Vec3(origin[0], origin[1] + 31.5, origin[2]);
            Vec3 turretOptic = gunBase.add(0.0, 9.8, 0.0).add(look.scale(4.5));

            // Forward head optic perched clear of the Scarab's armored brow & mandible plates.
            double[] headOrigin = new double[3];
            Matrix4f headM = Hooks.spot(scarab, "fx_firing_light", partialTick, headOrigin, new Matrix4f());
            if (headM == null) {
                headM = Hooks.spot(scarab, "primary_trigger", partialTick, headOrigin, new Matrix4f());
            }
            Vec3 headDir = Vec3.directionFromRotation(0.0f, scarab.getYRot());
            Vec3 headBase = headM != null
                    ? new Vec3(headOrigin[0] + headM.m30(), headOrigin[1] + headM.m31(), headOrigin[2] + headM.m32())
                    : new Vec3(origin[0], origin[1] + 18.0, origin[2]).add(headDir.scale(26.0));
            Vec3 headOptic = headBase.add(headDir.scale(4.6)).add(0.0, 2.4, 0.0).add(look.scale(2.0));

            // Use the head optic when the Focus Cannon is selected in its front arc; smoothly elevate to the
            // dorsal crown optic for the Top Plasma Turret or if the pilot looks back past the head's arc.
            float relYaw = Math.abs(Mth.wrapDegrees(yaw - scarab.getYRot()));
            float wantCrown = scarab.autoTurret() ? smoothstep((relYaw - 52.0f) / 28.0f) : 1.0f;
            opticMode = opticMode + (wantCrown - opticMode) * Math.min(1.0f, dt * 8.0f);

            Vec3 optic = headOptic.lerp(turretOptic, opticMode);
            Vec3 opticAnchor = headBase.lerp(gunBase.add(0.0, 3.8, 0.0), opticMode);
            target = overview.lerp(optic, zoom);
            clearFrom = top.lerp(opticAnchor, zoom);
        }

        Vec3 out = target.subtract(eye).scale(riding ? smoothstep(since() / (ENTER_SECONDS * 2.0f)) : 0.0);
        left = out;
        return clear(mc, clearFrom, eye.add(out));
    }

    /** Over the shoulder, where Halo has the camera of whoever drags a machine gun about. */
    private static Vec3 lugging(Minecraft mc, Vec3 eye, float yaw, float pitch) {
        Perch.Track track = HaloCameraOwner.isShoulderWanted() ? Perch.track(Perch.SUPPORT) : null;
        if (track == null) {
            return null;
        }
        return clear(mc, eye, eye.add(hung(track, yaw, pitch).scale(HaloCameraOwner.shoulderBlend())));
    }

    private static Vec3 hung(Perch.Track track, float yaw, float pitch) {
        float[] hang = track.at(-pitch);
        double turn = Math.toRadians(yaw);
        Vec3 forward = new Vec3(-Math.sin(turn), 0.0, Math.cos(turn));
        Vec3 aside = new Vec3(forward.z, 0.0, -forward.x);
        return forward.scale(hang[0]).add(aside.scale(hang[1])).add(0.0, hang[2], 0.0);
    }

    private static Vec3 behind(HaloVehicleEntity machine, int seat, float yaw, float pitch, float partialTick) {
        HaloRide ride = HaloVehicleRenderer.ride(machine, partialTick);
        Perch perch = ride == null ? null : Perch.of(machine.vehicleId(), seat);
        if (perch == null || perch.track() == null) {
            return null;
        }
        // The point it turns around: a marker by the seat, or the middle of the machine.
        HaloVehicleSeats.Seat at = HaloVehicleSeats.seat(machine.vehicleId(), seat);
        HaloAssembly.Part part = at == null || at.mount().isEmpty() ? ride.body.hull : ride.body.at(at.mount());
        part = part == null ? ride.body.hull : part;
        Matrix4f m = new Matrix4f();
        if (perch.camera().isEmpty() || part.machine.marker(perch.camera(), m) == null) {
            m.set(part == ride.body.hull ? ride.root : part.machine.bones[0]);
        }
        Vec3 pivot = new Vec3(ride.x + m.m30(), ride.y + m.m31(), ride.z + m.m32());

        Vec3 out = hung(perch.track(), yaw, pitch);
        // Halo sees less at once than Minecraft does, so the same distance makes everything small here. Half the way to
        // where it would be as big again: any nearer and its guns stand in the way of what they shoot at.
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        double deep = out.dot(look);
        out = out.add(look.scale(deep * (closer() - 1.0)));
        return pivot.add(out).add(trailing(perch, ride, yaw, pitch));
    }

    private static double closer() {
        double wide = Math.tan(Math.toRadians(Minecraft.getInstance().gameRenderer.mainCamera().getFov() * 0.5));
        return wide < 1.0e-3 ? 1.0 : Math.clamp(Math.sqrt(HALO_VIEW / wide), 0.6, 1.0);
    }

    /** What speed does to it. */
    private static Vec3 trailing(Perch perch, HaloRide ride, float yaw, float pitch) {
        long now = System.nanoTime();
        float dt = Math.clamp((now - lastNanos) / 1.0e9f, 0.0f, 0.1f);
        lastNanos = now;
        if (perch.sway() == null) {
            return Vec3.ZERO;
        }
        float[] speed = {-ride.drift.z, -ride.drift.x, ride.drift.y};
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        Vec3 all = Vec3.ZERO;
        for (int i = 0; i < 3; i++) {
            trail[i] += (perch.swing(i, speed[i]) - trail[i]) * (1.0f - (float) Math.exp(-dt * 5.0f));
            Vector3f way = ride.turn.transform(new Vector3f(i == 1 ? -trail[i] : 0.0f, i == 2 ? trail[i] : 0.0f, i == 0 ? -trail[i] : 0.0f));
            Vec3 moved = new Vec3(way.x, way.y, way.z);
            Vec3 along = look.scale(moved.dot(look));
            all = all.add(along.scale(perch.sway()[i][4])).add(moved.subtract(along).scale(perch.sway()[i][5]));
        }
        return all;
    }

    /** Pulls it in before walls, at once; lets it out again gently. */
    private static Vec3 clear(Minecraft mc, Vec3 from, Vec3 to) {
        double far = to.distanceTo(from);
        if (far < 1.0e-3) {
            return to;
        }
        Player player = mc.player;
        from = outside(mc, from);
        double open = 1.0;
        for (int i = 0; i < 8; i++) {
            Vec3 corner = new Vec3((i & 1) * 0.2 - 0.1, (i >> 1 & 1) * 0.2 - 0.1, (i >> 2 & 1) * 0.2 - 0.1);
            BlockHitResult hit = mc.level.clip(new ClipContext(from.add(corner), to.add(corner), ClipContext.Block.VISUAL,
                    ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.MISS) {
                open = Math.min(open, Math.max(0.05, (hit.getLocation().distanceTo(from.add(corner)) - CLEAR) / far));
            }
        }
        long now = System.nanoTime();
        float dt = Math.clamp((now - cleared) / 1.0e9f, 0.0f, 0.1f);
        cleared = now;
        reach = open < reach ? open : reach + (open - reach) * (1.0 - Math.exp(-dt * 6.0));
        return from.lerp(to, reach);
    }

    private static long cleared;

    /** A vehicle rolls over the corners of blocks, and its driver's head may dip into one: nobody looks out from inside it. */
    private static Vec3 outside(Minecraft mc, Vec3 from) {
        for (double up = 0.0; up <= 2.0; up += 0.25) {
            Vec3 there = from.add(0.0, up, 0.0);
            BlockPos at = BlockPos.containing(there);
            if (!mc.level.getBlockState(at).isViewBlocking(mc.level, at, AABB.ofSize(there, 0.3, 0.3, 0.3))) {
                return there;
            }
        }
        return from;
    }

    // ------------------------------------------------------------------ how far one can look

    /** Keeps the player's view within what his seat allows, as Halo does. */
    public static void hold(Player player) {
        if (!(player.getVehicle() instanceof HaloVehicleEntity machine)) {
            return;
        }
        if (Machines.isHelm(machine.vehicleId())) {
            player.setXRot(Math.clamp(player.getXRot(), -30.0f, 60.0f));
            return;
        }
        Perch perch = Perch.of(machine.vehicleId(), machine.seatIndexOf(player));
        if (perch == null) {
            return;
        }
        float pitch = Math.clamp(player.getXRot(), -perch.up(), -perch.down());
        if (pitch != player.getXRot()) {
            player.setXRot(pitch);
            player.xRotO = Math.clamp(player.xRotO, -perch.up(), -perch.down());
        }
        float nose = machine.getYRot();
        float yaw = nose - perch.turned(Mth.wrapDegrees(nose - player.getYRot()));
        float off = Mth.wrapDegrees(yaw - player.getYRot());
        if (Math.abs(off) > 1.0e-3f) {
            player.setYRot(player.getYRot() + off);
            player.yRotO += off;
        }
    }
}
