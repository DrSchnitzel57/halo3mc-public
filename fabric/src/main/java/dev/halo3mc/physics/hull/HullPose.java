package dev.halo3mc.physics.hull;

import org.joml.Quaternionf;
import org.joml.Vector3d;

/** Where a hull's model origin is, and which way it faces. */
public final class HullPose {
    public double x, y, z;
    public final Quaternionf turn = new Quaternionf();

    public HullPose set(double x, double y, double z, float qx, float qy, float qz, float qw) {
        this.x = x;
        this.y = y;
        this.z = z;
        turn.set(qx, qy, qz, qw).normalize();
        return this;
    }

    /** Minecraft yaw 0 looks along +z while models look along -z. */
    public HullPose setYaw(double x, double y, double z, float yawDegrees) {
        this.x = x;
        this.y = y;
        this.z = z;
        turn.rotationY((float) Math.toRadians(180.0 - yawDegrees));
        return this;
    }

    public HullPose set(HullPose other) {
        x = other.x;
        y = other.y;
        z = other.z;
        turn.set(other.turn);
        return this;
    }

    public Vector3d toWorld(Vector3d local) {
        return turn.transform(local).add(x, y, z);
    }

    public Vector3d toLocal(Vector3d world) {
        return turn.transformInverse(world.sub(x, y, z));
    }

    public boolean sameAs(HullPose other) {
        return Math.abs(x - other.x) < 1.0e-6 && Math.abs(y - other.y) < 1.0e-6 && Math.abs(z - other.z) < 1.0e-6
                && Math.abs(turn.dot(other.turn)) > 0.9999999f;
    }

    /** Turn about the vertical from {@code before} to this pose, in Minecraft yaw degrees. */
    public float yawSince(HullPose before) {
        var forward = new org.joml.Vector3f(0, 0, -1);
        var was = before.turn.transform(new org.joml.Vector3f(forward));
        var is = turn.transform(forward);
        double degrees = Math.toDegrees(Math.atan2(-is.x, is.z) - Math.atan2(-was.x, was.z));
        return (float) (degrees - 360.0 * Math.floor((degrees + 180.0) / 360.0));
    }
}
