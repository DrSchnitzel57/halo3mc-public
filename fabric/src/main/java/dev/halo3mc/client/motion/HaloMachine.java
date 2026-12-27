package dev.halo3mc.client.motion;

import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloModel;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.motion.HaloMotions.Kind;
import dev.halo3mc.motion.HaloMotions.Motion;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A vehicle or a turret: Halo's own rules for which of its parts move with what.
 *
 * <p>Wheels steer, roll and hang on their springs, hatches open and close, guns follow the crosshair and
 * kick, fans spin up. A machine that was never given a motion for one of these simply does not do it.
 *
 * <p>Set the public fields, call {@link #update}, then {@link #place}.
 */
public final class HaloMachine {
    public final HaloModel model;
    public final HaloSkeleton skeleton;
    public final HaloMotions graph;
    /** Where every bone is after {@link #place}. */
    public final Matrix4f[] bones;
    /** Live values for its materials and self-moving parts, by Halo's names. */
    public final HaloInputs values = new HaloInputs();

    /** -1 full right, 1 full left. */
    public float steer;
    /** Turns the front and rear wheels have made; only the fraction shows. */
    public double rolled;
    public double rolledRear;
    /** Share of top speed, 0..1. */
    public float speed;
    /** Push felt by what hangs loose on it: left, up and forward, each -1..1. */
    public final Vector3f push = new Vector3f();
    /** Somebody is aboard: hatches shut, engines run. */
    public boolean crewed;
    /** Where its guns point, radians left of and above straight ahead. */
    public float aimYaw;
    public float aimPitch;
    /** For each {@link #springs}: 0 hanging free, 1 pressed all the way in. */
    public final float[] pressed;
    /** Lift engines on each side, -1 backwards to 1 forwards, for machines that hover on them. */
    public float liftLeft;
    public float liftRight;

    public final List<HaloMotions.Suspension> springs;

    private static final class Kick {
        final Motion motion;
        double seconds;

        Kick(Motion motion) {
            this.motion = motion;
        }
    }

    private final HaloPose pose;
    private final Motion idle;
    private final Motion opening;
    private final Motion closing;
    private final Motion steering;
    private final Motion rolling;
    private final Motion rollingRear;
    private final Motion velocity;
    private final Motion rocking;
    private final Motion aiming;
    private final Motion accForward;
    private final Motion accLeft;
    private final Motion accUp;
    private final Motion leftLift;
    private final Motion rightLift;
    private final List<Kick> kicks = new ArrayList<>();
    private Boolean wasCrewed;
    private double hatch;

    public HaloMachine(HaloModel model, HaloObject object) {
        this(model, object == null ? null : HaloMotions.get(object.animation));
    }

    /** @param graph its motions, or null for a machine without any */
    HaloMachine(HaloModel model, HaloMotions graph) {
        this.model = model;
        this.graph = graph;
        skeleton = HaloSkeleton.of(model);
        pose = new HaloPose(skeleton);
        bones = HaloPose.matrices(skeleton.size());
        springs = graph == null ? List.of() : graph.suspension;
        pressed = new float[springs.size()];
        for (int i = 0; i < pressed.length; i++) {
            pressed[i] = restingPress(springs.get(i));
        }
        idle = whole("idle");
        opening = whole("opening");
        closing = whole("closing");
        steering = extra("steering");
        rolling = extra("ground_speed");
        rollingRear = extra("ground_speed_rear");
        velocity = extra("velocity");
        rocking = extra("suspension");
        aiming = extra("aim_still_up");
        accForward = extra("acc_front_back");
        accLeft = extra("acc_left_right");
        accUp = extra("acc_up_down");
        leftLift = extra("l_lift_aim");
        rightLift = extra("r_lift_aim");
    }

    private Motion find(String label) {
        if (graph == null) {
            return null;
        }
        Motion m = graph.find("combat", "fixed", "any", label);
        return m != null ? m : graph.find("combat", "any", "any", label);
    }

    private Motion whole(String label) {
        Motion m = find(label);
        return m != null && m.kind == Kind.POSE ? m : null;
    }

    private Motion extra(String label) {
        Motion m = find(label);
        return m != null && m.kind == Kind.OVERLAY ? m : null;
    }

    /** How far in a spring sits when its wheel is exactly where the model has it. */
    private float restingPress(HaloMotions.Suspension s) {
        Motion m = s.motion();
        return m == null ? 0.5f : pose.still(m) / Math.max(1, m.frames - 1);
    }

    /** Whether it has a gun of its own that turns or tips. */
    public boolean aims() {
        return aiming != null;
    }

    /** Whether its wheels roll. */
    public boolean rolls() {
        return rolling != null;
    }

    /** The bones that roll, for finding out how big the wheels are. */
    public int[] wheels() {
        return rolling == null ? new int[0] : HaloPose.touched(skeleton, rolling);
    }

    /** Plays the kick of a shot. {@code barrel} 0 is the main gun. */
    public void fire(int barrel) {
        if (graph == null) {
            return;
        }
        String label = barrel == 0 ? "fire_1" : "fire_2";
        Motion m = graph.anywhere(label);
        if (m == null || m.kind != Kind.OVERLAY) {
            return;
        }
        kicks.removeIf(k -> k.motion == m);
        kicks.add(new Kick(m));
    }

    private Motion act;
    private double acting;
    private boolean again;

    /**
     * Shows one of its motions in place of standing still, from the beginning.
     *
     * @param repeats whether it starts over; else it stays on its last frame
     * @return seconds it takes, or 0 when it has no such motion
     */
    public float act(String label, boolean repeats) {
        Motion m = whole(label);
        if (m != null) {
            act = m;
            acting = 0.0;
            again = repeats;
        }
        return m == null ? 0.0f : m.seconds();
    }

    /** Moves its own parts on by {@code dt} seconds and poses it. */
    public void update(float dt) {
        pose.rest();
        if (act != null) {
            pose.play(act, again ? HaloPose.loop(act, acting) : (float) Math.min(acting * HaloMotions.FRAMES_PER_SECOND, act.frames - 1.0));
            acting += dt;
        } else if (idle != null) {
            pose.play(idle, 0.0f);
        }
        if (wasCrewed == null || wasCrewed != crewed) {
            hatch = wasCrewed == null ? 1.0e6 : 0.0;
            wasCrewed = crewed;
        }
        hatch += dt;
        Motion door = crewed ? closing : opening;
        if (door != null) {
            pose.play(door, (float) Math.min(hatch * HaloMotions.FRAMES_PER_SECOND, door.frames - 1.0));
        }
        across(steering, steer);
        turn(rolling, rolled);
        turn(rollingRear, rolledRear);
        if (velocity != null) {
            pose.add(velocity, Math.clamp(speed, 0.0f, 1.0f) * (velocity.frames - 1), 1.0f);
        }
        across(rocking, push.y);
        for (int i = 0; i < pressed.length; i++) {
            Motion m = springs.get(i).motion();
            if (m != null) {
                pose.add(m, Math.clamp(pressed[i], 0.0f, 1.0f) * (m.frames - 1), 1.0f);
            }
        }
        if (aiming != null) {
            pose.aim(aiming, aimYaw, aimPitch, 1.0f);
        }
        across(accForward, push.z);
        across(accLeft, push.x);
        across(accUp, push.y);
        lift(leftLift, liftLeft);
        lift(rightLift, liftRight);
        for (int i = kicks.size() - 1; i >= 0; i--) {
            Kick k = kicks.get(i);
            pose.add(k.motion, (float) Math.min(k.seconds * HaloMotions.FRAMES_PER_SECOND, k.motion.frames - 1.0), 1.0f);
            k.seconds += dt;
            if (k.seconds >= k.motion.seconds()) {
                kicks.remove(i);
            }
        }
        if (graph != null) {
            for (HaloMotions.Driven d : graph.driven) {
                if (d.motion() != null) {
                    turn(d.motion(), values.value(d.value()));
                }
            }
        }
    }

    /** Halfway through a motion that somebody else keeps the time of; to be called after {@link #update}. */
    public void stand(Motion m, float part) {
        pose.rest().add(m, Math.clamp(part, 0.0f, 1.0f) * (m.frames - 1), 1.0f);
    }

    /** An overlay whose first frame is all the way to one side and whose last to the other. */
    private void across(Motion m, float at) {
        if (m != null) {
            pose.add(m, (Math.clamp(at, -1.0f, 1.0f) + 1.0f) * 0.5f * (m.frames - 1), 1.0f);
        }
    }

    /** An overlay that shows one full turn. */
    private void turn(Motion m, double turns) {
        if (m != null) {
            pose.add(m, (float) (turns - Math.floor(turns)) * (m.frames - 1), 1.0f);
        }
    }

    private void lift(Motion m, float at) {
        if (m != null && m.screen != null) {
            pose.aim(m, 0.0f, at * m.screen.upStep() * m.screen.up(), 1.0f);
        }
    }

    /** Puts every bone where it belongs once the machine stands at {@code root}. */
    public void place(Matrix4f root) {
        pose.place(root, bones);
    }

    /** A marker as the machine is now, or null when it has none of that name. */
    public Matrix4f marker(String name, Matrix4f out) {
        for (HaloModel.Marker m : model.markers) {
            if (m.name().equals(name)) {
                return out.set(bones[m.node()]).translate(m.translation()).rotate(m.rotation());
            }
        }
        return null;
    }
}
