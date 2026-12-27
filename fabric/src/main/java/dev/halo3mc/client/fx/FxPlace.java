package dev.halo3mc.client.fx;

/** A place an effect plays at, which may move. */
@FunctionalInterface
public interface FxPlace {
    /**
     * Writes where it is now.
     *
     * @return false when that is not known this frame; the effect then stays where it was
     */
    boolean find(FxSpot out);
}
