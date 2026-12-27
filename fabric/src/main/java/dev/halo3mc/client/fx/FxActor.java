package dev.halo3mc.client.fx;

/** One thing an effect has running at one place: particles, a ribbon, a glow, a lamp. */
abstract class FxActor {
    final FxPlaying owner;
    final FxPlaying.Spot spot;

    FxActor(FxPlaying owner, FxPlaying.Spot spot) {
        this.owner = owner;
        this.spot = spot;
    }

    /**
     * Moves it on.
     *
     * @param dt   seconds since the last frame
     * @param age  how far through its event it is, 0 to 1
     * @param runs whether its event still runs; when it no longer does it only plays out what it has started
     * @return false once nothing of it is left
     */
    abstract boolean step(float dt, float age, boolean runs);

    abstract void gather(FxFrame frame);

    /** Whether it is one steady thing rather than many short ones. */
    boolean lasts() {
        return true;
    }

    /** Its event starts over. */
    void again() {
    }

    /** The values that are the same for all of it. */
    final void inputs(float[] in, float age) {
        in[FxValue.SYSTEM_AGE] = age;
        in[FxValue.SYSTEM_RANDOM] = spot.random;
        in[FxValue.SYSTEM_CORRELATION] = spot.correlation1;
        in[FxValue.SYSTEM_CORRELATION + 1] = spot.correlation2;
        in[FxValue.TIME] = owner.time();
        in[FxValue.A] = owner.a;
        in[FxValue.B] = owner.b;
        in[FxValue.PLACE_RANDOM] = spot.random;
        in[FxValue.LOD] = 1.0f;
    }
}
