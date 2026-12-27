package dev.halo3mc.vehicle;

import dev.halo3mc.HaloNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;

/** Something other machines hang from or stand on: the cargo hooks of a dropship, the gun mounts on a Scarab's decks. */
public interface Carrier {
    /**
     * Where one of its markers is, as this side of the game has it now.
     *
     * @param origin gets the point {@code out} is counted from
     * @return null when it has no marker of that name
     */
    Matrix4f spot(String marker, double[] origin, Matrix4f out);

    /** Whether somebody may take the place that is at one of its markers. */
    default boolean admits(String marker, Entity who) {
        return true;
    }

    /** What whoever has that place does with his hands. */
    default void heed(String marker, ServerPlayer who, HaloNetworking.HelmPayload helm) {
    }

    /** How fast it moves, blocks a tick. */
    default net.minecraft.world.phys.Vec3 pace() {
        return net.minecraft.world.phys.Vec3.ZERO;
    }
}
