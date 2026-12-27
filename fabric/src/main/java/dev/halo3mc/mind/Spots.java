package dev.halo3mc.mind;

import dev.halo3mc.arms.Paths;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Finds places to stand: where one can shoot from, where one is out of sight, where one can run to. */
final class Spots {
    private Spots() { }

    /** The ground at a place, near a height: where feet of that size would stand; null when there is none. */
    static Vec3 ground(ServerLevel level, Entity who, double x, double y, double z, int up, int down) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        if (!level.isLoaded(at.set(x, y, z))) {
            return null;
        }
        dev.halo3mc.arena.Roads roads = who instanceof dev.halo3mc.entity.HaloMobEntity m && !m.flies() ? dev.halo3mc.arena.Roads.of(level) : null;
        if (roads != null) {
            // In one of Halo's maps everybody knows where one can stand, and only goes where one gets to.
            int node = roads.in((int) Math.floor(x), (int) Math.floor(z), y, up + 0.5, down + 0.5);
            return node < 0 ? null : roads.at(node);
        }
        double half = who.getBbWidth() * 0.5;
        double tall = who.getBbHeight();
        for (int i = 0; i <= up + down; i++) {
            // Level first, then a step up, then a step down, and so on outwards.
            int off = i % 2 == 0 ? -(i / 2) : i / 2 + 1;
            if (off > up || off < -down) {
                off = off > 0 ? -Math.min(down, i - up) : Math.min(up, i - down);
            }
            at.set(x, Math.floor(y) + off - 1, z);
            var under = level.getBlockState(at);
            var shape = under.getCollisionShape(level, at);
            if (shape.isEmpty() || !under.getFluidState().isEmpty()) {
                continue;
            }
            double floor = at.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
            AABB body = new AABB(x - half, floor + 0.01, z - half, x + half, floor + tall, z + half);
            if (level.noCollision(null, body) && !level.containsAnyLiquid(body)) {
                return new Vec3(x, floor, z);
            }
        }
        return null;
    }

    /** The best of some places around a point; null when none is any good. */
    static Vec3 best(ServerLevel level, Entity who, RandomSource random, Vec3 around, double low, double high, int tries,
                     ToDoubleFunction<Vec3> worth) {
        Vec3 best = null;
        double most = 0.0;
        java.util.List<Vec3> own = who instanceof dev.halo3mc.entity.HaloMobEntity m ? m.keeps() : null;
        if (own != null) {
            // Bungie said where he is to fight from.
            for (int i = 0; i < tries * 2; i++) {
                Vec3 spot = own.get(random.nextInt(own.size()));
                Vec3 at = ground(level, who, spot.x, spot.y, spot.z, 2, 3);
                if (at != null) {
                    double far = at.subtract(around).horizontalDistance();
                    double w = worth.applyAsDouble(at) * (far >= low * 0.5 && far <= high * 1.5 ? 1.0 : 0.35);
                    if (w > most) {
                        most = w;
                        best = at;
                    }
                }
            }
            return best;
        }
        double turn = random.nextDouble() * Math.PI * 2.0;
        for (int i = 0; i < tries; i++) {
            double angle = turn + i * 2.399963; // the golden angle spreads them evenly however many there are
            double far = low + (high - low) * Math.sqrt((i + random.nextDouble()) / tries);
            Vec3 at = ground(level, who, around.x + Math.cos(angle) * far, around.y, around.z + Math.sin(angle) * far, 4, 6);
            if (at != null) {
                double w = worth.applyAsDouble(at);
                if (w > most) {
                    most = w;
                    best = at;
                }
            }
        }
        return best;
    }

    /** The best of all the places right around one, block by block; null when none is any good. */
    static Vec3 around(ServerLevel level, Entity who, Vec3 middle, int far, ToDoubleFunction<Vec3> worth) {
        Vec3 best = null;
        double most = 0.0;
        for (int dx = -far; dx <= far; dx++) {
            for (int dz = -far; dz <= far; dz++) {
                double x = Math.floor(middle.x) + dx + 0.5;
                double z = Math.floor(middle.z) + dz + 0.5;
                if (!beside(level, x, middle.y, z)) {
                    continue;
                }
                Vec3 at = ground(level, who, x, middle.y, z, 1, 1);
                double w = at == null ? 0.0 : worth.applyAsDouble(at);
                if (w > most) {
                    most = w;
                    best = at;
                }
            }
        }
        return best;
    }

    /** Whether anything stands next to a place at the height of the knees. */
    private static boolean beside(ServerLevel level, double x, double y, double z) {
        BlockPos at = BlockPos.containing(x, y + 0.6, z);
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos next = at.relative(d);
            if (level.isLoaded(next) && !level.getBlockState(next).isAir()) {
                return true;
            }
        }
        return false;
    }

    /** Whether somebody standing there is hidden from an eye: his chest and his head. */
    static boolean hidden(ServerLevel level, Vec3 eye, Vec3 at, double tall) {
        return !Paths.clear(level, eye, at.add(0.0, tall * 0.55, 0.0)) && !Paths.clear(level, eye, at.add(0.0, tall * 0.9, 0.0));
    }

    /** Whether somebody standing there could shoot at a point. */
    static boolean open(ServerLevel level, Vec3 at, double eye, Vec3 to) {
        return Paths.clear(level, at.add(0.0, eye, 0.0), to);
    }
}
