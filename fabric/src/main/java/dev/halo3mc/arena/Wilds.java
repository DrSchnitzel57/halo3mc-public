package dev.halo3mc.arena;

import dev.halo3mc.Halo3Mod;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Land for matches: a piece of a level that is as large as any world and that nobody has seen before, or a map somebody
 * built, set into an empty one. Nothing of either is ever written down, so what was shot to pieces is whole again.
 */
public final class Wilds {
    /** What the names of all of them begin with, among the names of maps. */
    public static final String NAME = "wilds/";
    public static final ResourceKey<Level> KEY = Arenas.key("wilds");
    /** The empty one. */
    public static final ResourceKey<Level> FIELDS = Arenas.key("fields");

    /** @param biomes where it is found; empty for anywhere on land */
    public record Land(String title, String about, List<String> biomes) {
    }

    public static final Map<String, Land> LANDS = new LinkedHashMap<>();

    static {
        land("anywhere", "Anywhere", "Wherever the dice fall. A world nobody has seen before, every time.");
        land("plains", "Plains", "Open grass and long lines of sight.", "plains", "sunflower_plains");
        land("forest", "Forest", "Oaks and birches everywhere. Watch your sides.", "forest", "birch_forest", "flower_forest", "old_growth_birch_forest");
        land("taiga", "Taiga", "Tall spruces and ferns on rolling ground.", "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga");
        land("snow", "Snow", "White, bright and cold.", "snowy_plains", "snowy_taiga", "ice_spikes", "grove");
        land("desert", "Desert", "Dunes, cacti and nowhere to hide but behind the next crate.", "desert");
        land("savanna", "Savanna", "Dry grass and crooked trees.", "savanna", "savanna_plateau");
        land("badlands", "Badlands", "Red terraces with a view.", "badlands", "wooded_badlands");
        land("jungle", "Jungle", "You will hear them before you see them.", "jungle", "sparse_jungle", "bamboo_jungle");
        land("cherry", "Cherry Grove", "The prettiest place to be shot at.", "cherry_grove");
        land("mountains", "Mountains", "Up there somebody has a sniper rifle.", "meadow", "windswept_hills", "windswept_forest", "windswept_gravelly_hills");
        land("dark", "Dark Forest", "Mushrooms as big as houses, and little light.", "dark_forest");
    }

    private static void land(String id, String title, String about, String... biomes) {
        LANDS.put(id, new Land(title, about, List.of(biomes)));
    }

    private static final TicketType LOADS = new TicketType(0L, TicketType.FLAG_LOADING | TicketType.FLAG_KEEP_DIMENSION_ACTIVE);
    /** So many places are looked at before the best of them is taken, and so many times ground that turned out to be bad is given up. */
    private static final int LOOKS = 26, TRIES = 5;
    /** No match is farther from the middle of the world than this; much farther out numbers on the graphics card get coarse. */
    private static final int FAR = 30000;
    /** So much of land that is too wide to be made at once is there when it begins, to every side of where the players come down. */
    private static final int VIEW = 144;
    /** The one on its way; there is never more than one. */
    private static Prep prep;

    private Wilds() {
    }

    public static boolean is(String map) {
        return map.startsWith(NAME) && LANDS.containsKey(map.substring(NAME.length()));
    }

    /** Whether a map is one that has to be made ready first. */
    public static boolean made(String map) {
        return is(map) || Build.is(map);
    }

    public static boolean is(Level level) {
        return level.dimension() == KEY || level.dimension() == FIELDS;
    }

    /** The level it is played in. */
    public static ServerLevel level(MinecraftServer server, String map) {
        return server.getLevel(Build.is(map) ? FIELDS : KEY);
    }

    public static Land land(String map) {
        return LANDS.get(map.substring(NAME.length()));
    }

    /** How far land goes that a great many fall onto, by how many they are. */
    public static int wide(int people) {
        return people <= 24 ? 300 : people <= 60 ? 420 : 560;
    }

    /** How far the ground of a match goes from its middle, by how many play. */
    public static int reach(int people) {
        return people <= 4 ? 58 : people <= 8 ? 72 : people <= 12 ? 92 : 116;
    }

    // ------------------------------------------------------------------ getting one ready

    /** A piece of land on its way. */
    private static final class Prep {
        final ServerLevel level;
        final String map;
        /** Null for land of Minecraft's own. */
        final Build build;
        final int people, reach;
        /** Whether it is land for a great many, which nobody makes before they come. */
        final boolean wide;
        Chart chart;
        BlockPos gate;
        final Random random = new Random();
        final Consumer<Field> done;
        final Consumer<String> failed;
        CompletableFuture<BlockPos> search;
        BlockPos at;
        List<ChunkPos> loads = new ArrayList<>();
        Field field;
        CompletableFuture<MapThings> lay;
        int tries;
        float share;

        Prep(ServerLevel level, String map, Build build, int people, boolean wide, Consumer<Field> done, Consumer<String> failed) {
            this.wide = wide;
            this.level = level;
            this.map = map;
            this.build = build;
            this.people = people;
            this.done = done;
            this.failed = failed;
            reach = build != null ? build.reach : wide ? Wilds.wide(people) : Wilds.reach(people);
        }
    }

    /**
     * Has a piece of land made ready; it takes a few seconds.
     *
     * @param wide whether a great many are to fall onto it
     * @param done what happens with it then
     * @return what is wrong, or null when it is on its way
     */
    public static String prepare(MinecraftServer server, String map, int people, boolean wide, Consumer<Field> done, Consumer<String> failed) {
        ServerLevel level = level(server, map);
        if (level == null) {
            return "This world does not have any Minecraft land for matches";
        }
        if (prep != null || Field.of(level) != null) {
            return "Somebody is playing there already";
        }
        Build build = Build.is(map) ? Build.get(map.substring(Build.NAME.length())) : null;
        if (Build.is(map) && build == null) {
            return "That map cannot be read";
        }
        if (wide && build != null) {
            return "That game needs a whole world to fall onto";
        }
        prep = new Prep(level, map, build, people, wide, done, failed);
        return null;
    }

    /** How far the next one is, 0 to 1, or less than 0 when none is on its way. */
    public static float share(MinecraftServer server) {
        return prep == null || prep.level.getServer() != server ? -1.0f : prep.share;
    }

    /** Nobody wants the one that is on its way any more. */
    public static void drop(MinecraftServer server) {
        if (prep != null && prep.level.getServer() == server) {
            release(prep);
            prep = null;
        }
    }

    /** The match on it is over. */
    public static void over(ServerLevel level) {
        Field.now(level, null);
        List<net.minecraft.world.entity.Entity> all = new ArrayList<>();
        level.getAllEntities().forEach(all::add);
        for (net.minecraft.world.entity.Entity e : all) {
            if (!(e instanceof net.minecraft.server.level.ServerPlayer)) {
                e.discard();
            }
        }
    }

    private static void release(Prep p) {
        p.loads.forEach(c -> p.level.getChunkSource().removeTicketWithRadius(LOADS, c, 0));
        p.loads = new ArrayList<>();
    }

    static void tick(MinecraftServer server) {
        Prep p = prep;
        if (p == null || p.level.getServer() != server) {
            return;
        }
        try {
            step(p);
        } catch (RuntimeException e) {
            Halo3Mod.LOGGER.error("No land for a match", e);
            prep = null;
            release(p);
            p.failed.accept("The land could not be made");
        }
    }

    private static void step(Prep p) {
        ServerLevel level = p.level;
        if (p.at == null) {
            if (p.search == null) {
                level.noSave = true;
                p.search = p.build != null ? CompletableFuture.completedFuture(new BlockPos(p.random.nextInt(FAR * 2) - FAR, 100, p.random.nextInt(FAR * 2) - FAR))
                        : Roads.work(() -> {
                            BlockPos found = search(level, land(p.map), p.reach, p.random);
                            if (p.wide) {
                                RandomState state = level.getChunkSource().randomState();
                                p.chart = Chart.of(level, level.getChunkSource().getGenerator().getBiomeSource(), state, found.getX(), found.getZ(), p.reach);
                            }
                            return found;
                        });
            }
            p.share = Math.min(p.wide ? 0.3f : 0.1f, p.share + (p.wide ? 0.004f : 0.002f));
            if (!p.search.isDone()) {
                return;
            }
            p.at = p.search.join();
            p.search = null;
            if (p.build != null) {
                var biomes = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME);
                BuildGenerator.now = new BuildGenerator.Placed(p.build, p.at, biomes.get(ResourceKey.create(net.minecraft.core.registries.Registries.BIOME, Identifier.parse(p.build.biome)))
                        .orElseGet(() -> biomes.getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS)));
            }
            BlockPos about = p.wide ? p.gate = p.chart.somewhere(p.random, 0.75) : p.at;
            int far = p.wide ? VIEW : p.reach + 16;
            for (int x = about.getX() - far >> 4; x <= about.getX() + far >> 4; x++) {
                for (int z = about.getZ() - far >> 4; z <= about.getZ() + far >> 4; z++) {
                    ChunkPos c = new ChunkPos(x, z);
                    p.loads.add(c);
                    level.getChunkSource().addTicketWithRadius(LOADS, c, 0);
                }
            }
        }
        if (p.field == null) {
            int there = 0;
            for (ChunkPos c : p.loads) {
                there += level.getChunkSource().getChunkNow(c.x(), c.z()) != null ? 1 : 0;
            }
            p.share = Math.max(p.share, 0.1f + (p.wide ? 0.88f : 0.75f) * there / p.loads.size());
            if (there < p.loads.size()) {
                return;
            }
            if (p.wide) {
                prep = null;
                ready(p, new Field(level, p.map, p.chart, p.gate));
                release(p);
                return;
            }
            p.field = new Field(level, p.map, p.at.getX(), p.at.getZ(), p.reach, p.build != null);
            Field field = p.field;
            String title = Arenas.title(p.map);
            List<MapThings.Thing> given = p.build == null ? List.of() : p.build.things.stream().map(t -> MapStock.known(Build.moved(t, net.minecraft.world.phys.Vec3.atBottomCenterOf(p.at)))).toList();
            p.lay = Roads.work(() -> Layout.of(field, title, p.people, p.random, given, p.at.getY()));
        }
        p.share = Math.min(0.98f, p.share + 0.01f);
        if (!p.lay.isDone()) {
            return;
        }
        p.field.things = p.lay.join();
        if (p.field.things == null && p.build == null && ++p.tries < TRIES) {
            Halo3Mod.LOGGER.info("Bad ground for a match at {}, looking for other", p.at);
            release(p);
            p.at = null;
            p.field = null;
            return;
        }
        prep = null;
        if (p.field.things == null) {
            release(p);
            p.failed.accept(p.build == null ? "There was no good ground to be found. Try once more." : "Nobody could walk about on that map. Is the middle of it on the ground?");
            return;
        }
        ready(p, p.field);
        release(p);
    }

    private static void ready(Prep p, Field field) {
        ServerLevel level = p.level;
        Halo3Mod.LOGGER.info("A match on {} at {} {}: {} things", p.map, p.at.getX(), p.at.getZ(), field.things.things.size());
        if (level.getServer().getWorldData().getLevelName().equals(dev.halo3mc.match.Lobby.WORLD)) {
            // Nobody lives there: some hour between morning and evening, and it stays that.
            var clock = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK).getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD);
            level.getServer().clockManager().setTotalTicks(clock, 1000 + p.random.nextInt(10000));
            level.getServer().clockManager().setPaused(clock, true);
            level.getServer().setWeatherParameters(120000, 0, false, false);
        }
        Field.now(level, field);
        p.done.accept(field);
    }

    /** Looks at land without making it, and takes the best: dry, neither flat as a table nor torn by cliffs. */
    private static BlockPos search(ServerLevel level, Land land, int reach, Random random) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        BiomeSource biomes = generator.getBiomeSource();
        RandomState state = level.getChunkSource().randomState();
        NoiseBiomeResolver known = biomes.createCachingResolver(state);
        BlockPos best = null;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < LOOKS && least > 4.0; i++) {
            int x = random.nextInt(FAR * 2) - FAR, z = random.nextInt(FAR * 2) - FAR;
            if (!land.biomes.isEmpty()) {
                var found = biomes.findBiomeHorizontal(x, 80, z, 3200, 64, b -> land.biomes.contains(name(b)), RandomSource.create(random.nextLong()), true, state);
                if (found == null) {
                    continue;
                }
                x = found.getFirst().getX();
                z = found.getFirst().getZ();
            }
            double bad = bad(level, generator, known, state, land, x, z, reach) + random.nextDouble() * 2.0;
            if (bad < least) {
                least = bad;
                best = new BlockPos(x, 64, z);
            }
        }
        return best == null ? new BlockPos(random.nextInt(FAR), 64, random.nextInt(FAR)) : best;
    }

    private static String name(Holder<Biome> biome) {
        return biome.unwrapKey().map(ResourceKey::identifier).filter(i -> i.getNamespace().equals(Identifier.DEFAULT_NAMESPACE)).map(Identifier::getPath).orElse("");
    }

    private static double bad(ServerLevel level, ChunkGenerator generator, NoiseBiomeResolver biomes, RandomState state, Land land, int x, int z, int reach) {
        int n = 5, sea = level.getSeaLevel(), wet = 0, other = 0;
        int[][] high = new int[n][n];
        double bad = 0.0, rough = 0.0, all = 0.0;
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < n; k++) {
                int px = x + (i - 2) * reach / 2, pz = z + (k - 2) * reach / 2;
                Holder<Biome> b = biomes.getNoiseBiome(px >> 2, sea >> 2, pz >> 2);
                other += !land.biomes.isEmpty() && !land.biomes.contains(name(b)) ? 1 : 0;
                wet += b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_RIVER) ? 1 : 0;
                if (wet > 4) {
                    return 1000.0 + wet; // no need to look any closer
                }
                high[i][k] = generator.getFirstFreeHeight(px, pz, Heightmap.Types.OCEAN_FLOOR_WG, level, state);
                wet += high[i][k] < sea ? 1 : 0;
                all += high[i][k];
            }
        }
        all /= n * n;
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < n; k++) {
                double steps = Math.max(i > 0 ? Math.abs(high[i][k] - high[i - 1][k]) : 0, k > 0 ? Math.abs(high[i][k] - high[i][k - 1]) : 0);
                rough += steps;
                bad += Math.max(0.0, steps - reach * 0.22) * 2.0 + Math.max(0.0, Math.abs(high[i][k] - all) - reach * 0.4);
            }
        }
        rough /= n * n;
        return bad + wet * 9.0 + other * 1.2 + (rough < 1.0 ? 3.0 : 0.0) + Math.max(0.0, rough - 7.0) * 3.0;
    }
}
