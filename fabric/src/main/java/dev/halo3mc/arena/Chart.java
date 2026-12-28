package dev.halo3mc.arena;

import io.netty.buffer.ByteBuf;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/** A wide piece of land as a map on paper has it: how high it is and what grows there, without any of it having been made. */
public final class Chart {
    public static final int SIZE = 96;
    /** What a place can be. */
    public static final int WATER = 0, GRASS = 1, WOODS = 2, SAND = 3, SNOW = 4, ROCK = 5, RED = 6, JUNGLE = 7;

    public final int x, z, reach, sea;
    private final short[] high = new short[SIZE * SIZE];
    private final byte[] kind = new byte[SIZE * SIZE];

    private Chart(int x, int z, int reach, int sea) {
        this.x = x;
        this.z = z;
        this.reach = reach;
        this.sea = sea;
    }

    /** Takes a second or two, and may be done on any thread. */
    static Chart of(ServerLevel level, BiomeSource source, RandomState state, int x, int z, int reach) {
        Chart c = new Chart(x, z, reach, level.getSeaLevel());
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        IntStream.range(0, SIZE).parallel().forEach(i -> {
            NoiseBiomeResolver biomes = source.createCachingResolver(state); // it remembers where it was asked last, so everybody has his own
            for (int k = 0; k < SIZE; k++) {
                int px = Mth.floor(c.along(x, i)), pz = Mth.floor(c.along(z, k)), at = i * SIZE + k;
                c.high[at] = (short) generator.getFirstFreeHeight(px, pz, Heightmap.Types.OCEAN_FLOOR_WG, level, state);
                c.kind[at] = (byte) (c.high[at] < c.sea ? WATER : kind(biomes.getNoiseBiome(px >> 2, Math.max(c.high[at], c.sea) >> 2, pz >> 2), c.high[at]));
            }
        });
        return c;
    }

    private static int kind(Holder<Biome> b, int high) {
        String name = b.unwrapKey().map(k -> k.identifier().getPath()).orElse("");
        return name.contains("snow") || name.contains("frozen") || name.contains("ice") || name.equals("grove") || high > 150 ? SNOW
                : b.is(BiomeTags.IS_BADLANDS) ? RED : name.contains("desert") || name.contains("beach") || name.contains("savanna") ? SAND
                : b.is(BiomeTags.IS_JUNGLE) || name.contains("swamp") ? JUNGLE : name.contains("forest") || b.is(BiomeTags.IS_TAIGA) || name.contains("cherry") ? WOODS
                : name.contains("windswept") || name.contains("peaks") || name.contains("stony") ? ROCK : GRASS;
    }

    private double along(int middle, int i) {
        return middle + ((i + 0.5) / SIZE * 2.0 - 1.0) * reach;
    }

    private static int cell(double at, int middle, int reach) {
        return Math.clamp(Mth.floor(((at - middle) / reach + 1.0) * 0.5 * SIZE), 0, SIZE - 1);
    }

    public int high(double px, double pz) {
        return high[cell(px, x, reach) * SIZE + cell(pz, z, reach)];
    }

    public int kind(double px, double pz) {
        return kind[cell(px, x, reach) * SIZE + cell(pz, z, reach)];
    }

    /** The same for one of its cells. */
    public int highOf(int i, int k) {
        return high[i * SIZE + k];
    }

    public int kindOf(int i, int k) {
        return kind[i * SIZE + k];
    }

    /** How uneven it is there, in blocks from one of its cells to the next. */
    public double slope(double px, double pz) {
        int i = Math.clamp(cell(px, x, reach), 1, SIZE - 2), k = Math.clamp(cell(pz, z, reach), 1, SIZE - 2), most = 0;
        for (int n = 0; n < 9; n++) {
            most = Math.max(most, Math.abs(highOf(i + n % 3 - 1, k + n / 3 - 1) - highOf(i, k)));
        }
        return most;
    }

    /** Whether it is dry there and all about. */
    public boolean dry(double px, double pz) {
        int i = Math.clamp(cell(px, x, reach), 1, SIZE - 2), k = Math.clamp(cell(pz, z, reach), 1, SIZE - 2);
        for (int n = 0; n < 9; n++) {
            if (kindOf(i + n % 3 - 1, k + n / 3 - 1) == WATER) {
                return false;
            }
        }
        return true;
    }

    /** Somewhere dry and not too steep. @param share how much of it to look at, across */
    BlockPos somewhere(java.util.Random random, double share) {
        BlockPos any = new BlockPos(x, high(x, z), z);
        for (int i = 0; i < 80; i++) {
            double a = random.nextDouble() * Math.PI * 2.0, far = Math.sqrt(random.nextDouble()) * reach * share, px = x + Math.cos(a) * far, pz = z + Math.sin(a) * far;
            if (dry(px, pz) && slope(px, pz) < 8.0 + i * 0.3) {
                return BlockPos.containing(px, high(px, pz), pz);
            }
        }
        return any;
    }

    public void write(ByteBuf b) {
        b.writeInt(x).writeInt(z).writeInt(reach).writeInt(sea);
        for (int i = 0; i < high.length; i++) {
            b.writeShort(high[i]);
            b.writeByte(kind[i]);
        }
    }

    public static Chart read(ByteBuf b) {
        Chart c = new Chart(b.readInt(), b.readInt(), b.readInt(), b.readInt());
        for (int i = 0; i < c.high.length; i++) {
            c.high[i] = b.readShort();
            c.kind[i] = b.readByte();
        }
        return c;
    }
}
