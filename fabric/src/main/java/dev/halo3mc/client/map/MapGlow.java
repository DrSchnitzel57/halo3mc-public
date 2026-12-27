package dev.halo3mc.client.map;

import dev.halo3mc.arena.MapThings;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.util.Util;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The light of one of Halo's levels for whoever moves about in it: that of a whole map, or of what is around the player. */
final class MapGlow {
    /** Blocks around the camera whose light is kept, and those after which it is let go. */
    private static final double NEAR = 400, FAR = 520;

    private final String name;
    private final Map<MapThings.Part, CompletableFuture<MapLight>> parts = new HashMap<>();
    private final CompletableFuture<MapLight> whole;
    private final MapThings things;
    private MapLight last;
    private AABB lastBox;

    MapGlow(String name, MapThings things) {
        this.name = name;
        this.things = things;
        whole = things == null || things.places.getFirst().parts.isEmpty() ? read(name) : null;
    }

    private static CompletableFuture<MapLight> read(String name) {
        return CompletableFuture.supplyAsync(() -> MapLight.read(name), Util.ioPool());
    }

    void move(Vec3 eye) {
        if (whole != null) {
            return;
        }
        for (MapThings.Place p : things.places) {
            for (MapThings.Part part : p.parts) {
                double off = part.box().distanceToSqr(eye);
                if (off < NEAR * NEAR) {
                    parts.computeIfAbsent(part, one -> read(one.name()));
                } else if (off > FAR * FAR) {
                    parts.remove(part);
                }
            }
        }
    }

    boolean ready() {
        return whole != null ? whole.isDone() && whole.join() != null : parts.values().stream().anyMatch(p -> p.isDone() && p.join() != null);
    }

    /** What is known of a place: of the smallest part that has it, or else of the nearest. */
    private MapLight at(double x, double y, double z) {
        if (whole != null) {
            return whole.getNow(null);
        }
        if (last != null && lastBox.contains(x, y, z)) {
            return last;
        }
        MapLight best = null;
        AABB box = null;
        double least = Double.MAX_VALUE;
        Vec3 at = new Vec3(x, y, z);
        for (Map.Entry<MapThings.Part, CompletableFuture<MapLight>> e : parts.entrySet()) {
            MapLight l = e.getValue().getNow(null);
            if (l == null) {
                continue;
            }
            AABB b = e.getKey().box();
            double off = b.distanceToSqr(at) * 1.0e6 + b.getSize();
            if (off < least) {
                least = off;
                best = l;
                box = b;
            }
        }
        if (box != null && box.contains(at)) {
            last = best;
            lastBox = box;
        }
        return best;
    }

    void at(double x, double y, double z, float[] into) {
        MapLight l = at(x, y, z);
        if (l != null) {
            l.at(x, y, z, into);
        }
    }

    /** How much light falls on what hangs over a whole map; 0 when that is not known. */
    float open() {
        MapLight l = whole == null ? null : whole.getNow(null);
        return l == null ? 0.0f : l.open;
    }

    /** How bright it is around a place. */
    float bright(double x, double y, double z, float[] scratch) {
        MapLight l = at(x, y, z);
        return l == null ? 0.05f : l.bright(x, y, z, scratch);
    }
}
