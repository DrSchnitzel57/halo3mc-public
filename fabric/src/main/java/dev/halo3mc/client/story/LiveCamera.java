package dev.halo3mc.client.story;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Shared camera override contract for live in-world cutscenes and {@link CameraPreview}. */
public interface LiveCamera {
    /** @param turn from in front of the camera to the world, for one that tilts; or null */
    record Pose(Vec3 position, float yaw, float pitch, Quaternionf turn) {
        public Pose(Vec3 position, float yaw, float pitch) {
            this(position, yaw, pitch, null);
        }

        public Pose(Vec3 position, Quaternionf turn) {
            this(position, turn.transform(new Vector3f(0.0f, 0.0f, -1.0f)), turn);
        }

        private Pose(Vec3 position, Vector3f to, Quaternionf turn) {
            this(position, (float) Math.toDegrees(Math.atan2(-to.x, to.z)), (float) Math.toDegrees(-Math.asin(Math.clamp(to.y, -1.0f, 1.0f))), turn);
        }
    }

    Pose camera();

    float fovScale();

    /** Whether the picture is its own by now; until then one still sees what one saw before. */
    default boolean leads() {
        return true;
    }

    /** The one that shows something else than what the player sees, or null. */
    static LiveCamera now() {
        return net.minecraft.client.Minecraft.getInstance().gui.screen() instanceof LiveCamera c && c.leads() ? c : dev.halo3mc.client.match.Curtain.leading();
    }

    /** How wide it sees from top to bottom, in degrees; no number where the player's own setting counts. */
    default float fov() {
        return Float.NaN;
    }
}
