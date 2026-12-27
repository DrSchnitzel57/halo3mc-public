package dev.halo3mc.mind;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloMotions.Kind;
import dev.halo3mc.motion.HaloMotions.Mark;
import dev.halo3mc.motion.HaloMotions.Motion;
import net.minecraft.world.phys.Vec3;

/**
 * What a creature's body is acting out, as far as the server has to know: how long it takes, when the deed is
 * done, and where it carries him. The client is told the motion's name and shows it.
 */
public final class Stage {
    private final HaloMobEntity mob;
    private Motion motion;
    private Runnable deed;
    private float at;
    private float deedAt;
    private boolean travels;
    private float yaw;
    private float hold;

    public Stage(HaloMobEntity mob) {
        this.mob = mob;
    }

    /** His graph of motions; null when his files are missing. */
    public HaloMotions graph() {
        Arms.Body body = Bodies.of(mob);
        return body == null || body.graph.isEmpty() ? null : HaloMotions.get(body.graph);
    }

    /** Whether his body knows a stance. */
    /** Whether it has a way of standing in a stance with what it holds. */
    public boolean stands(String stance) {
        HaloMotions g = graph();
        Arms.Weapon w = mob.gun() == null ? Arms.get().weapon(mob.weaponPath()) : mob.gun().def;
        return g != null && g.modes().contains(stance) && w != null && g.find(stance, g.nearest(w.held), w.name.isEmpty() ? "any" : w.name, "idle") != null;
    }

    public boolean knows(String stance) {
        HaloMotions g = graph();
        return g != null && g.modes().contains(stance);
    }

    /** The first of these he knows how to do, the way he stands and with what he holds; null when he knows none. */
    public Motion find(String... labels) {
        HaloMotions g = graph();
        if (g == null) {
            return null;
        }
        Arms.Weapon w = mob.gun() == null ? Arms.get().weapon(mob.weaponPath()) : mob.gun().def;
        String held = w == null || w.held.isEmpty() ? "unarmed" : g.nearest(w.held);
        String kind = w == null || w.name.isEmpty() ? "any" : w.name;
        for (String label : labels) {
            for (String mode : new String[] {mob.isBerserk() ? "berserk" : "combat", "combat", "any"}) {
                Motion m = g.find(mode, held, kind, label);
                if (m == null && !held.equals("unarmed")) {
                    m = g.find(mode, "unarmed", "any", label);
                }
                if (m != null) {
                    return HaloMotions.variant(m, mob.getRandom().nextFloat());
                }
            }
        }
        return null;
    }

    /**
     * Acts something out.
     *
     * @param goes whether the motion carries him along
     * @param done what happens at its key moment, or null
     * @return how long it takes in seconds; 0 when he does not know how
     */
    public float play(boolean goes, Runnable done, String... labels) {
        Motion m = find(labels);
        return m == null ? 0.0f : play(m, goes, done);
    }

    public float play(Motion m, boolean goes, Runnable done) {
        finish();
        motion = m;
        travels = goes;
        deed = done;
        deedAt = m.when(Mark.KEY, m.seconds() * 0.45f);
        at = 0.0f;
        hold = 0.0f;
        yaw = mob.yBodyRot;
        mob.show(m.name);
        return m.seconds();
    }

    /** Keeps the last picture for a while longer. */
    public void hold(float seconds) {
        hold = seconds;
    }

    /** Breaks off; what was not done yet is not done any more. */
    public void stop() {
        motion = null;
        deed = null;
    }

    private void finish() {
        Runnable left = deed;
        deed = null;
        motion = null;
        if (left != null && at >= deedAt) {
            left.run();
        }
    }

    /** His whole body is taken up by it. */
    public boolean busy() {
        return motion != null && motion.kind == Kind.POSE;
    }

    /** His hands are. */
    public boolean busyHands() {
        return motion != null && motion.kind != Kind.OVERLAY;
    }

    public String doing() {
        return motion == null ? "" : motion.name;
    }

    /** A tick goes by. */
    public void tick() {
        if (motion == null) {
            return;
        }
        at += 0.05f;
        if (deed != null && at >= deedAt) {
            Runnable now = deed;
            deed = null;
            now.run();
        }
        if (motion != null && at >= motion.seconds() + hold - 0.025f) {
            Runnable late = deed; // some deeds are marked on the very last picture
            motion = null;
            deed = null;
            if (late != null) {
                late.run();
            }
        }
    }

    /** How far it carries him in the next tick, blocks; null when he goes by his own legs. */
    public Vec3 step() {
        if (motion == null || motion.kind != Kind.POSE) {
            return null;
        }
        if (!travels) {
            return Vec3.ZERO;
        }
        return HaloMotions.step(motion, at, at + 0.05f, yaw);
    }
}
