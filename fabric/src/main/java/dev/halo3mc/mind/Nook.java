package dev.halo3mc.mind;

import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * A place made for hiding: beside the edge of a wall, or behind one as high as the chest. The animation
 * graphs have two stances for each, one behind it and one that shows as little as shooting takes.
 *
 * @param wall  the way the wall is
 * @param den   where to stand unseen
 * @param brink where to stand to shoot
 */
record Nook(Direction wall, Vec3 den, Vec3 brink, String hides, String shows) {
    /** The nook around a spot, for keeping out of sight of a point; null when there is none. */
    static Nook of(ServerLevel level, HaloMobEntity mob, Vec3 spot, Vec3 foe) {
        BlockPos here = BlockPos.containing(spot.x, spot.y + 0.1, spot.z);
        double dx = foe.x - spot.x;
        double dz = foe.z - spot.z;
        double far = Math.max(1.0e-3, Math.hypot(dx, dz));
        double half = mob.getBbWidth() * 0.5;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if ((d.getStepX() * dx + d.getStepZ() * dz) / far < 0.62 || !solid(level, here.relative(d))) {
                continue;
            }
            Vec3 at = Vec3.atBottomCenterOf(here).with(Direction.Axis.Y, spot.y);
            // As near to the wall as his shoulders let him.
            Vec3 close = at.add(d.getStepX() * (0.5 - half - 0.03), 0.0, d.getStepZ() * (0.5 - half - 0.03));
            boolean low = !solid(level, here.relative(d).above()) && (mob.getBbHeight() < 1.9f || solid(level, here.relative(d)));
            if (low) {
                if (mob.getBbHeight() < 2.4f && knows(mob, "bunker_cover") && knows(mob, "bunker_open")) {
                    return new Nook(d, close, close, "bunker_cover", "bunker_open");
                }
                continue;
            }
            for (Direction side : new Direction[] {d.getClockWise(), d.getCounterClockWise()}) {
                BlockPos out = here.relative(side);
                if (!free(level, out) || !free(level, out.relative(d)) || !solid(level, out.below())) {
                    continue;
                }
                // With the wall on his left he comes out to the right of it.
                String way = side == d.getClockWise() ? "left" : "right";
                if (!knows(mob, "corner_cover_" + way) || !knows(mob, "corner_open_" + way)) {
                    continue;
                }
                Vec3 across = new Vec3(side.getStepX(), 0.0, side.getStepZ());
                return new Nook(d, close.add(across.scale(0.5 - half - 0.12)), close.add(across.scale(0.5 + 0.42)), "corner_cover_" + way, "corner_open_" + way);
            }
        }
        return null;
    }

    private static boolean knows(HaloMobEntity mob, String stance) {
        return mob.stage().stands(stance);
    }

    private static boolean solid(ServerLevel level, BlockPos at) {
        var shape = level.getBlockState(at).getCollisionShape(level, at);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) > 0.7;
    }

    private static boolean free(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).getCollisionShape(level, at).isEmpty() && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty();
    }

    /** What he looks at while he waits. */
    Vec3 ahead(HaloMobEntity mob) {
        return mob.getEyePosition().add(wall.getStepX() * 6.0, 0.0, wall.getStepZ() * 6.0);
    }
}
