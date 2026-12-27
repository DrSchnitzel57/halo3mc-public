package dev.halo3mc.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

/**
 * How the player himself flinches where he can be seen from outside: with Halo's own small jolt for the side he was hit
 * from. A hit is a drop in his health or his shield; which side it came from the server says, and a fall or a fire has none.
 */
public final class HaloHitReactions {
    private HaloHitReactions() {
    }

    /** For how many ticks a jolt goes on. */
    private static final int ACTIVE_TICKS = 12;

    public static String clipFor(String direction) {
        return "s_ping:" + direction + ":gut:var0";
    }

    /** Which side of somebody at the first place, turned by {@code yawDeg}, something at the second is on. */
    public static String reactionDirection(double playerX, double playerZ, double yawDeg,
                                           double sourceX, double sourceZ) {
        double yaw = Math.toRadians(yawDeg);
        // Same basis as Vec3.directionFromRotation(0, yaw), with right = forward cross up.
        double fwdX = -Math.sin(yaw);
        double fwdZ = Math.cos(yaw);
        double rightX = -Math.cos(yaw);
        double rightZ = -Math.sin(yaw);
        double dx = sourceX - playerX;
        double dz = sourceZ - playerZ;
        double along = dx * fwdX + dz * fwdZ;
        double side = dx * rightX + dz * rightZ;
        if (Math.abs(side) > Math.abs(along)) {
            return side > 0.0 ? "right" : "left";
        }
        return along >= 0.0 ? "front" : "back";
    }

    /** By player: when he was hit, when the jolt was last begun, his health and his shield. */
    private static final Map<Integer, double[]> STATE = new HashMap<>();
    private static final Map<Integer, String> SIDE = new HashMap<>();
    /** What the server said hit him last: who, or -1 for nobody, and where it struck. */
    private static double[] lastSyncedImpact;

    /** Numbers and times begin again with another body or world. */
    static void resetBody() {
        STATE.clear();
        SIDE.clear();
        lastSyncedImpact = null;
        dev.halo3mc.client.hud.HaloVisor.resetShield();
    }

    static double[] lastSyncedImpact() {
        return lastSyncedImpact == null ? null : lastSyncedImpact.clone();
    }

    public static void onImpactSynced(int attackerId, double x, double y, double z) {
        lastSyncedImpact = new double[]{attackerId, x, y, z};
    }

    /** Once a tick: whether he has been hit, and from where. */
    public static void onClientTick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        Player player = mc.player;
        double health = player.getHealth();
        double shield = dev.halo3mc.client.hud.HaloVisor.shield();
        double[] s = STATE.computeIfAbsent(player.getId(),
                k -> new double[]{Long.MIN_VALUE, Long.MIN_VALUE, health, shield});
        boolean hurt = health < s[2] - 1.0e-4 || shield < s[3] - 1.0e-4;
        s[2] = health;
        s[3] = shield;
        if (hurt) {
            double[] impact = lastSyncedImpact;
            boolean hasAttacker = impact != null && impact[0] >= 0.0;
            if (!hasAttacker) {
                s[0] = Long.MIN_VALUE;
                SIDE.remove(player.getId());
                return;
            }
            s[0] = mc.level.getGameTime();
            s[1] = Long.MIN_VALUE;
            SIDE.put(player.getId(), reactionDirection(player.position().x, player.position().z,
                    player.getYRot(), impact[1], impact[3]));
        }
    }

    /** The jolt to show now, or null; {@code restartOut[0]} says whether it begins. */
    public static String activeClip(int playerId, long nowTick, boolean[] restartOut) {
        double[] s = STATE.get(playerId);
        if (s == null || s[0] == Long.MIN_VALUE) {
            return null;
        }
        if (nowTick - s[0] > ACTIVE_TICKS) {
            s[0] = Long.MIN_VALUE;
            SIDE.remove(playerId);
            return null;
        }
        String clip = clipFor(SIDE.getOrDefault(playerId, "front"));
        restartOut[0] = s[1] != s[0];
        s[1] = s[0];
        return clip;
    }
}
