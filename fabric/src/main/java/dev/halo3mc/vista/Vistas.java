package dev.halo3mc.vista;

import dev.halo3mc.Halo3Mod;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * The lay of the land miles beyond the chunks anybody has, for the horizon. It is asked of the world's own recipe, a few points at a time and without
 * making any chunk, so that what stands on the horizon is what one finds on getting there.
 */
public final class Vistas {
    /** A plot is so many fields a side. Plots of the finest sort have the smallest fields, each next sort's are twice as wide. */
    public static final int FIELDS = 32, POINTS = FIELDS + 1, FINEST = 8, SORTS = 4;
    /** Set in {@link Plot#kinds} where there is water. */
    public static final int WET = 1 << 30;
    /** How many plots are kept, and how many somebody may wait for at a time. */
    private static final int KEPT = 3000, WAITING = 12;

    private static ExecutorService worker;
    private static final Map<String, Plot> STORE = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Plot> eldest) {
            return size() > KEPT;
        }
    };
    private static final Map<UUID, Integer> WAITS = new HashMap<>();

    private Vistas() {
    }

    /** Somebody wants to know how the land lies there. */
    public record Ask(int sort, int x, int z) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "vista_ask"));
        public static final StreamCodec<FriendlyByteBuf, Ask> CODEC = StreamCodec.of((b, a) -> b.writeByte(a.sort).writeVarInt(a.x).writeVarInt(a.z),
                b -> new Ask(b.readByte(), b.readVarInt(), b.readVarInt()));

        @Override
        public Type<Ask> type() {
            return TYPE;
        }
    }

    /**
     * How it lies. All is empty where there is no such land, in a world that is flat or a level of Halo's.
     *
     * @param highs the top of it at each point, row by row towards the south
     * @param kinds which of {@link #biomes} it is there, with {@link #WET}
     * @param biomes their numbers in the registry
     */
    public record Plot(int sort, int x, int z, short[] highs, byte[] kinds, int[] biomes, int sea) implements CustomPacketPayload {
        public static final Type<Plot> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "vista_plot"));
        public static final StreamCodec<FriendlyByteBuf, Plot> CODEC = StreamCodec.of((b, p) -> {
            b.writeByte(p.sort).writeVarInt(p.x).writeVarInt(p.z).writeVarInt(p.sea).writeVarInt(p.highs.length);
            for (short h : p.highs) {
                b.writeShort(h);
            }
            b.writeByteArray(p.kinds);
            b.writeVarIntArray(p.biomes);
        }, b -> {
            int sort = b.readByte(), x = b.readVarInt(), z = b.readVarInt(), sea = b.readVarInt();
            short[] highs = new short[Math.min(b.readVarInt(), POINTS * POINTS)];
            for (int i = 0; i < highs.length; i++) {
                highs[i] = b.readShort();
            }
            return new Plot(sort, x, z, highs, b.readByteArray(POINTS * POINTS), b.readVarIntArray(256), sea);
        });

        @Override
        public Type<Plot> type() {
            return TYPE;
        }
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Ask.TYPE, Ask.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Plot.TYPE, Plot.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Ask.TYPE, (ask, context) -> answer(context.player(), ask));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (worker != null) {
                worker.shutdownNow();
                worker = null;
            }
            STORE.clear();
            WAITS.clear();
        });
    }

    /** Blocks a side of a plot. */
    public static int wide(int sort) {
        return FIELDS * FINEST << sort;
    }

    private static boolean has(ServerLevel level) {
        return level.dimension() == Level.OVERWORLD && level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator;
    }

    private static void answer(ServerPlayer who, Ask ask) {
        ServerLevel level = who.level();
        if (ask.sort < 0 || ask.sort >= SORTS || !has(level)) {
            ServerPlayNetworking.send(who, new Plot(ask.sort, ask.x, ask.z, new short[0], new byte[0], new int[0], 0));
            return;
        }
        String key = ask.sort + " " + ask.x + " " + ask.z;
        Plot known = STORE.get(key);
        if (known != null) {
            ServerPlayNetworking.send(who, known);
            return;
        }
        UUID id = who.getUUID();
        if (WAITS.merge(id, 1, Integer::sum) > WAITING) {
            WAITS.merge(id, -1, Integer::sum);
            return;
        }
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "halo3mc horizon");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
        }
        MinecraftServer server = level.getServer();
        worker.execute(() -> {
            Plot made = null;
            try {
                made = make(level, ask);
            } catch (RuntimeException e) {
                if (!server.isRunning()) {
                    return;
                }
                Halo3Mod.LOGGER.warn("Could not look at the land far off: {}", e.toString());
            }
            Plot done = made;
            server.execute(() -> {
                WAITS.merge(id, -1, Integer::sum);
                if (done == null) {
                    return;
                }
                STORE.put(key, done);
                ServerPlayer there = server.getPlayerList().getPlayer(id);
                if (there != null && there.level() == level) {
                    ServerPlayNetworking.send(there, done);
                }
            });
        });
    }

    private static Plot make(ServerLevel level, Ask ask) {
        var generator = level.getChunkSource().getGenerator();
        RandomState random = level.getChunkSource().randomState();
        NoiseBiomeResolver nature = generator.getBiomeSource().createCachingResolver(random);
        var registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
        int step = FINEST << ask.sort, x0 = ask.x * wide(ask.sort), z0 = ask.z * wide(ask.sort), sea = generator.getSeaLevel();
        short[] highs = new short[POINTS * POINTS];
        byte[] kinds = new byte[highs.length];
        Int2IntOpenHashMap numbers = new Int2IntOpenHashMap();
        IntArrayList biomes = new IntArrayList();
        boolean busy = Runtime.getRuntime().availableProcessors() <= 4;
        for (int j = 0, i = 0; j < POINTS; j++) {
            long from = System.nanoTime();
            for (int k = 0; k < POINTS; k++, i++) {
                int x = x0 + k * step, z = z0 + j * step;
                int high = generator.getFirstFreeHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random);
                Holder<Biome> biome = nature.getNoiseBiome(x >> 2, high >> 2, z >> 2);
                boolean wet = high <= sea && generator.getFirstFreeHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random) < high;
                int id = registry.getId(biome.value()) | (wet ? WET : 0);
                int number = numbers.getOrDefault(id, -1);
                if (number < 0) {
                    number = Math.min(biomes.size(), 255);
                    numbers.put(id, number);
                    biomes.add(id);
                }
                highs[i] = (short) high;
                kinds[i] = (byte) number;
            }
            if (Thread.interrupted()) {
                throw new IllegalStateException("the world is closing");
            }
            if (busy) {
                // There are few cores, and the game needs them more.
                java.util.concurrent.locks.LockSupport.parkNanos((System.nanoTime() - from) * 2);
            }
        }
        return new Plot(ask.sort, ask.x, ask.z, highs, kinds, biomes.toIntArray(), sea);
    }
}
