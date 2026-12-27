package dev.halo3mc.physics.vehicle;

import dev.halo3mc.arena.Terrain;
import dev.halo3mc.physics.hull.HullWorld;
import dev.halo3mc.physics.jolt.DriveSurface;
import dev.halo3mc.physics.jolt.HaloJoltChunkBridge;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.Set;
import java.util.function.Supplier;

/** Minecraft terrain, slopes and Halo's own maps, plus the decks of things big enough to drive on. */
public final class TerrainGround implements VehicleGround {
    private static final Set<String> DECKS = Set.of("elephant", "scarab", "phantom", "pelican");

    private final HaloJoltChunkBridge blocks;
    private final Supplier<HullWorld> hulls;
    private final Supplier<Terrain> faces;
    private final Object self;

    public TerrainGround(HaloJoltChunkBridge blocks, Supplier<HullWorld> hulls, Supplier<Terrain> faces, Object self) {
        this.faces = faces;
        this.blocks = blocks;
        this.hulls = hulls;
        this.self = self;
    }

    @Override
    public void under(double x, double z, double top, double bottom, double ease, Hit out) {
        out.clear();
        DriveSurface slope = blocks.slope(x, z, top, bottom);
        if (slope != null) {
            out.found = true;
            out.y = slope.height;
            float length = (float) Math.sqrt(1 + slope.riseX * slope.riseX + slope.riseZ * slope.riseZ);
            out.nx = -slope.riseX / length;
            out.ny = 1 / length;
            out.nz = -slope.riseZ / length;
        }
        Terrain terrain = faces.get();
        Terrain.Meeting face = terrain == null || !terrain.mayHold(x, bottom, top, z) ? null
                : terrain.meet(new Vec3(x, top, z), new Vec3(x, bottom, z), true);
        if (face != null && face.normal().y > 0.5 && (!out.found || face.at().y > out.y)) {
            out.found = true;
            out.y = face.at().y;
            out.nx = (float) face.normal().x;
            out.ny = (float) face.normal().y;
            out.nz = (float) face.normal().z;
        }
        HullWorld world = hulls.get();
        if (world == null) return;
        HullWorld.Hit hit = world.hit(x, top, z, 0, bottom - top, 0,
                body -> body.owner() != self && DECKS.contains(body.spec().id()));
        if (hit == null || hit.ny() < 0.5f) return;
        double deck = top + (bottom - top) * hit.at();
        if (out.found && deck <= out.y) return;
        out.found = true;
        out.y = deck;
        out.nx = hit.nx();
        out.ny = hit.ny();
        out.nz = hit.nz();
        Vector3d speed = hit.body().speedAt(x, deck, z);
        out.vx = speed.x;
        out.vy = speed.y;
        out.vz = speed.z;
    }
}
