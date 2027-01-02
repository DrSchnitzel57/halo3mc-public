package dev.halo3mc.match;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.Field;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.MapStock;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.Roads;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** One match on one of Halo's maps or on a piece of Minecraft's land, from the moment people come in until they have seen who won. */
public final class Match {
    /** Before a round, in it, between two, and after the last. */
    public enum Stage { COUNT, PLAY, BREAK, OVER }

    private static final TicketType AWAKE = new TicketType(0L, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE);
    private static final int COUNTS = 100;
    /** So long everybody waits at most for whoever still loads the map. */
    private static final int WAITS = 500;
    private static final int BREAKS = 120;
    private static final int SHOWS = 300;
    private static final String DROPPED = "halo3mc.dropped";
    /** So long somebody may stay outside of the field a match is played on, in ticks. */
    static final int STRAYS = 200;

    public final ServerLevel level;
    public final String map;
    public final Setup setup;
    public final Variant rules;
    public final MatchFile file;
    public final List<Seat> seats = new ArrayList<>();
    /** How many teams there are; 0 where everybody plays for himself. */
    public final int teams;
    /** What each team has, this round and before it. */
    public final int[] points;
    final int[] earlier;
    final MapThings things;
    /** The piece of Minecraft's land it is played on, or null on one of Halo's maps. */
    final Field field;
    /** Places somebody gave a name, on a map of his own. */
    private final List<MapThings.Thing> areas;
    final Mode mode;
    final Spawns spawns;
    final Random random = new Random();

    public Stage stage = Stage.COUNT;
    /** When the stage ends, in the level's time; for a round that has no end, 0. */
    public long until;
    public int round;
    private long began;
    private final long made;
    private int told = Integer.MAX_VALUE;
    /** Whether time is up and somebody is still about to score. */
    private boolean sudden;
    private Seat leading;
    private int leadingTeam = -1;
    private final List<ChunkPos> awake = new ArrayList<>();
    private boolean closed;
    /** Told of everything that everybody is told; for tests. */
    java.util.function.Consumer<String> listener;

    Match(ServerLevel level, String map, Setup setup, MatchFile file) {
        this.level = level;
        this.map = map;
        this.setup = setup;
        this.file = file;
        rules = file.variant(setup.kind(), setup.number());
        things = Arenas.things(level);
        field = Field.of(level);
        areas = things.things.stream().filter(t -> t.kind().equals("areas")).toList();
        teams = rules.teams() ? setup.teams() : 0;
        points = new int[Math.max(1, teams)];
        earlier = new int[points.length];
        mode = Mode.of(this);
        spawns = new Spawns(this);
        stay();
        MapStock stock = MapStock.of(level);
        Map<String, String> guns = file.weapons.get(rules.text("map_override_options/weapon_set_name"));
        Map<String, String> rides = file.vehicles.get(rules.text("map_override_options/vehicle_set_name"));
        stock.match(file, guns, rides, !rules.has("map_override_options/flags") || rules.flag("map_override_options", "grenades on map"));
        Arenas.restore(level);
        made = now();
        until = made + COUNTS;
    }

    private boolean waits() {
        return !wide() && Roads.of(level) == null || seats.stream().anyMatch(s -> s.here && !s.bot && !s.sees && MatchNet.hears(this, s));
    }

    public long now() {
        return level.getGameTime();
    }

    /** Whether the land is so wide that only what is near somebody is there. */
    boolean wide() {
        return field != null && field.chart != null;
    }

    /** Keeps the whole map going, not only where somebody is. */
    private void stay() {
        if (wide()) {
            return;
        }
        var ground = Terrain.mapOf(level);
        int lowX = field != null ? field.x - field.reach : ground.lowX, lowZ = field != null ? field.z - field.reach : ground.lowZ;
        int highX = field != null ? field.x + field.reach : ground.lowX + ground.sizeX, highZ = field != null ? field.z + field.reach : ground.lowZ + ground.sizeZ;
        for (int x = lowX >> 4; x <= highX >> 4; x += 3) {
            for (int z = lowZ >> 4; z <= highZ >> 4; z += 3) {
                ChunkPos at = new ChunkPos(x + 1, z + 1);
                level.getChunkSource().addTicketWithRadius(AWAKE, at, 3);
                awake.add(at);
            }
        }
    }

    // ------------------------------------------------------------------ people

    public Seat seat(Entity who) {
        if (who != null) {
            for (Seat s : seats) {
                if (s.body == who || !s.bot && s.id.equals(who.getUUID())) {
                    return s;
                }
            }
        }
        return null;
    }

    /** Whether somebody is in it right now, alive or waiting. */
    boolean holds(ServerPlayer p) {
        Seat s = seat(p.getUUID());
        return s != null && s.here;
    }

    /** Whether there is anybody in it but bots. */
    boolean peopled() {
        return seats.stream().anyMatch(s -> s.here && !s.bot);
    }

    Seat seat(UUID id) {
        return seats.stream().filter(s -> s.id.equals(id)).findFirst().orElse(null);
    }

    /** Somebody comes in, or comes back to the place he had. */
    Seat join(ServerPlayer player, int team) {
        Seat seat = seat(player.getUUID());
        boolean known = seat != null;
        if (!known || !Kept.has(player)) {
            player = Lobby.home(player); // whatever he was doing is over before this begins
        }
        if (seat == null) {
            seat = new Seat(player.getUUID(), player.getGameProfile().name(), false, own());
            seats.add(seat);
            seat.team = teams == 0 ? -1 : team >= 0 && team < teams ? team : smallest();
        }
        seat.here = true;
        seat.body = null;
        Kept.take(player);
        if (wide()) {
            MatchNet.land(player, field.chart);
        }
        Players.out(this, seat, player);
        seat.back = stage == Stage.PLAY && mode.open() ? now() + 60 : Long.MAX_VALUE;
        if (stage != Stage.COUNT || round > 0) {
            MatchNet.happens(this, known ? "player rejoined" : "player joined", seat, null);
        }
        if (stage == Stage.PLAY) {
            mode.back(seat);
        }
        fill();
        return seat;
    }

    /** Somebody goes; the match goes on without him. */
    void leave(Seat seat, ServerPlayer player, boolean gives) {
        if (seat.alive() && stage == Stage.PLAY) {
            mode.drop(seat);
        }
        seat.here = false;
        seat.body = null;
        seat.back = Long.MAX_VALUE;
        if (player != null) {
            Players.plain(player);
            if (gives) {
                Kept.give(player);
            }
        }
        if (stage != Stage.OVER) {
            MatchNet.happens(this, "player quit", seat, null);
            fill();
        }
    }

    /** As many bots as are missing, and none more. */
    void fill() {
        if (stage == Stage.PLAY && !mode.open()) {
            return;
        }
        int here = (int) seats.stream().filter(s -> s.here).count();
        List<String> names = Rival.names(random);
        names.removeIf(n -> seats.stream().anyMatch(s -> s.name.equals(n)));
        while (here < setup.places() && !names.isEmpty()) {
            Seat bot = new Seat(UUID.randomUUID(), names.removeFirst(), true, own());
            bot.team = teams == 0 ? -1 : smallest();
            bot.back = stage == Stage.PLAY ? now() + 40 : Long.MAX_VALUE;
            seats.add(bot);
            if (stage == Stage.PLAY) {
                mode.back(bot);
            }
            here++;
        }
        while (here > setup.places()) {
            int big = teams == 0 ? -1 : biggest();
            Seat gone = seats.stream().filter(s -> s.bot && s.here && (big < 0 || s.team == big)).min(Comparator.comparingInt(Seat::total))
                    .or(() -> seats.stream().filter(s -> s.bot && s.here).findFirst()).orElse(null);
            if (gone == null) {
                break;
            }
            if (gone.alive()) {
                mode.drop(gone);
                gone.body.discard();
            }
            gone.body = null;
            gone.here = false;
            if (gone.kills + gone.deaths == 0) {
                seats.remove(gone);
            }
            here--;
        }
    }

    /** A colour nobody has yet. */
    private int own() {
        List<Integer> free = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9));
        seats.forEach(s -> free.remove((Integer) s.own));
        return free.isEmpty() ? random.nextInt(10) : free.get(random.nextInt(free.size()));
    }

    private int smallest() {
        int[] n = sizes();
        int best = 0;
        for (int i = 1; i < teams; i++) {
            best = n[i] < n[best] ? i : best;
        }
        return best;
    }

    private int biggest() {
        int[] n = sizes();
        int best = 0;
        for (int i = 1; i < teams; i++) {
            best = n[i] > n[best] ? i : best;
        }
        return best;
    }

    private int[] sizes() {
        int[] n = new int[Math.max(1, teams)];
        seats.forEach(s -> n[Math.max(0, s.team)] += s.here ? 1 : 0);
        return n;
    }

    /** Which side of the map a team has in this round; they change over where the sides are not alike. */
    int side(int team) {
        return team < 0 || teams != 2 || rules.whole("miscellaneous_options/number_of_rounds", 1) < 2 ? team : (team + round) % 2;
    }

    // ------------------------------------------------------------------ time

    void tick() {
        long now = now();
        switch (stage) {
            case COUNT -> {
                if (now - made < WAITS && waits()) {
                    until = now + COUNTS; // nobody counts for somebody who still looks at a loading screen
                }
                if (now >= until && ready()) {
                    begin();
                }
            }
            case PLAY -> play(now);
            case BREAK -> {
                if (now >= until) {
                    round++;
                    begin();
                }
            }
            case OVER -> { }
        }
        if (now % 20 == 0) {
            tidy();
        }
        if (stage != Stage.OVER && now % 40 == 0 && !wide()) {
            Roads roads = Roads.of(level);
            if (roads != null) {
                List<HaloProp> solid = new ArrayList<>();
                for (Entity e : level.getAllEntities()) {
                    if (e instanceof HaloProp p && p.hullSolid()) {
                        solid.add(p);
                    }
                }
                roads.mind(level, solid);
            }
        }
        if (now % 10 == 0) {
            MatchNet.state(this);
        }
    }

    boolean over() {
        return stage == Stage.OVER && now() >= until;
    }

    /** Bots need to know where they can walk; it takes a moment the first time. */
    private boolean ready() {
        return mode.ready() && (wide() || Roads.of(level) != null) || now() > until + 400;
    }

    private void begin() {
        stage = Stage.PLAY;
        began = now();
        int minutes = setup.minutes() != 0 ? Math.max(0, setup.minutes()) : rules.whole("miscellaneous_options/round_time_limit", 0);
        until = minutes == 0 ? 0 : began + minutes * 1200L;
        told = Integer.MAX_VALUE;
        sudden = false;
        leading = null;
        leadingTeam = -1;
        for (Seat s : seats) {
            s.before += s.score;
            s.score = 0;
            s.back = began;
            s.away = false;
            s.zombie = false;
            s.alpha = false;
            s.lives = rules.whole("respawn_options/lives_per_round", 0) - 1;
            s.diedAt = null;
            s.killer = null;
            s.forget();
        }
        for (int i = 0; i < points.length; i++) {
            earlier[i] += points[i];
            points[i] = 0;
        }
        if (round > 0) {
            MapStock.of(level).restock();
        }
        mode.begin();
        // Teams stand together at first, in the order of the list.
        for (Seat s : seats) {
            if (s.here) {
                revive(s, true);
            }
        }
        MatchNet.happens(this, "game start", null, null);
        MatchNet.state(this);
    }

    private void play(long now) {
        mode.tick();
        for (Seat s : seats) {
            if (!s.here) {
                continue;
            }
            if (s.back > 0 && s.back != Long.MAX_VALUE) {
                long left = s.back - now;
                if (left == 60 || left == 40 || left == 20) {
                    MatchNet.tell(this, s, "respawn tick", s, null);
                }
                if (left <= 0) {
                    MatchNet.tell(this, s, "last respawn tick", s, null);
                    revive(s, false);
                }
            } else if (s.back == 0 && !s.alive() && !s.away) {
                // His body went without a word: fallen out of the world or taken away.
                gone(s);
            }
            if (now % 10 == 0 && s.alive() && s.body.onGround() && !s.body.isPassenger()) {
                s.stood = s.body.position();
            }
            if (s.alive()) {
                adjust(s);
            }
            if (s.alive() && field != null && !wide()) {
                strays(s);
            }
        }
        if (until > 0) {
            int left = (int) Math.max(0, (until - now + 19) / 20);
            for (int mark : new int[] {1800, 900, 300, 60, 30, 10}) {
                if (left <= mark && told > mark) {
                    if (told != Integer.MAX_VALUE) {
                        MatchNet.happens(this, mark >= 120 ? mark / 60 + " minutes left" : mark == 60 ? "1 minute left" : mark + " seconds left", null, null);
                    }
                    told = mark;
                    break;
                }
            }
            told = Math.min(told, left + 1);
            if (now >= until && !sudden && !mode.mayEnd()) {
                sudden = true;
                MatchNet.happens(this, "sudden death", null, null);
            }
        }
        int goal = goal();
        if (goal > 0 && best(points()) >= goal || until > 0 && now >= until && mode.mayEnd() || mode.done()) {
            finish();
        }
    }

    /** What the place somebody is at is called, or nothing. */
    String where(Seat s) {
        for (MapThings.Thing t : areas) {
            if (s.alive() && t.holds(s.body.position())) {
                return t.what().substring("area:".length());
            }
        }
        return "";
    }

    /** Whoever leaves the field has a moment to come back. */
    private void strays(Seat s) {
        boolean out = Math.hypot(s.body.getX() - field.x, s.body.getZ() - field.z) > field.reach;
        s.strays = out ? s.strays + 1 : Math.max(0, s.strays - 3);
        if (s.strays >= STRAYS) {
            s.strays = 0;
            s.body.stopRiding();
            s.body.hurtServer(level, level.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
        }
    }

    /** What it takes to win a round. */
    public int goal() {
        return setup.score() > 0 ? setup.score() : rules.goal();
    }

    // ------------------------------------------------------------------ who is shown before and after

    private final java.util.Map<Integer, Spawns.Place> shown = new java.util.HashMap<>();
    private static final Spawns.Place NOWHERE = new Spawns.Place(Vec3.ZERO, Float.NaN);

    /** Where somebody's team is shown before it begins, or whoever has won when it is over; null where there is no room. */
    Spawns.Place shown(Seat seat) {
        if (rules.kind.equals("firefight") || stage != Stage.OVER && (stage != Stage.COUNT || round > 0 || wide() || Roads.of(level) == null)) {
            return null;
        }
        Spawns.Place at = shown.computeIfAbsent(stage == Stage.OVER ? 99 : seat.team, t -> {
            Seat won = t == 99 ? won() : seat;
            Spawns.Place stood = won == null ? null : t == 99 ? won.stood == null ? won.place : new Spawns.Place(won.stood, 0.0f) : spawns.pick(seat, true);
            return stood == null ? NOWHERE : roomy(stood);
        });
        return Float.isNaN(at.yaw()) ? null : at;
    }

    /** The best of those who have won, or null when nobody has. */
    private Seat won() {
        int team = best();
        return order().stream().filter(s -> teams == 0 || s.team == team).findFirst().orElse(null);
    }

    /** A step or none from there, and looking that way in which one can step back from them the farthest and others have a floor behind him. */
    private Spawns.Place roomy(Spawns.Place at) {
        Spawns.Place best = NOWHERE;
        double most = 0.0;
        for (int step = 0; step < 9; step++) {
            Vec3 stands = at.at();
            if (step > 0) {
                stands = dev.halo3mc.arena.Arenas.stand(level, stands.add(Vec3.directionFromRotation(0.0f, step * 45.0f).scale(1.9)));
                if (Math.abs(stands.y - at.at().y) > 0.6 || dev.halo3mc.arms.Paths.free(level, at.at().add(0.0, 1.3, 0.0), stands.add(0.0, 1.3, 0.0)) < 1.0) {
                    continue;
                }
            }
            Vec3 chest = stands.add(0.0, 1.3, 0.0);
            for (int i = 0; i < 16; i++) {
                float yaw = at.yaw() + i * 22.5f;
                Vec3 way = Vec3.directionFromRotation(0.0f, yaw), side = way.yRot((float) -Math.PI / 2.0f);
                double far = dev.halo3mc.arms.Paths.free(level, chest, chest.add(way.scale(5.4))), room = Math.min(far, 0.35 + 0.65 * Math.min(
                        dev.halo3mc.arms.Paths.free(level, chest, chest.add(side.scale(2.2))), dev.halo3mc.arms.Paths.free(level, chest, chest.subtract(side.scale(2.2)))));
                if (room <= 0.72) {
                    continue;
                }
                // From where they are seen nothing low may stand before them either.
                Vec3 eye = stands.add(way.scale(6.4)).add(side.scale(stage == Stage.OVER ? 2.2 : -1.9)).add(0.0, 0.8, 0.0);
                for (double high : new double[] {0.45, 1.0, 1.6}) {
                    room -= dev.halo3mc.arms.Paths.free(level, stands.add(0.0, high, 0.0), eye) < 1.0 ? 0.3 : 0.0;
                }
                for (double[] beside : new double[][] {{-1.3, 0.85}, {1.35, 0.95}, {-2.5, 1.75}, {2.5, 1.75}}) {
                    Vec3 there = chest.add(side.scale(beside[0])).subtract(way.scale(beside[1]));
                    if (teams > 0 && dev.halo3mc.arms.Paths.free(level, chest, there) >= 1.0) {
                        double floor = 2.0 * dev.halo3mc.arms.Paths.free(level, there, there.add(0.0, -2.0, 0.0));
                        room += Math.abs(floor - 1.3) < 0.4 ? 0.2 : 0.0;
                    }
                }
                room -= i * 0.004 + step * 0.003;
                if (room > most) {
                    most = room;
                    best = new Spawns.Place(stands, yaw);
                }
            }
        }
        return best;
    }

    private void finish() {
        mode.end();
        for (Seat s : seats) {
            s.back = Long.MAX_VALUE;
        }
        int rounds = Math.max(1, rules.whole("miscellaneous_options/number_of_rounds", 1));
        if (round + 1 < rounds) {
            stage = Stage.BREAK;
            until = now() + BREAKS;
            MatchNet.happens(this, "round over", null, null);
        } else {
            stage = Stage.OVER;
            until = now() + SHOWS;
            Feats.last(this);
            MatchNet.happens(this, "game over", null, null);
        }
        for (Seat s : seats) {
            if (s.body instanceof ServerPlayer p) {
                Players.out(this, s, p);
            } else if (s.body != null) {
                s.body.discard();
            }
            s.body = null;
        }
        MatchNet.state(this);
    }

    /** Ends it at once, whatever it is doing, and lets everybody go home. */
    void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (stage == Stage.PLAY) {
            mode.end();
        }
        for (Seat s : seats) {
            ServerPlayer p = s.bot ? null : level.getServer().getPlayerList().getPlayer(s.id);
            if (p != null && s.here) {
                Players.plain(p);
                Kept.give(p);
            } else if (s.bot && s.body != null) {
                s.body.discard();
            }
            s.body = null;
        }
        MatchNet.closed(this);
        for (ChunkPos at : awake) {
            level.getChunkSource().removeTicketWithRadius(AWAKE, at, 3);
        }
        MapStock.of(level).match(null, null, null, true);
        Arenas.restore(level);
    }

    /** Guns nobody has come for go again after a while. */
    private void tidy() {
        List<Entity> old = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof HaloGroundWeaponEntity g && g.entityTags().contains(DROPPED) && g.tickCount > mode.lies() && !mode.keeps(g)) {
                old.add(g);
            }
        }
        old.forEach(Entity::discard);
    }

    /** Marks something as left behind, to be cleared away later. */
    static void dropped(HaloGroundWeaponEntity gun) {
        gun.addTag(DROPPED);
    }

    // ------------------------------------------------------------------ living and dying

    private void revive(Seat seat, boolean first) {
        Spawns.Place at = mode.start(seat, first);
        at = at == null ? spawns.pick(seat, first) : at;
        seat.back = 0;
        seat.place = at;
        seat.cameOn = now();
        seat.harms.clear();
        seat.strays = 0;
        seat.killer = null;
        seat.traits = base().over(mode.traits(seat));
        if (seat.bot && mode.unseen(seat, at)) {
            seat.away = true;
            return;
        }
        if (seat.bot) {
            Rival r = Rival.set(this, seat, at);
            if (r == null) {
                seat.back = now() + 20;
                return;
            }
            seat.body = r;
        } else {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(seat.id);
            if (p == null) {
                seat.here = false;
                return;
            }
            seat.body = p;
            Players.in(this, seat, p, at);
        }
        String extra = rules.text("respawn_options/respawn_player_traits_name");
        float lasts = rules.number("respawn_options/respawn_player_traits_duration", 0.0f);
        if (!first && lasts > 0.0f && !extra.isEmpty() && !extra.equals("unchanged")) {
            seat.powers.put(extra, now() + Math.round(lasts * 20.0f));
        }
        adjust(seat);
        mode.back(seat);
    }

    private Traits base() {
        return file.traits("default").over(file.traits(rules.text("map_override_options/player_traits_name")));
    }

    /** What he may do now and how strong he is, from everything that has a say in it. */
    private void adjust(Seat seat) {
        Traits t = base().over(mode.traits(seat));
        if (!seat.powers.isEmpty()) {
            long now = now();
            seat.powers.values().removeIf(end -> end <= now);
            for (String p : seat.powers.keySet()) {
                t = t.over(file.traits(p));
            }
        }
        if (t != seat.traits) {
            seat.traits = t;
        }
        Players.make(this, seat);
    }

    /** One of the coloured balls: what it does is up to the game being played. */
    public boolean power(Entity who, String colour) {
        Seat seat = seat(who);
        String name = rules.text("map_override_options/" + colour + "_powerup_traits_name");
        if (seat == null || !seat.alive() || name.isEmpty()) {
            return false;
        }
        seat.powers.put(name, now() + rules.whole("map_override_options/" + colour + "_powerup_duration", 30) * 20L);
        adjust(seat);
        return true;
    }

    /** Somebody was hurt, by so many Halo points. */
    public void hurt(LivingEntity victim, Entity by, float much) {
        Seat v = seat(victim), b = seat(by);
        if (v == null || b == null || b == v || much <= 0.0f) {
            return;
        }
        v.harms.removeIf(h -> now() - h.at() > 160);
        v.harms.add(new Seat.Harm(b, much, now()));
        if (b.traits.drains > 0.0f && b.alive()) {
            Players.feed(b, much * b.traits.drains);
        }
    }

    /** Those who helped with somebody, but did not finish him. */
    List<Seat> helpers(Seat victim, Seat killer) {
        List<Seat> out = new ArrayList<>();
        for (Seat s : seats) {
            if (s == killer || s == victim || s.friend(victim)) {
                continue;
            }
            float all = 0.0f;
            for (Seat.Harm h : victim.harms) {
                all += h.by() == s && now() - h.at() <= 160 ? h.points() : 0.0f;
            }
            if (all >= 45.0f) {
                out.add(s);
            }
        }
        return out;
    }

    private void gone(Seat seat) {
        seat.deaths++;
        out(seat, null, Feats.How.FALL);
    }

    /** Whether the log tells of everybody who falls to his death; for looking into it. */
    private static final boolean FALLS = Boolean.getBoolean("halo3mc.falls");

    /** Somebody has died. */
    void died(Seat victim, DamageSource source) {
        if (stage != Stage.PLAY || victim.back > 0) {
            return;
        }
        LivingEntity body = victim.body;
        Seat killer = seat(source.getEntity());
        victim.corpse = -1;
        Feats.How how = Feats.how(body, source);
        if (killer == null && !victim.harms.isEmpty()) {
            // Pushed over the edge, or burnt out: whoever hurt him last did it.
            Seat.Harm last = victim.harms.getLast();
            killer = now() - last.at() < 100 ? last.by() : null;
        }
        if (killer == null && now() - victim.cameOn < 30) {
            spawns.avoid(victim.place);
        }
        victim.deaths++;
        if (FALLS || !victim.bot || killer != null && !killer.bot) {
            dev.halo3mc.Halo3Mod.LOGGER.info("{}: {} got {} ({}, {}) at {}", rules.title, killer == null ? "nobody" : killer.name, victim.name, how,
                    source.typeHolder().getRegisteredName(), body.position());
        }
        if (killer == null && FALLS && body instanceof Rival bot) {
            dev.halo3mc.Halo3Mod.LOGGER.info("MATCH lost {} {} {} at {} after {} | {}", map, victim.name, how, body.position(), now() - victim.cameOn, bot.brain().describe());
        }
        boolean carrier = mode.carries(victim);
        if (killer == null || killer == victim) {
            boolean own = killer == victim;
            victim.suicides += own ? 1 : 0;
            MatchNet.happens(this, own ? "suicide" : how == Feats.How.FALL ? "kill (falling)" : "killed by unknown", victim, victim);
        } else if (killer.friend(victim)) {
            killer.betrayals++;
            MatchNet.happens(this, "kill teammate", killer, victim);
        } else {
            killer.kills++;
            killer.headshots += how == Feats.How.HEAD || how == Feats.How.SNIPER && source instanceof dev.halo3mc.arms.Blow b
                    && b.toTheHead(dev.halo3mc.arms.Bodies.of(body)) ? 1 : 0;
            MatchNet.happens(this, how.says, killer, victim);
            for (Seat s : helpers(victim, killer)) {
                s.assists++;
            }
        }
        mode.drop(victim);
        mode.died(victim, killer, how);
        if (killer != null && killer != victim && !killer.friend(victim)) {
            Feats.reward(this, killer, victim, how, carrier);
        }
        lead();
        if (body instanceof ServerPlayer p) {
            Players.fall(this, victim, p, source);
        }
        out(victim, killer, how);
    }

    private void out(Seat seat, Seat killer, Feats.How how) {
        LivingEntity body = seat.body;
        if (body != null) {
            seat.diedAt = body.position();
        }
        seat.diedOn = now();
        seat.killer = killer;
        seat.spree = 0;
        seat.streaks.clear();
        seat.powers.clear();
        if (body instanceof ServerPlayer p) {
            Players.out(this, seat, p);
        }
        seat.body = null;
        if (seat.lives == 0) {
            seat.back = Long.MAX_VALUE;
            return;
        }
        seat.lives = Math.max(-1, seat.lives - 1);
        float wait = rules.number("respawn_options/respawn_time", 5.0f) + rules.number("respawn_options/respawn_growth", 0.0f) * (seat.deaths - 1);
        if (killer == seat) {
            wait += rules.number("respawn_options/suicide_penalty", 0.0f);
        }
        if (killer != null && killer != seat && killer.friend(seat)) {
            killer.owes += rules.number("respawn_options/betrayal_penalty", 0.0f);
        }
        wait += seat.owes;
        seat.owes = 0.0f;
        seat.back = now() + Math.max(20, Math.round(wait * 20.0f));
    }

    // ------------------------------------------------------------------ points

    void points(Seat seat, int n) {
        if (n == 0 || stage != Stage.PLAY) {
            return;
        }
        seat.score += n;
        if (seat.team >= 0 && !rules.text("team_scoring").equals("minimum")) {
            points[seat.team] += n;
        }
        if (seat.team >= 0 && rules.text("team_scoring").equals("minimum")) {
            int least = Integer.MAX_VALUE;
            for (Seat s : seats) {
                least = s.here && s.team == seat.team ? Math.min(least, s.score) : least;
            }
            points[seat.team] = least;
        }
        lead();
    }

    /** Points for a team that are nobody's in it alone. */
    void team(int team, int n) {
        points[team] += n;
        lead();
    }

    /** What everybody who can win has. */
    private int[] points() {
        return teams > 0 ? points : seats.stream().mapToInt(s -> s.score).toArray();
    }

    private static int best(int[] all) {
        return Arrays.stream(all).max().orElse(0);
    }

    /** The team that is ahead over all rounds, or less than 0 when two are even. */
    public int best() {
        int best = 0;
        boolean even = false;
        for (int i = 1; i < teams; i++) {
            int a = points[i] + earlier[i], b = points[best] + earlier[best];
            even = a == b || a < b && even;
            best = a > b ? i : best;
        }
        return teams == 0 || even ? -1 : best;
    }

    /** Everybody, the best first. */
    public List<Seat> order() {
        List<Seat> out = new ArrayList<>(seats);
        out.sort(Comparator.comparingInt(Seat::total).reversed().thenComparingInt(s -> -s.kills).thenComparingInt(s -> s.deaths));
        return out;
    }

    boolean leads(Seat seat) {
        return leading == seat && seat != null;
    }

    /** Tells whoever has taken the lead, or lost it. */
    private void lead() {
        if (teams > 0) {
            int now = -1;
            int most = Integer.MIN_VALUE;
            for (int i = 0; i < teams; i++) {
                now = points[i] > most ? i : points[i] == most ? -1 : now;
                most = Math.max(most, points[i]);
            }
            if (now >= 0 && now != leadingTeam) {
                Seat any = someone(now);
                if (any != null) {
                    MatchNet.happens(this, "gained team lead", any, leadingTeam < 0 ? null : someone(leadingTeam));
                }
                leadingTeam = now;
            }
            return;
        }
        Seat best = null;
        boolean even = false;
        for (Seat s : seats) {
            if (best == null || s.score > best.score) {
                best = s;
                even = false;
            } else {
                even |= s.score == best.score;
            }
        }
        if (best != null && !even && best != leading && best.score > 0) {
            MatchNet.tell(this, best, "gained lead", best, null);
            leading = best;
        } else if (even) {
            leading = null;
        }
    }

    private Seat someone(int team) {
        return seats.stream().filter(s -> s.team == team && s.here).findFirst().orElse(null);
    }

    /** Somebody has done something worth a medal. */
    void feat(Seat who, Seat to, String feat) {
        if (feat.isEmpty()) {
            return;
        }
        for (MatchFile.Row r : file.events.getOrDefault("flavor", List.of())) {
            if (r.what().equals(feat) && !r.medal().isEmpty()) {
                who.medals.merge(r.medal(), 1, Integer::sum);
                break;
            }
        }
        MatchNet.tell(this, who, feat, who, to);
    }

    /** Two of whom nobody sees anything had it out. */
    void gone(Seat victim, Seat killer, Vec3 at) {
        victim.deaths++;
        if (killer != null) {
            killer.kills++;
        }
        victim.away = false;
        victim.killer = killer;
        victim.diedAt = at;
        victim.diedOn = now();
        victim.back = Long.MAX_VALUE;
        MatchNet.happens(this, killer == null ? "killed by unknown" : Feats.How.GUN.says, killer == null ? victim : killer, victim);
        mode.died(victim, killer, Feats.How.GUN);
    }

    public Vec3 middle() {
        List<Spawns.Place> all = spawns.all();
        Vec3 sum = Vec3.ZERO;
        for (Spawns.Place p : all) {
            sum = sum.add(p.at());
        }
        return all.isEmpty() ? new Vec3(0, 100, 0) : sum.scale(1.0 / all.size());
    }
}
