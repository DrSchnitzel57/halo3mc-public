package dev.halo3mc.client.match;

import dev.halo3mc.arms.Paths;
import dev.halo3mc.match.MatchView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Whoever has died in a match looks at his own body, from all around, until it is his turn again. */
public final class DeathCamera {
    private static final double AWAY = 3.6;

    private static Vec3 body;
    private static Vec3 held;
    private static float turn;
    private static float raised;

    private DeathCamera() {
    }

    /** Whether the view belongs to nobody just now. */
    public static boolean on() {
        MatchView v = MatchClient.view();
        return v != null && v.me() >= 0 && (v.stage() != 1 || MatchClient.out());
    }

    /** Whether the view turns by itself, over a match that has not begun or is over. */
    public static float drift() {
        MatchView v = MatchClient.view();
        if (v == null || v.stage() == 1) {
            turn = 0.0f;
            return 0.0f;
        }
        turn += dev.halo3mc.client.Pictures.seconds() * 5.0f;
        return turn;
    }

    /** Where the camera hangs, or null for where it is. */
    public static Vec3 place(ClientLevel level, float yaw, float pitch, float partial) {
        MatchView v = MatchClient.view();
        if (v == null || v.stage() != 1) {
            body = null;
            return null;
        }
        Entity corpse = v.corpse() < 0 ? null : level.getEntity(v.corpse());
        if (corpse != null) {
            Vec3 now = corpse.getPosition(partial).add(0.0, 0.6, 0.0);
            body = body == null || body.distanceTo(now) > 12.0 ? now : body.lerp(now, 0.2);
        }
        if (body == null) {
            return null;
        }
        // With a wall at his back he looks down on it from higher up instead.
        float want = 0.0f;
        double most = -1.0;
        for (float more : new float[] {0.0f, 20.0f, 40.0f, 60.0f}) {
            float to = Math.min(85.0f, pitch + more);
            double free = Paths.free(level, body, body.add(Vec3.directionFromRotation(to, yaw).scale(-AWAY)));
            if (free > most + 0.15) {
                most = free;
                want = to - pitch;
            }
            if (free > 0.75) {
                break;
            }
        }
        raised += (want - raised) * Math.min(1.0f, dev.halo3mc.client.Pictures.seconds() * 6.0f);
        Vec3 out = Vec3.directionFromRotation(pitch + raised, yaw).scale(-AWAY);
        return body.add(out.scale(Math.max(0.12, Paths.free(level, body, body.add(out)) - 0.06)));
    }

    /** How much further down he looks than he is told to, in degrees. */
    public static float raised() {
        return body == null ? 0.0f : raised;
    }

    /** Keys move nobody who has no body. */
    static void hold(Minecraft mc) {
        if (mc.player == null || !on() || !mc.player.isSpectator()) {
            held = null;
            return;
        }
        if (held == null || held.distanceTo(mc.player.position()) > 4.0) {
            held = mc.player.position();
        }
        mc.player.setPos(held);
        mc.player.setDeltaMovement(Vec3.ZERO);
    }
}
