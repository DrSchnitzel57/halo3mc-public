package dev.halo3mc.arms;

import net.minecraft.world.phys.Vec3;

/** Where somebody was in the last second. Whoever shoots at him over a network sees him there, not where the server has him by now. */
final class Past {
    private static final int TICKS = 20;
    private final double[] places = new double[TICKS * 3];
    private int count;

    void add(Vec3 at) {
        int i = count++ % TICKS * 3;
        places[i] = at.x;
        places[i + 1] = at.y;
        places[i + 2] = at.z;
    }

    /**
     * A spot of him in that moment in which a shot came closest to it.
     *
     * @param now where he is
     * @param at  where that spot of him is now
     */
    Vec3 closest(Vec3 now, Vec3 at, Vec3 from, Vec3 to) {
        Vec3 best = at, line = to.subtract(from);
        double least = off(at, from, line);
        for (int i = 0; i < Math.min(count, TICKS); i++) {
            Vec3 then = at.add(places[i * 3] - now.x, places[i * 3 + 1] - now.y, places[i * 3 + 2] - now.z);
            double off = off(then, from, line);
            if (off < least) {
                least = off;
                best = then;
            }
        }
        return best;
    }

    private static double off(Vec3 p, Vec3 from, Vec3 line) {
        double share = Math.clamp(p.subtract(from).dot(line) / Math.max(line.lengthSqr(), 1e-12), 0.0, 1.0);
        return from.add(line.scale(share)).distanceToSqr(p);
    }
}
