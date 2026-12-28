package dev.halo3mc.dropship;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Row;
import dev.halo3mc.mind.Minds;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * How a dropship gets from one place to another: as fast, and gathering and losing speed as quickly, as its own file
 * says, slowing down for where it is going the way its pilots do. Nothing here touches the world.
 */
public final class Flight {
    private static final float WU = Minds.WU;
    private static final float DT = 0.05f;

    /**
     * What one kind can do; blocks, seconds and degrees.
     *
     * @param top     forward speed its pilots fly it at
     * @param rise    how fast it goes up and down
     * @param gain    speed it gains in a second
     * @param loss    speed it loses in a second
     * @param turn    how fast it comes about
     * @param turnGain how quickly it starts to
     * @param slows   how far from its goal it starts to slow down
     * @param sidles  how near its goal it slides over rather than turning its nose there
     */
    public record Kind(float top, float rise, float gain, float loss, float turn, float turnGain, float slows, float sidles) {
        /** Made up, for when the files are not there. */
        static final Kind PLAIN = new Kind(24.0f, 30.0f, 25.0f, 50.0f, 30.0f, 90.0f, 30.0f, 30.0f);

        /** One of Halo's machines, by its body and by how its pilots handle it. */
        static Kind of(Arms.Body body, Minds.Driving pilot) {
            Row unit = body == null ? null : body.machine.in("unit");
            Row plane = body == null ? null : body.machine.in("physics_types").rows("type_human_plane").stream().findFirst().orElse(null);
            if (plane == null || pilot == null) {
                return PLAIN;
            }
            float most = plane.number("maximum_forward_speed");
            float usual = pilot.theoreticalMaxSpeed() > 0.0f ? Math.min(most, pilot.theoreticalMaxSpeed()) : most;
            float eager = pilot.aiAccelerationScale() > 0.0f ? pilot.aiAccelerationScale() : 1.0f;
            return new Kind(usual * WU, plane.number("maximum_up_rise") * WU, plane.number("speed_acceleration") * eager * WU,
                    plane.number("speed_deceleration") * eager * WU, (float) Math.toDegrees(unit.number("aiming_velocity_maximum")),
                    (float) Math.toDegrees(unit.number("aiming_acceleration_maximum")), pilot.aiDecelerationDistanceworldUnits(),
                    pilot.aiSideslipDistance());
        }
    }

    private final Kind kind;
    public Vec3 at = Vec3.ZERO;
    /** Blocks a second. */
    public Vec3 speed = Vec3.ZERO;
    public float yaw;
    /** Nose down and right side down, degrees. */
    public float pitch;
    public float roll;
    private Vec3 push = Vec3.ZERO;
    private float spin;
    private int age;

    public Flight(Kind kind) {
        this.kind = kind;
    }

    /**
     * One tick.
     *
     * @param to      where it is going
     * @param through whether it flies on past there rather than stopping
     * @param share   of its usual speed
     * @param face    a place to keep its nose at, or null to look where it goes
     */
    public void tick(Vec3 to, boolean through, float share, Vec3 face) {
        Vec3 way = to.subtract(at);
        double far = way.length();
        double fast = kind.top * share;
        if (!through) {
            // As fast as it can still stop from, and gently over the last of it.
            fast = Math.min(fast, Math.min(Math.sqrt(2.0 * kind.loss * 0.25 * far), kind.top * far / kind.slows + 0.35 * far));
        }
        Vec3 want = far < 1.0e-3 ? Vec3.ZERO : way.scale(fast / far);
        want = new Vec3(want.x, Math.clamp(want.y, -kind.rise * 0.5, kind.rise * 0.5), want.z);
        Vec3 need = want.subtract(speed).scale(1.0 / 0.35);
        double most = need.dot(speed) < 0.0 ? kind.loss : kind.gain;
        if (need.length() > most) {
            need = need.normalize().scale(most);
        }
        push = push.lerp(need, 0.3);
        speed = speed.add(push.scale(DT));
        at = at.add(speed.scale(DT));

        double flat = Math.hypot(way.x, way.z);
        Vec3 look = face != null ? face.subtract(at) : flat > kind.sidles ? way : null;
        float off = look == null || Math.hypot(look.x, look.z) < 1.0 ? 0.0f
                : Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-look.x, look.z)) - yaw);
        float turn = Math.min(kind.turn, (float) Math.sqrt(2.0 * kind.turnGain * 0.5 * Math.abs(off))) * Math.signum(off);
        spin += Math.clamp(turn - spin, -kind.turnGain * DT, kind.turnGain * DT);
        yaw = Mth.wrapDegrees(yaw + spin * DT);

        // It leans into what its engines do.
        double a = Math.toRadians(yaw);
        double ahead = -Math.sin(a) * push.x + Math.cos(a) * push.z, goes = -Math.sin(a) * speed.x + Math.cos(a) * speed.z;
        double right = -Math.cos(a) * push.x - Math.sin(a) * push.z;
        age++;
        float idle = (float) Math.sin(age * 0.09);
        float nose = (float) Math.clamp(ahead * 0.55 + goes * 0.18, -14.0, 14.0);
        float side = (float) Math.clamp(right * 0.7 + spin * goes * 0.022, -24.0, 24.0) + idle * 0.5f;
        pitch += (nose - pitch) * 0.09f;
        roll += (side - roll) * 0.09f;
        at = at.add(0.0, Math.cos(age * 0.07) * 0.006, 0.0);
    }

    /** How hard it is turning, 0 to 1. */
    public float turning() {
        return Math.min(1.0f, Math.abs(spin) / kind.turn);
    }

    /** Falls out of the sky, spinning, with nothing holding it up any more. */
    public void fall(float tumble) {
        speed = speed.scale(0.99).add(0.0, -9.8 * DT, 0.0);
        at = at.add(speed.scale(DT));
        spin += tumble * 30.0f * DT;
        yaw = Mth.wrapDegrees(yaw + spin * DT);
        roll += tumble * 26.0f * DT;
        pitch += 14.0f * DT;
    }
}
