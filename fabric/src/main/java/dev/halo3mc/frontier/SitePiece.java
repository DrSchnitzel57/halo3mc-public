package dev.halo3mc.frontier;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/** The ground of one of them: cleared of trees, trodden down, or torn up where something fell. */
public final class SitePiece extends StructurePiece {
    /** Blocks from the middle that are made level. */
    static final int HALF = 20;

    public final Kind kind;
    public final String camp;
    public final int turn;
    public final BlockPos middle;

    SitePiece(Kind kind, String camp, int turn, BlockPos middle) {
        super(SiteStructure.piece, 0, new BoundingBox(middle.getX() - HALF, middle.getY(), middle.getZ() - HALF, middle.getX() + HALF, middle.getY() + 14,
                middle.getZ() + HALF));
        this.kind = kind;
        this.camp = camp;
        this.turn = turn;
        this.middle = middle;
    }

    SitePiece(CompoundTag tag) {
        super(SiteStructure.piece, tag);
        Kind k = Kind.of(tag.getStringOr("site", ""));
        kind = k == null ? Kind.DROP : k;
        camp = tag.getStringOr("camp", kind.camps.getFirst());
        turn = tag.getIntOr("turn", 0);
        middle = new BlockPos(tag.getIntOr("mx", 0), tag.getIntOr("my", 64), tag.getIntOr("mz", 0));
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putString("site", kind.id());
        tag.putString("camp", camp);
        tag.putInt("turn", turn);
        tag.putInt("mx", middle.getX());
        tag.putInt("my", middle.getY());
        tag.putInt("mz", middle.getZ());
    }

    /** Smooth hills between 0 and 1, a dozen blocks wide. */
    static float noise(int seed, float x, float z) {
        int ix = Mth.floor(x), iz = Mth.floor(z);
        float fx = x - ix, fz = z - iz;
        fx = fx * fx * (3.0f - 2.0f * fx);
        fz = fz * fz * (3.0f - 2.0f * fz);
        return Mth.lerp(fz, Mth.lerp(fx, dot(seed, ix, iz), dot(seed, ix + 1, iz)), Mth.lerp(fx, dot(seed, ix, iz + 1), dot(seed, ix + 1, iz + 1)));
    }

    private static float dot(int seed, int x, int z) {
        int h = seed + x * 374761393 + z * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xffff) / 65535.0f;
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator generator, RandomSource random, BoundingBox inside, ChunkPos chunk,
                            BlockPos start) {
        if (kind == Kind.NEST) {
            return; // the Flood settles there when it is its time: Nests.settle
        }
        int seed = middle.getX() * 31 + middle.getZ() * 17;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = Math.max(inside.minX(), boundingBox.minX()); x <= Math.min(inside.maxX(), boundingBox.maxX()); x++) {
            for (int z = Math.max(inside.minZ(), boundingBox.minZ()); z <= Math.min(inside.maxZ(), boundingBox.maxZ()); z++) {
                float wild = noise(seed, x / 5.0f, z / 5.0f) * 0.65f + noise(seed + 7, x / 2.0f, z / 2.0f) * 0.35f;
                float far = (float) Math.sqrt(middle.distToLowCornerSqr(x, middle.getY(), z)) / HALF;
                if (far > 0.8f + wild * 0.3f) {
                    continue;
                }
                int y = clear(level, at, x, z);
                if (y <= level.getMinY()) {
                    continue;
                }
                at.set(x, y, z);
                BlockState floor = level.getBlockState(at);
                float hole = kind == Kind.DROP ? 0.0f : 0.42f - far + (wild - 0.5f) * 0.35f;
                if (kind.fell() && hole > 0.0f && level.getBlockState(at.below()).is(BlockTags.SUBSTRATE_OVERWORLD)) {
                    level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS); // it has dug itself in
                    at.move(0, -1, 0);
                    floor = level.getBlockState(at);
                }
                BlockState now = kind.fell() ? torn(floor, far, wild, noise(seed + 19, x / 2.6f, z / 2.6f), random) : trodden(floor, far, wild, noise(seed + 13, x / 3.4f, z / 3.4f), random);
                if (now != floor) {
                    level.setBlock(at, now, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /** Ground that many have been walking about on, for a place that is made while somebody plays. */
    public static void treads(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 middle, int reach) {
        int mx = Mth.floor(middle.x), mz = Mth.floor(middle.z), seed = mx * 31 + mz * 17;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = mx - reach; x <= mx + reach; x++) {
            for (int z = mz - reach; z <= mz + reach; z++) {
                float wild = noise(seed, x / 7.0f, z / 7.0f) * 0.65f + noise(seed + 7, x / 2.5f, z / 2.5f) * 0.35f, far = (float) Math.hypot(x - mx, z - mz) / reach;
                if (far > 0.85f + wild * 0.2f) {
                    continue;
                }
                at.set(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
                BlockState floor = level.getBlockState(at), now = trodden(floor, 0.15f + far * 0.6f, wild, noise(seed + 13, x / 4.5f, z / 4.5f), level.getRandom());
                if (now != floor) {
                    level.setBlock(at, now, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /** Takes away what grew there. @return how high the ground is */
    private static int clear(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, y = top;
        while (y > level.getMinY() && grown(level.getBlockState(at.set(x, y, z)))) {
            y--;
        }
        if (!level.getBlockState(at).getFluidState().isEmpty()) {
            return level.getMinY();
        }
        for (int up = y + 1; up <= top; up++) {
            level.setBlock(at.set(x, up, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        return y;
    }

    /** Whether it is air, or grew there. */
    public static boolean grown(BlockState s) {
        return s.getFluidState().isEmpty() && (s.isAir() || s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.canBeReplaced() || s.is(BlockTags.REPLACEABLE_BY_TREES)
                || s.is(BlockTags.FLOWERS) || s.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty() || s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.MUSHROOM_STEM)
                || s.is(Blocks.BEE_NEST) || s.is(Blocks.CACTUS) || s.is(Blocks.BAMBOO) || s.is(Blocks.MOSS_CARPET) || s.is(Blocks.PUMPKIN) || s.is(Blocks.MELON));
    }

    private static BlockState trodden(BlockState floor, float far, float wild, float patch, RandomSource random) {
        if (!floor.is(Blocks.GRASS_BLOCK) && !floor.is(Blocks.DIRT) && !floor.is(Blocks.PODZOL)) {
            return floor;
        }
        float worn = 1.15f - far + (wild - 0.5f) * 1.1f;
        if (worn < 0.55f) {
            return floor;
        }
        // Paths where people walk, mud where machines stand; in patches, not block by block.
        patch += (random.nextFloat() - 0.5f) * 0.12f;
        return (worn > 0.95f && patch > 0.66f ? Blocks.GRAVEL : patch < 0.5f ? Blocks.COARSE_DIRT : Blocks.DIRT_PATH).defaultBlockState();
    }

    private static BlockState torn(BlockState floor, float far, float wild, float patch, RandomSource random) {
        if (!floor.is(BlockTags.SUBSTRATE_OVERWORLD) && !floor.is(BlockTags.SAND)) {
            return floor;
        }
        float burnt = 1.0f - far * 1.25f + (wild - 0.5f) * 1.3f;
        if (burnt < 0.3f) {
            return floor;
        }
        patch += (random.nextFloat() - 0.5f) * 0.14f;
        return burnt > 0.7f && patch < 0.42f ? Blocks.BLACKSTONE.defaultBlockState() : burnt > 0.55f && patch > 0.62f ? Blocks.GRAVEL.defaultBlockState()
                : Blocks.COARSE_DIRT.defaultBlockState();
    }
}
