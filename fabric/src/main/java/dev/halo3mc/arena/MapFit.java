package dev.halo3mc.arena;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.halo3mc.Halo3Mod;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.stream.LongStream;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Which chunks of a map lie as the converter laid it out last. A world keeps the blocks of a map from when it was first
 * visited; when the files have been made anew since, they are laid out again as each chunk comes, all but what somebody
 * has changed there himself.
 */
final class MapFit extends SavedData {
    private static final Codec<MapFit> CODEC = RecordCodecBuilder.create(i -> i.group(Codec.LONG.fieldOf("sign").forGetter(f -> f.sign),
            Codec.LONG_STREAM.fieldOf("chunks").forGetter(f -> LongStream.of(f.chunks.toLongArray()))).apply(i, MapFit::new));
    static final SavedDataType<MapFit> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "map_fit"), () -> new MapFit(0L, LongStream.empty()), CODEC, null);

    private long sign;
    private final LongOpenHashSet chunks;

    private MapFit(long sign, LongStream chunks) {
        this.sign = sign;
        this.chunks = new LongOpenHashSet(chunks.toArray());
    }

    /** @return how many blocks had to be laid anew */
    static int chunk(ServerLevel level, MapGround map, LevelChunk chunk, boolean fresh) {
        MapFit fit = level.getDataStorage().computeIfAbsent(TYPE);
        if (fit.sign != map.sign) {
            fit.sign = map.sign;
            fit.chunks.clear();
        }
        if (!fit.chunks.add(chunk.getPos().pack())) {
            return 0;
        }
        fit.setDirty();
        return fresh ? 0 : lay(level, map, chunk);
    }

    static int lay(ServerLevel level, MapGround map, LevelChunk chunk) {
        LongOpenHashSet touched = level.getDataStorage().computeIfAbsent(MapChanges.TYPE).touched;
        MapGround.Column column = map.blocks(chunk.getPos().x(), chunk.getPos().z());
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ(), done = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < chunk.getSectionsCount(); i++) {
            int bottom = chunk.getSectionYFromSectionIndex(i) << 4;
            boolean none = column == null || column.empty(bottom >> 4);
            if (none && chunk.getSection(i).hasOnlyAir()) {
                continue;
            }
            for (int k = 0; k < 4096; k++) {
                int x = k & 15, y = bottom + (k >> 8), z = k >> 4 & 15;
                BlockState own = none ? null : column.block(x, y, z);
                own = own == null ? Blocks.AIR.defaultBlockState() : own;
                if (chunk.getSection(i).getBlockState(x, y & 15, z) != own && !touched.contains(at.set(x0 + x, y, z0 + z).asLong())) {
                    chunk.setBlockState(at, own, Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
                    done++;
                }
            }
        }
        return done;
    }
}
