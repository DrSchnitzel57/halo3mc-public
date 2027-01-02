package dev.halo3mc.frontier;

import com.mojang.serialization.Codec;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Camps.Camp;
import dev.halo3mc.mark.Marks;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The war out in the world: which places there are, who holds them, and what comes of it. A place is set up when somebody
 * gets near for the first time and is manned a little later; when its last defender is dead it can be taken, and what has
 * been taken is a base with Marines in it, until the Covenant want it back.
 */
public final class Frontier extends SavedData {
    /** Blocks: when a place is set up, when those who hold it are there, when one has found it, and how close one stands to take it. */
    static final double BUILD = 200.0, MAN = 150.0, FIND = 80.0, TAKE = 14.0;
    /** How far off somebody hears of a place he does not know yet. */
    private static final double HEAR = 420.0;
    private static final ResourceKey<StructureSet> SITES = ResourceKey.create(Registries.STRUCTURE_SET, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "sites"));
    /** How near an enemy keeps a place from being taken. */
    private static final double CONTESTED = 28.0;
    private static final int LOOK = 10;
    /** Looks it takes to take a place. */
    private static final float TAKES = 20 * 12 / (float) LOOK;
    static final long DAY = 24000L;

    private static final Codec<Frontier> CODEC = CompoundTag.CODEC.xmap(Frontier::new, Frontier::write);
    private static final SavedDataType<Frontier> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "frontier"), Frontier::new, CODEC, null);

    private final Long2ObjectMap<Site> sites = new Long2ObjectLinkedOpenHashMap<>();
    /** Where the nearest place is that each of them has not been to. */
    private final Map<UUID, Vec3> leads = new HashMap<>();
    /** Which place each of them was at last that is not done with, and when: he finds back there, whatever became of him. */
    private final Map<UUID, Long> left = new HashMap<>(), when = new HashMap<>();
    private static final long REMEMBERS = 20 * 60 * 20;
    /** Confirmed structure starts, keyed by placement region. Negative results expire separately. */
    private final Map<Long, Vec3> rumours = new HashMap<>();
    private final Map<Long, Long> retryAfter = new HashMap<>();
    /** When the last Scarab came, and how many places have ever been taken. */
    long scarab;
    int taken;
    /** Whether what an older version knew has been brought over. */
    private boolean brought;
    /** Where somebody comes back after he has died. */
    private final Map<UUID, Long> homes = new HashMap<>();
    /** Until when nothing new comes to somebody. */
    private final Map<UUID, Long> calm = new HashMap<>();
    /** Where everybody sleeps, those who are not here just now too. */
    private final Map<UUID, BlockPos> beds = new HashMap<>();

    private Frontier() {
    }

    private Frontier(CompoundTag from) {
        var all = from.getListOrEmpty("sites");
        for (int i = 0; i < all.size(); i++) {
            Site s = Site.read(all.getCompoundOrEmpty(i));
            if (s != null) {
                sites.put(s.key, s);
            }
        }
        scarab = from.getLongOr("scarab", 0L);
        taken = from.getIntOr("taken", 0);
        brought = from.getBooleanOr("brought", false);
        CompoundTag own = from.getCompoundOrEmpty("homes");
        own.keySet().forEach(id -> homes.put(UUID.fromString(id), own.getLongOr(id, 0L)));
        CompoundTag quiet = from.getCompoundOrEmpty("calm"), sleep = from.getCompoundOrEmpty("beds");
        quiet.keySet().forEach(id -> calm.put(UUID.fromString(id), quiet.getLongOr(id, 0L)));
        sleep.keySet().forEach(id -> beds.put(UUID.fromString(id), BlockPos.of(sleep.getLongOr(id, 0L))));
    }

    private CompoundTag write() {
        CompoundTag out = new CompoundTag();
        var all = new net.minecraft.nbt.ListTag();
        sites.values().forEach(s -> all.add(s.write()));
        out.put("sites", all);
        out.putLong("scarab", scarab);
        out.putInt("taken", taken);
        out.putBoolean("brought", brought);
        CompoundTag own = new CompoundTag();
        homes.forEach((id, key) -> own.putLong(id.toString(), key));
        out.put("homes", own);
        CompoundTag quiet = new CompoundTag(), sleep = new CompoundTag();
        calm.forEach((id, until) -> quiet.putLong(id.toString(), until));
        beds.forEach((id, at) -> sleep.putLong(id.toString(), at.asLong()));
        out.put("calm", quiet);
        out.put("beds", sleep);
        return out;
    }

    public static Frontier of(ServerLevel level) {
        Frontier f = level.getDataStorage().computeIfAbsent(TYPE);
        if (!f.brought) {
            f.brought = true;
            f.setDirty();
            f.bring(level);
        }
        return f;
    }

    /** What worlds from before this had: a list of outposts, some of them taken. */
    static final class Old extends SavedData {
        static final SavedDataType<Old> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "fob_sites_ledger"), () -> new Old(new CompoundTag()),
                CompoundTag.CODEC.xmap(Old::new, o -> o.tag), null);
        private final CompoundTag tag;

        Old(CompoundTag tag) {
            this.tag = tag;
        }
    }

    /** What somebody took in an older version stays his. */
    void bring(ServerLevel level) {
        Old old = level.getDataStorage().get(Old.TYPE);
        if (old == null) {
            return;
        }
        var rows = old.tag.getListOrEmpty("rows");
        var earned = old.tag.getListOrEmpty("unlocks");
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompoundOrEmpty(i);
            if (!row.getStringOr("status", "").equals("CLAIMED")) {
                continue;
            }
            Site s = new Site(Kind.FIREBASE, "nest_1", 0, new BlockPos(row.getIntOr("tx", 0), row.getIntOr("ty", 64), row.getIntOr("tz", 0)), i);
            s.holder = Team.UNSC;
            s.built = s.manned = true;
            s.level = 1;
            s.orders = 1;
            for (int k = 0; k < earned.size(); k++) {
                CompoundTag one = earned.getCompoundOrEmpty(k);
                if (one.getStringOr("site", "").equals(row.getStringOr("key", "?"))) {
                    try {
                        s.known.add(UUID.fromString(one.getStringOr("player", "")));
                    } catch (IllegalArgumentException e) {
                        Halo3Mod.LOGGER.warn("Halo 3: an old outpost belonged to nobody", e);
                    }
                }
            }
            sites.putIfAbsent(s.key, s);
            taken++;
        }
    }

    /** How many places have ever been taken. */
    public int taken() {
        return taken;
    }

    public Collection<Site> sites() {
        return sites.values();
    }

    public Site site(long key) {
        return sites.get(key);
    }

    /** The base somebody comes back to, or 0. */
    long home(UUID who) {
        return homes.getOrDefault(who, 0L);
    }

    void home(UUID who, long key) {
        if (key == 0L) {
            homes.remove(who);
        } else {
            homes.put(who, key);
        }
        setDirty();
    }

    long calm(UUID who) {
        return calm.getOrDefault(who, 0L);
    }

    void calm(UUID who, long until) {
        calm.put(who, until);
        setDirty();
    }

    /** Notes where everybody sleeps now. */
    void beds(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            ServerPlayer.RespawnConfig c = p.getRespawnConfig();
            BlockPos at = c == null || c.respawnData() == null || !c.respawnData().dimension().equals(level.dimension()) ? null : c.respawnData().pos();
            if (!java.util.Objects.equals(at == null ? beds.remove(p.getUUID()) : beds.put(p.getUUID(), at), at)) {
                setDirty();
            }
        }
        // Whoever is away may have lost his in the meantime; only where that can be seen anyway.
        if (beds.values().removeIf(at -> level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) != null && BlockPos.betweenClosedStream(at.offset(-1, 0, -1), at.offset(1, 1, 1))
                .noneMatch(b -> level.getBlockState(b).is(BlockTags.BEDS) || level.getBlockState(b).is(Blocks.RESPAWN_ANCHOR)))) {
            setDirty();
        }
    }

    /** Whether somebody's bed is that near. */
    public boolean bed(Vec3 at, double within) {
        return beds.values().stream().anyMatch(b -> Vec3.atCenterOf(b).subtract(at).horizontalDistance() < within);
    }

    /** The nearest there is, or null. */
    public Site nearest(Vec3 at, double most, java.util.function.Predicate<Site> which) {
        Site best = null;
        for (Site s : sites.values()) {
            if (which.test(s) && s.far(at) < most && (best == null || s.far(at) < best.far(at))) {
                best = s;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ hearing of things

    public static void init() {
        SiteStructure.register();
        FrontierNet.init();
        Patrols.init();
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, fresh) -> learn(level, chunk));
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.players().isEmpty() || dev.halo3mc.arena.Arenas.apart(level)) {
                return;
            }
            Frontier f = of(level);
            if (level.getGameTime() % LOOK == 0) {
                f.look(level);
            }
            if (level.getGameTime() % 20 == 3) {
                Patrols.of(level).look(f, awake(level));
            }
            f.mark(level);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((who, source) -> {
            if (who instanceof HaloMobEntity mob && who.level() instanceof ServerLevel level) {
                if (source.getEntity() instanceof ServerPlayer p && mob.team() == Team.COVENANT) {
                    Feats.did(p, "contact");
                }
                Frontier f = of(level);
                f.sites.values().stream().filter(s -> mob.getUUID().equals(s.bossId)).findFirst().ifPresent(s -> Leaders.falls(level, s, mob));
                f.gone(level, who.getUUID());
            }
        });
    }

    /** A chunk with one of them in it is there. */
    private static void learn(ServerLevel level, LevelChunk chunk) {
        if (chunk.getAllStarts().isEmpty()) {
            return;
        }
        chunk.getAllStarts().forEach((structure, start) -> {
            if (structure instanceof SiteStructure && start != null && !start.getPieces().isEmpty()) {
                for (StructurePiece p : start.getPieces()) {
                    if (p instanceof SitePiece s) {
                        of(level).add(level, s.kind, s.camp, s.turn, s.middle).grown = true;
                    }
                }
            }
        });
    }

    /** Notes a place; one that is known already stays as it is. */
    public Site add(ServerLevel level, Kind kind, String camp, int turn, BlockPos middle) {
        long key = net.minecraft.world.level.ChunkPos.pack(middle.getX() >> 4, middle.getZ() >> 4);
        Site old = sites.get(key);
        if (old != null) {
            return old;
        }
        RandomSource random = RandomSource.create(level.getSeed() ^ key * 7919L);
        Site s = new Site(kind, camp, turn, middle, random.nextInt(1 << 20));
        if (kind == Kind.FIREBASE) {
            float dice = random.nextFloat();
            s.holder = dice < 0.5f ? Team.COVENANT : dice < 0.8f ? Team.FLOOD : null;
        } else if (kind == Kind.HULK && random.nextFloat() < 0.35f) {
            s.holder = Team.FLOOD;
        }
        s.boss = s.holder == Team.COVENANT ? Leaders.at(kind, random) : -1;
        sites.put(key, s);
        setDirty();
        return s;
    }

    /** Sets one up where somebody wants it. @param camp which of its kind, or null for any */
    public Site place(ServerLevel level, Kind kind, String camp, int turn, BlockPos middle) {
        sites.remove(net.minecraft.world.level.ChunkPos.pack(middle.getX() >> 4, middle.getZ() >> 4));
        Site s = add(level, kind, camp == null ? kind.camp(level.getRandom()) : camp, turn, middle);
        if (s.holder == null) {
            s.holder = kind.first;
        }
        return s;
    }

    /** Does at once what else takes its time. @return whether there was something to do */
    public boolean hurry(ServerLevel level, Vec3 at, String what) {
        Site s = nearest(at, 120.0, x -> what.equals("capture") ? x.kind.base && !x.ours() : x.ours());
        if (s == null) {
            return false;
        }
        switch (what) {
            case "capture" -> {
                for (UUID id : Set.copyOf(s.foes)) {
                    if (level.getEntity(id) instanceof HaloMobEntity m) {
                        m.discard();
                    }
                }
                s.built = s.manned = true;
                capture(level, s);
            }
            case "attack" -> Bases.attack(level, s);
            case "scarab" -> {
                return Invasions.come(level, this, s);
            }
            default -> {
                s.level = Math.min(3, s.level + 1);
                s.orders += 2;
                Bases.dress(level, s);
            }
        }
        setDirty();
        return true;
    }

    public String describe(Vec3 at) {
        StringBuilder out = new StringBuilder(sites.size() + " known");
        sites.values().stream().sorted(java.util.Comparator.comparingDouble(s -> s.far(at))).limit(8).forEach(s -> out.append('\n').append(s.name()).append(" (").append(s.kind.id())
                .append(", ").append(s.camp).append(") ").append(s.middle.toShortString()).append(", ").append(Math.round(s.far(at))).append(" away, ")
                .append(s.holder == null ? "nobody" : s.holder).append(s.built ? "" : ", not set up").append(s.manned ? ", foes " + s.foes.size() + ", friends " + s.friends.size() : "")
                .append(s.ours() ? ", level " + s.level + ", orders " + s.orders : "").append(s.assault != null ? ", wave " + s.assault.sent() + "/" + s.assault.waves() + " with "
                        + s.assault.left() : "").append(s.done ? ", done" : ""));
        return out.toString();
    }

    private void gone(ServerLevel level, UUID who) {
        for (Site s : sites.values()) {
            if (s.foes.remove(who) | s.friends.remove(who)) {
                setDirty();
            }
            if (s.assault != null) {
                s.assault.gone(who);
            }
        }
    }

    /** Shows where a base is that somebody wants to have, and which way to go for whoever has nothing to fight for. */
    private void mark(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            Vec3 lead = leads.get(p.getUUID());
            if (lead != null) {
                Marks.show(p, Marks.Mark.at("lead", lead, Marks.Icon.PLACE, Marks.Tone.NEUTRAL, ""));
            }
        }
        for (Site s : sites.values()) {
            if (s.tells() || !s.fighting() && (s.done || s.ours())) {
                continue;
            }
            for (ServerPlayer p : level.players()) {
                double far = s.far(p.position());
                boolean back = left.getOrDefault(p.getUUID(), 0L) == s.key && level.getGameTime() - when.getOrDefault(p.getUUID(), 0L) < REMEMBERS;
                if (s.known.contains(p.getUUID()) && far < (s.fighting() ? 1200.0 : back ? 4000.0 : HEAR)) {
                    Marks.show(p, Marks.Mark.at("site" + s.key, s.at().add(0.0, 6.0, 0.0), s.fighting() ? Marks.Icon.DEFEND : Marks.Icon.PLACE,
                            s.fighting() ? Marks.Tone.NORMAL : Marks.Tone.ENEMY, s.fighting() ? s.name() : ""));
                }
            }
        }
    }

    // ------------------------------------------------------------------ every half second

    private static List<ServerPlayer> awake(ServerLevel level) {
        List<ServerPlayer> all = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator()) {
                all.add(p);
            }
        }
        return all;
    }

    private void look(ServerLevel level) {
        List<ServerPlayer> all = awake(level);
        if (all.isEmpty()) {
            return;
        }
        for (Site s : List.copyOf(sites.values())) {
            double far = Double.MAX_VALUE;
            for (ServerPlayer p : all) {
                far = Math.min(far, s.far(p.position()));
            }
            if (far < BUILD) {
                near(level, s, all, far);
            } else if (s.assault != null) {
                s.assault.alone(level);
            }
        }
        leads.clear();
        for (ServerPlayer p : all) {
            if (!dev.halo3mc.story.Campaign.leads(level.getServer()) && sites.values().stream().noneMatch(h -> h.known.contains(p.getUUID())
                    && (h.fighting() || !h.done && !h.ours()) && h.far(p.position()) < HEAR)) {
                Site s = nearest(p.position(), HEAR, x -> !x.done && !x.tells() && !x.known.contains(p.getUUID()) && (x.kind != Kind.NEST || dev.halo3mc.story.Campaign.floodAllowed(level.getServer())));
                Vec3 lead = s != null ? s.at().add(0.0, 8.0, 0.0) : rumour(level, p.position());
                if (lead != null) {
                    leads.put(p.getUUID(), lead);
                }
            }
        }
        Invasions.tick(level, this, all);
        for (ServerPlayer p : all) {
            if (p.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity v && v.vehicleId().equals("scorpion") && v.crew().at(0) == p) {
                Feats.did(p, "tank");
            }
        }
    }

    /** The nearest place in land nobody has seen yet. Asks after one region at a time. */
    private Vec3 rumour(ServerLevel level, Vec3 at) {
        var set = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).get(SITES);
        if (set.isEmpty() || !level.structureManager().shouldGenerateStructures() || !HaloSettings.sites()
                || !level.getChunkSource().getGeneratorState().possibleStructureSets().contains(set.get()) || !(set.get().value().placement() instanceof RandomSpreadStructurePlacement spread)) {
            return null;
        }
        int wide = spread.spacing() * 16, cx = Math.floorDiv((int) at.x, wide), cz = Math.floorDiv((int) at.z, wide);
        Vec3 best = null;
        if (retryAfter.size() > 256) {
            retryAfter.entrySet().removeIf(entry -> entry.getValue() <= level.getGameTime());
        }
        boolean asked = false;
        for (int ring = 0; ring <= 2 && !asked; ring++) {
            for (int i = 0; i < (ring * 2 + 1) * (ring * 2 + 1); i++) {
                int dx = i % (ring * 2 + 1) - ring, dz = i / (ring * 2 + 1) - ring;
                if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                    continue;
                }
                long key = net.minecraft.world.level.ChunkPos.pack(cx + dx, cz + dz);
                if (retryAfter.getOrDefault(key, 0L) > level.getGameTime()) {
                    continue;
                }
                if (!rumours.containsKey(key)) {
                    if (asked) {
                        continue;
                    }
                    asked = true;
                    var chunk = spread.getPotentialStructureChunk(level.getSeed(), (cx + dx) * spread.spacing(), (cz + dz) * spread.spacing());
                    boolean there = set.get().value().structures().stream().anyMatch(e -> level.structureManager().checkStructurePresence(chunk, e.structure().value(), spread, false)
                            != StructureCheckResult.START_NOT_PRESENT);
                    if (there) {
                        rumours.put(key, new Vec3(chunk.getMiddleBlockX(), level.getSeaLevel() + 24.0, chunk.getMiddleBlockZ()));
                        retryAfter.remove(key);
                    } else {
                        // World generation may still be in progress. Keep scanning other regions meanwhile.
                        retryAfter.put(key, level.getGameTime() + 1200L);
                        continue;
                    }
                }
                Vec3 r = rumours.get(key);
                // What has been seen already is a place like any other.
                if (r != null && sites.values().stream().noneMatch(s -> s.far(r) < 90.0) && (best == null || r.subtract(at).horizontalDistance() < best.subtract(at).horizontalDistance())) {
                    best = r;
                }
            }
        }
        return best;
    }

    private void near(ServerLevel level, Site s, List<ServerPlayer> all, double far) {
        if (s.kind == Kind.NEST && !dev.halo3mc.story.Campaign.floodAllowed(level.getServer())) {
            return; // not in this part of the story
        }
        if (s.holder == Team.FLOOD && !s.manned && !dev.halo3mc.story.Campaign.floodAllowed(level.getServer())) {
            s.holder = Team.COVENANT;
        }
        if (!s.built) {
            build(level, s);
            return;
        }
        if (!level.isPositionEntityTicking(s.middle)) {
            return;
        }
        if (s.manned && s.holder == Team.COVENANT && s.foes.size() > 2 && !dev.halo3mc.mind.Lines.held(level, s.at())) {
            dev.halo3mc.mind.Lines.hold(level, s.at(), 16.0, s.foes);
        }
        if (!s.manned && far < MAN && level.getDifficulty() != Difficulty.PEACEFUL) {
            man(level, s, all);
        }
        for (ServerPlayer p : all) {
            if (s.far(p.position()) < FIND && Math.abs(p.getY() - s.middle.getY()) < 90 && s.known.add(p.getUUID())) {
                setDirty();
                FrontierNet.happens(p, "found", s);
                if (Leaders.of(s) != null) {
                    FrontierNet.leader(p, "leader", Leaders.of(s), s.name());
                }
            }
        }
        muster(level, s, far);
        if (s.ours()) {
            dev.halo3mc.story.Recorders.home(level, s.at(), all);
        }
        if (s.tells()) {
            return;
        }
        if (!s.looked) {
            s.looked = dev.halo3mc.combat.Skulls.lay(level, s.kind, s.at()) && dev.halo3mc.story.Recorders.lay(level, s.kind, s.at());
        } else if (far < 70.0 && level.getGameTime() % 60 < 20) {
            dev.halo3mc.combat.Skulls.glint(level, s.at());
        }
        for (ServerPlayer p : all) {
            if (s.manned && !s.done && !s.ours() && s.far(p.position()) < FIND) {
                left.put(p.getUUID(), s.key);
                when.put(p.getUUID(), level.getGameTime());
            }
        }
        if (s.ours()) {
            if (!s.dressed) {
                s.dressed = true;
                Bases.dress(level, s);
            }
            Bases.tick(level, this, s, all);
        } else if (s.manned && !s.done) {
            Leaders.watch(level, s, all);
            if (s.kind != Kind.NEST || Nests.tick(level, s, all) == 0) {
                take(level, s, all);
            }
        }
        if (s.assault != null && !s.assault.tick(level, this, all)) {
            s.assault = null;
        }
    }

    private static boolean there(ServerLevel level, Site s) {
        int x = s.middle.getX() >> 4, z = s.middle.getZ() >> 4;
        for (int i = 0; i < 49; i++) {
            if (level.getChunkSource().getChunkNow(x + i % 7 - 3, z + i / 7 - 3) == null) {
                return false;
            }
        }
        return true;
    }

    /** Sets up what stands there. */
    private void build(ServerLevel level, Site s) {
        Camp camp = Camps.get(s.camp);
        if (camp == null || !there(level, s)) {
            return;
        }
        s.built = true;
        setDirty();
        if (s.tells() && !s.grown) {
            // The world did not grow with it, so the ground is made ready now.
            SitePiece ground = new SitePiece(s.kind, s.camp, s.turn, s.middle);
            ground.postProcess(level, null, null, level.getRandom(), ground.getBoundingBox(), null, null);
        }
        if (s.kind == Kind.NEST) {
            Nests.settle(level, s.middle);
        } else if (s.grown || s.tells()) {
            Pitch.tidy(level, s.middle);
        }
        Nests.dress(Pitch.props(level, camp, s.at(), s.turn));
        Pitch.loot(level, camp, s.at(), s.turn);
        RandomSource random = level.getRandom();
        String ride = switch (s.kind) {
            case LOOKOUT, CAMP -> random.nextFloat() < 0.45f ? random.nextBoolean() ? "ghost" : "chopper" : "";
            case BATTERY -> "shade";
            case FIREBASE -> random.nextFloat() < 0.5f ? "mongoose" : "warthog";
            case WRECK -> random.nextFloat() < 0.35f ? "mongoose" : "";
            default -> "";
        };
        if (!ride.isEmpty()) {
            Pitch.park(level, ride, s.at(), 8.0, 20.0);
            if (s.kind == Kind.BATTERY) {
                Pitch.park(level, ride, s.at(), 12.0, 24.0);
            }
        }
    }

    /** Those who hold it come out. */
    private void man(ServerLevel level, Site s, List<ServerPlayer> all) {
        s.manned = true;
        setDirty();
        Camp camp = Camps.get(s.camp);
        if (s.holder == null || camp == null) {
            return;
        }
        int players = (int) all.stream().filter(p -> s.far(p.position()) < MAN + 50.0).count();
        HaloMobEntity boss = Leaders.of(s) == null ? null : Leaders.set(level, s);
        if (boss != null) {
            s.bossId = boss.getUUID();
            s.foes.add(s.bossId);
        }
        List<Squads.Post> posts = Squads.roster(camp, s.holder, Squads.many(level, s.kind, players), level.getRandom());
        for (Squads.Post post : s.early() ? Squads.early(posts) : posts) {
            HaloMobEntity mob = Squads.set(level, post, s.at(), s.turn);
            if (mob != null) {
                s.foes.add(mob.getUUID());
                mob.setPermanentlyInvulnerable(s.kind == Kind.WRECK); // until there is somebody to see it
                if (s.holder == Team.FLOOD) {
                    mob.bindOverrunSite(s.middle); // whoever they turn there is not one more to find
                }
            }
        }
        if (s.kind == Kind.WRECK && s.holder == Team.COVENANT && dev.halo3mc.story.Campaign.marinesAllowed(level.getServer())) {
            // Whoever crawled out of it holds on until help is there.
            for (int i = 0; i < 3; i++) {
                double a = level.getRandom().nextDouble() * Math.PI * 2.0;
                HaloMobEntity mob = Squads.set(level, new Squads.Post(Squads.MARINES.get(i), "", new Vec3(Math.cos(a) * 7.0, 0.0, Math.sin(a) * 7.0),
                        (float) Math.toDegrees(a) - 90.0f), s.at(), 0);
                if (mob != null) {
                    s.friends.add(mob.getUUID());
                    mob.setPermanentlyInvulnerable(true);
                }
            }
        }
    }

    /** Sees whether those who belong here still are; who has been away for long is somebody else's now. */
    private void muster(ServerLevel level, Site s, double far) {
        if (far > 96.0) {
            return;
        }
        for (Set<UUID> side : List.of(s.foes, s.friends)) {
            for (Iterator<UUID> it = side.iterator(); it.hasNext(); ) {
                UUID id = it.next();
                if (level.getEntity(id) instanceof HaloMobEntity mob && mob.isAlive()) {
                    s.missed.remove(id);
                    if (s.kind == Kind.WRECK && far <= 56.0) {
                        mob.setPermanentlyInvulnerable(false); // there is somebody to see it now, and that is that
                    }
                } else if (s.missed.merge(id, 1, Integer::sum) > 40) {
                    s.missed.remove(id);
                    it.remove();
                    setDirty();
                }
            }
        }
    }

    /** Enemies of ours close to its middle. */
    static List<HaloMobEntity> enemies(ServerLevel level, Site s, double reach) {
        return level.getEntitiesOfClass(HaloMobEntity.class, AABB.ofSize(s.at(), reach * 2.0, 40.0, reach * 2.0),
                m -> m.isAlive() && m.team() != Team.UNSC && m.team() != Team.FORERUNNER && s.far(m.position()) < reach);
    }

    private void take(ServerLevel level, Site s, List<ServerPlayer> all) {
        int left = 0;
        for (UUID id : s.foes) {
            left += level.getEntity(id) instanceof HaloMobEntity m && s.far(m.position()) > 80.0 ? 0 : 1;
        }
        if (left > 0) {
            s.taking = 0.0f;
            return;
        }
        if (!s.kind.base) {
            if (s.kind == Kind.DROP && all.stream().noneMatch(p -> s.far(p.position()) < TAKE
                    && Math.abs(p.getY() - s.middle.getY()) < 12.0)) {
                return;
            }
            finish(level, s, all);
            return;
        }
        List<ServerPlayer> here = all.stream().filter(p -> s.far(p.position()) < TAKE && Math.abs(p.getY() - s.middle.getY()) < 12.0).toList();
        boolean contested = !enemies(level, s, CONTESTED).isEmpty();
        if (here.isEmpty() || contested) {
            s.taking = Math.max(0.0f, s.taking - 0.5f);
        } else {
            s.taking += 1.0f + 0.35f * (here.size() - 1);
        }
        for (ServerPlayer p : all) {
            if (s.far(p.position()) < FIND) {
                FrontierNet.taking(p, s, Math.min(1.0f, s.taking / TAKES), contested);
            }
        }
        if (s.taking >= TAKES) {
            capture(level, s);
        }
    }

    /** What cannot be kept is over when the last one there is dead. */
    private void finish(ServerLevel level, Site s, List<ServerPlayer> all) {
        s.done = true;
        setDirty();
        ServerPlayer first = null;
        for (ServerPlayer p : all) {
            if (s.far(p.position()) < MAN && s.holder != null) {
                FrontierNet.happens(p, s.kind == Kind.WRECK && !s.friends.isEmpty() ? "rescued" : s.kind == Kind.NEST ? "burnt" : "cleared", s);
                first = first == null ? p : first;
            }
        }
        for (UUID id : s.friends) {
            if (first != null && level.getEntity(id) instanceof HaloMobEntity m) {
                m.setPermanentlyInvulnerable(false);
                m.join(first);
            }
        }
        s.friends.clear();
    }

    /** The story is through with it, and somebody has won it for us. */
    public void won(ServerLevel level, Site s) {
        s.built = s.manned = true;
        capture(level, s);
    }

    /** It is ours now. */
    void capture(ServerLevel level, Site s) {
        s.holder = Team.UNSC;
        s.taking = 0.0f;
        s.level = Math.max(1, s.kind == Kind.BATTERY ? 2 : 1);
        s.orders = s.level;
        s.day = level.getOverworldClockTime() / DAY;
        s.calm = level.getGameTime() + DAY * 2;
        s.foes.clear();
        s.friends.clear();
        s.relief = 20;
        taken++;
        setDirty();
        Bases.dress(level, s);
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            String better = dev.halo3mc.grapple.Grapples.earned(p, taken);
            if (better != null) {
                FrontierNet.hook(p, better);
            }
        }
        for (ServerPlayer p : level.players()) {
            if (s.far(p.position()) < MAN) {
                s.known.add(p.getUUID());
                FrontierNet.happens(p, "captured", s);
                // Whoever held it knew where the next of them is.
                Site next = nearest(s.at(), 4000.0, o -> Leaders.of(o) != null && !o.ours() && !o.known.contains(p.getUUID()));
                if (next != null) {
                    next.known.add(p.getUUID());
                    FrontierNet.leader(p, "leader_known", Leaders.of(next), next.name());
                }
            }
        }
    }

    /** They have it again. */
    void lose(ServerLevel level, Site s, Collection<UUID> to) {
        s.holder = Team.COVENANT;
        s.given = s.bank = 0;
        s.level = 0;
        s.orders = 0;
        s.friends.clear();
        s.foes.clear();
        s.foes.addAll(to);
        s.manned = true;
        setDirty();
        Bases.strip(level, s);
        for (ServerPlayer p : level.players()) {
            if (s.known.contains(p.getUUID())) {
                FrontierNet.happens(p, "lost", s);
            }
        }
    }

    void changed() {
        setDirty();
    }
}
