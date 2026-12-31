package dev.halo3mc.frontier;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.war.Wars;
import dev.halo3mc.story.Campaign;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * What else goes on out in the open: squads on their rounds, machines, ships passing over, fights that are none of the
 * player's business, and the Flood after dark. Everything comes from out of sight, goes somewhere, and is gone again when
 * nobody looks. There is quiet around beds and bases, and for a while after every fight.
 */
public final class Patrols {
    /** What marks those who belong to a round, so that they are known again after the world was left. */
    static final String TAG = "halo3mc.patrol";
    /** Blocks around a bed and around a base of ours that nobody's round leads through. */
    static final double HOME = 56.0, BASE = 72.0;
    /** Ticks: until anything comes to somebody new to a world, from one thing to the next, and after the last shot. */
    static final long FIRST = 20 * 60 * 4, BETWEEN = 20 * 60 * 5, RESPITE = 20 * 90;
    /** Between these hours of the night the Flood comes at the latest: a while after dark, and with some of it left. */
    private static final long DUSK = 14200L, DAWN = 22000L;
    /** Fighters near a player that are enough. */
    private static final int ENOUGH = 16;
    private static final double GONE = 150.0, UNSEEN = 72.0;

    /** What may come. */
    public enum Kind {
        /** On foot past the player. */ SQUAD, /** On wheels. */ WHEELS, /** A Phantom sets some down. */ SHIP, /** Marines on foot. */ MARINES, /** Marines on wheels. */ SCOUTS,
        /** Two sides that found each other. */ SKIRMISH, /** Ships on their way somewhere else. */ PASS, /** The Flood on the move. */ FLOOD, /** The Flood under the ground. */ NEST,
        /** Elites who are on our side. */ ELITES, /** Brutes in the Nether. */ PARTY, /** A village is raided. */ RAID;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final List<List<String>> COVENANT = List.of(List.of("grunt_major", "grunt", "grunt", "jackal"), List.of("brute", "grunt", "grunt", "grunt", "jackal"),
            List.of("brute_captain", "brute", "grunt", "grunt", "jackal", "jackal"), List.of("brute_captain", "brute_major", "brute", "jackal_sniper", "grunt_heavy", "grunt", "grunt"),
            List.of("brute_chieftain", "brute_bodyguard", "brute_bodyguard", "brute", "jackal_sniper", "grunt_ultra", "grunt_heavy"));
    private static final List<List<String>> COVENANT_TOO = List.of(List.of("jackal_major", "jackal", "jackal"), List.of("brute_major", "jackal", "jackal", "jackal_sniper"),
            List.of("brute_captain", "brute_jumppack", "brute_jumppack", "brute_stalker"), List.of("hunter", "hunter", "grunt_major", "grunt", "grunt"),
            List.of("brute_captain_ultra", "brute_ultra", "brute_ultra", "brute_stalker", "brute_stalker"));
    private static final List<List<String>> FLOOD = List.of(List.of("flood_combat_human", "flood_infection", "flood_infection", "flood_infection"),
            List.of("flood_carrier", "flood_combat_human", "flood_combat_human", "flood_infection", "flood_infection", "flood_infection"),
            List.of("flood_combat_elite", "flood_carrier", "flood_combat_human", "flood_combat_brute", "flood_infection", "flood_infection", "flood_infection"),
            List.of("flood_pure_stalker", "flood_combat_elite", "flood_combat_brute", "flood_carrier", "flood_combat_human", "flood_infection", "flood_infection"),
            List.of("flood_pure_tank", "flood_pure_ranged", "flood_combat_elite", "flood_combat_brute", "flood_carrier", "flood_infection", "flood_infection", "flood_infection"));
    private static final List<List<String>> BRUTES = List.of(List.of("brute", "grunt", "grunt"), List.of("brute_major", "brute", "grunt_heavy"), List.of("brute_captain", "brute", "brute"),
            List.of("brute_captain", "brute_major", "brute_stalker", "brute"), List.of("brute_chieftain", "brute_bodyguard", "brute_bodyguard", "brute_ultra"));
    private static final List<List<String>> OURS = List.of(List.of("marine_sgt", "marine", "marine", "marine"), List.of("odst", "odst", "odst"), List.of("marine_sgt", "marine", "marine", "odst"));

    /** A plus is for one who fights on our side though his kind does not. */
    private static final List<List<String>> ELITES = List.of(List.of("+elite_major", "+elite", "+elite"), List.of("+elite_major", "+elite", "+elite_specops", "+elite_specops"));

    private static final Map<ServerLevel, Patrols> ALL = new WeakHashMap<>();

    private final ServerLevel level;
    private final RandomSource random;
    private final List<Band> bands = new ArrayList<>();
    private final List<Later> later = new ArrayList<>();
    /** Those left over from before the world was left. */
    private Band strays;
    private Raid raid;
    private Kind last;
    /** How often each has come so far. */
    private final Map<Kind, Integer> came = new EnumMap<>(Kind.class);
    /** The last night the Flood came to each player, and when he was last in a fight. */
    private final Map<UUID, Long> haunted = new HashMap<>(), fights = new HashMap<>();

    private record Later(long at, Runnable what) {
    }

    private Patrols(ServerLevel level) {
        this.level = level;
        random = level.getRandom();
    }

    public static Patrols of(ServerLevel level) {
        return ALL.computeIfAbsent(level, Patrols::new);
    }

    static void init() {
        ServerEntityEvents.ENTITY_LOAD.register((e, level) -> {
            if (e.entityTags().contains(TAG)) {
                of(level).stray(e);
            }
        });
    }

    private void stray(Entity e) {
        if (bands.stream().anyMatch(b -> b.has(e))) {
            return;
        }
        if (strays == null || !bands.contains(strays)) {
            strays = new Band(List.of(), false);
            strays.leaves = true;
            bands.add(strays);
        }
        strays.add(e);
    }

    // ------------------------------------------------------------------ once a second

    void look(Frontier f, List<ServerPlayer> all) {
        if (all.isEmpty()) {
            return; // whoever has just died finds them where they were
        }
        long now = level.getGameTime();
        for (Later l : List.copyOf(later)) {
            if (l.at <= now) {
                later.remove(l);
                l.what.run();
            }
        }
        for (Band b : List.copyOf(bands)) {
            if (!b.tick(f, all)) {
                bands.remove(b);
            }
        }
        if (raid != null && !raid.tick(all)) {
            raid = null;
        }
        f.beds(level);
        if (!HaloSettings.naturalSpawns() || level.getDifficulty() == Difficulty.PEACEFUL) {
            return;
        }
        for (ServerPlayer p : all) {
            long due = f.calm(p.getUUID());
            boolean flood = due != 0L && floodDue(f, p);
            if (due == 0L) {
                f.calm(p.getUUID(), now + FIRST);
            } else if ((flood || now >= due) && p.tickCount > 200) {
                Kind kind = crowded(f, p) ? null : flood ? Kind.FLOOD : pick(f, p);
                boolean sent = kind != null && send(kind, p);
                last = sent ? kind : last;
                if (sent) {
                    came.merge(kind, 1, Integer::sum);
                }
                if (flood && !sent) {
                    fights.put(p.getUUID(), now - RESPITE + 200); // there was no way for it: again in a moment
                }
                if (sent && kind == Kind.FLOOD) {
                    all.stream().filter(other -> other.distanceTo(p) < GONE).forEach(other -> haunted.put(other.getUUID(), night()));
                }
                long next = now + (sent ? pause() : 200 + random.nextInt(200));
                for (ServerPlayer other : sent ? all : List.of(p)) {
                    if (other.distanceTo(p) < GONE) {
                        f.calm(other.getUUID(), Math.max(next, f.calm(other.getUUID())));
                    }
                }
            }
        }
    }

    private long night() {
        return level.getOverworldClockTime() / Frontier.DAY;
    }

    /** No night passes without the Flood for whoever is out in it: it comes early on, and other things after. */
    private boolean floodDue(Frontier f, ServerPlayer p) {
        long hour = level.getOverworldClockTime() % Frontier.DAY;
        return level.dimension() == Level.OVERWORLD && level.isDarkOutside() && Campaign.floodAllowed(level.getServer()) && hour > DUSK && hour < DAWN && haunted.getOrDefault(p.getUUID(), -1L) != night()
                && level.getGameTime() - fights.getOrDefault(p.getUUID(), -RESPITE) >= RESPITE && level.getBrightness(LightLayer.SKY, p.blockPosition()) > 0
                && !quiet(f, p.position());
    }

    private long pause() {
        float share = (level.isDarkOutside() ? 0.7f : 1.0f) * switch (HaloDifficulty.current(level.getDifficulty())) {
            case EASY -> 1.35f;
            case NORMAL -> 1.0f;
            case HEROIC -> 0.85f;
            case LEGENDARY -> 0.7f;
        };
        return (long) (BETWEEN * share * (0.6f + random.nextFloat() * 0.8f));
    }

    /** Somebody was in a fight: he gets a moment before the next. */
    public static void fought(ServerPlayer p) {
        ServerLevel level = p.level();
        if (!dev.halo3mc.arena.Arenas.apart(level)) {
            Frontier f = Frontier.of(level);
            of(level).fights.put(p.getUUID(), level.getGameTime());
            f.calm(p.getUUID(), Math.max(f.calm(p.getUUID()), level.getGameTime() + RESPITE));
        }
    }

    /** Whether there is enough going on around somebody as it is. */
    private boolean crowded(Frontier f, ServerPlayer p) {
        if (bands.stream().anyMatch(b -> !b.leaves && b.far(p.position()) < GONE) || Wars.in(level).stream().anyMatch(w -> w.near(p.position()))
                || f.nearest(p.position(), 110.0, s -> s.fighting() || s.manned && !s.done && !s.ours() && !s.foes.isEmpty()) != null) {
            return true;
        }
        int n = 0;
        for (HaloMobEntity m : level.getEntitiesOfClass(HaloMobEntity.class, p.getBoundingBox().inflate(90.0, 60.0, 90.0), LivingEntity::isAlive)) {
            n += m.team() == Team.UNSC && !m.engagesPlayer() ? 0 : 1;
        }
        return n >= ENOUGH;
    }

    /** How far the war has come here, from 0 to 4: with the days, and with what has been taken from the enemy. */
    private int stage(Frontier f) {
        return (int) Math.clamp(level.getOverworldClockTime() / (float) Frontier.DAY / 4.0f + f.taken * 0.7f + random.nextFloat() * 0.8f, 0.0f, 4.0f);
    }

    private Kind pick(Frontier f, ServerPlayer p) {
        Map<Kind, Integer> odds = new EnumMap<>(Kind.class);
        Vec3 at = p.position();
        if (level.dimension() == Level.NETHER) {
            return quiet(f, at) ? null : Kind.PARTY;
        }
        if (level.dimension() == Level.END) {
            return at.horizontalDistance() < 500.0 || quiet(f, at) || !Campaign.floodAllowed(level.getServer()) ? null : Kind.FLOOD;
        }
        if (level.dimension() != Level.OVERWORLD) {
            return null;
        }
        long day = level.getOverworldClockTime() / Frontier.DAY;
        int stage = stage(f);
        double deep = Pitch.ground(level, at.x, at.z) - at.y;
        if (deep > 14.0 && level.getBrightness(LightLayer.SKY, p.blockPosition()) == 0) {
            return stage >= 1 && !quiet(f, at) && random.nextInt(3) == 0 && Campaign.floodAllowed(level.getServer()) ? Kind.NEST : null;
        }
        odds.put(Kind.PASS, 12);
        if (!quiet(f, at)) {
            boolean dark = level.isDarkOutside();
            odds.put(Kind.SQUAD, dark ? 18 : 30);
            if (Campaign.marinesAllowed(level.getServer())) {
                odds.put(Kind.MARINES, dark ? 5 : 13);
                odds.put(Kind.SCOUTS, dark ? 3 : 8);
            }
            if ((day > 0 || f.taken > 0) && Campaign.elitesAllowed(level.getServer())) {
                odds.put(Kind.ELITES, dark ? 5 : 9);
            }
            if (dark && Campaign.floodAllowed(level.getServer())) {
                odds.put(Kind.FLOOD, day == 0 ? 14 : 42);
            }
            if (day > 0 || f.taken > 0) {
                odds.put(Kind.WHEELS, dark ? 6 : 14);
                odds.put(Kind.SHIP, dark ? 8 : 14);
                if (Campaign.marinesAllowed(level.getServer())) {
                    odds.put(Kind.SKIRMISH, 14);
                }
                if (!dark && raid == null && village(at) != null) {
                    odds.put(Kind.RAID, 18);
                }
            }
        }
        if (last != null && last != Kind.FLOOD) {
            odds.computeIfPresent(last, (k, n) -> Math.max(1, n / 3)); // not the same thing over and over
        }
        int all = random.nextInt(odds.values().stream().mapToInt(Integer::intValue).sum());
        for (var e : odds.entrySet()) {
            all -= e.getValue();
            if (all < 0) {
                return e.getKey();
            }
        }
        return null;
    }

    private BlockPos village(Vec3 near) {
        return level.getPoiManager().findClosest(t -> t.is(PoiTypes.MEETING), BlockPos.containing(near), 80, PoiManager.Occupancy.ANY).orElse(null);
    }

    /** Whether it is to be quiet there: somebody sleeps near, or it is one of our bases. */
    static boolean quiet(Frontier f, Vec3 at) {
        return f.bed(at, HOME) || f.nearest(at, BASE, Site::ours) != null;
    }

    // ------------------------------------------------------------------ who comes

    /** Has something come to somebody. @return whether there was room for it */
    public boolean send(Kind kind, ServerPlayer p) {
        Frontier f = Frontier.of(level);
        int stage = stage(f);
        return switch (kind) {
            case SQUAD -> walk(p, (random.nextInt(3) == 0 ? COVENANT_TOO : COVENANT).get(stage), 18.0 + random.nextDouble() * 16.0, false);
            case MARINES -> walk(p, OURS.get(random.nextInt(OURS.size())), 12.0 + random.nextDouble() * 12.0, false);
            case ELITES -> walk(p, elites(), 9.0 + random.nextDouble() * 9.0, false);
            case FLOOD -> walk(p, FLOOD.get(stage), 5.0 + random.nextDouble() * 8.0, true);
            case WHEELS -> wheels(p, stage < 2 || random.nextBoolean() ? stage < 1 ? List.of("ghost:grunt") : List.of("ghost:grunt", "ghost:grunt")
                    : random.nextBoolean() ? List.of("chopper:brute", "chopper:brute") : List.of("prowler:brute,brute_major,brute", "ghost:grunt"));
            case SCOUTS -> wheels(p, random.nextInt(3) == 0 ? List.of("mongoose:marine,marine", "mongoose:odst,odst") : random.nextInt(4) == 0 ? List.of("gauss_hog:marine,marine,marine_sgt")
                    : List.of("warthog:marine,marine,marine_sgt"));
            case SHIP -> ship(p, stage);
            case SKIRMISH -> skirmish(p, stage);
            case PASS -> pass(p);
            case NEST -> under(p, FLOOD.get(Math.min(stage, 3)), 20.0, 42.0);
            case PARTY -> under(p, BRUTES.get(stage), 26.0, 52.0);
            case RAID -> raid(p, stage);
        };
    }

    /** Now and then the Arbiter is with them, unless somebody plays him. */
    private List<String> elites() {
        List<String> who = new ArrayList<>(ELITES.get(random.nextInt(ELITES.size())));
        if (came.getOrDefault(Kind.ELITES, 0) > 0 && random.nextBoolean()
                && level.getServer().getPlayerList().getPlayers().stream().noneMatch(p -> HaloSpartanMode.who(p) == HaloSpartanMode.Appearance.ARBITER)) {
            who.addFirst("arbiter");
        }
        return who;
    }

    private boolean walk(ServerPlayer p, List<String> who, double by, boolean runs) {
        List<Vec3> way = way(p, by, 18.0, 0.0);
        if (way == null) {
            return false;
        }
        Band band = new Band(way, runs);
        band.muster(who, way.getFirst());
        return band.begin();
    }

    /** @param machines each with who sits in it: {@code warthog:marine,marine} */
    private boolean wheels(ServerPlayer p, List<String> machines) {
        List<Vec3> way = way(p, 22.0 + random.nextDouble() * 16.0, 26.0, 2.2);
        if (way == null) {
            return false;
        }
        Band band = new Band(way, true);
        Vec3 from = way.getFirst(), on = way.get(1).subtract(from).multiply(1.0, 0.0, 1.0).normalize();
        for (int i = 0; i < machines.size(); i++) {
            String[] one = machines.get(i).split(":");
            Vec3 at = ground(from.x - on.x * 9.0 * i, from.z - on.z * 9.0 * i);
            HaloVehicleEntity v = at == null ? null : Dropships.machine(level, one[0], at.add(0.0, 0.4, 0.0), (float) Math.toDegrees(Math.atan2(-on.x, on.z)));
            if (v != null) {
                band.add(v);
                Dropships.man(level, v, List.of(one[1].split(",")));
                v.crew().seated().forEach(band::add);
            }
        }
        return band.begin();
    }

    private boolean ship(ServerPlayer p, int stage) {
        Vec3 zone = Dropships.zone(level, p.position(), 42.0, 72.0);
        if (zone == null || quiet(Frontier.of(level), zone)) {
            return false;
        }
        String[] loads = {"grunts", "troops", "ghosts", "brutes", "hunters", "choppers", "wraith"};
        Vec3 past = p.position().add(zone.subtract(p.position()).yRot(random.nextBoolean() ? 1.2f : -1.2f).normalize().scale(14.0));
        Vec3 there = ground(past.x, past.z), off = ground(past.x * 2.0 - zone.x, past.z * 2.0 - zone.z);
        Band band = new Band(java.util.stream.Stream.of(there, off).filter(java.util.Objects::nonNull).toList(), false);
        Vec3 in = p.position().subtract(zone);
        HaloDropship ship = Dropships.send(level, "phantom", Team.COVENANT, zone, (float) Math.toDegrees(Math.atan2(-in.x, in.z)) + (random.nextFloat() - 0.5f) * 120.0f,
                Loads.of("phantom", loads[Math.min(loads.length - 1, random.nextInt(2 + stage))]), 50, band::add);
        return ship != null && band.begin();
    }

    private boolean skirmish(ServerPlayer p, int stage) {
        boolean flood = level.isDarkOutside() && Campaign.floodAllowed(level.getServer()) && random.nextInt(3) > 0;
        List<String> one = (flood ? FLOOD : COVENANT).get(stage), two = flood && random.nextBoolean() ? COVENANT.get(stage)
                : stage > 0 && random.nextInt(3) == 0 && Campaign.elitesAllowed(level.getServer()) ? elites() : OURS.get(random.nextInt(OURS.size()));
        for (int i = 0; i < 12; i++) {
            double a = random.nextDouble() * Math.PI * 2.0, far = Math.min(reach() - 14.0, 62.0 + random.nextDouble() * 22.0), b = random.nextDouble() * Math.PI;
            Vec3 mid = ground(p.getX() + Math.cos(a) * far, p.getZ() + Math.sin(a) * far);
            Vec3 left = mid == null ? null : ground(mid.x + Math.cos(b) * 17.0, mid.z + Math.sin(b) * 17.0);
            Vec3 right = mid == null ? null : ground(mid.x - Math.cos(b) * 17.0, mid.z - Math.sin(b) * 17.0);
            if (left == null || right == null || Math.abs(left.y - right.y) > 7.0 || i < 8 && (sees(p, left) || sees(p, right)) || quiet(Frontier.of(level), mid)) {
                continue;
            }
            Band red = new Band(List.of(mid), true), blue = new Band(List.of(mid), true);
            red.muster(one, left);
            blue.muster(two, right);
            return red.begin() & blue.begin();
        }
        return false;
    }

    private boolean pass(ServerPlayer p) {
        boolean ours = random.nextInt(3) == 0;
        float bearing = random.nextFloat() * 360.0f;
        Vec3 over = p.position().add((random.nextDouble() - 0.5) * 70.0, 0.0, (random.nextDouble() - 0.5) * 70.0);
        over = new Vec3(over.x, Math.max(p.getY(), Pitch.ground(level, over.x, over.z)), over.z);
        double high = 34.0 + random.nextDouble() * 16.0;
        boolean any = Dropships.pass(level, ours ? "pelican" : "phantom", ours ? Team.UNSC : Team.COVENANT, over, high, bearing) != null;
        if (any && random.nextBoolean()) {
            Vec3 beside = over.add(Vec3.directionFromRotation(0.0f, bearing + 125.0f).scale(30.0));
            Dropships.pass(level, ours ? "pelican" : "phantom", ours ? Team.UNSC : Team.COVENANT, beside, high + 5.0, bearing);
        }
        return any;
    }

    /** Where there is no sky: they come from a dark corner not far off. */
    private boolean under(ServerPlayer p, List<String> who, double least, double most) {
        for (int i = 0; i < 220; i++) {
            double a = random.nextDouble() * Math.PI * 2.0, far = least + random.nextDouble() * (most - least);
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(Mth.floor(p.getX() + Math.cos(a) * far), Mth.floor(p.getY() + (random.nextDouble() - 0.4) * 22.0),
                    Mth.floor(p.getZ() + Math.sin(a) * far));
            if (level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) == null) {
                continue;
            }
            for (int up = 0; up < 14 && !level.getBlockState(at).getCollisionShape(level, at).isEmpty(); up++) {
                at.move(0, 1, 0);
            }
            for (int down = 0; down < 12 && level.getBlockState(at).getCollisionShape(level, at).isEmpty() && level.getFluidState(at).isEmpty(); down++) {
                at.move(0, -1, 0);
            }
            Vec3 floor = Vec3.atBottomCenterOf(at.immutable().above());
            if (level.getBlockState(at).getCollisionShape(level, at).isEmpty() || !level.getFluidState(at).isEmpty() || !level.noCollision(AABB.ofSize(floor.add(0.0, 1.6, 0.0), 1.6, 3.0, 1.6))
                    || level.dimension() == Level.OVERWORLD && level.getBrightness(LightLayer.BLOCK, at.above()) > 3 || sees(p, floor)) {
                continue;
            }
            Band band = new Band(List.of(p.position()), true);
            band.muster(who, floor);
            return band.begin();
        }
        return false;
    }

    // ------------------------------------------------------------------ ways

    /** How far off somebody can come from and still move. */
    private double reach() {
        return Math.clamp(level.getServer().getPlayerList().getSimulationDistance() * 16.0 - 28.0, 48.0, 96.0);
    }

    /** The ground at a place that is there and not under water, or null. */
    private Vec3 ground(double x, double z) {
        if (level.getChunkSource().getChunkNow(Mth.floor(x) >> 4, Mth.floor(z) >> 4) == null || !level.getWorldBorder().isWithinBounds(x, z)) {
            return null;
        }
        double y = Pitch.ground(level, x, z);
        BlockPos below = BlockPos.containing(x, y - 0.5, z);
        return y <= level.getMinY() + 1 || !level.getFluidState(below).isEmpty() ? null : new Vec3(Mth.floor(x) + 0.5, y, Mth.floor(z) + 0.5);
    }

    private boolean sees(ServerPlayer p, Vec3 at) {
        Vec3 eye = p.getEyePosition(), to = at.add(0.0, 1.4, 0.0);
        return to.subtract(eye).normalize().dot(p.getLookAngle()) > 0.3 && level.clip(new ClipContext(eye, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
    }

    /**
     * A way over the land past somebody: from out of sight on one side to out of sight on the other.
     *
     * @param by    how close it leads past him
     * @param step  from one place on it to the next
     * @param steep the highest step on it, 0 for any
     * @return its places, or null when there is none
     */
    private List<Vec3> way(ServerPlayer p, double by, double step, double steep) {
        Frontier f = Frontier.of(level);
        List<Vec3> best = null;
        double most = -1.0;
        for (int i = 0; i < 14; i++) {
            double a = random.nextDouble() * Math.PI * 2.0, turn = (random.nextBoolean() ? 1.0 : -1.0) * (1.2 + random.nextDouble() * 0.5);
            Vec3 from = p.position().add(out(a, reach() * (0.8 + random.nextDouble() * 0.2)));
            Vec3 past = p.position().add(out(a + turn, by)), to = p.position().add(out(a + Math.PI - turn * random.nextDouble() * 0.4, reach()));
            List<Vec3> way = new ArrayList<>();
            int legs = Mth.ceil(from.distanceTo(past) / step), more = Mth.ceil(past.distanceTo(to) / step), missing = 0;
            for (int k = 0; k <= legs + more; k++) {
                Vec3 at = k <= legs ? from.lerp(past, k / (double) legs) : past.lerp(to, (k - legs) / (double) more);
                Vec3 on = null;
                for (int side = 0; side < 5 && on == null; side++) {
                    Vec3 off = out(a + Math.PI * 0.5, (side + 1) / 2 * 7.0 * (side % 2 == 0 ? 1.0 : -1.0));
                    on = ground(at.x + off.x, at.z + off.z);
                    on = on == null || quiet(f, on) ? null : on;
                }
                if (on == null && k == 0) {
                    break;
                } else if (on == null) {
                    missing++;
                } else {
                    way.add(on);
                }
            }
            if (way.size() < 3 || missing > way.size() / 2 || steep > 0.0 && !drivable(way, steep)) {
                continue;
            }
            double worth = (sees(p, way.getFirst()) ? 0.0 : 10.0) + random.nextDouble() - missing;
            if (worth > most) {
                most = worth;
                best = way;
            }
        }
        return best;
    }

    private static Vec3 out(double a, double far) {
        return new Vec3(Math.cos(a) * far, 0.0, Math.sin(a) * far);
    }

    private boolean drivable(List<Vec3> way, double steep) {
        int bad = 0, all = 0;
        for (int i = 1; i < way.size(); i++) {
            Vec3 a = way.get(i - 1), b = way.get(i);
            double was = a.y;
            for (double t = 3.0; t < a.distanceTo(b); t += 3.0) {
                Vec3 at = a.lerp(b, t / a.distanceTo(b));
                Vec3 on = ground(at.x, at.z);
                all++;
                bad += on == null || Math.abs(on.y - was) > steep ? 1 : 0;
                was = on == null ? was : on.y;
            }
        }
        return bad <= all / 12;
    }

    // ------------------------------------------------------------------ one of them

    /** Some who go somewhere together. */
    private final class Band {
        private final List<UUID> who = new ArrayList<>();
        private final List<HaloVehicleEntity> rides = new ArrayList<>();
        private final Map<UUID, Integer> missed = new HashMap<>();
        private final boolean runs;
        private List<Vec3> way;
        private int at;
        private UUID leader;
        private Vec3 was = Vec3.ZERO;
        private int stands;
        private int stuck;
        private int age;
        private boolean leaves;

        Band(List<Vec3> way, boolean runs) {
            this.way = way;
            this.runs = runs;
        }

        boolean has(Entity e) {
            return who.contains(e.getUUID()) || rides.contains(e);
        }

        void add(Entity e) {
            e.addTag(TAG);
            if (e instanceof HaloVehicleEntity v) {
                rides.add(v);
            } else if (e instanceof HaloMobEntity) {
                who.add(e.getUUID());
            }
        }

        /** Puts them on the ground around a place, each where there is room for him. */
        void muster(List<String> all, Vec3 middle) {
            for (int i = 0; i < all.size(); i++) {
                for (int k = 0; k < 10; k++) {
                    double a = i * 2.4 + k, far = i == 0 && k == 0 ? 0.0 : 1.6 + 0.7 * Math.sqrt(i) + k * 0.4;
                    double x = middle.x + Math.cos(a) * far, z = middle.z + Math.sin(a) * far;
                    boolean open = level.dimension() != Level.NETHER && Math.abs(Pitch.ground(level, x, z) - middle.y) < 4.0;
                    Vec3 at = new Vec3(x, open ? Pitch.ground(level, x, z) : middle.y, z);
                    HaloMobEntity mob = HaloWeapons.spawnFaction(level, all.get(i).replace("+", ""), at.add(0.0, 0.05, 0.0));
                    if (mob == null) {
                        break;
                    }
                    if (all.get(i).startsWith("+")) {
                        mob.befriend();
                    }
                    if (!level.noCollision(mob) || Hulls.fills(mob, at.x, at.y + 0.1, at.z, 0.0) || !level.getFluidState(mob.blockPosition()).isEmpty()) {
                        mob.discard();
                        continue;
                    }
                    if (mob.flies()) {
                        mob.setPos(at.add(0.0, 2.5, 0.0));
                    }
                    add(mob);
                    break;
                }
            }
        }

        boolean begin() {
            if (who.isEmpty()) {
                rides.forEach(Entity::discard);
                return false;
            }
            bands.add(this);
            return true;
        }

        private List<HaloMobEntity> here() {
            List<HaloMobEntity> out = new ArrayList<>();
            who.removeIf(id -> {
                if (!(level.getEntity(id) instanceof HaloMobEntity mob)) {
                    return missed.merge(id, 1, Integer::sum) > 20;
                }
                missed.remove(id);
                if (!mob.isAlive() || mob.joined()) {
                    mob.removeTag(TAG); // somebody has asked him along: he is not ours to send away any more
                    return true;
                }
                out.add(mob);
                return false;
            });
            return out;
        }

        double far(Vec3 from) {
            double least = Double.MAX_VALUE;
            for (UUID id : who) {
                Entity e = level.getEntity(id);
                least = e == null ? least : Math.min(least, e.position().distanceTo(from));
            }
            return least;
        }

        /** False when there is nobody left of them. */
        boolean tick(Frontier f, List<ServerPlayer> all) {
            List<HaloMobEntity> here = here();
            if (who.isEmpty()) {
                rides.forEach(v -> v.removeTag(TAG)); // whoever finds them may have them
                return false;
            }
            if (here.isEmpty()) {
                return true;
            }
            age++;
            if (here.stream().anyMatch(m -> m.getVehicle() instanceof HaloDropship || m.getVehicle() instanceof HaloVehicleEntity v && v.hooked())) {
                return true; // still on their way down
            }
            HaloMobEntity lead = leader != null && level.getEntity(leader) instanceof HaloMobEntity m && m.isAlive() && here.contains(m) ? m : null;
            if (lead == null) {
                lead = here.getFirst();
                leader = lead.getUUID();
                for (HaloMobEntity m : here) {
                    m.setSquadLeader(m == lead ? null : leader);
                }
            }
            double near = Double.MAX_VALUE;
            boolean seen = false;
            for (ServerPlayer p : all) {
                double far = far(p.position());
                near = Math.min(near, far);
                seen |= far < GONE && here.stream().anyMatch(m -> sees(p, m.position()));
            }
            if (near > GONE || (leaves || age > 60 * 12) && near > UNSEEN && !seen) {
                here.forEach(Entity::discard);
                rides.stream().filter(v -> v.isAlive() && v.crew().seated().stream().noneMatch(e -> e instanceof ServerPlayer)).forEach(Entity::discard);
                return false;
            }
            if (here.stream().anyMatch(m -> m.getTarget() != null)) {
                stands = 0;
                return true;
            }
            for (HaloMobEntity m : here) {
                if (m == lead || m.getVehicle() instanceof HaloVehicleEntity v && v.crew().at(0) == m) {
                    goes(m, m == lead, all);
                }
            }
            return true;
        }

        private void goes(HaloMobEntity m, boolean leads, List<ServerPlayer> all) {
            boolean drives = m.isPassenger();
            if (m.getVehicle() instanceof HaloDropship || m.getVehicle() instanceof HaloVehicleEntity v && v.hooked()) {
                return;
            }
            Vec3 to = at < way.size() ? way.get(at) : null;
            if (leads) {
                stands = m.position().distanceTo(was) < 1.5 ? stands + 1 : 0;
                was = stands == 0 ? m.position() : was;
                boolean lost = stands > 14;
                if (to != null && (to.subtract(m.position()).horizontalDistance() < (drives ? 20.0 : 5.0) || lost)) {
                    at++;
                    stuck += lost ? 1 : 0;
                    stands = 0;
                    to = at < way.size() ? way.get(at) : null;
                }
                if (to == null || stuck > 3) {
                    leaves = true;
                    if (stuck <= 8) {
                        away(m, all);
                        to = at < way.size() ? way.get(at) : null;
                    } else if (age % 30 != 0) {
                        return;
                    }
                }
            }
            if (to != null && (m.ordered() == null || m.ordered().distanceTo(to) > 1.0)) {
                if (runs || leaves) {
                    m.order(to);
                } else {
                    m.march(to);
                }
            }
        }

        /** They have been where they were going: off to where nobody is. */
        private void away(HaloMobEntity m, List<ServerPlayer> all) {
            Vec3 from = all.isEmpty() ? m.position().add(1.0, 0.0, 0.0) : all.stream().min(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(m))).get().position();
            Vec3 off = m.position().subtract(from).multiply(1.0, 0.0, 1.0).normalize();
            List<Vec3> on = new ArrayList<>();
            for (int i = 1; i < 6; i++) {
                for (float turn : new float[] {0.0f, 0.5f, -0.5f, 1.0f, -1.0f}) {
                    Vec3 step = off.yRot(turn).scale(i * 18.0);
                    Vec3 at = ground(m.getX() + step.x, m.getZ() + step.z);
                    if (at != null && Math.abs(at.y - m.getY()) < 10.0 + i * 4.0) {
                        on.add(at);
                        break;
                    }
                }
            }
            way = on;
            at = 0;
            stuck++;
        }
    }

    // ------------------------------------------------------------------ a village

    /** The Covenant come for a village, and the UNSC for the Covenant. */
    private final class Raid {
        private final BlockPos bell;
        private final Band foes;
        private int clock;
        private final int villagers;

        Raid(BlockPos bell, Band foes) {
            this.bell = bell;
            this.foes = foes;
            villagers = alive();
        }

        private int alive() {
            return level.getEntitiesOfClass(AbstractVillager.class, new AABB(bell).inflate(64.0, 32.0, 64.0), LivingEntity::isAlive).size();
        }

        private void tell(List<ServerPlayer> all, String what) {
            for (ServerPlayer p : all) {
                if (p.position().distanceTo(Vec3.atCenterOf(bell)) < 120.0) {
                    FrontierNet.happens(p, what, null);
                }
            }
        }

        boolean tick(List<ServerPlayer> all) {
            clock++;
            if (all.stream().noneMatch(p -> p.position().distanceTo(Vec3.atCenterOf(bell)) < GONE)) {
                return false;
            }
            int left = foes.here().size();
            if (clock > 40 && villagers > 0 && alive() == 0) {
                tell(all, "raid_lost");
                return false;
            }
            if (clock > 25 && left == 0) {
                tell(all, "raid_over");
                for (ServerPlayer p : all) {
                    if (p.position().distanceTo(Vec3.atCenterOf(bell)) < 90.0) {
                        p.addEffect(new MobEffectInstance(MobEffects.HERO_OF_THE_VILLAGE, 20 * 60 * 20, Math.min(2, HaloDifficulty.current(level.getDifficulty()).ordinal() / 2)));
                    }
                }
                return false;
            }
            return clock < 60 * 8;
        }
    }

    private boolean raid(ServerPlayer p, int stage) {
        BlockPos bell = village(p.position());
        Vec3 mid = bell == null ? null : ground(bell.getX(), bell.getZ());
        Vec3 zone = mid == null ? null : Dropships.zone(level, mid, 24.0, 46.0);
        if (zone == null) {
            return false;
        }
        Band foes = new Band(List.of(mid), true);
        Vec3 in = mid.subtract(zone);
        float bearing = (float) Math.toDegrees(Math.atan2(-in.x, in.z));
        if (Dropships.send(level, "phantom", Team.COVENANT, zone, bearing + random.nextFloat() * 80.0f - 40.0f, Loads.of("phantom", stage < 1 ? "grunts" : stage < 3 ? "troops" : "brutes"), 40,
                foes::add) == null || !foes.begin()) {
            return false;
        }
        if (stage >= 2) {
            Vec3 second = Dropships.zone(level, mid, 26.0, 52.0);
            if (second != null && second.distanceTo(zone) > 26.0) {
                Dropships.send(level, "phantom", Team.COVENANT, second, bearing + 180.0f, Loads.of("phantom", stage < 4 ? "ghosts" : "choppers"), 40, foes::add);
            }
        }
        raid = new Raid(bell, foes);
        raid.tell(level.players(), "raid");
        later.add(new Later(level.getGameTime() + 20 * 22, () -> {
            Vec3 land = Dropships.zone(level, mid, 18.0, 44.0);
            Band ours = new Band(List.of(mid), true);
            if (land != null && Dropships.send(level, "pelican", Team.UNSC, land, random.nextFloat() * 360.0f, Loads.of("pelican", random.nextInt(3) == 0 ? "odst" : "marines"), 60, ours::add) != null) {
                ours.begin();
            }
        }));
        return true;
    }

    // ------------------------------------------------------------------ for whoever asks

    public String describe() {
        StringBuilder out = new StringBuilder(bands.size() + " about, so far " + came);
        for (ServerPlayer p : level.players()) {
            out.append(", next for ").append(p.getScoreboardName()).append(" in ").append((Frontier.of(level).calm(p.getUUID()) - level.getGameTime()) / 20).append(" s");
        }
        for (Band b : bands) {
            out.append('\n').append(b.who.size()).append(b.rides.isEmpty() ? "" : " with " + b.rides.size() + " machines").append(b.leaves ? ", leaving" : ", place " + b.at + " of " + b.way.size());
            if (b.leader != null && level.getEntity(b.leader) instanceof HaloMobEntity m) {
                out.append(", ").append(m.faction().id()).append(" at ").append(m.blockPosition().toShortString());
            }
        }
        return out.toString();
    }
}
