package dev.halo3mc.net;

import java.util.function.Supplier;

/**
 * Plays back what the server sent a moment ago at an even pace. Packets arrive in clumps: two in one tick,
 * none in the next. Showing each as it comes makes big machines stutter and drops people through their
 * floors, so this keeps a few and walks along them at one tick per tick.
 */
public final class Playback<S> {
    /** Becomes {@code a}, some of the way to {@code b}. */
    public interface Mix<S> {
        void mix(S out, S a, S b, float t);
    }

    private static final int KEEP = 16;
    private static final double BEHIND = 2.0;

    private final Object[] states = new Object[KEEP];
    private final long[] ticks = new long[KEEP];
    private final Mix<S> mix;
    private int newest = -1;
    private int count;
    private double at;

    public Playback(Supplier<S> make, Mix<S> mix) {
        this.mix = mix;
        for (int i = 0; i < KEEP; i++) {
            states[i] = make.get();
        }
    }

    /** The slot to fill with the state of a server tick, or null when it came too late to matter. */
    public S next(long tick) {
        if (count > 0 && tick <= ticks[newest]) {
            return null;
        }
        if (count == 0) {
            at = tick - BEHIND;
        }
        newest = (newest + 1) % KEEP;
        count = Math.min(KEEP, count + 1);
        ticks[newest] = tick;
        return state(newest);
    }

    /** One client tick later; returns false while nothing has arrived yet. */
    public boolean advance(S out) {
        if (count == 0) {
            return false;
        }
        double off = ticks[newest] - BEHIND - at;
        if (Math.abs(off) > 8.0) {
            at = ticks[newest] - BEHIND;
        } else {
            at += 1.0 + Math.clamp((off - 1.0) * 0.08, -0.12, 0.12);
        }
        int after = newest;
        for (int i = 1; i < count; i++) {
            int before = Math.floorMod(after - 1, KEEP);
            if (ticks[before] <= at || i == count - 1) {
                double span = ticks[after] - ticks[before];
                mix.mix(out, state(before), state(after), (float) Math.clamp((at - ticks[before]) / span, 0.0, 1.0));
                return true;
            }
            after = before;
        }
        mix.mix(out, state(newest), state(newest), 0.0f);
        return true;
    }

    @SuppressWarnings("unchecked")
    private S state(int i) {
        return (S) states[i];
    }
}
