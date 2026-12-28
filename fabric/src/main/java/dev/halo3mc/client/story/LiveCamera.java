package dev.halo3mc.client.story;

import net.minecraft.world.phys.Vec3;

/** Shared camera override contract for live in-world cutscenes and {@link CameraPreview}. */
public interface LiveCamera {
    record Pose(Vec3 position, float yaw, float pitch) {
    }

    Pose camera();

    float fovScale();
}
