package dev.halo3mc.client.motion;

import dev.halo3mc.arms.Touches;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import dev.halo3mc.motion.HaloLimb;
import dev.halo3mc.client.model.HaloModel;
import dev.halo3mc.motion.HaloMotions.Kind;
import dev.halo3mc.motion.HaloMotions.Mark;
import dev.halo3mc.motion.HaloMotions.Motion;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A walking, aiming, shooting body: Halo's own rules for which motions play together.
 *
 * <p>From the ground up: a stance or a gait moves the whole body at the speed its feet were made for;
 * actions such as reloads replace the parts they use; the aiming grid turns the upper body onto the
 * crosshair; recoil and flinches shake what is left; and hands reach for the grips of whatever is held.
 *
 * <p>Set the public fields, call {@link #update}, then read {@link #bones}. Angles are Minecraft degrees.
 */
public final class HaloBody {
    /** Stance or seat: combat, crouch, berserk, warthog_d, ... */
    public String mode = "combat";
    /** Weapon class (rifle, pistol, ...) and weapon (ar, br, ...) as the weapon's own tag names them. */
    public String held = "unarmed";
    public String kind = "any";
    /** Where the eyes and gun point. */
    public float aimYaw;
    /** Up is positive. */
    public float aimPitch;
    /** Movement in the world, blocks a second. */
    public double vx;
    public double vy;
    public double vz;
    public boolean ground = true;
    /** Gun lowered: nothing to shoot at. */
    public boolean relaxed;
    /** A place in a vehicle, hips at its middle and looking along negative z; null on foot. */
    public Matrix4f seat;
    /** Push the rider feels: left, up, forward; -1..1. */
    public final Vector3f push = new Vector3f();

    /** Which way the body itself faces; the whole result is turned by this already. */
    public float facing;
    /** Every bone relative to the point it stands on, in blocks. */
    public final Matrix4f[] bones;
    /**
     * Whether the bones were laid anew since his hands last took hold of something. Bending an arm that is bent already
     * adds up: while the game stood still it was done again for each picture, until the numbers ran away.
     */
    public boolean laid = true;
    public final HaloSkeleton skeleton;
    /** What is done to him before his bones are placed, such as his face; or null. */
    public java.util.function.Consumer<HaloPose> face;
    public final HaloMotions graph;

    private static final float TURN_LIMIT = 65.0f;
    private static final float FADE = 0.16f;

    /** Something playing from its first frame on. */
    private static final class Play {
        final Motion motion;
        double seconds;
        float rate = 1.0f;
        final boolean loops;
        float in = 0.1f;
        float out = 0.2f;
        String channel = "";
        /** Stays on its last frame until something else starts. */
        boolean stays;
        /** Set to end it early; counts up. */
        float leaving = -1.0f;

        Play(Motion motion, boolean loops) {
            this.motion = motion;
            this.loops = loops;
        }

        float frame() {
            return loops ? HaloPose.loop(motion, seconds)
                    : (float) Math.min(seconds * HaloMotions.FRAMES_PER_SECOND, motion.frames - 1.0);
        }

        boolean done() {
            return !loops && !stays && seconds >= motion.seconds() || leaving >= out;
        }

        float amount() {
            float a = in <= 0.0f ? 1.0f : (float) Math.min(1.0, seconds / rate / in);
            if (!loops && !stays && out > 0.0f) {
                a = Math.min(a, (float) ((motion.seconds() - seconds) / rate / out));
            }
            if (leaving >= 0.0f) {
                a = Math.min(a, 1.0f - leaving / Math.max(out, 1e-3f));
            }
            return ease(Math.clamp(a, 0.0f, 1.0f));
        }
    }

    /** A mark, sound or effect a motion reached. {@code mark} is null for sounds and effects. */
    public record Moment(Mark mark, HaloMotions.Cue sound, HaloMotions.Cue effect, int touch) {
        Moment(Mark mark, HaloMotions.Cue sound, HaloMotions.Cue effect) {
            this(mark, sound, effect, -1);
        }
    }

    /** How fast it has to come down for its knees to give, blocks a second. */
    public float hardLanding = 11.6f;

    private final HaloPose pose;
    private final HaloPose other;
    private final HaloPose frozen;
    private final HaloPose third;
    private Play base;
    private Play before;
    private boolean fromFrozen;
    private float fade = 1.0f;
    private float fadeSeconds = FADE;
    private String label = "";
    /** A motion of the whole body that runs to its end: a dive, a leap, a death. */
    private Play stunt;
    private final List<Play> layers = new ArrayList<>();
    private double clock = Double.NaN;
    private float step;
    private final Map<String, Motion> known = new HashMap<>();
    private boolean knownSeat;
    private String knownMode = "";
    private String knownHeld = "";
    private String knownKind = "";
    private String asked = "";
    private float moving;
    private float aiming = 1.0f;
    private boolean placed;
    private String quadrant = "front";
    private float lean;
    /** How much he is behind a corner. */
    private float lairs;
    private boolean turning;
    private float air;
    private float jumpSpeed = 8.0f;
    private double fall;
    private boolean landed;
    private final List<Moment> moments = new ArrayList<>();
    private final Matrix4f root = new Matrix4f();
    private final Vector3f look = new Vector3f();

    // Reaching hands and feet.
    private final Map<String, HaloLimb> limbs = new HashMap<>();
    private final Map<String, Matrix4f> targets = new HashMap<>();
    private final HaloModel model;

    public HaloBody(HaloMotions graph, HaloModel model) {
        this.graph = graph;
        this.model = model;
        skeleton = HaloSkeleton.of(model);
        pose = new HaloPose(skeleton);
        other = new HaloPose(skeleton);
        frozen = new HaloPose(skeleton);
        third = new HaloPose(skeleton);
        bones = HaloPose.matrices(skeleton.size());
    }

    static float ease(float t) {
        return t * t * (3.0f - 2.0f * t);
    }

    private static float wrap(float degrees) {
        float d = degrees % 360.0f;
        return d >= 180.0f ? d - 360.0f : d < -180.0f ? d + 360.0f : d;
    }

    // ------------------------------------------------------------------ actions

    private Motion find(String what) {
        if (!mode.equals(knownMode) || !held.equals(knownHeld) || !kind.equals(knownKind) || knownSeat != (seat != null)) {
            known.clear();
            knownSeat = seat != null;
            knownMode = mode;
            knownHeld = held;
            knownKind = kind;
        }
        Motion m = known.get(what);
        if (m == null && !known.containsKey(what)) {
            m = graph.find(mode, held, kind, what);
            if (m == null && seat != null) {
                // Seats with a gun of their own file their motions under "fixed", the rest under bare hands.
                m = graph.find(mode, "unarmed", "any", what);
                if (m == null) {
                    m = graph.find(mode, "fixed", "any", what);
                }
            } else if (m == null && !mode.equals("combat")) {
                m = graph.find("combat", held, kind, what);
            }
            known.put(what, m);
        }
        return m;
    }

    /** Takes a weapon in hand; a body never made for its class carries it like the closest one it knows. */
    public void take(String weaponClass, String weapon) {
        if (weaponClass.equals(asked) && weapon.equals(kind)) {
            return;
        }
        asked = weaponClass;
        kind = weapon;
        held = graph.nearest(weaponClass);
    }

    /** Whether the body knows an action with what it holds. */
    public boolean knows(String what) {
        return find(what) != null;
    }

    public float seconds(String what) {
        Motion m = find(what);
        return m == null ? 0.0f : m.seconds();
    }

    /**
     * Starts an action from its beginning: the whole body for poses, only the parts it uses for the rest.
     *
     * @param length how long it should take, or 0 for its own time
     * @param roll   0..1, picks one of several takes
     * @return the motion that plays, or null when the body has none for this
     */
    public Motion act(String what, float length, float roll) {
        Motion m = HaloMotions.variant(find(what), roll);
        if (m != null) {
            start(m, what, length);
        }
        return m;
    }

    public Motion act(String what) {
        return act(what, 0.0f, 0.0f);
    }

    /** Starts any motion of this body. {@code channel}: a newer one on the same channel ends the older. */
    public void start(Motion m, String channel, float length) {
        Play p = new Play(m, false);
        p.rate = length > 0.0f ? m.seconds() / length : 1.0f;
        p.channel = channel;
        if (m.kind == Kind.POSE) {
            stunt = p;
            p.out = FADE;
            return;
        }
        if (m.kind == Kind.OVERLAY) {
            p.in = 0.0f;
            p.out = 0.0f;
        }
        boolean hands = m.kind == Kind.REPLACEMENT;
        for (Play old : layers) {
            if (old.leaving < 0.0f && (old.channel.equals(channel) || hands && old.motion.kind == Kind.REPLACEMENT)) {
                old.leaving = 0.0f;
                old.out = old.motion.kind == Kind.OVERLAY ? 0.0f : 0.1f;
            }
        }
        layers.add(p);
    }

    /**
     * Plays a motion of the whole body that must not blend back at its end, because something else goes on from there.
     *
     * @param in how long it takes to blend in from what he did before, seconds
     */
    public void perform(Motion m, String channel, float in) {
        Play p = new Play(m, false);
        p.channel = channel;
        p.in = in;
        p.stays = true;
        stunt = p;
    }

    /** Ends such a motion. */
    public void release() {
        if (stunt != null && stunt.stays) {
            stunt = null;
        }
    }

    /** Ends an action before its time. */
    public void stop(String channel) {
        for (Play p : layers) {
            if (p.channel.equals(channel) && p.leaving < 0.0f) {
                p.leaving = 0.0f;
            }
        }
        if (stunt != null && stunt.channel.equals(channel)) {
            stunt = null;
        }
    }

    public boolean acting(String channel) {
        return stunt != null && stunt.channel.equals(channel)
                || layers.stream().anyMatch(p -> p.channel.equals(channel) && p.leaving < 0.0f);
    }

    /** What the body as a whole is doing, by Halo's name for it. */
    public String doing() {
        return stunt != null ? stunt.motion.name : base == null ? "" : base.motion.name;
    }

    /** Sounds, effects and marks passed since the last call. */
    public List<Moment> moments() {
        if (moments.isEmpty()) {
            return List.of();
        }
        List<Moment> out = List.copyOf(moments);
        moments.clear();
        return out;
    }

    // ------------------------------------------------------------------ every frame

    /**
     * Moves on to an absolute time and poses the body. Calling it twice for one frame changes nothing.
     *
     * @param now game seconds; they stand still while the game is paused
     */
    /** Whether it has had a pose at all. */
    public boolean placed() {
        return placed;
    }

    public void update(double now) {
        float dt = Double.isNaN(clock) ? 0.0f : (float) Math.clamp(now - clock, 0.0, 0.5);
        if (now == clock && placed) {
            return;
        }
        clock = now;
        step = dt;
        if (!placed) {
            facing = aimYaw;
        }
        steer(dt);
        advance(dt);
        compose();
        placed = true;
    }

    /** Works out which way to face and which gait fits. */
    private void steer(float dt) {
        float speed = (float) Math.hypot(vx, vz);
        float aim = wrap(aimYaw - facing);
        if (seat != null) {
            facing = aimYaw; // so that getting out starts from where the rider looks
            moving = 0.0f;
            air = 0.0f;
            if (stunt != null && stunt.done()) {
                stunt = null;
            }
            want("idle", true, 1.0f, FADE);
            return;
        }
        if (ground) {
            if (air > 0.12f && !landed) {
                land();
            }
            air = 0.0f;
        } else {
            if (air == 0.0f) {
                if (vy > 4.0) {
                    moments.add(new Moment(null, null, null, Touches.JUMP));
                }
                jumpSpeed = (float) Math.max(4.0, vy);
                fall = 0.0;
                landed = false;
            }
            air += dt;
            fall = Math.min(fall, vy);
        }
        if (stunt != null && stunt.done()) {
            stunt = null;
        }
        if (stunt != null && speed > 1.0f && ground && landing() && stunt.seconds > 0.15) {
            stunt = null;
        }
        if (air > 0.12f && stunt == null) {
            Motion arc = find("airborne_arc");
            if (arc != null) {
                play(arc, "airborne_arc", false, 0.0f, 0.12f);
                float t = Math.clamp((float) (0.5 - vy / (2.0 * jumpSpeed)), 0.0f, 1.0f);
                base.seconds += (t * (arc.seconds() - 1.0f / 30.0f) - base.seconds) * Math.min(1.0f, dt * 14.0f);
            } else {
                want("airborne", true, 1.0f, 0.15f);
            }
            facing += aim * Math.min(1.0f, dt * 10.0f);
            moving += (0.0f - moving) * Math.min(1.0f, dt * 8.0f);
            return;
        }
        if (mode.startsWith("corner_") || mode.startsWith("bunker_")) {
            // Pressed against a wall: he squares up to it and slides along it without a step.
            moving = 0.0f;
            boolean hidden = mode.contains("_cover");
            if (hidden || Math.abs(aim) > 55.0f) {
                facing += aim * Math.min(1.0f, dt * 7.0f);
            }
            want("idle", true, 1.0f, 0.22f);
            return;
        }
        boolean goes = speed > 0.35f;
        moving += ((goes ? 1.0f : 0.0f) - moving) * Math.min(1.0f, dt * 8.0f);
        if (goes && stunt == null) {
            gait(speed, dt);
        } else {
            stand(aim, dt);
        }
    }

    private boolean landing() {
        return stunt.channel.equals("land_soft") || stunt.channel.equals("land_hard");
    }

    private void land() {
        landed = true;
        moments.add(new Moment(null, null, null, fall < -hardLanding ? Touches.LAND_HARD : Touches.LAND));
        if (stunt != null) {
            return;
        }
        if (fall < -hardLanding) {
            act("land_hard");
        } else if (Math.hypot(vx, vz) < 1.0) {
            act("land_soft");
        }
    }

    /** Runs or walks: the hips turn into the direction of travel, the upper body stays on target. */
    private void gait(float speed, float dt) {
        float course = (float) Math.toDegrees(Math.atan2(-vx, vz));
        float off = wrap(course - aimYaw);
        // The four gaits each cover a quarter; the one in use holds on a little longer.
        float[] ways = {0.0f, 90.0f, 180.0f, -90.0f};
        String[] names = {"front", "right", "back", "left"};
        String best = quadrant;
        float least = 1000.0f;
        for (int i = 0; i < 4; i++) {
            float d = Math.abs(wrap(off - ways[i])) - (names[i].equals(quadrant) ? 12.0f : 0.0f);
            if (d < least && gaitFor(names[i], speed) != null) {
                least = d;
                best = names[i];
            }
        }
        quadrant = best;
        float way = switch (best) {
            case "right" -> 90.0f;
            case "back" -> 180.0f;
            case "left" -> -90.0f;
            default -> 0.0f;
        };
        lean = wrap(off - way);
        float target = aimYaw + lean;
        facing += wrap(target - facing) * Math.min(1.0f, dt * 12.0f);
        turning = false;
        Motion m = gaitFor(best, speed);
        if (m == null) {
            want("idle", true, 1.0f, FADE);
            return;
        }
        float made = m.speed();
        float rate = made > 0.2f ? Math.clamp(speed / made, 0.45f, 1.9f) : 1.0f;
        play(m, m.name, true, rate, 0.2f);
    }

    /** Walk or run, whichever was made for a speed nearer to this one. */
    private Motion gaitFor(String way, float speed) {
        Motion run = find("move_" + way);
        Motion walk = find("walk_" + way);
        if (run == null || walk == null) {
            return run == null ? walk : run;
        }
        float edge = (float) Math.sqrt(Math.max(0.3f, walk.speed()) * Math.max(0.5f, run.speed()));
        if (base != null && base.motion == walk) {
            edge *= 1.15f;
        }
        return speed < edge ? walk : run;
    }

    /** Stands, and steps round once the target is too far to the side. */
    private void stand(float aim, float dt) {
        boolean covers = aimScreen() != null;
        float limit = covers ? TURN_LIMIT : 25.0f;
        if (Math.abs(aim) > limit) {
            turning = true;
        } else if (Math.abs(aim) < 4.0f) {
            turning = false;
        }
        if (!turning) {
            want("idle", true, 1.0f, FADE);
            return;
        }
        Motion m = find(aim > 0.0f ? "turn_right" : "turn_left");
        float made = m == null ? 0.0f : (float) Math.abs(Math.toDegrees(m.travel()[3])) / m.seconds();
        float pace = Math.max(made > 1.0f ? made * 0.75f : 200.0f, Math.abs(aim) * 5.0f);
        float step = Math.min(Math.abs(aim), pace * dt);
        facing += Math.signum(aim) * step;
        // Never look further round than the neck goes.
        float left = wrap(aimYaw - facing);
        if (Math.abs(left) > 100.0f) {
            facing = aimYaw - Math.signum(left) * 100.0f;
        }
        if (m != null) {
            play(m, m.name, true, made > 1.0f ? Math.clamp(pace / made, 0.6f, 1.6f) : 1.0f, 0.1f);
        } else {
            want("idle", true, 1.0f, FADE);
        }
    }

    private void want(String what, boolean loops, float rate, float seconds) {
        Motion m = find(what);
        if (m == null && !what.equals("idle")) {
            m = find("idle");
        }
        if (m == null) {
            m = graph.find("any", "any", "any", "idle");
        }
        if (m == null && base == null) {
            return;
        }
        if (m != null) {
            play(base != null && what.equals(label) && sameFamily(base.motion, m) ? base.motion
                    : HaloMotions.variant(m, (float) Math.random()), what, loops, rate, seconds);
        }
    }

    /** An idle keeps its take until something else plays. */
    private static boolean sameFamily(Motion playing, Motion first) {
        return playing.graph() == first.graph() && stem(playing.name).equals(stem(first.name));
    }

    private static String stem(String name) {
        int at = name.lastIndexOf(":var");
        return at < 0 ? name : name.substring(0, at);
    }

    private void play(Motion m, String what, boolean loops, float rate, float seconds) {
        label = what;
        if (base != null && base.motion == m) {
            base.rate = rate;
            return;
        }
        Play next = new Play(m, loops);
        next.rate = rate;
        if (base != null) {
            if (fade < 1.0f) { // already between two: go on from exactly here
                frozen.set(other);
                fromFrozen = true;
                before = null;
            } else {
                before = base;
                fromFrozen = false;
            }
            fade = 0.0f;
            fadeSeconds = seconds;
            next.seconds = inStep(base, m);
        }
        base = next;
    }

    /** Where to start a new gait so the same foot stays forward. */
    private static double inStep(Play old, Motion to) {
        float a = old.motion.when(Mark.LEFT_FOOT, -1.0f);
        float b = to.when(Mark.LEFT_FOOT, -1.0f);
        if (!old.loops || a < 0.0f || b < 0.0f) {
            return 0.0;
        }
        double phase = (old.seconds - a) / old.motion.seconds();
        double at = b + (phase - Math.floor(phase)) * to.seconds();
        return at % to.seconds();
    }

    private void advance(float dt) {
        pass(base, dt);
        if (before != null) {
            before.seconds += dt * before.rate;
        }
        fade = Math.min(1.0f, fade + dt / Math.max(fadeSeconds, 1e-3f));
        pass(stunt, dt);
        for (int i = layers.size() - 1; i >= 0; i--) {
            Play p = layers.get(i);
            pass(p, dt);
            if (p.leaving >= 0.0f) {
                p.leaving += dt;
            }
            if (p.done()) {
                layers.remove(i);
            }
        }
    }

    /** Moves a motion on and collects what it passes. */
    private void pass(Play p, float dt) {
        if (p == null || p.rate == 0.0f) {
            return;
        }
        double was = p.seconds;
        p.seconds += dt * p.rate;
        Motion m = p.motion;
        if (m.events.length + m.sounds.length + m.effects.length == 0 || dt > 0.4f) {
            return;
        }
        double from = was == 0.0 ? -1.0 : was * HaloMotions.FRAMES_PER_SECOND;
        double to = p.seconds * HaloMotions.FRAMES_PER_SECOND;
        for (HaloMotions.Event e : m.events) {
            if (passes(p, e.frame(), from, to)) {
                moments.add(new Moment(e.mark(), null, null));
            }
        }
        for (HaloMotions.Cue c : m.sounds) {
            if (passes(p, c.frame(), from, to)) {
                moments.add(new Moment(null, c, null));
            }
        }
        for (HaloMotions.Cue c : m.effects) {
            if (passes(p, c.frame(), from, to)) {
                moments.add(new Moment(null, null, c));
            }
        }
        if (moments.size() > 64) {
            moments.subList(0, 32).clear();
        }
    }

    private static boolean passes(Play p, int frame, double from, double to) {
        if (frame > from && frame <= to) {
            return true;
        }
        int start = Math.clamp(p.motion.loopFrame, 0, p.motion.frames - 1);
        int length = p.motion.frames - start;
        if (!p.loops || frame < start || to < frame + length) {
            return false;
        }
        double turn = Math.floor((to - frame) / length);
        return frame + turn * length > from;
    }

    // ------------------------------------------------------------------ pose

    private Motion aimScreen() {
        String still = relaxed ? "aim_still_down" : "aim_still_up";
        Motion m = find(still);
        if (m == null) {
            m = find(relaxed ? "aim_still_up" : "aim_still_down");
        }
        return m != null || seat == null ? m : find("look");
    }

    private Motion aimRunning() {
        Motion m = find(relaxed ? "aim_move_down" : "aim_move_up");
        if (m == null) {
            m = find(relaxed ? "aim_move_up" : "aim_move_down");
        }
        return m != null ? m : aimScreen();
    }

    private void compose() {
        if (base == null) {
            pose.rest();
        } else {
            pose.play(base.motion, base.frame());
            if (fade < 1.0f) {
                if (!fromFrozen && before != null) {
                    other.play(before.motion, before.frame());
                    pose.toward(other, 1.0f - ease(fade));
                } else {
                    pose.toward(frozen, 1.0f - ease(fade));
                }
            } else {
                before = null;
            }
        }
        other.set(pose); // kept in case the next change comes mid-blend
        if (stunt != null) {
            third.play(stunt.motion, stunt.frame());
            pose.toward(third, stunt.amount());
        }
        Motion grip = find("grip");
        if (grip != null) {
            pose.replace(grip, 0.0f, 1.0f);
        }
        Motion arms = find("arm_offsets");
        if (arms != null) {
            pose.add(arms, 0.0f, 1.0f);
        }
        float busy = 0.0f;
        for (Play p : layers) {
            if (p.motion.kind == Kind.REPLACEMENT) {
                float amount = p.amount();
                pose.replace(p.motion, p.frame(), amount);
                busy = Math.max(busy, amount);
            }
        }
        boolean aims = stunt == null || landing();
        aiming += ((aims ? 1.0f : 0.0f) - aiming) * Math.min(1.0f, step * 10.0f);
        float yaw = (float) Math.toRadians(-wrap(aimYaw - facing));
        float pitch = (float) Math.toRadians(aimPitch);
        if (seat != null) {
            // What the rider looks at, as seen from the seat.
            float turn = (float) Math.toRadians(aimYaw);
            float level = (float) Math.cos(pitch);
            seat.invertAffine(root).transformDirection(look.set(-(float) Math.sin(turn) * level, (float) Math.sin(pitch),
                    (float) Math.cos(turn) * level)).normalize();
            yaw = (float) Math.atan2(-look.x, -look.z);
            pitch = (float) Math.asin(Math.clamp(look.y, -1.0f, 1.0f));
        }
        Motion still = aimScreen();
        if (still != null && aiming > 0.01f) {
            Motion running = aimRunning();
            if (running == still || moving < 0.01f) {
                pose.aim(still, yaw, pitch, aiming);
            } else if (moving > 0.99f) {
                pose.aim(running, yaw, pitch, aiming);
            } else {
                pose.aim(still, yaw, pitch, aiming * (1.0f - moving));
                pose.aim(running, yaw, pitch, aiming * moving);
            }
        }
        if (seat != null) {
            sway(find("acc_front_back"), push.z);
            sway(find("acc_left_right"), push.x);
            sway(find("acc_up_down"), push.y);
        }
        for (Play p : layers) {
            if (p.motion.kind == Kind.OVERLAY) {
                pose.add(p.motion, p.frame(), p.amount());
            }
        }
        if (face != null) {
            face.accept(pose);
        }
        if (seat != null) {
            root.set(seat);
        } else {
            root.rotationY((float) Math.toRadians(180.0f - facing));
        }
        // In a corner his body leans to one side of the spot he is on. The world has him where his hips are, so they go there.
        lairs += ((mode.startsWith("corner_") || mode.startsWith("bunker_") ? 1.0f : 0.0f) - lairs) * Math.min(1.0f, step * 9.0f);
        if (lairs > 0.01f && seat == null) {
            pose.place(root, bones);
            Matrix4f hips = bones[skeleton.order()[0]];
            root.setTranslation(-hips.m30() * lairs, 0.0f, -hips.m32() * lairs);
        }
        pose.place(root, bones);
        laid = true;
        reaching = 1.0f - Math.max(busy, stunt == null ? 0.0f : stunt.amount());
    }

    /** Leans the rider: first frame pushed back, right or down, last frame forward, left or up. */
    private void sway(Motion m, float by) {
        if (m != null && m.kind == Kind.OVERLAY) {
            pose.add(m, (Math.clamp(by, -1.0f, 1.0f) + 1.0f) * 0.5f * (m.frames - 1), 1.0f);
        }
    }

    // ------------------------------------------------------------------ hands

    private float reaching = 1.0f;

    /** 0 while the hands are busy with a reload or a throw, 1 when they are free to hold on. */
    public float reaching() {
        return reaching;
    }

    /** A marker on the body as it is now, or null. */
    public Matrix4f marker(String name, Matrix4f out) {
        HaloModel.Marker m = find(model, name);
        return m == null ? null : out.set(bones[m.node()]).translate(m.translation()).rotate(m.rotation());
    }

    private static HaloModel.Marker find(HaloModel model, String name) {
        for (HaloModel.Marker m : model.markers) {
            if (m.name().equals(name)) {
                return m;
            }
        }
        return null;
    }

    /** Brings a hand or foot to a place, bending the limb behind it. */
    public void reach(String marker, Matrix4f target, float amount) {
        HaloLimb limb = limbs.get(marker);
        if (limb == null) {
            if (limbs.containsKey(marker)) {
                return;
            }
            HaloModel.Marker m = find(model, marker);
            limb = m == null ? null : HaloLimb.of(skeleton, m.node(),
                    new Matrix4f().translation(m.translation()).rotate(m.rotation()));
            limbs.put(marker, limb);
            if (limb == null) {
                return;
            }
        }
        limb.reach(bones, target, amount);
    }

    /**
     * Puts hands and feet where this stance or seat wants them on a held weapon or a vehicle.
     *
     * @param thing its model, {@code place} where each of its bones is, in the body's own space
     */
    public void hold(HaloModel thing, Matrix4f[] place, float amount) {
        if (amount <= 0.0f) {
            return;
        }
        for (HaloMotions.Grip g : graph.grips(mode, held)) {
            HaloModel.Marker m = find(thing, g.target());
            if (m != null) {
                Matrix4f target = targets.computeIfAbsent(g.body(), k -> new Matrix4f());
                target.set(place[m.node()]).translate(m.translation()).rotate(m.rotation());
                reach(g.body(), target, amount);
            }
        }
    }
}
