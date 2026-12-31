package dev.halo3mc.entity;

/**
 * Whoever walks up a step is on it from one tick to the next. This says how far below it he is still drawn, or above it on the way
 * down, so that he climbs it as steeply as he would climb a slope. On slopes it does nothing, and in the air neither.
 */
final class Steps {
    /** How steep it may look, and how much he may rise in a tick without walking. */
    private static final double STEEP = 0.8, ALWAYS = 0.1;
    private static final double MOST = 0.75;

    private double off;
    private double was;
    private int stands;

    /**
     * @param rose  how far he has come up in this tick
     * @param went  how far he has gone in it
     */
    void tick(double rose, double went, boolean ground) {
        was = off;
        stands = ground ? stands + 1 : 0;
        if (stands < 4 || Math.abs(rose) > 1.3) {
            off *= 0.6;
            return;
        }
        double left = rose - off, most = ALWAYS + went * STEEP;
        double now = Math.clamp(left, -most, most);
        now += (left - now) * 0.25;
        off = Math.clamp(now - left, -MOST, MOST);
        if (Math.abs(off) < 1.0e-4) {
            off = 0.0;
        }
    }

    float off(float partialTick) {
        return (float) (was + (off - was) * partialTick);
    }
}
