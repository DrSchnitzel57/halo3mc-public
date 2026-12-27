package dev.halo3mc.client.arms;

import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Paths;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** What lies under the crosshair, however far off, seen from where the camera is. */
public final class Aim {
    public static final Aim INSTANCE = new Aim();
    public static final double FAR = 300.0;

    private Vec3 at = Vec3.ZERO;
    private Entity on;
    private String skin = "";
    private double far = FAR;
    private long tick = Long.MIN_VALUE;

    private Aim() {
    }

    private void look() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.level.getGameTime() == tick) {
            return;
        }
        tick = mc.level.getGameTime();
        var camera = mc.gameRenderer.mainCamera();
        Vec3 from = camera.position();
        Vec3 way = new Vec3(new Vector3f(camera.forwardVector()));
        Entity body = mc.player.getRootVehicle();
        if (body != mc.player) {
            // Whatever is between the camera and the machine is not what he aims at.
            double level = body.getBoundingBox().getCenter().subtract(from).dot(way);
            from = from.add(way.scale(Math.max(0.0, level)));
        }
        Flight.Contact c = Paths.of(mc.level, mc.player).meet(null, from, from.add(way.scale(FAR)));
        at = c == null ? from.add(way.scale(FAR)) : c.at();
        on = c == null ? null : c.entity();
        skin = c == null || c.skin() == null ? "" : c.skin();
        far = c == null ? FAR : c.at().distanceTo(mc.player.getEyePosition());
    }

    public Vec3 at() {
        look();
        return at;
    }

    /** Whoever is under it, or null. */
    public Entity on() {
        look();
        return on != null && on.isRemoved() ? null : on;
    }

    /** Which part of him it lies on. */
    public String skin() {
        look();
        return skin;
    }

    /** Blocks from the player's eyes. */
    public double far() {
        look();
        return far;
    }
}
