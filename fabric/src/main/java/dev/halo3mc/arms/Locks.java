package dev.halo3mc.arms;

import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** What a gun that locks on would lock on to. The files say on what, by the marks on a body, and from how far. */
public final class Locks {
    /** How far from the middle of the view something may be, as an angle; and how far off when its file does not say. */
    private static final double WIDE = 0.12;
    private static final float FAR = 50.0f * Arms.BLOCKS;

    private Locks() {
    }

    /** @return null for nothing, or when the gun does not lock on */
    public static Entity on(Entity who, Arms.Weapon gun, Vec3 eye, Vec3 way) {
        if (gun == null || gun.tracks.isEmpty()) {
            return null;
        }
        String flag = "locked_by_" + gun.tracks + "_tracking";
        Level level = who.level();
        Entity best = null;
        double least = WIDE;
        for (Entity e : level.getEntities(who, new AABB(eye, eye.add(way.scale(FAR))).inflate(8.0), e -> e != who.getVehicle() && !friend(who, e))) {
            float reach = reach(e, flag);
            if (reach <= 0.0f) {
                continue;
            }
            Vec3 at = e.position().add(0.0, Bodies.middle(e), 0.0);
            double far = at.distanceTo(eye);
            double off = Math.acos(Math.clamp(at.subtract(eye).scale(1.0 / Math.max(far, 1.0e-3)).dot(way), -1.0, 1.0));
            if (off < least && far < reach && open(level, eye, at, e)) {
                least = off;
                best = e;
            }
        }
        return best;
    }

    private static float reach(Entity e, String flag) {
        Arms.Body body = Bodies.of(e);
        float far = 0.0f;
        if (body != null) {
            for (Arms.Mark m : body.marks) {
                if (m.locks().contains(flag)) {
                    far = Math.max(far, m.lockReach() > 0.0f ? m.lockReach() : FAR);
                }
            }
        }
        return far;
    }

    /** From somewhere on the way there it can be seen; what it stands on or in does not count. */
    private static boolean open(Level level, Vec3 eye, Vec3 at, Entity e) {
        return Paths.clear(level, eye, at) || Paths.clear(level, eye, at.add(0.0, e.getBbHeight() * 0.5, 0.0));
    }

    /** Somebody of his own side sits in it. */
    private static boolean friend(Entity who, Entity e) {
        for (Entity rider : e.getPassengers()) {
            if (who.isAlliedTo(rider) || who instanceof Player && rider instanceof HaloMobEntity mob && !mob.hostileToPlayer()) {
                return true;
            }
        }
        return false;
    }
}
