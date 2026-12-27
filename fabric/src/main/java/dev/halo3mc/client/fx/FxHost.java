package dev.halo3mc.client.fx;

import java.util.List;

/** What an effect belongs to: a point in the world, a creature, a machine or the gun in the player's hands. */
public interface FxHost {
    /** Adds every place of this name; nothing when it has none. An empty name is the host itself. */
    void places(String name, List<FxPlace> into);

    /** Whether it is still there. */
    default boolean alive() {
        return true;
    }

    /** Whether its places are on the gun the player sees in front of the camera. */
    default boolean inHand() {
        return false;
    }

    /** Whether something else already makes its noise. */
    default boolean quiet() {
        return false;
    }

    /** Whether only what is heard of it counts. */
    default boolean unseen() {
        return false;
    }

    /** Whether something is there that will stop what goes round and round; a spot in the world never would. */
    default boolean lasts() {
        return true;
    }

    /** Whether it may cross the whole view between two pictures; anything else that does has been put elsewhere. */
    default boolean swift() {
        return false;
    }

    /** The two values Halo feeds an effect, 0 to 1. */
    default float a() {
        return 1.0f;
    }

    default float b() {
        return 1.0f;
    }
}
