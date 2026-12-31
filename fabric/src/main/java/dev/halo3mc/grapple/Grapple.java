package dev.halo3mc.grapple;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * How a cable pulls a Spartan. Halo 3 has no grappling hook; this one goes by what is known of the later one: it takes
 * hold of what the crosshair is on, reels him in fast, lets him lean on the cable so that he swings, and whatever speed he
 * has when it lets go is his to keep, as it is with everything in Halo's air.
 *
 * <p>All its numbers are here. Lengths in blocks, times in ticks.</p>
 */
public final class Grapple {
    /**
     * How good a hook is; every base that is taken in a world brings everybody there nearer to a better one.
     *
     * @param bases how many it takes
     * @param reach how far it goes
     * @param jerk  speed along the cable it begins with, {@code gain} what it wins every tick, {@code most} the most it makes
     * @param rest  until it can be thrown again after it has held
     * @param held  how many throws there are before it has to rest
     * @param news  what is new about it
     */
    public record Reel(int bases, double reach, double jerk, double gain, double most, int rest, int held, String news) {
    }

    public static final java.util.List<Reel> REELS = java.util.List.of(
            new Reel(0, 32.0, 0.50, 0.15, 1.5, 30, 1, ""),
            new Reel(1, 32.0, 0.60, 0.19, 1.8, 22, 1, "a stronger winch pulls faster and is ready sooner"),
            new Reel(3, 44.0, 0.60, 0.19, 1.8, 22, 1, "a longer cable reaches 44 blocks"),
            new Reel(5, 44.0, 0.60, 0.19, 1.8, 22, 2, "you can throw it twice in a row"),
            new Reel(8, 52.0, 0.70, 0.22, 2.1, 18, 2, "as fast and as long as it gets"));

    /** How fast the hook flies. */
    public static final double FLIES = 10.0;
    /** How near something to be fetched has to be to the way it flies. */
    public static final double CATCH = 0.75;
    /** Until it can be thrown again when it has not held, and at the very least between two throws. */
    public static final int MISSED = 8, GAP = 4;
    /** The longest it pulls. */
    static final int LONGEST = 80;
    /** What leaning does, what is left of swinging after a tick, and how much he still weighs on the cable. */
    static final double LEAN = 0.035, SWINGS = 0.985, WEIGHS = 0.3;
    /** From so near on he goes straight in, and is let go once he gets no nearer: nobody is whipped about on a short cable. */
    static final double SHORT = 5.0, STEADIES = 0.66;
    /** How far above an edge his feet come on the way over it. */
    private static final double CLEARS = 0.4;
    /** How much of his speed is his to keep once he is there, beside what he holds on to and over an edge; and what a jump off the cable adds. */
    static final double KEEPS = 0.92, BESIDE = 0.3, OVER = 0.5, LEAPS = 0.3;
    /** How high over where it holds there may still be an edge that he is helped over. */
    static final double EDGE = 2.6;

    /** What the player on this side is being pulled by, or null. */
    public static volatile Pull mine;

    private Grapple() {
    }

    /** How good the one is that so many bases have brought. */
    static int step(int bases) {
        int at = 0;
        while (at + 1 < REELS.size() && REELS.get(at + 1).bases <= bases) {
            at++;
        }
        return at;
    }

    /** The one somebody has; for either side. */
    public static Reel reel(Player p) {
        return REELS.get(Math.clamp(Grapples.step(p), 0, REELS.size() - 1));
    }

    /** Whether somebody has one on his wrist just now. */
    public static boolean ready(Player p) {
        return p != null && p.isAlive() && !p.isSpectator() && !p.isPassenger() && !p.isFallFlying() && !p.getAbilities().flying && HaloSpartanMode.isOn(p) && !played(p.level(), p);
    }

    /** Matches are played with what Halo 3 has. */
    private static boolean played(Level level, Player p) {
        return p instanceof net.minecraft.server.level.ServerPlayer s ? dev.halo3mc.match.Matches.plays(s) : matches.getAsBoolean();
    }

    /** For the player's side: whether he is in a match. */
    public static java.util.function.BooleanSupplier matches = () -> false;

    /** Where on something it holds, whichever way that turns. */
    public static Vec3 on(Entity what, Vec3 at) {
        return at.subtract(what.position()).yRot((float) Math.toRadians(what.getYRot()));
    }

    public static Vec3 off(Entity what, Vec3 on, float partial) {
        return what.getPosition(partial).add(on.yRot((float) -Math.toRadians(what.getYRot(partial))));
    }

    /** Where it holds him: at the chest, not at the feet. */
    static Vec3 chest(Player p) {
        return p.position().add(0.0, p.getBbHeight() * 0.6, 0.0);
    }

    /** One pull, from when the hook takes hold until it lets go. */
    public static final class Pull {
        final Player who;
        private final Reel reel;
        /** What it holds on to, or null for the world. */
        final Entity what;
        private final Vec3 at;
        private final Vec3 normal;
        private int age;
        private int still;
        private int hidden;
        private double nearest = 1.0e9, was = 1.0e9;
        /** How high the edge is that he is on his way over, once the cable has done its part; NaN before. */
        private double edge = Double.NaN;
        private int climbs;
        /** Which way is over it, and how fast he goes on there. */
        private Vec3 in = Vec3.ZERO;
        private double on = 0.24;
        /** Why it has let go, or null. */
        private String over;

        public Pull(Player who, Entity what, Vec3 at, Vec3 normal) {
            this.who = who;
            this.reel = reel(who);
            this.what = what;
            this.at = what == null ? at : on(what, at);
            this.normal = normal;
        }

        public Vec3 place(float partial) {
            return what == null ? at : off(what, at, partial);
        }

        public Entity what() {
            return what;
        }

        public String over() {
            return over;
        }

        /** Lets go. */
        public void end(String why) {
            over = over == null ? why : over;
        }

        /** Whether the cable is off and he is only on his way over the edge now. */
        public boolean vaults() {
            return !Double.isNaN(edge) && over == null;
        }

        /** Up and over: nothing stops him while his feet are still below. */
        private void vault() {
            Vec3 v = who.getDeltaMovement();
            boolean above = who.getY() > edge - 0.02;
            who.setDeltaMovement(in.x * (above ? on : 0.08), v.y, in.z * (above ? on : 0.08));
            who.move(MoverType.SELF, who.getDeltaMovement());
            double next = who.getDeltaMovement().y;
            who.setDeltaMovement(in.x * on, next - Arms.GRAVITY * 0.0025, in.z * on);
            who.fallDistance = 0.0;
            if (who.onGround() && above || ++climbs > 22) {
                end("over");
            }
        }

        /** One tick on the cable, in place of walking and falling. @param keys as Minecraft hands them over: left, up, ahead */
        public void travel(Vec3 keys) {
            if (vaults()) {
                vault();
                return;
            }
            Vec3 from = chest(who), to = place(1.0f);
            Vec3 v = speed(reel, who.getDeltaMovement(), to.subtract(from), keys, who.getYRot(), age == 0);
            who.setDeltaMovement(v);
            who.fallDistance = 0.0;
            Vec3 before = who.position();
            who.move(MoverType.SELF, v);
            age++;
            Vec3 off = to.subtract(chest(who));
            double far = off.length(), went = who.position().distanceTo(before);
            still = went < 0.06 ? still + 1 : 0;
            nearest = Math.min(nearest, far);
            hidden = age > 4 && what == null && !dev.halo3mc.arms.Paths.clear(who.level(), chest(who), to.add(normal.scale(0.3))) ? hidden + 1 : 0;
            double close = what == null ? 2.1 : 1.6 + Math.min(1.5, what.getBbWidth() * 0.5);
            if (what != null && what.isRemoved()) {
                end("gone");
            } else if (far < close) {
                end("there");
            } else if (turns(far, was, age)) {
                end(far < close + 0.8 ? "there" : "past");
            } else if (far > nearest + 2.5 && age > 6 || age > LONGEST || hidden > 14 || far > reel.reach * 1.6) {
                end("past");
            } else if (still > 4) {
                end("stuck");
            }
            was = far;
            if (over != null) {
                lands();
            }
        }

        /** Over the edge he has been pulled to, if there is one, or on with the speed he has. */
        private void lands() {
            Vec3 v = who.getDeltaMovement();
            if (over.equals("gone") || over.equals("past")) {
                return;
            }
            Vec3 ahead = Math.abs(normal.y) > 0.7 ? at.subtract(who.position()) : normal.scale(-1.0);
            in = new Vec3(ahead.x, 0.0, ahead.z).normalize();
            double top = what == null && normal.y > -0.5 ? edge(who, at, in) : Double.NaN;
            if (Double.isNaN(top) || normal.y > 0.7 && who.getY() > top) {
                who.setDeltaMovement(what != null ? v.scale(BESIDE) : keeps(v, normal));
                return;
            }
            double g = Arms.GRAVITY * 0.0025, up = Math.max(0.0, top - who.getY());
            // A strong winch would carry him over a narrow top and down again behind it.
            double aloft = 2.0 * Math.sqrt(2.0 * CLEARS / g);
            on = Math.min(Math.clamp(v.length() * OVER, 0.24, 0.6), Math.max(0.1, (deep(who, at, top, in) - 0.6) / aloft));
            who.setDeltaMovement(0.0, Math.max(0.1, Math.sqrt(2.0 * g * (up + CLEARS))), 0.0);
            edge = top;
            over = null;
        }
    }

    /** What is left of his speed where the cable ends: all but what goes into the wall or the ground there. */
    static Vec3 keeps(Vec3 v, Vec3 normal) {
        double into = Math.min(0.0, v.dot(normal));
        return v.subtract(normal.scale(into)).scale(KEEPS);
    }

    /** Whether he is as near as he will get. */
    static boolean turns(double far, double was, int age) {
        return age > 2 && far < SHORT && far > was - 0.03;
    }

    /**
     * His speed a tick later.
     *
     * @param off  from his chest to where it holds
     * @param keys left, up, ahead
     */
    static Vec3 speed(Reel reel, Vec3 now, Vec3 off, Vec3 keys, float yaw, boolean first) {
        double far = Math.max(1.0e-4, off.length());
        Vec3 way = off.scale(1.0 / far);
        double along = now.dot(way);
        Vec3 aside = now.subtract(way.scale(along));
        along = Math.max(along, first ? reel.jerk : 0.0);
        along = along >= reel.most ? along : Math.min(reel.most, along + reel.gain);
        along = Math.min(along, Math.max(far, reel.jerk)); // never past what it holds on to
        double sin = Math.sin(Math.toRadians(yaw)), cos = Math.cos(Math.toRadians(yaw));
        Vec3 lean = new Vec3(keys.x * cos - keys.z * sin, 0.0, keys.z * cos + keys.x * sin);
        lean = lean.lengthSqr() > 1.0 ? lean.normalize() : lean;
        lean = lean.subtract(way.scale(lean.dot(way))).scale(LEAN);
        Vec3 out = way.scale(along).add(aside.scale(far < SHORT ? STEADIES : SWINGS)).add(far < SHORT ? Vec3.ZERO : lean);
        return new Vec3(out.x, out.y - Arms.GRAVITY * 0.0025 * WEIGHS, out.z);
    }

    /** How high the edge lies that he can get onto from where it holds; NaN when there is none. */
    static double edge(Player p, Vec3 at, Vec3 over) {
        Vec3 in = at.add(over.scale(0.35));
        double top = Double.NaN;
        AABB column = new AABB(in.x - 0.3, at.y - 0.6, in.z - 0.3, in.x + 0.3, at.y + EDGE, in.z + 0.3);
        for (VoxelShape s : p.level().getBlockCollisions(null, column)) {
            double y = s.max(net.minecraft.core.Direction.Axis.Y);
            top = Double.isNaN(top) ? y : Math.max(top, y);
        }
        if (Double.isNaN(top) || top > at.y + EDGE - 0.01) {
            return Double.NaN;
        }
        double up = top - p.getY();
        AABB stands = p.getDimensions(p.getPose()).makeBoundingBox(in.x, top + 0.02, in.z);
        return up < -1.5 || up > EDGE + 1.5 || !p.level().noCollision(p, stands) ? Double.NaN : top;
    }

    /** How far it goes on behind an edge at about its height, in blocks, as far as it matters. */
    private static double deep(Player p, Vec3 at, double top, Vec3 in) {
        double far = 0.0;
        while (far < 7.0) {
            double x = at.x + in.x * (far + 0.25), z = at.z + in.z * (far + 0.25);
            if (p.level().noCollision(p, new AABB(x - 0.1, top - 1.1, z - 0.1, x + 0.1, top - 0.05, z + 0.1))) {
                break;
            }
            far += 0.5;
        }
        return far;
    }

    /** Off the cable with a leap. */
    public static void leap(Player p) {
        Vec3 v = p.getDeltaMovement();
        p.setDeltaMovement(v.x, Math.max(v.y, 0.0) * 0.8 + LEAPS, v.z);
    }

    /** Whether somebody is on the cable now, for whatever else would move him. */
    public static boolean pulls(Object who) {
        Pull pull = mine;
        return pull != null && pull.who == who && pull.over == null;
    }
}
