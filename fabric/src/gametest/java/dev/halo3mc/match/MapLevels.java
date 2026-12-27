package dev.halo3mc.match;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.MapGenerator;
import dev.halo3mc.arena.Wilds;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.LevelStorageSource;

/** Halo's maps for a test server, which starts without the dimensions a real world has. */
public final class MapLevels {
    private MapLevels() {
    }

    /** Null when the converted files are not there. */
    @SuppressWarnings("unchecked")
    public static ServerLevel get(MinecraftServer server, String map) {
        boolean wild = Wilds.made(map), own = dev.halo3mc.arena.Build.is(map);
        if (wild && dev.halo3mc.arena.MapThings.get("guardian") == null) {
            return null;
        }
        try {
            ResourceKey<Level> key = own ? Wilds.FIELDS : wild ? Wilds.KEY : Arenas.key(map);
            if (server.getLevel(key) == null) {
                Field storage = MinecraftServer.class.getDeclaredField("storageSource");
                Field work = MinecraftServer.class.getDeclaredField("executor");
                Field levels = MinecraftServer.class.getDeclaredField("levels");
                storage.setAccessible(true);
                work.setAccessible(true);
                levels.setAccessible(true);
                var access = server.registryAccess();
                var type = access.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE,
                        Identifier.fromNamespaceAndPath("halo3mc", Arenas.LEVELS.containsKey(map) ? "level" : "map")));
                var biome = access.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID);
                if (wild) {
                    type = access.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD);
                }
                ChunkGenerator generator = own ? new dev.halo3mc.arena.BuildGenerator(biome) : !wild ? new MapGenerator(map, biome) : new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(
                        access.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD)),
                        access.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD));
                ServerLevel level = new ServerLevel(server, (Executor) work.get(server), (LevelStorageSource.LevelStorageAccess) storage.get(server),
                        new DerivedLevelData(server.getWorldData(), server.getWorldData().overworldData()), key,
                        new LevelStem(type, generator), false, 0L, List.of(), false);
                ((Map<ResourceKey<Level>, ServerLevel>) levels.get(server)).put(key, level);
            }
            return wild ? server.getLevel(key) : Arenas.level(server, map);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
