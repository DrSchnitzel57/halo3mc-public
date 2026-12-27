package dev.halo3mc.arms;

import net.minecraft.world.phys.Vec3;

/** A gun on its mount, turning after whoever aims it as fast as its motors let it. */
public final class Traverse {
    /**
     * How fast one turns.
     *
     * @param most radians a second at full speed; zero when it follows at once
     * @param gain radians a second it gains each second
     */
    public record Motor(float most, float gain) {
        public static final Motor NONE = new Motor(0.0f, 0.0f);

        /** The motor of a machine or of what is mounted on it. */
        public static Motor of(Arms.Body body) {
            Row unit = body == null ? null : body.machine.in("unit");
            return unit == null ? NONE : new Motor(unit.number("aiming_velocity_maximum"), unit.number("aiming_acceleration_maximum"));
        }
    }

    private Vec3 way;
    private float speed;

    /** Which way it points now, or null before anybody aimed it. */
    public Vec3 way() {
        return way;
    }

    /** Lets go of it; whoever takes it next starts from where it points then. */
    public void rest() {
        way = null;
        speed = 0.0f;
    }

    /** Points it somewhere at once. */
    public void set(Vec3 now) {
        way = now;
        speed = 0.0f;
    }

    /** Turns it towards where somebody wants it, and returns where that brings it. */
    public Vec3 turn(Vec3 want, Motor motor, float dt) {
        if (way == null || motor.most <= 0.0f) {
            way = want;
            return way;
        }
        double off = Math.acos(Math.clamp(way.dot(want), -1.0, 1.0));
        if (off < 1.0e-4) {
            speed = 0.0f;
            way = want;
            return way;
        }
        // Runs up to speed, and slows down in time to stop where it should.
        float gain = motor.gain > 0.0f ? motor.gain : 1000.0f;
        speed = Math.min(Math.min(motor.most, speed + gain * dt), (float) Math.sqrt(2.0 * gain * off) + 0.02f);
        double step = speed * dt;
        if (step >= off) {
            way = want;
            return way;
        }
        if (off > 3.0) {
            // Straight behind: it goes round, not over the top.
            Vec3 side = new Vec3(-way.z, 0.0, way.x);
            want = side.lengthSqr() > 1.0e-6 ? side.normalize() : new Vec3(1.0, 0.0, 0.0);
            off = Math.acos(Math.clamp(way.dot(want), -1.0, 1.0));
        }
        double whole = Math.sin(off);
        way = way.scale(Math.sin(off - step) / whole).add(want.scale(Math.sin(step) / whole)).normalize();
        return way;
    }
}
