package dev.halo3mc.physics.hull;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** What one entity is doing on the hulls around it. */
public final class HullRide {
    /** Kept on every entity by {@code EntityHullMixin}, so finding it costs nothing. */
    public interface Holder {
        HullRide halo3mc$hullRide();

        void halo3mc$hullRide(HullRide ride);
    }

    final Entity entity;
    final HullMover mover;
    /** The hull this entity travels with: what it stands on, or is inside of. */
    HullWorld.Body riding;
    long lastMove = Long.MIN_VALUE;
    /** How far the hull carried it last tick; becomes its own speed when it lets go. */
    Vec3 carried = Vec3.ZERO;

    private boolean touched;
    private Vec3 before = Vec3.ZERO, wanted = Vec3.ZERO, clipped = Vec3.ZERO, got = Vec3.ZERO;

    HullRide(Entity entity, HullMover mover) {
        this.entity = entity;
        this.mover = mover;
    }

    public HullWorld.Body riding() {
        return riding;
    }

    void moved(Vec3 before, Vec3 wanted, Vec3 clipped, Vec3 got) {
        this.touched = true;
        this.before = before;
        this.wanted = wanted;
        this.clipped = clipped;
        this.got = got;
    }

    /** Steps off, keeping the hull's momentum unless the ground already stopped it. */
    void leave(boolean landed) {
        if (riding == null) return;
        riding = null;
        if (!landed && carried.lengthSqr() > 1.0e-6) {
            entity.setDeltaMovement(entity.getDeltaMovement().add(carried.x, Math.max(0, carried.y), carried.z));
        }
        carried = Vec3.ZERO;
    }

    /**
     * Vanilla stops all speed along a world axis the moment a move comes up short on it, which on a
     * slanted hull means sticking to walls and crawling up ramps. Put back what the hull allows.
     */
    void restoreSpeed() {
        if (!touched) return;
        touched = false;
        Vec3 now = entity.getDeltaMovement();
        double x = now.x, y = now.y, z = now.z;
        boolean blockX = !Mth.equal(wanted.x, clipped.x), blockZ = !Mth.equal(wanted.z, clipped.z);
        double want = wanted.horizontalDistance();
        if (want > 1.0e-6) {
            double along = (got.x * wanted.x + got.z * wanted.z) / (want * want);
            if (along > 0.96) {
                x = blockX ? x : before.x;
                z = blockZ ? z : before.z;
                entity.horizontalCollision = blockX || blockZ;
                if (!entity.horizontalCollision) entity.minorHorizontalCollision = false;
            } else {
                double scale = before.horizontalDistance() / want;
                x = blockX ? 0 : got.x * scale;
                z = blockZ ? 0 : got.z * scale;
                entity.horizontalCollision = true;
                // Brushing along a wall must not end a sprint.
                entity.minorHorizontalCollision = along > 0.8;
            }
        }
        if (wanted.y > 0 && got.y >= wanted.y - 1.0e-4 && Mth.equal(wanted.y, clipped.y)) {
            y = before.y;
        }
        if (x != now.x || y != now.y || z != now.z) entity.setDeltaMovement(x, y, z);
    }
}
