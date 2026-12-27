package dev.halo3mc.physics.jolt;

import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.enumerate.EActivation;
import dev.halo3mc.physics.hull.HullPose;
import dev.halo3mc.physics.hull.HullWorld;
import dev.halo3mc.scarab.HaloScarab;
import net.minecraft.server.level.ServerLevel;

/**
 * A Scarab's hull and legs as vehicles, bodies and debris feel them. People and mobs are handled by
 * {@link dev.halo3mc.physics.hull.Hulls}, with the same shapes in the same places.
 */
public final class HaloJoltScarabSim implements AutoCloseable {
    private final HaloJoltWorlds.LevelPhysics physics;
    /** The hull first, then the limbs; -1 where the files have no shape. */
    private final int[] bodies;
    private final HullPose pose = new HullPose();
    private final boolean wreck;
    private boolean closed;

    private HaloJoltScarabSim(HaloJoltWorlds.LevelPhysics physics, HaloScarab scarab) {
        this.physics = physics;
        wreck = scarab.wrecked();
        String[] limbs = scarab.hullLimbs();
        bodies = new int[limbs.length + 1];
        for (int i = 0; i < bodies.length; i++) {
            ShapeRefC shape = HullWorld.shapeOf(scarab.hullId(), limbs, i - 1, wreck);
            place(scarab, i);
            bodies[i] = shape == null ? -1 : physics.world.addKinematicBody(shape, pose.x, pose.y, pose.z,
                    new Quat(pose.turn.x, pose.turn.y, pose.turn.z, pose.turn.w), HaloJoltWorld.LAYER_SCARAB_HULL);
        }
        physics.registerDynamic();
    }

    /** Null while the physics engine is not available on this machine. */
    public static HaloJoltScarabSim of(ServerLevel level, HaloScarab scarab) {
        return HaloJoltNative.isAvailable() ? new HaloJoltScarabSim(HaloJoltWorlds.getOrCreate(level), scarab) : null;
    }

    private void place(HaloScarab scarab, int i) {
        if (i == 0) {
            scarab.hullPose(null, pose);
        } else {
            scarab.limbPose(i - 1, pose);
        }
    }

    /** Keeps everything where the Scarab is now; false once it has to be made again. */
    public boolean update(HaloScarab scarab) {
        if (closed || physics.world.isClosed() || wreck != scarab.wrecked()) {
            return false;
        }
        for (int i = 0; i < bodies.length; i++) {
            if (bodies[i] >= 0) {
                place(scarab, i);
                physics.world.bodies().setPositionAndRotation(bodies[i], new RVec3(pose.x, pose.y, pose.z),
                        new Quat(pose.turn.x, pose.turn.y, pose.turn.z, pose.turn.w), EActivation.Activate);
            }
        }
        return true;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        physics.unregisterDynamic();
        if (!physics.world.isClosed()) {
            for (int body : bodies) {
                physics.world.removeAndDestroyBody(body);
            }
        }
    }
}
