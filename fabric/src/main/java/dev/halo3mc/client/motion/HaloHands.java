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

/**
 * The player's own hands with a weapon in them: one skeleton for arms and gun, moved by the weapon's own
 * first-person graph. On top of what the hands do, the gun trails the way Halo's does: it hangs back as you
 * run, drifts as you strafe, lags behind quick turns and draws in as you look up or down.
 */
public final class HaloHands {
    /** Degrees; up is positive. */
    public float pitch;
    /** How fast the view turns, degrees a second; right and up are positive. */
    public float turnSpeed;
    public float pitchSpeed;
    /** Movement seen from the player, blocks a second. */
    public float forward;
    public float right;
    /** Fraction of a full run, for the bounce of the step. */
    public float stride;
    public boolean dual;
    /** What the hands return to between actions: idle, overheated, overcharged. */
    public String rest = "idle";

    public final HaloMotions graph;
    public final HaloSkeleton skeleton;
    /** Every bone in camera space. */
    public final Matrix4f[] bones;
    private final HaloObject object;
    private final HaloPose pose;
    private final HaloPose from;
    private final Matrix4f root = new Matrix4f();
    private Motion base;
    private String baseLabel = "";
    private boolean basePair;
    private double baseSeconds;
    private Motion action;
    private String actionLabel = "";
    private double actionSeconds;
    private float actionRate = 1.0f;
    private float fade = 1.0f;
    private float fadeSeconds = 0.1f;
    private double stepSeconds;
    private double clock = Double.NaN;
    private double quiet;
    private float trailBack;
    private float trailSide;
    private float trailYaw;
    private float trailPitch;
    private float turned;
    private float bounce;
    private final List<HaloBody.Moment> moments = new ArrayList<>();

    public HaloHands(HaloMotions graph, HaloModel arms, HaloModel weapon, HaloObject object) {
        this.graph = graph;
        this.object = object;
        skeleton = weapon == null ? HaloSkeleton.of(graph, arms) : HaloSkeleton.of(graph, arms, weapon);
        pose = new HaloPose(skeleton);
        from = new HaloPose(skeleton);
        bones = HaloPose.matrices(skeleton.size());
    }

    private Motion find(String what) {
        return graph.find("any", dual ? "dual" : "any", "any", what);
    }

    public boolean knows(String what) {
        return find(what) != null;
    }

    /**
     * Starts an action from its first frame.
     *
     * @param length how long it should take in seconds, or 0 for its own time
     * @param roll   0..1, picks one of several takes
     */
    public boolean act(String what, float length, float roll) {
        Motion m = HaloMotions.variant(find(what), roll);
        if (m == null || m.kind != Kind.POSE) {
            return false;
        }
        boolean shot = what.startsWith("fire");
        change(shot ? 0.02f : 0.09f);
        action = m;
        actionLabel = what;
        actionSeconds = 0.0;
        actionRate = length > 0.0f ? m.seconds() / length : 1.0f;
        quiet = 0.0;
        return true;
    }

    /** What the hands are doing right now, or empty. */
    public String acting() {
        return action == null ? "" : actionLabel;
    }

    /** How far the current action is, 0..1. */
    public float progress() {
        return action == null ? 0.0f : (float) Math.min(1.0, actionSeconds / action.seconds());
    }

    public void stop(String what) {
        if (action != null && actionLabel.equals(what)) {
            change(0.12f);
            action = null;
        }
    }

    /** Sounds, effects and marks passed since the last call. */
    public List<HaloBody.Moment> moments() {
        if (moments.isEmpty()) {
            return List.of();
        }
        List<HaloBody.Moment> out = List.copyOf(moments);
        moments.clear();
        return out;
    }

    private void change(float seconds) {
        from.set(pose);
        fade = Double.isNaN(clock) ? 1.0f : 0.0f;
        fadeSeconds = seconds;
    }

    /** Moves on to an absolute time and poses arms and gun. */
    public void update(double now, HaloInputs values) {
        if (now == clock) {
            return;
        }
        float dt = Double.isNaN(clock) ? 0.0f : (float) Math.clamp(now - clock, 0.0, 0.5);
        if (action != null && actionSeconds >= action.seconds()) {
            change(actionLabel.startsWith("fire") ? 0.08f : 0.15f);
            action = null;
        }
        String wanted = find(rest) != null ? rest : "idle";
        if (action == null && (base == null || !wanted.equals(baseLabel) || dual != basePair)) {
            change(0.15f);
            base = find(wanted);
            basePair = dual;
            baseLabel = wanted;
            baseSeconds = 0.0;
        }
        clock = now;
        fade = Math.min(1.0f, fade + dt / Math.max(1e-3f, fadeSeconds));
        double was;
        if (action != null) {
            was = actionSeconds;
            actionSeconds += dt * actionRate;
            collect(action, was, actionSeconds, false);
        } else if (base != null) {
            was = baseSeconds;
            baseSeconds += dt;
            collect(base, was, baseSeconds, true);
            // Left alone for a while, the hands check the gun over.
            quiet = stride > 0.2f || !baseLabel.equals("idle") ? 0.0 : quiet + dt;
            if (quiet > 14.0) {
                act("posing", 0.0f, (float) Math.random());
            }
        }
        trail(dt);
        compose(values);
    }

    /** The gun follows the body with a little delay, further the harder it is thrown about. */
    private void trail(float dt) {
        float soft = 1.0f - (float) Math.exp(-dt * 9.0f);
        float quick = 1.0f - (float) Math.exp(-dt * 14.0f);
        trailBack += (Math.clamp(forward / 7.0f, -1.0f, 1.0f) - trailBack) * soft;
        trailSide += (Math.clamp(right / 6.0f, -1.0f, 1.0f) - trailSide) * soft;
        trailYaw += (Math.clamp(turnSpeed / 240.0f, -1.0f, 1.0f) - trailYaw) * quick;
        trailPitch += (Math.clamp(pitchSpeed / 200.0f, -1.0f, 1.0f) - trailPitch) * quick;
        turned += (Math.clamp(-turnSpeed / 180.0f, -1.0f, 1.0f) * 57.0f - turned) * soft;
        bounce += (Math.clamp(stride, 0.0f, 1.4f) - bounce) * soft;
        stepSeconds += dt * Math.max(0.6f, stride);
    }

    private void compose(HaloInputs values) {
        if (action != null) {
            pose.play(action, (float) Math.min(actionSeconds * HaloMotions.FRAMES_PER_SECOND, action.frames - 1.0));
        } else if (base != null) {
            pose.play(base, HaloPose.loop(base, baseSeconds));
        } else {
            pose.rest();
        }
        if (fade < 1.0f) {
            pose.toward(from, 1.0f - HaloBody.ease(fade));
        }
        Motion look = find("pitch_and_turn");
        if (look != null) {
            pose.aim(look, (float) Math.toRadians(turned), (float) Math.toRadians(pitch), 1.0f);
        }
        Motion step = find("moving");
        if (step != null) {
            pose.add(step, HaloPose.loop(step, stepSeconds), Math.min(1.0f, bounce));
        }
        Motion pushes = find("overlays");
        if (pushes != null && pushes.frames >= 9) {
            push(pushes, 0, 1, trailBack);
            push(pushes, 2, 3, trailSide);
            push(pushes, 5, 6, trailYaw);
            push(pushes, 8, 7, trailPitch);
        }
        HaloMotions own = object == null ? null : HaloMotions.get(object.animation);
        if (own != null) {
            for (HaloMotions.Driven d : own.driven) {
                if (d.motion() != null) {
                    pose.add(d.motion(), Math.clamp(values.value(d.value()), 0.0f, 1.0f) * (d.motion().frames - 1), 1.0f);
                }
            }
        }
        pose.place(root, bones);
    }

    /** One pair of Halo's push poses: the first for positive amounts, the second for negative. */
    private void push(Motion m, int positive, int negative, float amount) {
        if (Math.abs(amount) > 0.002f) {
            pose.add(m, amount > 0.0f ? positive : negative, Math.abs(amount));
        }
    }

    private void collect(Motion m, double was, double now, boolean loops) {
        double first = was == 0.0 ? -1.0 : was * HaloMotions.FRAMES_PER_SECOND;
        double last = now * HaloMotions.FRAMES_PER_SECOND;
        for (HaloMotions.Cue c : m.sounds) {
            if (c.frame() > first && c.frame() <= last) {
                moments.add(new HaloBody.Moment(null, c, null));
            }
        }
        for (HaloMotions.Event e : m.events) {
            if (e.frame() > first && e.frame() <= last) {
                moments.add(new HaloBody.Moment(e.mark(), null, null));
            }
        }
        if (moments.size() > 32) {
            moments.subList(0, 16).clear();
        }
    }

    // ------------------------------------------------------------------ results

    /** Copies the bones one of the models uses, in that model's own order. */
    public void fill(HaloModel model, Matrix4f[] out) {
        for (int i = 0; i < out.length; i++) {
            int bone = skeleton.bone(model.nodes[i].name());
            if (bone >= 0) {
                out[i].set(bones[bone]);
            } else {
                HaloModel.Node n = model.nodes[i];
                (n.parent() >= 0 ? out[n.parent()] : root).translate(n.translation(), out[i]).rotate(n.rotation());
            }
        }
    }

    /** The camera's own movement in this action, relative to rest; identity for graphs without one. */
    public boolean camera(Matrix4f out) {
        int bone = skeleton.bone("camera_control");
        if (bone < 0) {
            return false;
        }
        out.set(bones[bone]);
        return true;
    }
}
