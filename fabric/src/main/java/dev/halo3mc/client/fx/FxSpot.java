package dev.halo3mc.client.fx;

import org.joml.Matrix3f;
import org.joml.Vector3f;

/** Where one end of an effect is right now: a point of the world and the way it is turned (right, up, back). */
public final class FxSpot {
    public double x;
    public double y;
    public double z;
    public final Matrix3f turn = new Matrix3f();
    /** How fast it moves, in blocks a second. */
    public final Vector3f velocity = new Vector3f();
    /** Minecraft's light here, 0 to 15 each. */
    public int blockLight = 15;
    public int skyLight = 15;

    public FxSpot at(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
        return this;
    }

    /** Turns it so its forward points along the given way, keeping its up as upright as it can. */
    public FxSpot facing(float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length < 1e-6f) {
            turn.identity();
            return this;
        }
        x /= length;
        y /= length;
        z /= length;
        // right = forward x up, with another up when it points straight up or down
        float ux = 0.0f;
        float uy = 1.0f;
        float uz = 0.0f;
        if (Math.abs(y) > 0.999f) {
            uy = 0.0f;
            uz = y > 0.0f ? 1.0f : -1.0f;
        }
        Vector3f right = new Vector3f(y * uz - z * uy, z * ux - x * uz, x * uy - y * ux).normalize();
        Vector3f up = new Vector3f(right.y * z - right.z * y, right.z * x - right.x * z, right.x * y - right.y * x);
        turn.set(right.x, right.y, right.z, up.x, up.y, up.z, -x, -y, -z);
        return this;
    }

    public FxSpot set(FxSpot o) {
        x = o.x;
        y = o.y;
        z = o.z;
        turn.set(o.turn);
        velocity.set(o.velocity);
        blockLight = o.blockLight;
        skyLight = o.skyLight;
        return this;
    }

    /** A place given in this spot's own axes, in the world, relative to it. */
    Vector3f out(Vector3f own, Vector3f into) {
        return turn.transform(own, into);
    }
}
