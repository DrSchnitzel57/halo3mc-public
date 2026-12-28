package dev.halo3mc.mind;

import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.physics.hull.HullWorld;
import dev.halo3mc.physics.hull.Hulls;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/**
 * Getting about aboard a machine that moves, such as a Scarab. There are no blocks to find a way over, and the deck is
 * somewhere else by the time he gets there; so he goes in a straight line, on the machine itself, as far as there is
 * floor and nothing is in the way, and never far from the place he was given.
 */
final class Deck {
    /** How far from his place he strays, blocks. */
    private static final double STRAYS = 5.5;
    private static final double STEP = 0.5, UP = 0.75, DOWN = 0.8;

    private final HaloMobEntity mob;
    private HullWorld.Body on;
    /** His place and where he is going, on the machine as it was built. */
    private final Vector3d berth = new Vector3d();
    private final Vector3d goal = new Vector3d();
    private boolean walks;
    private int still;
    private double left;

    Deck(HaloMobEntity mob) {
        this.mob = mob;
    }

    /** Whether he stands on such a machine now. */
    boolean under() {
        HullWorld.Body now = mob.level().isClientSide() || mob.isPassenger() ? null : Hulls.deck(mob);
        if (now != on) {
            if (now == null || on == null || now.owner() != on.owner()) {
                walks = false;
                if (now != null) {
                    berth.set(now.pose.toLocal(at(mob.position())));
                }
            }
            on = now;
        }
        return on != null;
    }

    private static Vector3d at(Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }

    boolean walks() {
        return walks;
    }

    void halt() {
        walks = false;
    }

    /** Towards a place in the world, as far as the deck goes that way. */
    void go(Vec3 place, boolean anew) {
        if (walks && !anew) {
            return;
        }
        Vector3d from = on.pose.toLocal(at(mob.position()));
        Vector3d to = on.pose.toLocal(at(place));
        double fromBerth = Math.hypot(from.x - berth.x, from.z - berth.z);
        double dx = to.x - from.x, dz = to.z - from.z;
        if (fromBerth > STRAYS) {
            dx = berth.x - from.x;
            dz = berth.z - from.z;
        }
        double far = Math.hypot(dx, dz);
        walks = false;
        if (far < 0.4) {
            return;
        }
        dx /= far;
        dz /= far;
        Vector3d last = new Vector3d(from);
        for (double gone = STEP; gone <= Math.min(far, STRAYS * 1.5); gone += STEP) {
            Vector3d next = floor(last, from.x + dx * gone, from.z + dz * gone);
            if (next == null || fromBerth <= STRAYS && Math.hypot(next.x - berth.x, next.z - berth.z) > STRAYS) {
                break;
            }
            last.set(next);
            walks = gone > 0.9;
        }
        goal.set(last);
        // Not up to the very edge.
        goal.x -= dx * 0.4;
        goal.z -= dz * 0.4;
        left = Double.MAX_VALUE;
        still = 0;
    }

    /** The floor a step further on, or null when there is none or something stands in the way. */
    private Vector3d floor(Vector3d last, double x, double z) {
        Vector3d a = on.pose.toWorld(new Vector3d(last.x, last.y + UP, last.z));
        Vector3d b = on.pose.toWorld(new Vector3d(x, last.y + UP, z));
        Vector3d ahead = new Vector3d(b).sub(a).mul(1.0 + 0.4 / STEP);
        HullWorld world = Hulls.of(mob.level()).world();
        Object owner = on.owner();
        if (world.hit(a.x, a.y, a.z, ahead.x, ahead.y, ahead.z, body -> body.owner() == owner) != null) {
            return null;
        }
        HullWorld.Hit floor = world.hit(b.x, b.y, b.z, 0.0, -(UP + DOWN), 0.0, body -> body.owner() == owner);
        return floor == null || floor.ny() < 0.7f ? null : new Vector3d(x, last.y + UP - floor.at() * (UP + DOWN), z);
    }

    void tick(float pace) {
        if (!walks) {
            return;
        }
        Vector3d to = on.pose.toWorld(new Vector3d(goal));
        double far = Math.hypot(to.x - mob.getX(), to.z - mob.getZ());
        if (mob.tickCount % 10 == 0) {
            still = far > left - 0.15 ? still + 1 : 0;
            left = far;
        }
        if (far < 0.5 || still >= 3) {
            walks = false;
            return;
        }
        mob.getMoveControl().setWantedPosition(to.x, to.y, to.z, Math.clamp(pace, 0.4f, 1.0f));
    }
}
