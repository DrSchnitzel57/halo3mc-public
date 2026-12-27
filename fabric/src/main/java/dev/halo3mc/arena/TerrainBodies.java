package dev.halo3mc.arena;

import com.github.stephengold.joltjni.BatchBodyInterface;
import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Arrays;
import net.minecraft.core.SectionPos;

/** The {@link Terrain} of a level inside one simulation: everything that is not a block, and blocks where something is near. */
public final class TerrainBodies {
    private static final int KEEPS = 400;

    private static final class Near {
        int id = -1;
        int version = -1;
        int used;
    }

    private final Terrain terrain;
    private final BatchBodyInterface bodies;
    private final int layer;
    private final float friction;
    private final float bounce;
    private final boolean odd;
    private final int[] ids;
    private final int[] versions;
    private int changes = -1;
    private final Long2ObjectOpenHashMap<Near> near = new Long2ObjectOpenHashMap<>();
    private int now;

    /** @param odd whether whole blocks and slabs are taken care of elsewhere */
    public TerrainBodies(Terrain terrain, BatchBodyInterface bodies, int layer, float friction, float bounce, boolean odd) {
        this.odd = odd;
        this.terrain = terrain;
        this.bodies = bodies;
        this.layer = layer;
        this.friction = friction;
        this.bounce = bounce;
        ids = new int[terrain.pieces()];
        versions = new int[ids.length];
        Arrays.fill(ids, -1);
        Arrays.fill(versions, -1);
    }

    public Terrain terrain() {
        return terrain;
    }

    /**
     * Has the ground ready around a box.
     *
     * @return whether anything about it is new
     */
    public boolean near(double x0, double y0, double z0, double x1, double y1, double z1) {
        boolean news = false;
        int sx = (int) Math.floor(x1) >> 4, sy = (int) Math.floor(y1) >> 4, sz = (int) Math.floor(z1) >> 4;
        for (int y = (int) Math.floor(y0) >> 4; y <= sy; y++) {
            for (int z = (int) Math.floor(z0) >> 4; z <= sz; z++) {
                for (int x = (int) Math.floor(x0) >> 4; x <= sx; x++) {
                    int version = terrain.version(x, y, z, odd);
                    long key = SectionPos.asLong(x, y, z);
                    Near n = near.get(key);
                    if (n == null) {
                        if (version == 0) {
                            continue;
                        }
                        near.put(key, n = new Near());
                    }
                    n.used = now;
                    if (n.version != version) {
                        n.version = version;
                        news = true;
                        n.id = put(n.id, version == 0 ? null : terrain.shape(x, y, z, odd), x << 4, y << 4, z << 4);
                    }
                }
            }
        }
        return news;
    }

    /** Whether anything of it may lie in a box; only right after {@link #near} for it. */
    public boolean any(double x0, double y0, double z0, double x1, double y1, double z1) {
        if (terrain.map != null && terrain.map.triangles > 0 && x1 >= terrain.map.lowX && y1 >= terrain.map.lowY && z1 >= terrain.map.lowZ
                && x0 <= terrain.map.lowX + terrain.map.sizeX && y0 <= terrain.map.lowY + terrain.map.sizeY
                && z0 <= terrain.map.lowZ + terrain.map.sizeZ) {
            return true;
        }
        int sx = (int) Math.floor(x1) >> 4, sy = (int) Math.floor(y1) >> 4, sz = (int) Math.floor(z1) >> 4;
        for (int y = (int) Math.floor(y0) >> 4; y <= sy; y++) {
            for (int z = (int) Math.floor(z0) >> 4; z <= sz; z++) {
                for (int x = (int) Math.floor(x0) >> 4; x <= sx; x++) {
                    if (terrain.version(x, y, z, odd) != 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Once a tick. @return whether anything that is not a block is new */
    public boolean tick() {
        now++;
        if (now % 100 == 0) {
            near.values().removeIf(n -> {
                boolean old = now - n.used > KEEPS;
                if (old) {
                    n.id = put(n.id, null, 0, 0, 0);
                }
                return old;
            });
        }
        if (changes == terrain.changes()) {
            return false;
        }
        changes = terrain.changes();
        for (int c = 0; c < ids.length; c++) {
            if (versions[c] != terrain.version(c)) {
                versions[c] = terrain.version(c);
                ids[c] = put(ids[c], terrain.shape(c), 0, 0, 0);
            }
        }
        return true;
    }

    private int put(int old, ShapeRefC shape, int x, int y, int z) {
        if (old >= 0) {
            bodies.removeBody(old);
            bodies.destroyBody(old);
        }
        if (shape == null) {
            return -1;
        }
        try (BodyCreationSettings made = new BodyCreationSettings(shape, new RVec3(x, y, z), Quat.sIdentity(), EMotionType.Static, layer)) {
            made.setFriction(friction);
            made.setRestitution(bounce);
            return bodies.createAndAddBody(made, EActivation.DontActivate);
        }
    }

    public void clear() {
        for (int c = 0; c < ids.length; c++) {
            ids[c] = put(ids[c], null, 0, 0, 0);
        }
        near.values().forEach(n -> put(n.id, null, 0, 0, 0));
        near.clear();
        Arrays.fill(versions, -1);
        changes = -1;
    }
}
