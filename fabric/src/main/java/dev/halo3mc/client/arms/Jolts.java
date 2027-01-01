package dev.halo3mc.client.arms;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Flash;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Arms.Jolt;
import dev.halo3mc.arms.Arms.Shake;
import dev.halo3mc.client.hud.HudHits;
import dev.halo3mc.arms.ShotEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** What shots, blows and blasts do to the player's view: a push, a tremble and a tint. None of it moves his aim. */
public final class Jolts {
    private static final class Running {
        final Jolt jolt;
        /** The way it pushes, in the world. */
        final Vec3 way;
        final float strength;
        final float jitterX = side() * 1.0f;
        final float jitterY = side() * 1.0f;
        final float jitter;
        float age;

        Running(Jolt jolt, Vec3 way, float strength) {
            this.jolt = jolt;
            this.way = way;
            this.strength = strength;
            jitter = jolt.jitterLow() + (jolt.jitterHigh() - jolt.jitterLow()) * ThreadLocalRandom.current().nextFloat();
        }

        boolean over() {
            return age >= Math.max(jolt.seconds(), jolt.shakeSeconds());
        }
    }

    private static final class Tint {
        final Flash flash;
        final float strength;
        float age;

        Tint(Flash flash, float strength) {
            this.flash = flash;
            this.strength = strength;
        }
    }

    private static List<Running> RUNNING = new ArrayList<>();
    private static List<Tint> TINTS = new ArrayList<>();
    /** Degrees the view is turned and blocks it is moved by all of them together. */
    private static float yaw;
    private static float pitch;
    private static Vector3f MOVED = new Vector3f();

    private Jolts() {
    }

    private static float side() {
        return ThreadLocalRandom.current().nextFloat() * 2.0f - 1.0f;
    }

    /** One of Halo's curves from 0 to 1, by name. */
    public static float curve(String name, float t) {
        t = Math.clamp(t, 0.0f, 1.0f);
        return switch (name) {
            case "early" -> (float) Math.sqrt(t);
            case "very_early" -> (float) Math.pow(t, 0.25);
            case "late" -> t * t;
            case "very_late" -> t * t * t * t;
            case "cosine" -> 0.5f - 0.5f * (float) Math.cos(Math.PI * t);
            case "one" -> 1.0f;
            case "zero" -> 0.0f;
            default -> t;
        };
    }

    /** What is left of something that fades over a time. */
    public static float left(String curve, float age, float seconds) {
        return seconds <= 0.0f || age >= seconds ? 0.0f : curve.equals("one") || curve.equals("zero") ? curve(curve, 0.0f)
                : 1.0f - curve(curve, age / seconds);
    }

    public static void add(Jolt jolt, Vec3 way, float strength) {
        if (jolt != null && jolt.any() && strength > 0.01f && RUNNING.size() < 24) {
            RUNNING.add(new Running(jolt, way, strength));
            // A push is the quick side of a controller, a long tremble the heavy one.
            float heavy = jolt.shakeSeconds() > 0.0f ? (float) Math.toDegrees(jolt.shakeTurn()) * 0.4f + jolt.shakeMove() * 4.0f : 0.0f;
            float light = 0.25f + (float) Math.toDegrees(Math.abs(jolt.turn())) * 0.12f;
            dev.halo3mc.client.input.Gamepad.rumble(heavy * strength, light * strength, Math.max(jolt.seconds(), jolt.shakeSeconds()));
        }
    }

    /** One of Halo's answers to damage or to a gun going off, by kit path. */
    public static void add(String path, Vec3 way, float strength) {
        add(path, way, strength, true);
    }

    private static void add(String path, Vec3 way, float strength, boolean shielded) {
        Shake shake = path.isEmpty() ? null : Arms.get().shakes.get(path);
        if (shake != null) {
            for (Shake.Part part : shake.parts) {
                if (part.suits(shielded)) {
                    add(part.jolt(), way, strength);
                    if (part.glow() != null) {
                        HudHits.add(part.glow(), way);
                    }
                }
            }
        }
    }

    private static void tint(Flash flash, float strength) {
        if (flash != null && flash.seconds() > 0.0f && flash.most() > 0.0f && TINTS.size() < 6) {
            TINTS.add(new Tint(flash, Math.min(1.0f, strength)));
        }
    }

    /** The player was hurt. */
    static void hurt(ShotEvents.Felt felt) {
        Hurt h = felt.hurt();
        if (h == null) {
            return;
        }
        float most = Math.max(1.0f, h.most);
        float share = Math.clamp((felt.shield() + felt.body()) / most, 0.35f, 1.0f);
        tint(felt.body() > 0.0f ? h.flashHurt != null ? h.flashHurt : h.flashShielded
                : h.flashShielded != null ? h.flashShielded : h.flashHurt, share);
        add(h.jolt, felt.way(), share);
        add(h.shake, felt.way(), share, felt.body() <= 0.0f);
    }

    /** Something blew up near enough to be felt. */
    public static void blast(Hurt hurt, Vec3 at) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (hurt == null || player == null || hurt.shakeReach <= 0.0f) {
            return;
        }
        Vec3 off = player.getEyePosition().subtract(at);
        float share = 1.0f - (float) (off.length() / hurt.shakeReach);
        if (share > 0.0f) {
            add(hurt.jolt, off.normalize(), share);
        }
    }

    static void frame(float dt) {
        yaw = 0.0f;
        pitch = 0.0f;
        MOVED.zero();
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            RUNNING.clear();
            TINTS.clear();
            return;
        }
        Vec3 look = player.getLookAngle();
        Vec3 right = look.cross(new Vec3(0.0, 1.0, 0.0));
        right = right.lengthSqr() < 1e-6 ? new Vec3(1.0, 0.0, 0.0) : right.normalize();
        for (Running r : RUNNING) {
            Jolt j = r.jolt;
            float push = left(j.fade(), r.age, j.seconds()) * r.strength;
            if (push > 0.0f) {
                float degrees = (float) Math.toDegrees(j.turn()) * push;
                pitch -= degrees * (float) -r.way.dot(look);
                yaw += degrees * (float) r.way.dot(right);
                MOVED.add((float) (r.way.x * j.push() + right.x * r.jitterX * r.jitter) * push,
                        (float) (r.way.y * j.push() + r.jitterY * r.jitter) * push,
                        (float) (r.way.z * j.push() + right.z * r.jitterX * r.jitter) * push);
            }
            float shake = left(j.shakeFade(), r.age, j.shakeSeconds()) * r.strength;
            if (shake > 0.0f) {
                float beat = j.wobbleSeconds() <= 0.0f ? 1.0f
                        : (float) Math.abs(Math.sin(Math.PI * 2.0 * r.age / j.wobbleSeconds()));
                shake *= 1.0f - j.wobbleShare() + j.wobbleShare() * beat;
                float degrees = (float) Math.toDegrees(j.shakeTurn()) * shake;
                pitch += side() * degrees;
                yaw += side() * degrees;
                MOVED.add(side() * j.shakeMove() * shake, side() * j.shakeMove() * shake, side() * j.shakeMove() * shake);
            }
            r.age += dt;
        }
        RUNNING.removeIf(Running::over);
        TINTS.forEach(t -> t.age += dt);
        TINTS.removeIf(t -> t.age >= t.flash.seconds());
        if (!Float.isFinite(pitch + yaw + MOVED.x + MOVED.y + MOVED.z)) {
            // Something went off that was nowhere. Minecraft would look for the edge of such a view for ever.
            pitch = yaw = 0.0f;
            MOVED.zero();
            RUNNING.clear();
        }
        pitch = Math.clamp(pitch, -12.0f, 12.0f);
        yaw = Math.clamp(yaw, -12.0f, 12.0f);
        if (MOVED.length() > 0.5f) {
            MOVED.normalize(0.5f);
        }
    }

    public static float yaw() {
        return yaw;
    }

    public static float pitch() {
        return pitch;
    }

    public static Vector3f moved() {
        return MOVED;
    }

    /** The colour lying over the picture as 0xAARRGGBB; 0 for none. */
    public static int tint() {
        float a = 0.0f;
        float r = 0.0f;
        float g = 0.0f;
        float b = 0.0f;
        for (Tint t : TINTS) {
            Flash f = t.flash;
            float share = left(f.fade(), t.age, f.seconds()) * f.most() * t.strength;
            r += f.red() * share;
            g += f.green() * share;
            b += f.blue() * share;
            a = Math.max(a, share * Math.max(f.alpha(), 0.35f));
        }
        float most = Math.max(r, Math.max(g, b));
        if (a <= 0.004f || most <= 0.0f) {
            return 0;
        }
        return (int) (Math.min(0.6f, a) * 255.0f) << 24 | (int) (r / most * 255.0f) << 16 | (int) (g / most * 255.0f) << 8
                | (int) (b / most * 255.0f);
    }

    static void clear() {
        RUNNING.clear();
        TINTS.clear();
        yaw = 0.0f;
        pitch = 0.0f;
        MOVED.zero();
    }
}
