package dev.halo3mc.client.sound;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/**
 * Everybody on a couch has the world for himself and is told of everything in it, but there is one pair of loudspeakers. This tells
 * the same shot, heard by two of them, from two shots.
 */
final class Copies {
    /** Nanoseconds by which one of them may hear of it later, and blocks by which it may be elsewhere: at the muzzle, or in the hands. */
    private static final long LATER = 250_000_000L;
    static final double ASIDE = 3.0;

    private static final class Heard {
        private final String path;
        private final Vec3 at;
        private final Object where;
        private final long since;
        private long by;

        private Heard(String path, Vec3 at, Object where, long since, int by) {
            this.path = path;
            this.at = at;
            this.where = where;
            this.since = since;
            this.by = 1L << by;
        }
    }

    private final List<Heard> lately = new ArrayList<>();

    /** Whether somebody else has heard this one already. Two of the same for one of them are always two. */
    boolean again(String path, Vec3 at, Object where, int by, long now) {
        lately.removeIf(h -> now - h.since > LATER);
        for (Heard h : lately) {
            if ((h.by & 1L << by) == 0L && h.where == where && h.path.equals(path) && h.at.distanceToSqr(at) <= ASIDE * ASIDE) {
                h.by |= 1L << by;
                return true;
            }
        }
        lately.add(new Heard(path, at, where, now, by));
        return false;
    }
}
