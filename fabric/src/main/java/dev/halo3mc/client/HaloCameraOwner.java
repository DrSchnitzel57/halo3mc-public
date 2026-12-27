package dev.halo3mc.client;

import dev.halo3mc.combat.HaloWeaponItem;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.Set;

/**
 * The ONE owner of the player camera (plan Phase 4): it combines the user's explicit perspective
 * intent (the F5 choice), the forced heavy-weapon carry, the vehicle chase view and Halo's
 * shoulder framing into a single decision, and restores the user's intent when a forced mode
 * ends — no persistent forced first person after a dismount, no fighting the perspective key.
 *
 * <ul>
 *   <li><b>Heavy carry:</b> Halo 3 shoulders its heavy weapons, so holding one pulls the camera
 *       out to third person automatically (the playtest's "no over-the-shoulder camera" for
 *       heavies). Switching away restores the user's intent.</li>
 *   <li><b>Shoulder framing:</b> third person on foot looks over the right shoulder instead of from
 *       dead-centre behind the head, on the track Halo hangs the camera of a machine gun on. The offset
 *       eases in and out and is collision-checked against real shapes; shots, blows and blocks go by
 *       what the reticle marks.</li>
 *   <li><b>Vehicle chase:</b> riding keeps the chase camera owned by
 *       {@link HaloVehicleCameraController}; the owner keeps the forced perspective until the
 *       pull-in has settled, then restores intent.</li>
 * </ul>
 */
public final class HaloCameraOwner {
    /**
     * Weapons that are carried in a way that forces Halo's over-the-shoulder third-person
     * carry, per weapon — not an "all launchers" grouping:
     * <ul>
     *   <li>{@code missile_pod} and {@code flamethrower}: the recovered plan names these two
     *       explicitly ("Heavy missile pod/flamethrower automatically use correct
     *       shoulder-third-person carry").</li>
     *   <li>{@code rocket_launcher}: NOT forced — Halo 3 shoulders the tube IN first person
     *       (its FP model rests on the shoulder and the muzzle offset table already places it
     *       high); pulling it to third person would contradict its carry semantics.</li>
     *   <li>{@code fuel_rod_gun}: NOT forced — the Brute fires it from the hip, held at the
     *       side; there is no shoulder carry to frame.</li>
     * </ul>
     */
    public static final Set<String> HEAVY_CARRY_IDS = Set.of("missile_pod", "flamethrower", "detached_turret", "plasma_cannon");

    /** How far the camera sits beside and above the head, in blocks. */
    public static final double SHOULDER_LATERAL = 0.45;
    public static final double SHOULDER_VERTICAL = 0.25;

    /** Seconds the shoulder framing eases in / out (Halo's camera never snaps). */
    public static final float TRANSITION_SECONDS = 0.25f;

    /** The perspective the user explicitly chose (F5); forced modes never overwrite it. */
    private static CameraType userIntent = CameraType.FIRST_PERSON;
    /** The perspective we forced (chase / heavy carry); null when nothing is forced. */
    private static CameraType forcedType;

    private static boolean shoulderWanted;
    private static boolean shoulderOn;
    private static long changeNanos = Long.MIN_VALUE;

    private HaloCameraOwner() {
    }

    /** Result of one intent transition; {@code apply == null} means nothing to change. */
    public record IntentState(CameraType userIntent, CameraType forcedType, CameraType apply) {
    }

    /** Pure: does this weapon force Halo's over-the-shoulder carry? */
    public static boolean heavyCarry(String weaponId) {
        return weaponId != null && HEAVY_CARRY_IDS.contains(weaponId);
    }

    /** Whoever is seen from behind on foot is looked at over his shoulder, whatever he holds. */
    public static boolean shoulderActive(boolean riding, boolean thirdPersonBack) {
        return !riding && thirdPersonBack;
    }

    /**
     * The way from the eyes to what the crosshair lies on, for whoever is seen over the shoulder: blocks and people within
     * reach are those under it and not those a step beside it.
     */
    public static net.minecraft.world.phys.Vec3 way(net.minecraft.world.entity.player.Player who, net.minecraft.world.phys.Vec3 look, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || who != mc.player || shoulderBlend() < 0.01f || mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) {
            return look;
        }
        net.minecraft.world.phys.Vec3 eye = who.getEyePosition(partial), from = mc.gameRenderer.mainCamera().position();
        // Nothing between the camera and the player counts.
        from = from.add(look.scale(Math.max(0.0, eye.subtract(from).dot(look))));
        net.minecraft.world.phys.Vec3 to = from.add(look.scale(Math.max(who.blockInteractionRange(), who.entityInteractionRange()) + 2.0));
        to = mc.level.clip(new net.minecraft.world.level.ClipContext(from, to, net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, who)).getLocation();
        var on = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(who, from, to,
                new net.minecraft.world.phys.AABB(from, to).inflate(1.0), e -> !e.isSpectator() && e.isPickable(), from.distanceToSqr(to));
        net.minecraft.world.phys.Vec3 way = (on == null ? to : on.getLocation()).subtract(eye);
        return way.lengthSqr() < 1.0e-4 || way.normalize().dot(look) < 0.3 ? look : way.normalize();
    }

    /**
     * Pure intent machine. {@code current} is the live camera type, {@code wantForce} is riding
     * (or its settling chase) or a heavy weapon in hand. A user change away from our forced
     * perspective becomes the new intent; when the forced mode ends the intent is restored.
     * A perspective the user chose while NOTHING was forced (their original view — e.g. they
     * play in third person) is likewise learned as the intent, so releasing a force hands back
     * the view the user actually had, never a stale first-person default.
     */
    public static IntentState nextState(CameraType userIntent, CameraType forcedType,
                                        CameraType current, boolean wantForce) {
        CameraType intent = userIntent;
        if (forcedType != null) {
            if (current != forcedType) {
                intent = current; // the user pressed F5: that IS the intent now
                forcedType = null;
            }
        } else if (current != userIntent) {
            intent = current; // the user changed perspective on their own: learn it
        }
        if (wantForce) {
            if (current != CameraType.THIRD_PERSON_BACK) {
                return new IntentState(intent, CameraType.THIRD_PERSON_BACK,
                        CameraType.THIRD_PERSON_BACK);
            }
            return new IntentState(intent, forcedType, null); // already third person
        }
        if (forcedType != null) {
            return new IntentState(intent, null, intent); // forced mode over: restore intent
        }
        return new IntentState(intent, null, null);
    }

    /** The Halo weapon the local player holds, or null. */
    public static String heldHaloWeaponId(Minecraft mc) {
        if (mc.player == null) {
            return null;
        }
        ItemStack stack = mc.player.getMainHandItem();
        return stack.getItem() instanceof HaloWeaponItem weapon ? weapon.weaponId() : null;
    }

    /** Per-tick decision: track intent, force the chase / heavy carry, restore when done. */
    public static void onClientTick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            reset();
            return;
        }
        CameraType current = mc.options.getCameraType();
        boolean riding = HaloInputHandler.riddenVehicle(mc) != null;
        String held = heldHaloWeaponId(mc);
        boolean wantForce = riding || mc.player.getVehicle() instanceof dev.halo3mc.match.Pod
                || HaloVehicleCameraController.exitingChase()
                || HaloInputHandler.haloControlsActive(mc) && heavyCarry(held);
        IntentState next = nextState(userIntent, forcedType, current, wantForce);
        userIntent = next.userIntent();
        forcedType = next.forcedType();
        if (next.apply() != null && current != next.apply()) {
            mc.options.setCameraType(next.apply());
        }
        shoulderWanted = shoulderActive(riding, mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK);
    }

    /** A camera pushed toward a place stops short of whatever is in between. */
    public static net.minecraft.world.phys.Vec3 shortOf(net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to,
                                                         net.minecraft.world.phys.HitResult hit) {
        if (hit == null || hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
            return to;
        }
        double far = hit.getLocation().distanceTo(from);
        return far < 0.12 ? from : from.lerp(to, Math.max(0.0, (far - 0.12) / Math.max(1e-6, to.distanceTo(from))));
    }

    /** True while the shoulder framing should be applied (blend may still be easing). */
    public static boolean isShoulderWanted() {
        return shoulderWanted;
    }

    /** Pure: the eased blend for a framing that has been wanted / unwanted for this long. */
    public static float blendFor(boolean wanted, float elapsedSeconds) {
        float t = Math.max(0f, Math.min(1f, elapsedSeconds / TRANSITION_SECONDS));
        float eased = t * t * (3.0f - 2.0f * t);
        return wanted ? eased : 1.0f - eased;
    }

    /** Frame-smooth 0..1 shoulder blend, eased on the wall clock like the chase camera. */
    public static float shoulderBlend() {
        if (shoulderWanted != shoulderOn || changeNanos == Long.MIN_VALUE) {
            shoulderOn = shoulderWanted;
            changeNanos = System.nanoTime();
        }
        float elapsed = (System.nanoTime() - changeNanos) / 1.0E9f;
        return blendFor(shoulderOn, elapsed);
    }

    /** Test seam: the tracked user intent. */
    public static CameraType userIntent() {
        return userIntent;
    }

    /** Test seam: the currently forced perspective, or null. */
    public static CameraType forcedType() {
        return forcedType;
    }

    public static void reset() {
        forcedType = null;
        shoulderWanted = false;
        shoulderOn = false;
        changeNanos = Long.MIN_VALUE;
    }
}
