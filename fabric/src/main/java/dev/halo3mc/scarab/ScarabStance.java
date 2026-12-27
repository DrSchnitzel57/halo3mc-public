package dev.halo3mc.scarab;

import io.netty.buffer.ByteBuf;
import net.minecraft.util.Mth;

/**
 * Everything needed to say where every part of a Scarab is: the ground it stands over, what its legs are
 * doing and where its guns point. The server works one out every tick; both sides turn it into the same
 * bones with {@link ScarabPose}, so what people see is what they stand on.
 */
public final class ScarabStance {
    /** Where the machine is, on the ground under the middle of the hull. */
    public double x, y, z;
    /** Minecraft yaw. */
    public float yaw;
    /** How much of the arrival from orbit still shows, and which of its frames. */
    public float drop, fall;
    /** Frame of the walk (0..60). */
    public float phase;
    /** Frame of standing still; runs all the time. */
    public float idle;
    /** 0 standing, 1 marching. */
    public float march;
    /** What the march looks like: forward (-1..1) and turning right (-1..1). */
    public float forward, turn;
    /** 0 standing, 1 lying on its belly with its legs buckled. */
    public float buckle;
    /** Like {@link #buckle} for the last time. */
    public float dead;
    /** How much the hull shakes while it goes down. */
    public float wobble;
    /** How the hull lies against the terrain once it is down: blocks, radians. */
    public float lift, pitch, roll;
    /** Where the soles are, from {@code x, y, z}, in world directions: left front, right front, left back, right back. */
    public final float[] feet = new float[12];
    /** Which way each foot points, in degrees to the right of the hull. */
    public final float[] toes = new float[4];
    /** How far the feet follow {@link #feet} rather than the motion. */
    public float planted = 1.0f;
    /** Degrees from straight ahead, right and up. */
    public float headYaw, headPitch, gunYaw, gunPitch;
    /** 0 off, up to 1 while charging, above 1 while the beam is on. */
    public float beam;

    public ScarabStance set(ScarabStance o) {
        return mix(o, o, 0.0f);
    }

    /** Becomes {@code a}, some of the way to {@code b}. */
    public ScarabStance mix(ScarabStance a, ScarabStance b, float t) {
        x = a.x + (b.x - a.x) * t;
        y = a.y + (b.y - a.y) * t;
        z = a.z + (b.z - a.z) * t;
        yaw = Mth.rotLerp(t, a.yaw, b.yaw);
        drop = Mth.lerp(t, a.drop, b.drop);
        fall = Mth.lerp(t, a.fall, b.fall);
        phase = loop(t, a.phase, b.phase, ScarabRig.CYCLE);
        idle = loop(t, a.idle, b.idle, ScarabRig.IDLE_FRAMES);
        march = Mth.lerp(t, a.march, b.march);
        forward = Mth.lerp(t, a.forward, b.forward);
        turn = Mth.lerp(t, a.turn, b.turn);
        buckle = Mth.lerp(t, a.buckle, b.buckle);
        dead = Mth.lerp(t, a.dead, b.dead);
        wobble = Mth.lerp(t, a.wobble, b.wobble);
        lift = Mth.lerp(t, a.lift, b.lift);
        pitch = Mth.lerp(t, a.pitch, b.pitch);
        roll = Mth.lerp(t, a.roll, b.roll);
        for (int i = 0; i < feet.length; i++) {
            feet[i] = Mth.lerp(t, a.feet[i], b.feet[i]);
        }
        for (int i = 0; i < toes.length; i++) {
            toes[i] = Mth.lerp(t, a.toes[i], b.toes[i]);
        }
        planted = Mth.lerp(t, a.planted, b.planted);
        headYaw = Mth.lerp(t, a.headYaw, b.headYaw);
        headPitch = Mth.lerp(t, a.headPitch, b.headPitch);
        gunYaw = Mth.rotLerp(t, a.gunYaw, b.gunYaw);
        gunPitch = Mth.lerp(t, a.gunPitch, b.gunPitch);
        beam = Mth.lerp(t, a.beam, b.beam);
        return this;
    }

    private static float loop(float t, float a, float b, float length) {
        float way = b - a;
        way -= length * Math.round(way / length);
        float out = a + way * t;
        return out - length * (float) Math.floor(out / length);
    }

    public void write(ByteBuf out) {
        out.writeDouble(x).writeDouble(y).writeDouble(z);
        out.writeFloat(yaw);
        for (float v : numbers()) {
            out.writeFloat(v);
        }
        for (float v : feet) {
            out.writeFloat(v);
        }
        for (float v : toes) {
            out.writeFloat(v);
        }
    }

    public ScarabStance read(ByteBuf in) {
        x = in.readDouble();
        y = in.readDouble();
        z = in.readDouble();
        yaw = in.readFloat();
        drop = in.readFloat();
        fall = in.readFloat();
        phase = in.readFloat();
        idle = in.readFloat();
        march = in.readFloat();
        forward = in.readFloat();
        turn = in.readFloat();
        buckle = in.readFloat();
        dead = in.readFloat();
        wobble = in.readFloat();
        lift = in.readFloat();
        pitch = in.readFloat();
        roll = in.readFloat();
        planted = in.readFloat();
        headYaw = in.readFloat();
        headPitch = in.readFloat();
        gunYaw = in.readFloat();
        gunPitch = in.readFloat();
        beam = in.readFloat();
        for (int i = 0; i < feet.length; i++) {
            feet[i] = in.readFloat();
        }
        for (int i = 0; i < toes.length; i++) {
            toes[i] = in.readFloat();
        }
        return this;
    }

    private float[] numbers() {
        return new float[] {drop, fall, phase, idle, march, forward, turn, buckle, dead, wobble, lift, pitch, roll, planted,
            headYaw, headPitch, gunYaw, gunPitch, beam};
    }
}
