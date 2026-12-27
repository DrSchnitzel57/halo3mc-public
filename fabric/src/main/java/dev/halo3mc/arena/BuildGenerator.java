package dev.halo3mc.arena;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/** An empty world into which maps somebody built are set for a match, each where none has been before. */
public final class BuildGenerator extends ChunkGenerator {
    public static final MapCodec<BuildGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(Biome.CODEC.fieldOf("biome").forGetter(g -> g.biome)).apply(i, BuildGenerator::new));

    /** One that has been set down. */
    record Placed(Build build, BlockPos at, Holder<Biome> biome) {
        private boolean near(ChunkAccess chunk) {
            int half = build.wide / 2 + 16;
            return Math.abs(chunk.getPos().getMiddleBlockX() - at.getX()) < half && Math.abs(chunk.getPos().getMiddleBlockZ() - at.getZ()) < half;
        }
    }

    /** The last one is what the next chunks are made of. */
    static volatile Placed now;

    private final Holder<Biome> biome;

    public BuildGenerator(Holder<Biome> biome) {
        super(new FixedBiomeSource(biome));
        this.biome = biome;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    private static Placed of(ChunkAccess chunk) {
        Placed p = now;
        return p != null && p.near(chunk) ? p : null;
    }

    @Override
    protected BiomeResolver decorateBiomeResolver(Blender blender, ChunkAccess chunk, BiomeResolver usual) {
        Placed p = of(chunk);
        return p == null ? usual : (x, y, z) -> p.biome;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender, RandomState random, StructureManager structures, BiomeManager biomes, WorldGenRegion region,
                                                       Set<Holder<Biome>> around) {
        Placed p = of(chunk);
        if (p == null) {
            return CompletableFuture.completedFuture(chunk);
        }
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap top = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ(), low = p.at.getY() - p.build.middle;
        for (int y = Math.max(low, chunk.getMinY()); y < Math.min(low + p.build.tall, chunk.getMaxY() + 1); y++) {
            for (int k = 0; k < 256; k++) {
                int x = k & 15, z = k >> 4;
                BlockState state = p.build.block(x0 + x - p.at.getX(), y - p.at.getY(), z0 + z - p.at.getZ());
                if (state != null && !state.isAir()) {
                    chunk.setBlockState(at.set(x0 + x, y, z0 + z), state);
                    floor.update(x, y, z, state);
                    top.update(x, y, z, state);
                }
            }
        }
        p.build.kept.forEach((where, tag) -> {
            BlockPos there = where.offset(p.at);
            if (there.getX() >> 4 == chunk.getPos().x() && there.getZ() >> 4 == chunk.getPos().z()) {
                CompoundTag own = tag.copy();
                own.putInt("x", there.getX());
                own.putInt("y", there.getY());
                own.putInt("z", there.getZ());
                chunk.setBlockEntityNbt(own);
            }
        });
        return CompletableFuture.completedFuture(chunk);
    }

    // ------------------------------------------------------------------ nothing else belongs here

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
    }

    @Override
    public void createStructures(RegistryAccess registries, ChunkGeneratorStructureState state, StructureManager structures, ChunkAccess chunk, StructureTemplateManager templates,
                                 ResourceKey<Level> level) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
    }

    @Override
    public int getGenDepth() {
        return 384;
    }

    @Override
    public int getSeaLevel() {
        return -64;
    }

    @Override
    public int getMinY() {
        return -64;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return level.getMinY();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        BlockState[] column = new BlockState[level.getHeight()];
        java.util.Arrays.fill(column, Blocks.AIR.defaultBlockState());
        return new NoiseColumn(level.getMinY(), column);
    }

    @Override
    public void addDebugScreenInfo(List<String> lines, RandomState random, BlockPos pos, SamplerContext context) {
    }
}
