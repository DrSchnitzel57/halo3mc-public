package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Act;
import dev.halo3mc.arms.Arms.Fuse;
import dev.halo3mc.arms.Arms.Material;
import dev.halo3mc.arms.Arms.Response;
import dev.halo3mc.arms.Arms.Round;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * One shot on its way, moved the way Halo moves it. The game that decides and the one that shows it both run
 * this, from the same start and the same number for chance, so they see the same shot do the same things.
 */
public final class Flight {
    /** Halo thinks in steps this long. */
    public static final float STEP = 1.0f / 60.0f;
    /** One of Minecraft's ticks in those steps. */
    public static final int STEPS = 3;
    private static final int MOST_CONTACTS = 24;

    /**
     * Something in the way.
     *
     * @param share how far along the step, 0 to 1
     * @param skin  what the struck body calls that part of itself, or empty
     */
    public record Contact(double share, Vec3 at, Vec3 normal, Material material, Entity entity, String skin, String region,
                          BlockPos block, boolean liquid) {
    }

    /** What a shot flies through. */
    public interface Space {
        /** The first thing between two points, or null. Things the flight says it {@link #passes} are not there. */
        Contact meet(Flight flight, Vec3 from, Vec3 to);

        /** Whether a point is under water or lava. */
        boolean wet(Vec3 at);
    }

    /** Who wants to know what becomes of a shot. */
    public interface Watcher {
        /**
         * It struck something.
         *
         * @param before the way it was going, in blocks a second
         */
        void met(Flight flight, Contact contact, Act act, Vec3 before);

        /** Its countdown began. */
        default void lit(Flight flight) {
        }

        /** It went off; {@code normal} is zero in the open air. */
        void burst(Flight flight, Vec3 normal);
    }

    public final Round round;
    public final int seed;
    public Vec3 at;
    /** Blocks a second. */
    public Vec3 speed;
    public Entity owner;
    public Entity target;
    /** Where on the target it aims, above its feet. */
    public float targetHeight;
    public float travelled;
    public float age;
    /** Seconds until it goes off; NaN while nothing counts down. */
    public float left = Float.NaN;
    public int contacts;
    public boolean resting;
    public boolean over;
    /** What it sticks in, and where, seen from the way that faces. */
    public Entity stuck;
    public Vec3 stuckAt;
    /** The way it was going when it last struck something. */
    public Vec3 heading;
    /** The surface it last touched. */
    public Vec3 floor = Vec3.ZERO;
    private boolean wasLit;
    private boolean wet;
    private boolean wasFast;
    private float scale = 1.0f;
    private BlockPos lastBlock;
    private int lastEntity = -1;
    private boolean lastLiquid;

    public Flight(Round round, int seed, Vec3 from, Vec3 way) {
        this.round = round;
        this.seed = seed;
        at = from;
        heading = way.normalize();
        speed = heading.scale(round.startSpeed);
        wasFast = round.startSpeed > 0.0f && round.startSpeed >= round.slowest;
        if (round.fuse == Fuse.AT_ONCE && round.timerHigh > 0.0f) {
            light();
        }
    }

    /** Slower or faster than its file says: what bots fire, what hands throw. */
    public Flight paced(float scale) {
        this.scale = scale;
        speed = speed.scale(scale);
        return this;
    }

    /** A number between 0 and 1 that is the same on every side of the connection. */
    public float roll(int salt) {
        return roll(seed, contacts * 31 + salt);
    }

    public static float roll(int seed, int salt) {
        int h = seed * 0x9E3779B9 ^ salt * 0x85EBCA6B;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        h *= 0x297A2D39;
        h ^= h >>> 15;
        return (h >>> 8) / (float) (1 << 24);
    }

    /** Whether it went through this already and must not meet it again. */
    public boolean passes(Entity entity) {
        return entity.getId() == lastEntity;
    }

    public boolean passes(BlockPos block, boolean liquid) {
        return liquid ? lastLiquid : block.equals(lastBlock);
    }

    /** How much of its damage it does here, 0 to 1. */
    public float strength() {
        return round.strengthAfter(travelled);
    }

    private void light() {
        if (wasLit) {
            return;
        }
        wasLit = true;
        boolean longest = stuck != null && round.flags.contains("detonation_max_time_if_attached");
        left = longest ? Math.max(round.timerLow, round.timerHigh)
                : round.timerLow + (round.timerHigh - round.timerLow) * roll(seed, 7);
    }

    /** Moves it on by {@link #STEP}. */
    public void step(Space space, Watcher watcher) {
        if (over) {
            return;
        }
        age += STEP;
        if (!Float.isNaN(left)) {
            left -= STEP;
            if (left <= 0.0f && age >= round.arming) {
                finish(watcher, stuck != null || resting ? floor : Vec3.ZERO);
                return;
            }
        }
        if (stuck != null) {
            if (stuck.isRemoved()) {
                stuck = null;
                stuckAt = null;
                speed = Vec3.ZERO;
            } else {
                at = Bodies.held(stuck, stuckAt, 1.0f);
                return;
            }
        }
        if (stuckAt != null || resting) {
            // Whatever it lies on or sticks in may be dug away.
            if (((int) (age / STEP) & 7) == 0 && space.meet(this, at.add(floor.scale(0.05)), at.subtract(floor.scale(0.12))) == null) {
                resting = false;
                stuckAt = null;
                lastBlock = null;
            }
            return;
        }
        move(space, watcher, STEP);
    }

    /** Lets something that is there at once go all the way. */
    public void rush(Space space, Watcher watcher) {
        float speed = Math.max(1.0f, round.startSpeed);
        move(space, watcher, Math.max(1.0f, round.reach) / speed);
        if (!over) {
            over = true;
        }
    }

    private void move(Space space, Watcher watcher, float seconds) {
        steer(seconds);
        float fall = wet ? round.waterGravity : round.gravity;
        Vec3 from = at;
        Vec3 before = speed;
        speed = speed.add(0.0, -fall * seconds, 0.0);
        if (round.startSpeed != round.endSpeed) {
            double now = speed.length();
            if (now > 1e-6) {
                speed = speed.scale(round.speedAfter(travelled) * scale / now);
            }
        }
        Vec3 way = before.add(speed).scale(0.5 * seconds);
        for (int turn = 0; turn < MOST_CONTACTS; turn++) {
            double length = way.length();
            if (length < 1e-7) {
                break;
            }
            if (round.reach > 0.0f && travelled + length > round.reach) {
                way = way.scale((round.reach - travelled) / length);
                length = round.reach - travelled;
            }
            Contact c = space.meet(this, from, from.add(way));
            if (c == null) {
                at = from.add(way);
                travelled += (float) length;
                lastBlock = null;
                lastEntity = -1;
                break;
            }
            travelled += (float) (length * c.share());
            at = c.at();
            Vec3 on = strike(c, watcher, way.scale(1.0 - c.share()));
            if (over || on == null) {
                return;
            }
            from = at;
            way = on;
        }
        if (round.reach > 0.0f && travelled >= round.reach - 1e-3f) {
            finish(watcher, Vec3.ZERO);
            return;
        }
        wet = space.wet(at);
        // Too slow ends it, but not what was never fast: a thrown firebomb is below its limit all the way.
        float slowest = round.slowest * Math.min(1.0f, scale); // whoever shoots slower also gives up later
        if (slowest > 0.0f) {
            double now = speed.length();
            wasFast |= now >= slowest;
            if (now < slowest * 0.98 && (wasFast || contacts > 0)) {
                finish(watcher, Vec3.ZERO);
            }
        }
    }

    /** What becomes of it at a contact. Returns the way still to go in this step, or null when there is none. */
    private Vec3 strike(Contact c, Watcher watcher, Vec3 rest) {
        return strike(c, c.liquid() ? Act.PIERCE : choose(round.on(c.material()), c), watcher, rest);
    }

    /** Told from elsewhere that it struck something and what came of it. */
    public void strike(Contact c, Act act, Vec3 going, Watcher watcher) {
        at = c.at();
        speed = going;
        strike(c, act, watcher, Vec3.ZERO);
    }

    private Vec3 strike(Contact c, Act act, Watcher watcher, Vec3 rest) {
        Response r = round.on(c.material());
        Vec3 before = speed;
        contacts++;
        floor = c.normal();
        heading = before.lengthSqr() < 1e-9 ? heading : before.normalize();
        watcher.met(this, c, act, before);
        switch (act) {
            case PIERCE -> {
                lastBlock = c.block();
                lastEntity = c.entity() == null ? -1 : c.entity().getId();
                lastLiquid = c.liquid();
                wet = c.liquid();
                speed = speed.scale(1.0 - r.entry());
                if (c.block() != null && !c.liquid() && c.material().is("soft_organic_plant") && ++leaves > 3 + r.reach() * 4.0f) {
                    over = true;
                }
                return rest;
            }
            case BOUNCE, DUD -> {
                if (round.fuse == Fuse.AFTER_BOUNCE && round.timerHigh > 0.0f) {
                    lit(watcher);
                }
                double into = speed.dot(c.normal());
                Vec3 off = c.normal().scale(into);
                Vec3 along = speed.subtract(off);
                float a = act == Act.DUD ? 0.35f : r.along();
                float i = act == Act.DUD ? 0.6f : r.into();
                Vec3 out = along.scale(1.0 - a).subtract(off.scale(1.0 - i));
                if (r.noise() > 0.0f) {
                    out = astray(out, r.noise(), roll(3), roll(4));
                    if (out.dot(c.normal()) < 0.0) {
                        out = out.subtract(c.normal().scale(2.0 * out.dot(c.normal())));
                    }
                }
                double share = speed.length() < 1e-6 ? 0.0 : out.length() / speed.length();
                speed = out;
                at = at.add(c.normal().scale(0.002));
                lastBlock = null;
                lastEntity = c.entity() == null ? -1 : c.entity().getId();
                if (act == Act.DUD) {
                    over = true; // it goes on only to be seen
                    return null;
                }
                if (round.gravity > 0.0f && c.normal().y > 0.6 && out.dot(c.normal()) < 0.9 && out.length() < 1.6) {
                    settle(watcher, c);
                    return null;
                }
                return out.scale(rest.length() * share / Math.max(1e-6, out.length()));
            }
            case ATTACH -> {
                stuck = c.entity();
                stuckAt = c.entity() == null ? c.at() : Bodies.hold(c.entity(), c.at());
                speed = before.normalize().scale(1e-3);
                if (round.timerHigh > 0.0f || round.timerLow > 0.0f) {
                    lit(watcher);
                } else if (round.slowest > 0.0f) {
                    finish(watcher, c.normal()); // it has no clock, but stands still now: a brute shot's grenade that struck at a slant
                }
                return null;
            }
            case FIZZLE -> {
                over = true;
                return null;
            }
            default -> {
                finish(watcher, c.normal());
                return null;
            }
        }
    }

    private int leaves;

    private void settle(Watcher watcher, Contact c) {
        resting = true;
        speed = Vec3.ZERO;
        if (c.entity() != null) {
            stuck = c.entity();
            stuckAt = Bodies.hold(c.entity(), c.at());
        }
        if (round.timerHigh > 0.0f) {
            lit(watcher);
        }
    }

    private void lit(Watcher watcher) {
        if (!wasLit) {
            light();
            watcher.lit(this);
        }
    }

    private Act choose(Response r, Contact c) {
        if (r.usual() == r.maybe() || r.chance() <= 0.0f && r.high() <= 0.0f) {
            return r.usual();
        }
        boolean unit = c.entity() != null && !Bodies.huge(c.entity());
        if (r.onlyUnits() && !unit || r.neverUnits() && unit) {
            return r.usual();
        }
        double fast = speed.length();
        if (r.high() > 0.0f) {
            double angle = fast < 1e-6 ? Math.PI / 2 : Math.asin(Math.clamp(-speed.dot(c.normal()) / fast, 0.0, 1.0));
            if (angle < r.low() || angle > r.high()) {
                return r.usual();
            }
        }
        if (r.fastest() > 0.0f && (fast < r.slowest() || fast > r.fastest())) {
            return r.usual();
        }
        return r.chance() > 0.0f && roll(1) >= r.chance() ? r.usual() : r.maybe();
    }

    private void finish(Watcher watcher, Vec3 normal) {
        over = true;
        if (round.bursts()) {
            watcher.burst(this, normal);
        }
    }

    /** Sets it off now, whatever it was waiting for. */
    public void burst(Watcher watcher) {
        if (!over) {
            finish(watcher, stuck != null || resting ? floor : Vec3.ZERO);
        }
    }

    /** Turns toward what it chases, as fast as it can and no faster. */
    private void steer(float seconds) {
        if (target == null || !round.guided() || contacts > 0) {
            return;
        }
        if (target.isRemoved() || !target.isAlive()) {
            target = null;
            return;
        }
        double fast = speed.length();
        if (fast < 1e-6) {
            return;
        }
        Vec3 goal = target.position().add(0.0, targetHeight, 0.0);
        double seconds2 = goal.distanceTo(at) / fast;
        Vec3 lead = target.getDeltaMovement().scale(20.0 * round.leading * Math.min(1.5, seconds2));
        Vec3 to = goal.add(lead.x, target.onGround() ? 0.0 : lead.y, lead.z).subtract(at);
        double far = to.length();
        if (far < 0.05) {
            return;
        }
        Vec3 way = speed.scale(1.0 / fast);
        to = to.scale(1.0 / far);
        double cos = Math.clamp(way.dot(to), -1.0, 1.0);
        if (cos < 0.0 && !round.flags.contains("can_track_behind_itself")) {
            target = null;
            return;
        }
        double angle = Math.acos(cos);
        double most = (round.turnLow + (round.turnHigh - round.turnLow) * roll(seed, 11)) * seconds;
        if (angle < 1e-5) {
            return;
        }
        double part = Math.min(1.0, most / angle);
        double sin = Math.sin(angle);
        Vec3 turned = way.scale(Math.sin((1.0 - part) * angle) / sin).add(to.scale(Math.sin(part * angle) / sin));
        speed = turned.normalize().scale(fast);
    }

    // ------------------------------------------------------------------ helpers

    /** Turns a way by at most an angle, the same for the same numbers. */
    public static Vec3 astray(Vec3 way, double angle, float share, float round) {
        double length = way.length();
        if (length < 1e-9 || angle <= 0.0) {
            return way;
        }
        Vec3 f = way.scale(1.0 / length);
        Vec3 side = Math.abs(f.y) > 0.99 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(-f.z, 0.0, f.x).normalize();
        Vec3 up = side.cross(f);
        double off = Math.tan(angle * share);
        double turn = round * Math.PI * 2.0;
        return f.add(side.scale(Math.cos(turn) * off)).add(up.scale(Math.sin(turn) * off)).normalize().scale(length);
    }
}
