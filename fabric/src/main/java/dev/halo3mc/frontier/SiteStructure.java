package dev.halo3mc.frontier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloSettings;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

/**
 * Lets the world grow with camps, wrecks and gun positions in it, the way it grows villages: only where land is new, and
 * only where the ground is even enough and dry. The ground is made level for them; what stands there comes when somebody
 * gets near ({@link Frontier}).
 */
public final class SiteStructure extends Structure {
    public static final MapCodec<SiteStructure> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(settingsCodec(i),
            Codec.STRING.fieldOf("site").forGetter(s -> s.kind.id())).apply(i, (settings, id) -> new SiteStructure(settings, Kind.of(id))));
    static StructureType<SiteStructure> type;
    static StructurePieceType piece;

    public final Kind kind;

    private SiteStructure(StructureSettings settings, Kind kind) {
        super(settings);
        this.kind = kind;
    }

    public static void register() {
        type = Registry.register(BuiltInRegistries.STRUCTURE_TYPE, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "site"), () -> CODEC);
        piece = Registry.register(BuiltInRegistries.STRUCTURE_PIECE, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "site"),
                (StructurePieceType) (context, tag) -> new SitePiece(tag));
    }

    @Override
    public StructureType<?> type() {
        return type;
    }

    /** Blocks between two spots that are looked at, and how many steps of that around the middle. Farther out the game would forget what stands there. */
    private static final int STEP = SitePiece.HALF / 2, STEPS = 8;
    /** So little difference in height that there is no need to look for something better. */
    private static final int LEVEL = 4;
    /** Blocks a village keeps to itself. */
    private static final int VILLAGE = 100;

    /** Looks around for the evenest dry ground there is; one spot alone is wet or steep more often than not. */
    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext c) {
        if (!HaloSettings.sites() || Math.abs(c.chunkPos().x()) < 8 && Math.abs(c.chunkPos().z()) < 8) {
            return Optional.empty();
        }
        int turn = c.random().nextInt(4), first = c.random().nextInt(8);
        String camp = kind.camp(c.random());
        // Each kind is asked about the same spot in turn, until one takes it.
        var previous = LAST.get();
        Ground ground = previous == null ? null : previous.get();
        if (ground == null || ground.state != c.randomState() || !ground.chunk.equals(c.chunkPos())) {
            ground = new Ground(c);
            LAST.set(new WeakReference<>(ground));
        }
        List<ChunkPos> villages = villages(c);
        BlockPos best = null;
        int rough = kind.slope + 1;
        // From the middle outwards in squares, each begun at another corner.
        for (int ring = 0; ring <= STEPS - 2 && rough > LEVEL; ring += 2) {
            int around = Math.max(1, ring * 4);
            for (int i = 0; i < around && rough > LEVEL; i++) {
                int at = (i + first * ring / 2) % around * 2, side = at / Math.max(1, ring * 2), along = at % Math.max(1, ring * 2) - ring;
                int gx = side == 0 ? along : side == 1 ? ring : side == 2 ? -along : -ring;
                int gz = side == 0 ? -ring : side == 1 ? along : side == 2 ? ring : -along;
                int uneven = ground.uneven(gx, gz, rough);
                if (uneven >= rough) {
                    continue;
                }
                BlockPos middle = ground.middle(gx, gz);
                if (villages.stream().anyMatch(v -> Math.hypot(v.getMiddleBlockX() - middle.getX(), v.getMiddleBlockZ() - middle.getZ()) < VILLAGE)
                        || !c.isValidBiome(new GenerationStub(middle, b -> { }))) {
                    continue;
                }
                best = middle;
                rough = uneven;
            }
        }
        if (best == null) {
            return Optional.empty();
        }
        LAST.remove();
        BlockPos middle = best;
        return Optional.of(new GenerationStub(middle, b -> b.addPiece(new SitePiece(kind, camp, turn, middle))));
    }

    private static final ThreadLocal<WeakReference<Ground>> LAST = new ThreadLocal<>();

    /** How high the ground is around there, each spot looked at once. */
    private static final class Ground {
        private static final int WET = Integer.MIN_VALUE, WIDE = STEPS * 2 + 1;
        final ChunkPos chunk;
        final RandomState state;
        private final ChunkGenerator from;
        private final LevelHeightAccessor all;
        private final int[] high = new int[WIDE * WIDE];
        private final int[] sample = new int[25];
        private final boolean[] known = new boolean[WIDE * WIDE];

        Ground(GenerationContext c) {
            chunk = c.chunkPos();
            state = c.randomState();
            from = c.chunkGenerator();
            all = c.heightAccessor();
        }

        private int at(int gx, int gz) {
            int i = (gz + STEPS) * WIDE + gx + STEPS;
            if (!known[i]) {
                known[i] = true;
                int top = from.getFirstOccupiedHeight(chunk.getMiddleBlockX() + gx * STEP, chunk.getMiddleBlockZ() + gz * STEP, Heightmap.Types.WORLD_SURFACE_WG, all, state);
                high[i] = top < from.getSeaLevel() ? WET : top;
            }
            return high[i];
        }

        /** A spot drops its highest and lowest points. The remaining spread can only grow. */
        int uneven(int gx, int gz, int most) {
            int low = Integer.MAX_VALUE, secondLow = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE, secondHigh = Integer.MIN_VALUE;
            int n = 0;
            for (int i : ORDER) {
                int h = at(gx + i % 5 - 2, gz + i / 5 - 2);
                if (h == WET) {
                    return most;
                }
                sample[n++] = h;
                secondLow = Math.min(secondLow, Math.max(low, h));
                secondHigh = Math.max(secondHigh, Math.min(high, h));
                low = Math.min(low, h);
                high = Math.max(high, h);
                // Preserve the original five-point steepness check for existing seeds.
                if ((n == 5 && high - low > most * 2) || (n >= 4 && secondHigh - secondLow >= most)) {
                    return most;
                }
            }
            return secondHigh - secondLow;
        }

        /** Only candidates that beat the current slope need the median of the last sample. */
        BlockPos middle(int gx, int gz) {
            Arrays.sort(sample);
            return new BlockPos(chunk.getMiddleBlockX() + gx * STEP, sample[12] + 1, chunk.getMiddleBlockZ() + gz * STEP);
        }

        /** The middle and the corners first: they tell most about it. */
        private static final int[] ORDER = {12, 0, 4, 20, 24, 2, 10, 14, 22, 1, 3, 5, 6, 7, 8, 9, 11, 13, 15, 16, 17, 18, 19, 21, 23};
    }

    /** Where villages may stand around there. */
    private static List<ChunkPos> villages(GenerationContext c) {
        var set = c.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).get(BuiltinStructureSets.VILLAGES);
        if (set.isEmpty() || !(set.get().value().placement() instanceof RandomSpreadStructurePlacement p)) {
            return List.of();
        }
        List<ChunkPos> out = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            out.add(p.getPotentialStructureChunk(c.seed(), c.chunkPos().x() + (i % 3 - 1) * p.spacing(), c.chunkPos().z() + (i / 3 - 1) * p.spacing()));
        }
        return out;
    }
}
