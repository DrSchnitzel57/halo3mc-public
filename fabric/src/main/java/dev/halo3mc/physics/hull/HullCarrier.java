package dev.halo3mc.physics.hull;

/** An entity with a real Halo hull: people walk on it, inside it, and ride along with it. */
public interface HullCarrier {
    /** Which hull in {@link HullLibrary}. */
    String hullId();

    /** False while the object must not touch anyone, such as a Scarab still falling from orbit. */
    boolean hullSolid();

    /** False for passengers and crew that this object already moves itself. */
    default boolean carries(net.minecraft.world.entity.Entity rider) {
        return true;
    }

    /** Whether its gravity lifts are switched on. */
    default boolean liftRunning() {
        return true;
    }

    /** Writes the pose of the model origin as this side of the game sees it now. */
    void hullPose(HullSpec spec, HullPose out);

    /** Bones that move against the rest of the hull and collide by themselves, such as legs. Always the same list. */
    default String[] hullLimbs() {
        return HullWorld.NO_LIMBS;
    }

    /** Like {@link #hullPose}: where the model origin would be if everything had moved with this limb. */
    default void limbPose(int limb, HullPose out) {
    }

    /** Whether it is a wreck, with whatever collision the wreck has. Settled before it is first tracked. */
    default boolean wrecked() {
        return false;
    }
}
