package dev.halo3mc.combat;

import dev.halo3mc.Halo3Mod;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.ChunkPos;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * The guns that lie about in the world: a few at Minecraft's own structures, now and then one in the open. The same
 * seed puts them in the same places; what is taken comes back after as long as on Halo's own maps, whether or not
 * anybody stayed near. Only new land gets any.
 */
public final class HaloPickups {
    private HaloPickups() {}

    public static final int STATE_SPAWNED = 0;
    public static final int STATE_TAKEN = 1;

    /** One place. {@code dueGameTime} is when it comes back, by the level's own clock. */
    public record Row(String key, BlockPos pos, String weaponId, int state, long dueGameTime) {
        public static final Codec<Row> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("key").forGetter(Row::key),
                BlockPos.CODEC.fieldOf("pos").forGetter(Row::pos),
                Codec.STRING.fieldOf("weapon").forGetter(Row::weaponId),
                Codec.INT.fieldOf("state").forGetter(Row::state),
                Codec.LONG.fieldOf("due").forGetter(Row::dueGameTime)
        ).apply(i, Row::new));
    }

    /** All places of a level, kept with it. */
    public static final class PickupData extends SavedData {
        public static final Codec<PickupData> CODEC = Row.CODEC.listOf().fieldOf("rows").codec()
                .xmap(l -> {
                    PickupData d = new PickupData();
                    l.forEach(d::index);
                    return d;
                }, d -> List.copyOf(d.rows.values()));

        public static final SavedDataType<PickupData> TYPE = new SavedDataType<>(
                Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pickups"),
                PickupData::new, CODEC, null);

        private final Map<String, Row> rows = new LinkedHashMap<>();
        private final Map<Long, Set<String>> chunks = new LinkedHashMap<>();
        private final Set<Long> loaded = new HashSet<>();
        private final Map<String, UUID> ids = new LinkedHashMap<>();

        private void index(Row row) {
            Row old = rows.put(row.key(), row);
            if (old != null && old.pos().equals(row.pos())) return;
            if (old != null) chunks.get(ChunkPos.pack(old.pos())).remove(row.key());
            chunks.computeIfAbsent(ChunkPos.pack(row.pos()), k -> new HashSet<>()).add(row.key());
            ids.put(row.key(), ownerId(row.key()));
        }

        public Row find(String key) {
            return rows.get(key);
        }

        public void put(Row row) {
            index(row);
            setDirty();
        }
    }

    // ------------------------------------------------------------------ how long they take

    /**
     * Seconds until a gun is back. Bungie set this for every gun lying on a map; this is what they chose most often on
     * their eleven maps, the longer one where two were as common, and thirty where a gun lies on none of them.
     */
    public static int respawnSeconds(String weaponId) {
        return switch (weaponId) {
            case "plasma_rifle", "assault_rifle", "battle_rifle" -> 15;
            case "magnum" -> 20;
            case "smg", "spiker", "carbine" -> 30;
            case "mauler" -> 45;
            case "needler" -> 85;
            case "plasma_pistol", "shotgun" -> 90;
            case "brute_shot", "flamethrower" -> 120;
            case "beam_rifle" -> 150;
            case "sniper_rifle", "rocket_launcher", "spartan_laser", "missile_pod",
                    "energy_sword", "gravity_hammer" -> 180;
            default -> 30;
        };
    }

    public static long respawnTicks(String weaponId) {
        return respawnSeconds(weaponId) * 20L;
    }

    // ------------------------------------------------------------------ what lies where

    /** Never more than one of these at a structure, and none in the open. */
    public static final java.util.Set<String> HEAVY = java.util.Set.of(
            "rocket_launcher", "spartan_laser", "fuel_rod_gun", "missile_pod", "flamethrower",
            "brute_shot", "gravity_hammer", "energy_sword", "plasma_cannon");

    /** Kinds of structures, and how many guns lie at one. */
    public enum Category {
        VILLAGE(3), TEMPLE(3), NETHER(3), RARE(3), RUINS(2);
        final int spots;
        Category(int spots) {
            this.spots = spots;
        }
        public int spots() {
            return spots;
        }
    }

    public static Category categoryOf(String structureIdPath) {
        String s = structureIdPath.toLowerCase(Locale.ROOT);
        if (s.startsWith("village")) return Category.VILLAGE;
        if (s.contains("temple") || s.contains("monument") || s.contains("ruin") && s.startsWith("ocean")
                || s.contains("igloo") || s.contains("outpost") || s.contains("shipwreck")) return Category.TEMPLE;
        if (s.contains("bastion") || s.contains("fortress") || s.startsWith("ruins")) return Category.NETHER;
        if (s.contains("ancient_city") || s.contains("end_city")) return Category.RARE;
        if (s.contains("stronghold") || s.contains("mineshaft") || s.contains("trailruins")) return Category.RUINS;
        return null;
    }

    private static Map<String, Integer> table(Object... idWeightPairs) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < idWeightPairs.length; i += 2) {
            m.merge((String) idWeightPairs[i], ((Number) idWeightPairs[i + 1]).intValue(), Integer::sum);
        }
        return m;
    }

    static Map<String, Integer> tableFor(Category cat) {
        return switch (cat) {
            case VILLAGE -> table(
                    "assault_rifle", 3, "magnum", 2, "battle_rifle", 2, "smg", 2,
                    "shotgun", 1, "sniper_rifle", 1, "carbine", 1, "plasma_pistol", 1);
            case TEMPLE -> table(
                    "assault_rifle", 2, "battle_rifle", 1, "carbine", 2, "plasma_rifle", 2,
                    "spiker", 1, "needler", 1, "shotgun", 1, "sniper_rifle", 1,
                    "brute_shot", 1, "flamethrower", 1, "rocket_launcher", 1, "spartan_laser", 1,
                    "fuel_rod_gun", 1, "missile_pod", 1);
            case NETHER -> table(
                    "carbine", 2, "plasma_rifle", 2, "spiker", 2, "needler", 2, "mauler", 2,
                    "brute_shot", 2, "shotgun", 1, "battle_rifle", 1,
                    "rocket_launcher", 1, "spartan_laser", 1, "fuel_rod_gun", 1);
            case RARE -> table(
                    "rocket_launcher", 2, "spartan_laser", 2, "fuel_rod_gun", 2, "missile_pod", 1,
                    "flamethrower", 1, "sniper_rifle", 2, "battle_rifle", 1, "carbine", 1);
            case RUINS -> table(
                    "assault_rifle", 2, "battle_rifle", 2, "smg", 1, "magnum", 1,
                    "shotgun", 1, "sniper_rifle", 1, "brute_shot", 1);
        };
    }

    /** What lies in the open: nothing heavy. */
    static Map<String, Integer> wildernessTable() {
        return table(
                "magnum", 3, "assault_rifle", 3, "battle_rifle", 2, "smg", 2, "shotgun", 1,
                "sniper_rifle", 1, "plasma_pistol", 2, "plasma_rifle", 2, "spiker", 2,
                "carbine", 2, "needler", 1, "mauler", 1);
    }

    /** One in the open to about twenty chunks. */
    public static final int WILDERNESS_MOD = 997;
    public static final int WILDERNESS_NUM = 50;

    static long mix(long... parts) {
        long h = 0x9E3779B97F4A7C15L;
        for (long p : parts) {
            h ^= p + 0x9E3779B97F4A7C15L + (h << 6) + (h >>> 2);
        }
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        return h;
    }

    public static boolean wildernessHit(long worldSeed, int chunkX, int chunkZ) {
        return Math.floorMod(mix(worldSeed, chunkX * 31L + chunkZ, 0xACCE55L), (long) WILDERNESS_MOD)
                < WILDERNESS_NUM;
    }

    static String chooseGun(Random rng, Map<String, Integer> t, boolean heavyUsed) {
        int total = 0;
        for (Map.Entry<String, Integer> e : t.entrySet()) {
            if (heavyUsed && HEAVY.contains(e.getKey())) continue;
            total += e.getValue();
        }
        if (total <= 0) return "assault_rifle";
        int roll = rng.nextInt(total);
        for (Map.Entry<String, Integer> e : t.entrySet()) {
            if (heavyUsed && HEAVY.contains(e.getKey())) continue;
            roll -= e.getValue();
            if (roll < 0) return e.getKey();
        }
        return "assault_rifle";
    }

    // ------------------------------------------------------------------ wiring

    public static void init() {
        // Only when land is made: nothing appears in what somebody has built.
        ServerChunkEvents.CHUNK_GENERATE.register(HaloPickups::onChunkReady);
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newlyGenerated) -> {
            PickupData d = peek(level);
            long key = chunk.getPos().pack();
            if (d != null && d.chunks.containsKey(key)) d.loaded.add(key);
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            PickupData d = peek(level);
            if (d != null) d.loaded.remove(chunk.getPos().pack());
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(
                HaloPickups::tick);
    }

    private static PickupData peek(ServerLevel level) {
        return level.getDataStorage().get(PickupData.TYPE);
    }

    private static PickupData data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(PickupData.TYPE);
    }

    /** Puts back whatever is due where somebody can see it. */
    public static void tick(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            PickupData d = peek(level);
            if (d == null || d.loaded.isEmpty()) continue;
            long now = level.getGameTime();
            for (long chunk : d.loaded) {
                for (String key : d.chunks.get(chunk)) {
                    Row r = d.find(key);
                    if (r.state() == STATE_TAKEN ? now < r.dueGameTime() : now % 40 != 0) continue;
                    if (!level.isPositionEntityTicking(r.pos()) || level.getEntity(d.ids.get(key)) != null) continue;
                    var live = level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
                    if (live != null && isSafeGroundLocal(live, r.pos().getX() & 15,
                            r.pos().getY(), r.pos().getZ() & 15)) tryRespawn(level, d, r);
                }
            }
        }
    }

    static UUID ownerId(String key) {
        return UUID.nameUUIDFromBytes(("halo3mc:pickup:" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static boolean owns(ServerLevel level, HaloGroundWeaponEntity entity) {
        PickupData d = peek(level);
        String key = entity.spotKey();
        Row row = d == null ? null : d.find(key);
        return row != null && row.state() == STATE_SPAWNED && entity.getUUID().equals(d.ids.get(key))
                && level.getEntity(entity.getUUID()) == entity;
    }

    private static void tryRespawn(ServerLevel level, PickupData d, Row r) {
        var stack = HaloGroundWeaponEntity.freshStack(r.weaponId());
        if (stack.isEmpty()) return;
        var e = HaloGroundWeaponEntity.create(level, r.pos().getX() + 0.5, r.pos().getY(),
                r.pos().getZ() + 0.5, stack, HaloGroundWeaponEntity.MODE_PLACED, r.key(),
                HaloGroundWeaponEntity.yawFromSpot(r.pos(), r.key().hashCode()));
        // The level takes nobody twice, by his number.
        if (level.addFreshEntity(e) && r.state() == STATE_TAKEN) {
            d.put(new Row(r.key(), r.pos(), r.weaponId(), STATE_SPAWNED, 0));
        }
    }

    static void noteTaken(ServerLevel level, HaloGroundWeaponEntity entity) {
        PickupData d = peek(level);
        String key = entity.spotKey();
        Row r = d == null ? null : d.find(key);
        if (r == null || r.state() != STATE_SPAWNED || !entity.getUUID().equals(d.ids.get(key))) return;
        d.put(new Row(key, r.pos(), r.weaponId(), STATE_TAKEN,
                level.getGameTime() + respawnTicks(r.weaponId())));
        Halo3Mod.LOGGER.debug("[halo3mc] pickup {} taken; returns in {} s", key, respawnSeconds(r.weaponId()));
    }

    // ------------------------------------------------------------------ placement

    private static void onChunkReady(ServerLevel level, LevelChunk chunk) {
        if (level.isClientSide()) return;
        PickupData d = data(level);
        long seed = level.getSeed();
        ChunkPosLike cp = new ChunkPosLike(chunk.getPos().x(), chunk.getPos().z());
        placeStructureSpots(level, d, chunk, seed);
        if (Level.OVERWORLD.equals(level.dimension())) {
            placeWildernessSpot(level, d, seed, cp, chunk);
        }
    }

    private record ChunkPosLike(int x, int z) {}

    private static void placeStructureSpots(ServerLevel level, PickupData d, LevelChunk chunk, long seed) {
        Map<Structure, StructureStart> starts = chunk.getAllStarts();
        if (starts.isEmpty()) return;
        var structureRegistry = level.registryAccess()
                .lookupOrThrow(Registries.STRUCTURE);
        for (Map.Entry<Structure, StructureStart> entry : starts.entrySet()) {
            net.minecraft.resources.Identifier structId = structureRegistry.getKey(entry.getKey());
            if (structId == null || !"minecraft".equals(structId.getNamespace())) continue;
            Category cat = categoryOf(structId.getPath());
            if (cat == null) continue;
            StructureStart start = entry.getValue();
            if (start == null || start.getPieces().isEmpty()) continue;
            var bb = start.getBoundingBox();
            String prefix = "s:" + structId.getPath() + ":" + bb.minX() + ":" + bb.minY() + ":" + bb.minZ();
            // Each place has its own luck, so that one that finds no ground changes nothing for the others.
            boolean heavyUsed = false;
            int placedSpots = 0;
            for (int i = 0; i < cat.spots(); i++) {
                Row previous = d.find(prefix + ":" + i);
                if (previous != null) {
                    heavyUsed |= HEAVY.contains(previous.weaponId());
                    continue;
                }
                Random rng = new java.util.Random(mix(seed, bb.minX(), bb.minY(), bb.minZ(),
                        structId.getPath().hashCode(), i));
                BlockPos spot = findGroundInBox(level, rng, bb, chunk);
                if (spot == null) continue;
                String gun = chooseGun(rng, tableFor(cat), heavyUsed);
                boolean heavy = HEAVY.contains(gun);
                if (heavy) heavyUsed = true;
                String key = prefix + ":" + i;
                if (spawnPlaced(d, key, spot, gun)) placedSpots++;
            }
            if (placedSpots > 0) {
                Halo3Mod.LOGGER.debug("[halo3mc] structure {} placed {} pickups", prefix, placedSpots);
            }
        }
    }

    private static void placeWildernessSpot(ServerLevel level, PickupData d, long seed,
                                            ChunkPosLike cp, LevelChunk chunk) {
        String key = "w:" + cp.x() + ":" + cp.z();
        if (d.find(key) != null) return;
        if (!wildernessHit(seed, cp.x(), cp.z())) return;
        Random rng = new java.util.Random(mix(seed, cp.x(), cp.z(), 0xACCE55L));
        int baseX = cp.x() * 16, baseZ = cp.z() * 16;
        BlockPos spot = null;
        for (int tries = 0; tries < 8 && spot == null; tries++) {
            int lx = rng.nextInt(16);
            int lz = rng.nextInt(16);
            // The level itself must not be asked while a chunk of it is being made: it would wait for itself.
            int h = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, lx, lz) + 1;
            if (h <= level.getSeaLevel() - 1 || h >= level.getMaxY()) continue;
            if (isSafeGroundLocal(chunk, lx, h, lz)) spot = new BlockPos(baseX + lx, h, baseZ + lz);
        }
        if (spot == null) return;
        String gun = chooseGun(rng, wildernessTable(), false);
        spawnPlaced(d, key, spot, gun);
    }

    private static boolean spawnPlaced(PickupData d, String key, BlockPos spot,
                                       String gun) {
        long chunk = ChunkPos.pack(spot);
        for (String other : d.chunks.getOrDefault(chunk, Set.of())) {
            if (d.find(other).pos().equals(spot)) return false;
        }
        // It appears once somebody is near.
        d.put(new Row(key, spot, gun, STATE_SPAWNED, 0));
        d.loaded.add(chunk);
        return true;
    }

    /** Ground somewhere in a structure, as far as it is in this chunk; the level itself must not be asked here. */
    static BlockPos findGroundInBox(ServerLevel level, Random rng, BoundingBox bb,
                                    LevelChunk chunk) {
        var cp = chunk.getPos();
        int minX = Math.max(bb.minX() - 1, cp.getMinBlockX());
        int maxX = Math.min(bb.maxX() + 1, cp.getMaxBlockX());
        int minZ = Math.max(bb.minZ() - 1, cp.getMinBlockZ());
        int maxZ = Math.min(bb.maxZ() + 1, cp.getMaxBlockZ());
        if (minX > maxX || minZ > maxZ) return null;
        int minY = Math.max(bb.minY() - 1, level.getMinY());
        int maxY = Math.min(bb.maxY() + 1, level.getMaxY() - 1);
        for (int tries = 0; tries < 12; tries++) {
            int lx = (minX + rng.nextInt(maxX - minX + 1)) & 15;
            int lz = (minZ + rng.nextInt(maxZ - minZ + 1)) & 15;
            for (int y = maxY; y >= minY; y--) {
                if (isSafeGroundLocal(chunk, lx, y, lz)) {
                    return new BlockPos(cp.getMinBlockX() + lx, y, cp.getMinBlockZ() + lz);
                }
            }
        }
        return null;
    }

    static boolean isSafeGroundLocal(LevelChunk chunk, int lx, int y, int lz) {
        BlockPos feet = new BlockPos(chunk.getPos().getMinBlockX() + lx, y,
                chunk.getPos().getMinBlockZ() + lz);
        if (y <= chunk.getMinY() || y >= chunk.getMaxY()) return false;
        var support = chunk.getBlockState(feet.below());
        return support.isSolidRender() && support.getFluidState().isEmpty()
                && chunk.getBlockState(feet).isAir() && chunk.getBlockState(feet.above()).isAir();
    }

    public static void putRowForTests(ServerLevel level, Row row) {
        PickupData d = data(level);
        d.put(row);
        d.loaded.add(ChunkPos.pack(row.pos()));
    }
}
