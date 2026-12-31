package dev.halo3mc.vehicle;

import net.minecraft.world.phys.Vec3;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;

/**
 * Where a machine is in a player's game, worked out from what the server says about it. Over a network its words come unevenly: none in one
 * tick, two in the next. So each says which of the server's ticks it is about, and the machine is shown where it is at one moment that goes
 * on evenly, a little before or after the last word, rather than wherever the last word had it.
 */
public final class Track {
    /** For how many ticks it goes on by itself when nothing is heard. */
    private static final double GOES_ON = 3.0;
    /** How quickly the two clocks are brought together, and from what difference on at once. */
    private static final double EASES = 0.08, APART = 6.0;

    private record Word(long tick, Vec3 at, Vec3 speed, Quaternionf turn) {
    }

    private Word last;
    /** How it turns in a tick, in its own terms. */
    private final AxisAngle4f turns = new AxisAngle4f();
    /** The server's clock less one's own. */
    private double apart = Double.NaN;

    /** Where it is, and how it is turned, after {@link #step}. */
    public Vec3 at = Vec3.ZERO;
    public final Quaternionf turn = new Quaternionf();

    /**
     * @param tick  the server's, that this is about
     * @param speed blocks a tick
     * @param mine  one's own tick
     */
    public void heard(long tick, Vec3 at, Vec3 speed, Quaternionfc turn, long mine) {
        if (last != null && tick <= last.tick && tick > last.tick - 200) {
            return; // overtaken on the way
        }
        Quaternionf now = new Quaternionf(turn).normalize();
        long passed = last == null ? 0 : tick - last.tick;
        if (passed >= 1 && passed <= 3) {
            Quaternionf by = last.turn.conjugate(new Quaternionf()).mul(now);
            by.w = Math.clamp(by.w, -1.0f, 1.0f);
            turns.set(by.w < 0.0f ? by.mul(-1.0f) : by);
            turns.angle /= passed;
        } else {
            turns.angle = 0.0f;
        }
        last = new Word(tick, at, speed, now);
        double off = tick - mine;
        apart = Double.isNaN(apart) || Math.abs(off - apart) > APART ? off : apart + (off - apart) * EASES;
    }

    /** One tick later. False while nothing has been heard. */
    public boolean step(long mine) {
        if (last == null) {
            return false;
        }
        double ahead = Math.clamp(mine + apart - last.tick, -1.5, GOES_ON);
        at = last.at.add(last.speed.scale(ahead));
        turn.set(last.turn);
        if (turns.angle > 1.0e-4f) {
            turn.rotateAxis((float) (turns.angle * ahead), turns.x, turns.y, turns.z).normalize();
        }
        return true;
    }
}
