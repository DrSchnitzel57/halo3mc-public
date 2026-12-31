package dev.halo3mc.entity;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Where somebody is drawn of whom the server tells: one tick behind the newest news. The game that tells and the game that draws
 * each count their own ticks, so that now and then no news comes in a tick and twice as much in the next. Whoever is always put
 * where he was last heard of stands still in the one and jumps in the other. With a tick in hand he runs on evenly, a little
 * slower while he has less than that and a little faster while he has more.
 */
final class Trail {
    /** Ticks he keeps in hand. */
    static final float BEHIND = 1.0f;
    /** How much of what he has too much or too little shows in his pace. */
    private static final float PULL = 0.25f;
    private static final float SLOWEST = 0.4f, QUICKEST = 3.0f;
    /** Nobody goes that far in a tick: he was put there. */
    private static final double PUT = 8.0;

    record Place(double x, double y, double z, float yaw, float pitch) {
        double far(Place other) {
            return Math.sqrt((x - other.x) * (x - other.x) + (y - other.y) * (y - other.y) + (z - other.z) * (z - other.z));
        }

        Place moved(double dx, double dy, double dz) {
            return new Place(x + dx, y + dy, z + dz, yaw, pitch);
        }

        Place turned(float by, float up) {
            return new Place(x, y, z, yaw + by, pitch + up);
        }

        Place towards(Place to, float share) {
            return new Place(x + (to.x - x) * share, y + (to.y - y) * share, z + (to.z - z) * share, yaw + wrap(to.yaw - yaw) * share, pitch + (to.pitch - pitch) * share);
        }
    }

    private record Step(Place to, int ticks) {
    }

    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    /** Where the step he is on began, and how far into it he is. */
    private Place from;
    private float into;
    /** Ticks he has been told of and has not gone yet, how many the last news was for, and how long ago it came. */
    private float left;
    private int usual = 1;
    private int since;
    private boolean put;

    boolean goes() {
        return !steps.isEmpty();
    }

    /** He has been standing, and sets out from here. */
    void begin(Place here) {
        halt();
        from = here;
    }

    void halt() {
        steps.clear();
        left = into = 0.0f;
        since = 0;
        put = false;
    }

    /** He is there so many ticks after the last place. */
    void add(Place to, int ticks) {
        int t = Math.clamp(ticks, 1, 10);
        steps.add(new Step(to, t));
        left += t;
        usual = t;
        since = 0;
    }

    /** Goes on for a tick of a world that runs at {@code pace}. */
    Place next(float pace) {
        // In the tick news comes in he may use it up but for what he keeps; until the next comes he has to make do with it.
        float want = Math.max(1, usual - since++) + BEHIND;
        into += Math.min(left, pace * Math.clamp(1.0f + (left - want) * PULL, SLOWEST, QUICKEST));
        put = false;
        while (!steps.isEmpty()) {
            Step s = steps.peek();
            boolean jump = from.far(s.to) > PUT;
            if (!jump && into < s.ticks - 1.0e-4f) {
                break;
            }
            put |= jump;
            into = Math.max(0.0f, into - s.ticks);
            from = s.to;
            steps.poll();
        }
        left = -into;
        for (Step s : steps) {
            left += s.ticks;
        }
        return steps.isEmpty() ? from : from.towards(steps.peek().to, into / steps.peek().ticks);
    }

    /** Whether he was put somewhere else in the last tick rather than having walked there. */
    boolean put() {
        return put;
    }

    /** What he stands on has moved with him. */
    void shift(double x, double y, double z) {
        change(from == null ? null : from.moved(x, y, z), steps.stream().map(s -> new Step(s.to.moved(x, y, z), s.ticks)).toList());
    }

    void turn(float by, float up) {
        change(from == null ? null : from.turned(by, up), steps.stream().map(s -> new Step(s.to.turned(by, up), s.ticks)).toList());
    }

    private void change(Place start, List<Step> now) {
        from = start;
        steps.clear();
        steps.addAll(now);
    }

    private static float wrap(float degrees) {
        float d = degrees % 360.0f;
        return d >= 180.0f ? d - 360.0f : d < -180.0f ? d + 360.0f : d;
    }
}
