package dev.halo3mc.arena;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/** Lays out one of Halo's maps, block by block. */
public final class MapGenerator extends ChunkGenerator {
    public static final MapCodec<MapGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("map").forGetter(g -> g.map), Biome.CODEC.fieldOf("biome").forGetter(g -> g.biome)).apply(i, MapGenerator::new));

    public final String map;
    private final Holder<Biome> biome;

    public MapGenerator(String map, Holder<Biome> biome) {
        super(new FixedBiomeSource(biome));
        this.map = map;
        this.biome = biome;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender, RandomState random, StructureManager structures,
                                                       WorldGenRegion region, Set<Holder<Biome>> around) {
        MapGround ground = MapGround.get(map);
        if (ground == null) {
            return CompletableFuture.completedFuture(chunk);
        }
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap top = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        MapGround.Column column = ground.blocks(chunk.getPos().x(), chunk.getPos().z());
        for (int i = 0; column != null && i < chunk.getSectionsCount(); i++) {
            int bottom = chunk.getSectionYFromSectionIndex(i) << 4;
            if (column.empty(bottom >> 4)) {
                continue;
            }
            for (int k = 0; k < 4096; k++) {
                int x = k & 15, y = bottom + (k >> 8), z = k >> 4 & 15;
                BlockState state = column.block(x, y, z);
                if (state != null) {
                    chunk.setBlockState(at.set(x0 + x, y, z0 + z), state);
                    floor.update(x, y, z, state);
                    top.update(x, y, z, state);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    // ------------------------------------------------------------------ nothing else belongs here

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
    }

    @Override
    public CompletableFuture<ChunkAccess> createStructures(HolderGetter.Provider registries, ChunkGeneratorStructureState state, StructureManager structures, ChunkAccess chunk,
                                 StructureTemplateManager templates, ResourceKey<Level> level) {
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
    }

    @Override
    public int getGenDepth() {
        return Arenas.LEVELS.containsKey(map) ? 608 : 384;
    }

    @Override
    public int getSeaLevel() {
        return 0;
    }

    @Override
    public int getMinY() {
        return 0;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        NoiseColumn column = new NoiseColumn(level.getMinY(), level.getHeight());
        MapGround ground = MapGround.get(map);
        if (ground != null) {
            for (int i = 0; i < level.getHeight(); i++) {
                int y = level.getMinY() + i;
                BlockState state = ground.block(x, y, z);
                if (state != null && !state.isAir()) {
                    column.setSolid(y);
                }
            }
        }
        return column;
    }

    @Override
    public void addDebugScreenInfo(BiConsumer<String, String> lines, RandomState random, BlockPos pos, SamplerContext context) {
    }
}
