package dev.halo3mc.physics.jolt;

import dev.halo3mc.arena.Terrain;
import dev.halo3mc.arena.TerrainBodies;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-{@link ServerLevel} lifecycle owner for {@link HaloJoltWorld} + {@link HaloJoltChunkBridge}.
 *
 * <p>Lazily creates a 60 Hz Jolt physics world the first time a Halo vehicle, 1:1 Scarab, or
 * ragdoll registers in that dimension, advances 3 substeps per 20 Hz Minecraft server tick,
 * prunes stale static chunk cells, and cleanly tears down native Jolt resources on world unload
 * or server stop.</p>
 */
public final class HaloJoltWorlds {
    private static final Logger LOG = LoggerFactory.getLogger("halo3mc.jolt");

    public static final class LevelPhysics {
        public final HaloJoltWorld world;
        public final HaloJoltChunkBridge chunks;
        private int activeDynamicCount = 0;
        private long lastWorldSteppedGameTime = Long.MIN_VALUE;
        /** What of the level is no box: slopes, and Halo's own maps. */
        private TerrainBodies faces;
        private long looked = Long.MIN_VALUE;

        LevelPhysics(HaloJoltWorld world) {
            this.world = world;
            this.chunks = new HaloJoltChunkBridge(this.world);
        }

        /** Has the ground ready around a place. */
        public void around(ServerLevel level, double x, double y, double z) {
            int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
            chunks.ensureRegion(HaloJoltChunkBridge.forLevel(level), level.getGameTime(), bx - 12, by - 6, bz - 12, bx + 12, by + 8, bz + 12);
            Terrain terrain = Terrain.known(level);
            if (terrain == null) return;
            if (faces == null || faces.terrain() != terrain) {
                if (faces != null) faces.clear();
                faces = new TerrainBodies(terrain, world.bodies(), HaloJoltWorld.LAYER_WORLD_STATIC, 0.85f, 0.02f, true);
            }
            boolean news = false;
            if (looked != level.getGameTime()) {
                looked = level.getGameTime();
                news = faces.tick();
            }
            if (faces.near(x - 12, y - 6, z - 12, x + 12, y + 8, z + 12) | news) {
                world.wakeBodiesNear(x - 13, y - 7, z - 13, x + 13, y + 9, z + 13);
            }
        }

        public void registerDynamic() {
            activeDynamicCount++;
        }

        public void unregisterDynamic() {
            activeDynamicCount = Math.max(0, activeDynamicCount - 1);
        }

        /** Step immediately when a synchronous harness drives entities directly without END_SERVER_TICK. */
        public void stepImmediate(long gameTime) {
            world.stepMinecraftTick();
            lastWorldSteppedGameTime = gameTime;
        }

        void tick(ServerLevel level) {
            if (activeDynamicCount <= 0) {
                if (chunks.loadedCellCount() > 0 && (level.getGameTime() % 40L == 0L)) {
                    chunks.pruneStale(level.getGameTime());
                }
                return;
            }
            if (lastWorldSteppedGameTime != level.getGameTime()) {
                world.stepMinecraftTick();
                lastWorldSteppedGameTime = level.getGameTime();
            }
            if (level.getGameTime() % 20L == 0L) {
                chunks.pruneStale(level.getGameTime());
            }
        }

        void close() {
            chunks.clearAll();
            if (faces != null) faces.clear();
            world.close();
        }
    }

    private static final Map<ServerLevel, LevelPhysics> WORLDS = new ConcurrentHashMap<>();
    private static final boolean ALONE = Boolean.getBoolean("halo3mc.vehiclesAlone");
    private static final Map<LevelPhysics, ServerLevel> OWN = new ConcurrentHashMap<>();

    private HaloJoltWorlds() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (WORLDS.isEmpty()) return;
            Set<ServerLevel> live = new HashSet<>();
            for (ServerLevel lvl : server.getAllLevels()) {
                live.add(lvl);
            }
            Iterator<Map.Entry<ServerLevel, LevelPhysics>> it = WORLDS.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<ServerLevel, LevelPhysics> e = it.next();
                if (!live.contains(e.getKey())) {
                    e.getValue().close();
                    it.remove();
                    continue;
                }
                e.getValue().tick(e.getKey());
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            for (LevelPhysics lp : WORLDS.values()) {
                lp.close();
            }
            WORLDS.clear();
            LOG.info("Halo3MC Jolt Physics worlds disposed on server stop.");
        });
    }

    /** Return (or lazily create) the 60 Hz Jolt physics world for {@code level}. */
    public static LevelPhysics getOrCreate(ServerLevel level) {
        return WORLDS.computeIfAbsent(level, ignored -> new LevelPhysics(new HaloJoltWorld()));
    }

    /**
     * The world a vehicle lives in. Game tests tick vehicles by hand, dozens of arenas at a time,
     * and every hand tick steps the world; there each vehicle gets one of its own.
     */
    public static LevelPhysics forVehicle(ServerLevel level) {
        if (!ALONE) {
            return getOrCreate(level);
        }
        LevelPhysics own = new LevelPhysics(HaloJoltWorld.small());
        OWN.put(own, level);
        return own;
    }

    /** Gives back what {@link #forVehicle} handed out. */
    public static void release(LevelPhysics physics) {
        if (ALONE) {
            OWN.remove(physics);
            physics.close();
        } else {
            physics.unregisterDynamic();
        }
    }

    /** Every block write on the server lands here, so physics terrain never goes stale. */
    public static void onBlockChanged(ServerLevel level, net.minecraft.core.BlockPos pos) {
        LevelPhysics physics = WORLDS.get(level);
        if (physics != null) physics.chunks.invalidateBlock(pos.getX(), pos.getY(), pos.getZ());
        if (ALONE) {
            OWN.forEach((own, where) -> {
                if (where == level) own.chunks.invalidateBlock(pos.getX(), pos.getY(), pos.getZ());
            });
        }
    }
}
