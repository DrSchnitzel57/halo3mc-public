package dev.halo3mc.match;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.arena.Chart;
import dev.halo3mc.arena.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Battle royale: a great many fall out of orbit onto a wide piece of land with empty hands, a ring closes about them, and
 * the last one or the last squad wins. Only what is near a player is really there; the others are kept by {@link Unseen}.
 */
final class Royale extends Mode {
    static final String KIND = "royale";

    /**
     * One go of the ring.
     *
     * @param waits  seconds until it begins to close
     * @param closes seconds that takes
     * @param share  how much of the land it leaves, across
     * @param burns  Halo points a second it costs to be outside
     */
    private record Phase(int waits, int closes, double share, float burns) {
    }

    private static final Phase[] PHASES = {new Phase(200, 130, 0.62, 4), new Phase(140, 95, 0.38, 6), new Phase(100, 75, 0.22, 9), new Phase(75, 60, 0.12, 13), new Phase(50, 45, 0.055, 18),
            new Phase(40, 60, 0.0, 30)};
    /** From how high above the ground they fall, in blocks. */
    private static final double HIGH = 210.0;
    /** Seconds somebody stands at a friend's marker to have him back, and until he is. */
    private static final int CALLS = 5, COMES = 4;
    private static final TicketType AHEAD = new TicketType(0L, TicketType.FLAG_LOADING);
    private static final Traits BARE = Traits.of(JsonParser.parseString("{\"all\":{\"initial_primary_weapon\":\"none\",\"initial_secondary_weapon\":\"none\",\"initial_grenade_count\":\"0\"}}").getAsJsonObject());

    final Field land;
    final Stash stash;
    private final Unseen unseen;
    /** How many stand together: 1 for everybody on his own. */
    final int size;
    int phase;
    /** Whether it is closing just now. */
    boolean closing;
    private long turns;
    /** The ring now, where it was when it began to close, and where it goes. */
    double x, z, wide;
    private double fromX, fromZ, fromWide;
    double nextX, nextZ, nextWide;
    long began;
    /** Where each squad falls from. */
    private final Map<Integer, Vec3> doors = new HashMap<>();
    /** Pods on their way down, by who is in them. */
    private final Map<Seat, Pod> pods = new HashMap<>();
    private final List<Pod> drops = new ArrayList<>();
    /** Where somebody fell whom his friends can bring back, and for how long one has stood there, in ticks. */
    private final Map<Seat, Vec3> fallen = new HashMap<>();
    private final Map<Seat, Integer> called = new HashMap<>();
    private Vec3 supply;
    private long supplied;
    private int crews, gone;
    /** Squads that are out of it. */
    private final java.util.Set<Integer> outs = new java.util.HashSet<>();
    private final List<ChunkPos> ahead = new ArrayList<>();
    private long lonely;
    /** Another pair of eyes besides the players', so that everything about them is really there; for tests. */
    java.util.function.Supplier<Vec3> watcher;

    Royale(Match match) {
        super(match);
        land = match.field;
        size = Math.max(1, match.rules.whole("squad", 1));
        stash = land == null || land.chart == null ? null : new Stash(match.level, land, match.random);
        unseen = new Unseen(this);
        if (stash != null) {
            x = nextX = land.x;
            z = nextZ = land.z;
            wide = nextWide = land.reach;
            stash.plan(match.setup.places(), match.setup.bases());
        }
    }

    static List<Variant> variants() {
        String[][] all = {{"Battle Royale", "Fifty fall out of orbit with empty hands. The last one alive wins.", "1", "50"},
                {"Squads of Four", "Four stand together. Whoever falls can be brought back where he fell. The last squad wins.", "4", "52"},
                {"Pairs", "You and somebody who watches your back.", "2", "50"},
                {"A Hundred", "Twice as many on a land twice as large.", "1", "100"},
                {"Twenty-five Squads", "A hundred in squads of four.", "4", "100"}};
        List<Variant> out = new ArrayList<>();
        for (String[] v : all) {
            JsonObject o = JsonParser.parseString("{\"miscellaneous_options\":{\"number_of_rounds\":1,\"round_time_limit\":0},"
                    + "\"respawn_options\":{\"respawn_time\":5,\"lives_per_round\":1},\"map_override_options\":{\"flags\":[\"grenades on map\"],\"player_traits_name\":\"default\","
                    + "\"red_powerup_traits_name\":\"powerup_overshield\",\"blue_powerup_traits_name\":\"powerup_camo\",\"red_powerup_duration\":5,\"blue_powerup_duration\":30},\"score_to_win\":0}")
                    .getAsJsonObject();
            o.addProperty("title", v[0]);
            o.addProperty("about", v[1]);
            o.addProperty("squad", Integer.parseInt(v[2]));
            o.addProperty("places", Integer.parseInt(v[3]));
            out.add(new Variant(KIND, out.size(), o));
        }
        return out;
    }

    @Override
    boolean fits() {
        return stash != null;
    }

    // ------------------------------------------------------------------ who stands with whom

    /** People first and together, bots after them. */
    private void crews() {
        List<Seat> all = new ArrayList<>(match.seats.stream().filter(s -> s.here).toList());
        all.sort(java.util.Comparator.comparing(s -> s.bot));
        for (int i = 0; i < all.size(); i++) {
            all.get(i).pack = i / size;
            all.get(i).crew = size == 1 ? -1 : i / size % 8;
        }
        crews = (all.size() + size - 1) / size;
    }

    List<Seat> crew(Seat of) {
        return match.seats.stream().filter(s -> s.here && s.pack == of.pack).toList();
    }

    /** Whether somebody is still in it, or on his way back. */
    static boolean in(Seat s) {
        return s.here && (s.alive() || s.away || s.back > 0 && s.back != Long.MAX_VALUE);
    }

    /** How many are left. */
    int left() {
        return (int) match.seats.stream().filter(Royale::in).count();
    }

    private Vec3 door(Seat seat) {
        if (seat.pack < 0) {
            crews();
        }
        return doors.computeIfAbsent(seat.pack, k -> {
            if (land.gate != null && crew(seat).stream().anyMatch(s -> !s.bot)) {
                // Players come down where the land is there already, side by side if they are no friends.
                double a = k * 2.4, far = k == 0 ? 0.0 : 40.0 + k * 8.0;
                return new Vec3(land.gate.getX() + 0.5 + Math.cos(a) * far, land.gate.getY() + HIGH, land.gate.getZ() + 0.5 + Math.sin(a) * far);
            }
            Vec3 at = stash.place(land.x, land.z, land.reach * 0.8, 0.0, 200.0);
            at = at == null ? new Vec3(land.x + 0.5, land.height(land.x, land.z), land.z + 0.5) : at;
            return new Vec3(at.x, at.y + HIGH, at.z);
        });
    }

    @Override
    Vec3 looks(Seat seat) {
        if (match.stage != Match.Stage.COUNT) {
            return seat.diedAt == null ? null : seat.diedAt.add(0.0, 9.0, 0.0);
        }
        Vec3 at = door(seat);
        if (!seat.bot) {
            // The land below him is made while everybody waits.
            ChunkPos c = new ChunkPos(Mth.floor(at.x) >> 4, Mth.floor(at.z) >> 4);
            match.level.getChunkSource().addTicketWithRadius(AHEAD, c, 9);
            ahead.add(c);
        }
        return at;
    }

    /** Whether there is something below whoever falls. */
    @Override
    boolean ready() {
        for (ChunkPos c : ahead) {
            for (int i = 0; i < 121; i++) {
                if (match.level.getChunkSource().getChunkNow(c.x() + i % 11 - 5, c.z() + i / 11 - 5) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ the way down

    @Override
    void begin() {
        crews();
        match.seats.forEach(s -> s.score = crews - 1); // as long as he is in it he may still be the first
        began = turns = match.now();
        phase = 0;
        next();
        log();
    }

    @Override
    boolean open() {
        return false;
    }

    @Override
    Traits traits(Seat seat) {
        return BARE;
    }

    @Override
    Spawns.Place start(Seat seat, boolean first) {
        Vec3 at = door(seat);
        List<Seat> crew = crew(seat);
        int n = Math.max(0, crew.indexOf(seat));
        if (!first) {
            Seat friend = crew.stream().filter(Seat::alive).findFirst().orElse(null);
            Vec3 near = friend == null ? seat.diedAt : friend.body.position();
            at = near == null ? at : new Vec3(near.x, Math.max(land.height(near.x, near.z), near.y) + HIGH * 0.6, near.z);
        }
        double a = n * Math.PI * 2.0 / Math.max(1, size);
        at = size == 1 ? at : at.add(Math.cos(a) * 9.0, n * 4.0, Math.sin(a) * 9.0);
        return new Spawns.Place(at, (float) Math.toDegrees(Math.atan2(-(land.x - at.x), land.z - at.z)));
    }

    @Override
    boolean unseen(Seat seat, Spawns.Place at) {
        // Bots come down like everybody else, but only those somebody could see have a pod.
        unseen.falls(seat, at.at());
        return true;
    }

    /** A player is set down up there: into a pod with him. */
    @Override
    void back(Seat seat) {
        if (seat.bot || seat.body == null) {
            return;
        }
        ServerPlayer p = (ServerPlayer) seat.body;
        Pod pod = Pod.drop(match.level, p.position(), p.getYRot(), null, false, gone -> {
            pods.remove(seat);
            if (seat.body == p && p.isAlive()) {
                Vec3 out = Unseen.stand(match.level, gone.before());
                p.teleportTo(match.level, out.x, out.y + 0.1, out.z, java.util.Set.of(), gone.yaw(), 0.0f, true);
                p.resetFallDistance();
            }
        });
        p.teleportTo(match.level, p.getX(), p.getY(), p.getZ(), java.util.Set.of(), p.getYRot(), 42.0f, true); // the land is down there
        p.startRiding(pod, true, true);
        pods.put(seat, pod);
        fallen.remove(seat);
        called.remove(seat);
    }

    Pod pod(Seat seat) {
        return pods.get(seat);
    }

    // ------------------------------------------------------------------ the ring

    Phase now() {
        return PHASES[Math.min(phase, PHASES.length - 1)];
    }

    /** Where the ring goes next: somewhere within it, on dry land if there is any. */
    private void next() {
        nextWide = land.reach * now().share;
        for (int i = 0; i < 40; i++) {
            double a = match.random.nextDouble() * Math.PI * 2.0, far = Math.sqrt(match.random.nextDouble()) * (wide - nextWide) * 0.85;
            nextX = x + Math.cos(a) * far;
            nextZ = z + Math.sin(a) * far;
            if (land.chart.kind(nextX, nextZ) != Chart.WATER) {
                break;
            }
        }
    }

    private void log() {
        dev.halo3mc.Halo3Mod.LOGGER.info("{}: ring {} is {} about {} {} and goes to {} about {} {}, {} left", match.rules.title, phase, Math.round(wide), Math.round(x), Math.round(z), Math.round(nextWide), Math.round(nextX),
                Math.round(nextZ), left());
    }

    private void ring(long now) {
        if (phase >= PHASES.length) {
            return;
        }
        Phase p = now();
        long since = now - turns;
        if (!closing && since >= p.waits * 20L) {
            closing = true;
            turns = now;
            fromX = x;
            fromZ = z;
            fromWide = wide;
            MatchNet.happens(match, "ring closes", null, null);
        } else if (closing) {
            double share = Math.min(1.0, since / (p.closes * 20.0));
            x = Mth.lerp(share, fromX, nextX);
            z = Mth.lerp(share, fromZ, nextZ);
            wide = Mth.lerp(share, fromWide, nextWide);
            if (share >= 1.0) {
                closing = false;
                turns = now;
                phase++;
                if (phase < PHASES.length) {
                    next();
                    log();
                    MatchNet.happens(match, "ring set", null, null, phase);
                }
            }
        }
        if (!closing && phase > 0 && phase < PHASES.length - 1 && supplied < phase && since > 200) {
            supplied = phase;
            drops();
        }
    }

    boolean outside(Vec3 at) {
        return Math.hypot(at.x - x, at.z - z) > wide;
    }

    float burns() {
        return PHASES[Math.min(phase, PHASES.length - 1)].burns;
    }

    /** The best there is comes down somewhere within the next ring, and everybody knows where. */
    private void drops() {
        Vec3 at = stash.place(nextX, nextZ, nextWide * 0.8, 0.0, 12.0);
        if (at == null) {
            return;
        }
        supply = at;
        MatchNet.happens(match, "supply drop", null, null);
        if (seen(at, 220.0)) {
            drops.add(Pod.drop(match.level, at.add(0.0, HIGH * 0.8, 0.0), match.random.nextInt(4) * 90.0f, at, true, pod -> {
                supply = pod.position();
                stash.supply(pod.position());
            }));
        } else {
            stash.supply(at);
        }
    }

    boolean seen(Vec3 at, double far) {
        return eyes().stream().anyMatch(p -> Math.hypot(p.x - at.x, p.z - at.z) < far);
    }

    /** From where anybody looks. */
    List<Vec3> eyes() {
        List<Vec3> out = new ArrayList<>(match.level.players().stream().map(ServerPlayer::position).toList());
        if (watcher != null) {
            out.add(watcher.get());
        }
        return out;
    }

    // ------------------------------------------------------------------ every tick

    @Override
    void tick() {
        long now = match.now();
        ring(now);
        if (now - began == 400 && !ahead.isEmpty()) {
            ahead.forEach(c -> match.level.getChunkSource().removeTicketWithRadius(AHEAD, c, 9));
            ahead.clear();
        }
        if (now % 5 == 0) {
            stash.tick(eyes());
            if (supply != null && stash.nearest(supply, 6.0, false) == null && drops.stream().noneMatch(d -> !d.isRemoved())) {
                supply = null; // somebody has been there
            }
        }
        unseen.tick(now);
        if (now % 20 == 0) {
            burn();
        }
        calls();
        // A player whose friends are still about may be back any moment.
        if (watcher == null && match.seats.stream().noneMatch(s -> !s.bot && s.here && (in(s) || crew(s).stream().anyMatch(Royale::in)))) {
            lonely++;
        } else {
            lonely = 0;
        }
        out();
    }

    /** Whether nobody but bots is left in it, so that it may come to its end quickly. */
    boolean hurries() {
        return lonely > 160;
    }

    private void burn() {
        for (Seat s : match.seats) {
            if (s.alive() && !pods.containsKey(s) && outside(s.body.position())) {
                LivingEntity who = s.body;
                who.hurtServer(match.level, match.level.damageSources().outOfBorder(), burns() / 45.0f * 20.0f);
            }
        }
    }

    /** Squads nobody is left of. */
    private void out() {
        for (Seat s : match.seats) {
            if (s.here && s.pack >= 0 && !outs.contains(s.pack) && !in(s) && crew(s).stream().noneMatch(Royale::in)) {
                int place = gone++;
                outs.add(s.pack);
                for (Seat c : crew(s)) {
                    c.score = place;
                    fallen.remove(c);
                }
                if (crews - gone > 1 && match.seats.stream().anyMatch(o -> !o.bot && o.pack == s.pack)) {
                    MatchNet.happens(match, "squad out", s, null, Math.min(100, crews - place));
                }
            }
        }
    }

    // ------------------------------------------------------------------ bringing somebody back

    @Override
    void died(Seat victim, Seat killer, Feats.How how) {
        unseen.forget(victim);
        pods.remove(victim);
        if (size > 1 && phase < PHASES.length - 2 && victim.diedAt == null && victim.body != null) {
            victim.diedAt = victim.body.position();
        }
        if (size > 1 && phase < PHASES.length - 2 && crew(victim).stream().anyMatch(s -> s != victim && in(s))) {
            Vec3 at = victim.body != null ? victim.body.position() : victim.diedAt;
            if (at != null) {
                fallen.put(victim, at);
            }
        }
    }

    private void calls() {
        for (Map.Entry<Seat, Vec3> f : List.copyOf(fallen.entrySet())) {
            Seat s = f.getKey();
            if (in(s) || phase >= PHASES.length - 2) {
                fallen.remove(s);
                called.remove(s);
                continue;
            }
            boolean helps = crew(s).stream().anyMatch(c -> c.alive() && !c.body.isPassenger() && c.body.position().distanceTo(f.getValue()) < 3.2);
            int so = Math.max(0, called.getOrDefault(s, 0) + (helps ? 1 : -2));
            called.put(s, so);
            if (so >= CALLS * 20) {
                fallen.remove(s);
                called.remove(s);
                s.lives = 0;
                s.back = match.now() + COMES * 20;
                MatchNet.happens(match, "friend back", s, null);
            }
        }
    }

    // ------------------------------------------------------------------ how it ends

    @Override
    boolean done() {
        return match.now() - began > 100 && match.seats.stream().filter(Royale::in).mapToInt(s -> s.pack).distinct().count() <= 1;
    }

    @Override
    void end() {
        match.seats.forEach(s -> s.away = false);
        pods.values().forEach(net.minecraft.world.entity.Entity::discard);
        drops.forEach(net.minecraft.world.entity.Entity::discard);
        pods.clear();
        drops.clear();
        fallen.clear();
        unseen.clear();
        stash.clear();
        ahead.forEach(c -> match.level.getChunkSource().removeTicketWithRadius(AHEAD, c, 9));
        ahead.clear();
    }

    /** While fewer are left than there should be, bots leave each other alone and miss more often: it is not to be over before it is due. */
    @Override
    double shy() {
        return 14.0 + 24.0 * unseen.pace();
    }

    @Override
    float between() {
        return 0.12f + 0.88f * unseen.pace();
    }

    @Override
    int lies() {
        return 3600;
    }

    @Override
    int clock() {
        if (phase >= PHASES.length) {
            return -1;
        }
        return (int) Math.max(0, (closing ? now().closes : now().waits) * 20L - (match.now() - turns));
    }

    @Override
    String note() {
        return left() + " left   " + (phase >= PHASES.length ? "No way out" : closing ? "Ring is closing" : "Ring closes in");
    }

    // ------------------------------------------------------------------ what is shown

    @Override
    boolean foe(LivingEntity who) {
        return stash.holds(who);
    }

    @Override
    void slain(dev.halo3mc.entity.HaloMobEntity who, Seat killer, net.minecraft.world.damagesource.DamageSource source) {
        if (killer != null) {
            Feats.reward(match, killer, null, Feats.how(who, source), false);
        }
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        boolean falls = pods.containsKey(viewer);
        Vec3 eye = viewer.alive() ? viewer.body.position() : null;
        for (Stash.Spot s : stash.spots) {
            if (s.sort == Stash.Sort.BASE && !s.fell) {
                out.add(new Mark(falls || eye != null && s.at.distanceTo(eye) < 260.0 ? "base" : "base far", s.at.add(0.0, 6.0, 0.0), -1, null, -1.0f, ""));
            }
        }
        if (supply != null) {
            out.add(new Mark("supply", supply, -1, null, -1.0f, ""));
        }
        for (Map.Entry<Seat, Vec3> f : fallen.entrySet()) {
            if (f.getKey().pack == viewer.pack) {
                out.add(new Mark("fallen", f.getValue(), -1, null, called.getOrDefault(f.getKey(), 0) / (CALLS * 20.0f), ""));
            }
        }
        for (Seat s : match.seats) {
            Vec3 at = s.pack == viewer.pack && s != viewer ? unseen.at(s) : null;
            if (at != null) {
                out.add(new Mark("friend far", at, -1, null, -1.0f, ""));
            }
        }
    }

    @Override
    void places(List<Place> out) {
        out.add(new Place(new Vec3(x, land.low, z), 4, (float) wide, 0.0f, 0.0f, 0.0f, 0.0f, -1));
        if (phase < PHASES.length) {
            out.add(new Place(new Vec3(nextX, land.low, nextZ), 5, (float) nextWide, 0.0f, 0.0f, 0.0f, 0.0f, -1));
        }
    }

    // ------------------------------------------------------------------ what bots are after

    /** A few steps on the way to somewhere far off, over dry land. */
    private Vec3 hop(Vec3 from, Vec3 to) {
        if (wheels) {
            return new Vec3(to.x, land.height(to.x, to.z), to.z);
        }
        double far = Math.hypot(to.x - from.x, to.z - from.z), step = Math.min(far, 26.0), a = Math.atan2(to.z - from.z, to.x - from.x);
        Vec3 best = null;
        double least = 1.0e9;
        for (int i = 0; i < 7; i++) {
            double by = a + (i % 2 == 0 ? 1 : -1) * ((i + 1) / 2) * 0.45, px = from.x + Math.cos(by) * step, pz = from.z + Math.sin(by) * step;
            Vec3 p = new Vec3(px, Pod.ground(match.level, px, pz), pz);
            double bad = Math.abs(p.y - from.y) * 0.8 + i * 1.5 + (match.level.getFluidState(net.minecraft.core.BlockPos.containing(px, p.y - 0.5, pz)).isEmpty() ? 0.0 : 20.0);
            if (bad < least) {
                least = bad;
                best = p;
            }
        }
        return best;
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        Vec3 at = bot.body.position();
        double off = Math.hypot(at.x - nextX, at.z - nextZ) - nextWide * 0.8;
        int left = clock();
        boolean burns = outside(at);
        if (burns || off > 0.0 && (closing || left < off / 5.0 * 20.0 + 200)) {
            out.add(new Task("ring", hop(at, new Vec3(nextX, at.y, nextZ)), burns ? 9.0f : 6.0f, 4.0f, false));
        }
        for (Map.Entry<Seat, Vec3> f : fallen.entrySet()) {
            if (f.getKey().pack == bot.pack && f.getValue().distanceTo(at) < 90.0) {
                out.add(new Task("help", f.getValue().distanceTo(at) < 26.0 ? f.getValue() : hop(at, f.getValue()), 7.0f, 2.0f, true));
            }
        }
        Seat lead = crew(bot).stream().filter(s -> !s.bot && s.alive() && !pods.containsKey(s)).findFirst()
                .orElseGet(() -> crew(bot).stream().filter(s -> s.alive() && !pods.containsKey(s)).findFirst().orElse(bot));
        if (lead != bot) {
            double far = lead.body.position().distanceTo(at);
            int n = crew(bot).indexOf(bot);
            Vec3 by = lead.body.position().add(Math.cos(n * 2.1) * 5.0, 0.0, Math.sin(n * 2.1) * 5.0);
            if (far > 14.0) {
                out.add(new Task("follow", far < 28.0 ? by : hop(at, by), far > 34.0 ? 6.5f : 2.6f, 3.0f, false));
            }
        }
        Stash.Spot loot = lead == bot || at.distanceTo(lead.body.position()) < 40.0 ? stash.nearest(at, 80.0, true) : null;
        if (loot != null && bot.body instanceof Rival r && r.poor()) {
            out.add(new Task("search", Math.hypot(loot.at.x - at.x, loot.at.z - at.z) < 26.0 ? loot.at : hop(at, loot.at), 4.0f, 2.5f, false));
        }
        // On towards the middle, or to whoever is about.
        double turn = bot.pack * 2.4 + match.now() / 500 * 1.7, wide = nextWide * (0.25 + 0.25 * ((match.now() / 500 + bot.pack) % 3));
        Vec3 to = new Vec3(nextX + Math.cos(turn) * wide, at.y, nextZ + Math.sin(turn) * wide);
        double near = 120.0;
        for (Seat s : match.seats) {
            if (s.alive() && !s.friend(bot) && !pods.containsKey(s) && s.body.position().distanceTo(at) < near) {
                near = s.body.position().distanceTo(at);
                to = s.body.position();
            }
        }
        out.add(new Task("prowl", hop(at, to), 1.5f, 4.0f, false));
    }

    static List<Seat> mixed(List<Seat> all, java.util.Random random) {
        List<Seat> out = new ArrayList<>(all);
        Collections.shuffle(out, random);
        return out;
    }
}
