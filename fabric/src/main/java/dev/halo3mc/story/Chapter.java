package dev.halo3mc.story;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mark.Marks;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloFactions.Team;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * One mission of the campaign: goals in the ordinary world, one after the other. What counts is kept with the world, so that somebody can leave at any
 * moment, die, or close the game, and finds the goal he was at; everything else is made again from that.
 */
abstract class Chapter {
    /** What everybody wears whom the story knows by name. */
    static final String NAMED = "halo3mc.saga.";
    /** Whoever has this is beaten and not killed: the story still needs him. */
    static final String LASTS = "halo3mc.lasts";
    /** Those who look like nobody else. */
    static final java.util.Map<String, String> FACES = java.util.Map.of("adeyemi", "film:objects/characters/marine/marine_female/marine_female@fem1",
            "vance", "film:objects/characters/marine/marine_female/marine_female@fem2");
    private static final String NOBODY = new UUID(0L, 0L).toString();
    private static final int SECOND = 20;
    /** Scenes out in the open in which one has to see whom one meets. Those of a night have their own hour. */
    private static final java.util.Set<String> DAYLIGHT = java.util.Set.of("corner", "asked", "arbiter", "thinks", "gates");

    final ServerLevel level;
    final Saga saga;
    final CompoundTag kept;
    /** Ticks since it has been at this goal, or since the world was opened. */
    int since;
    /** Who is awake in the world, and nearest to the place it is about first. */
    List<ServerPlayer> all = List.of();

    private final List<String> waiting = new ArrayList<>();
    private long until;
    private final List<Marks.Mark> marks = new ArrayList<>();
    private String goal = "";

    Chapter(ServerLevel level, Saga saga, CompoundTag kept) {
        this.level = level;
        this.saga = saga;
        this.kept = kept;
    }

    /** The step of the old campaign this is instead of. */
    abstract String id();

    abstract String title();

    /** Once a tick. @return false when it is over */
    abstract boolean goesOn();

    /** Where whoever dies wakes up, if that is nearer than his bed and his base; or null. */
    Vec3 wakes() {
        return null;
    }

    /** Somebody is about to wake up there: has something be under his feet. */
    void floors() {
    }

    /** How far from there somebody can have died to wake up there again. */
    double reach() {
        return 260.0;
    }

    /** Somebody puts a hand on something that belongs to it. */
    void uses(ServerPlayer p, dev.halo3mc.arena.HaloProp what) {
    }

    /** Whether there is a fight on, which nobody sleeps through. */
    boolean fights() {
        return false;
    }

    /** Whether those who have a name in it may talk about this and that by the way. */
    boolean chats() {
        return quiet() && !fights();
    }

    /** The world is closed, or it is over. */
    void ends() {
    }

    // ------------------------------------------------------------------ what is kept

    int step() {
        return kept.getIntOr("step", 0);
    }

    void step(int next) {
        kept.putInt("step", next);
        since = 0;
        saga.setDirty();
    }

    /** Forgets what was said and done, but not where it is or who is in it. */
    void again() {
        again(kept);
        waiting.clear();
        until = 0L;
        saga.setDirty();
    }

    static void again(CompoundTag kept) {
        for (String key : List.copyOf(kept.keySet())) {
            if (!key.matches("(is|lost|even|made|band|turn)_.*|.*_[xyz]|turned|faces|real|village|scarab")) {
                kept.remove(key);
            }
        }
    }

    Vec3 place(String name) {
        return kept.contains(name + "_x") ? new Vec3(kept.getDoubleOr(name + "_x", 0.0), kept.getDoubleOr(name + "_y", 0.0), kept.getDoubleOr(name + "_z", 0.0)) : null;
    }

    void place(String name, Vec3 at) {
        kept.putDouble(name + "_x", at.x);
        kept.putDouble(name + "_y", at.y);
        kept.putDouble(name + "_z", at.z);
        saga.setDirty();
    }

    /** What another mission has kept, such as where its base is. */
    Vec3 place(String mission, String name) {
        CompoundTag t = saga.kept(mission);
        return t.contains(name + "_x") ? new Vec3(t.getDoubleOr(name + "_x", 0.0), t.getDoubleOr(name + "_y", 0.0), t.getDoubleOr(name + "_z", 0.0)) : null;
    }

    boolean flag(String name) {
        return kept.getBooleanOr(name, false);
    }

    void flag(String name, boolean is) {
        if (flag(name) != is) {
            kept.putBoolean(name, is);
            saga.setDirty();
        }
    }

    int count(String name) {
        return kept.getIntOr(name, 0);
    }

    void count(String name, int is) {
        kept.putInt(name, is);
        saga.setDirty();
    }

    private java.util.concurrent.CompletableFuture<net.minecraft.core.BlockPos> looks;
    private String looksFor = "";

    /** Looks for even ground for something, once, somewhere else; @see Scout#looks. @return where that is, or null while it still looks */
    Vec3 find(String name, Vec3 from, float yaw, float round, int least, int most, int reach) {
        return find(name, () -> Scout.looks(level, from, yaw, round, least, most, reach));
    }

    /** The same for a hill; @see Scout#climbs. */
    Vec3 hill(String name, Vec3 from, float yaw, float round, int least, int most, int reach) {
        return find(name, () -> Scout.climbs(level, from, yaw, round, least, most, reach));
    }

    private java.util.concurrent.CompletableFuture<Scout.Stand> edges;

    /** The same for the edge of a cliff; @see Scout#edge. Where there is none it is only some even ground. */
    Scout.Stand edge(String name, Vec3 from, float yaw, float round, int least, int most) {
        Vec3 known = place(name);
        if (known != null) {
            return new Scout.Stand(known, kept.getFloatOr("turn_" + name, 0.0f));
        }
        if (edges == null) {
            edges = Scout.edge(level, from, yaw, round, least, most);
        } else if (edges.isDone()) {
            Scout.Stand found = edges.join();
            edges = null;
            if (found == null) {
                Vec3 flat = find("flat_" + name, from, yaw, round, least, most, 20);
                found = flat == null ? null : new Scout.Stand(flat, yaw);
            }
            if (found != null) {
                place(name, found.at());
                kept.putFloat("turn_" + name, found.yaw());
                dev.halo3mc.Halo3Mod.LOGGER.info("{}: {} is at {}, looking {}", title(), name, found.at(), found.yaw());
            }
        }
        return null;
    }

    /** A place that was found is not good after all: it is looked for again. */
    void forgets(String name) {
        for (String end : new String[] {"_x", "_y", "_z"}) {
            kept.remove(name + end);
        }
        kept.remove("even_" + name); // another place there is not level yet
        looks = null;
        saga.setDirty();
    }

    private Vec3 find(String name, Supplier<java.util.concurrent.CompletableFuture<net.minecraft.core.BlockPos>> how) {
        Vec3 known = place(name);
        if (known != null) {
            return known;
        }
        if (looks == null || !looksFor.equals(name)) {
            looksFor = name;
            looks = how.get();
        } else if (looks.isDone()) {
            place(name, Vec3.atBottomCenterOf(looks.join()));
            looks = null;
            dev.halo3mc.Halo3Mod.LOGGER.info("{}: {} is at {}", title(), name, place(name));
        }
        return place(name);
    }

    /** Which way one place is from another, as somebody looks. */
    static float yaw(Vec3 from, Vec3 to) {
        return (float) Math.toDegrees(Math.atan2(from.x - to.x, to.z - from.z));
    }

    boolean said(String scene) {
        return kept.getBooleanOr("said_" + scene, false);
    }

    // ------------------------------------------------------------------ what one sees and hears

    final boolean tick(List<ServerPlayer> awake) {
        all = awake;
        since++;
        marks.clear();
        talk();
        boolean on = goesOn();
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            if (Cutscene.watching(p) || p.level() != level) {
                continue;
            }
            marks.forEach(m -> Marks.show(p, m));
            Saga.aim(p, goal);
        }
        return on;
    }

    /** Those who are in another world than it is about, before anything else. */
    void elsewhere(List<ServerPlayer> others) {
    }

    /** Shows one of those the way. */
    static void guides(ServerPlayer p, String goal, Vec3 at, String word) {
        Saga.aim(p, goal);
        if (at != null) {
            Marks.show(p, Marks.Mark.at("campaign", at, Marks.Icon.GEM, Marks.Tone.STORY, word));
        }
    }

    /** What is to be done now. */
    void goal(String text) {
        goal = text;
    }

    String goal() {
        return goal;
    }

    /** Where the story goes on. */
    void mark(Vec3 at, String word) {
        marks.add(Marks.Mark.at("campaign", at, Marks.Icon.GEM, Marks.Tone.STORY, word));
    }

    void mark(Entity on, float up, String word) {
        marks.add(Marks.Mark.on("campaign", on, "", up, Marks.Icon.GEM, Marks.Tone.STORY, word));
    }

    void also(Marks.Mark mark) {
        marks.add(mark);
    }

    private void talk() {
        long now = level.getServer().getTickCount();
        if (waiting.isEmpty() || now < until || all.isEmpty()) {
            return;
        }
        String scene = waiting.removeFirst();
        Script.Scene s = Script.scene(scene);
        if (s == null) {
            return;
        }
        kept.putBoolean("said_" + scene, true);
        saga.setDirty();
        int talk = s.talks().size() > 1 ? level.getRandom().nextInt(s.talks().size()) : 0;
        until = now + s.ticks(talk) + 14;
        for (ServerPlayer p : all) {
            Story.show(p, scene, talk, this::who);
        }
    }

    /** Has them say something, once, as soon as what is being said is over. @return whether it has been said, to the end */
    boolean says(String scene) {
        if (!said(scene)) {
            if (!waiting.contains(scene) && Script.scene(scene) != null) {
                waiting.add(scene);
            }
            return Script.scene(scene) == null;
        }
        return quiet() || level.getServer().getTickCount() >= until;
    }

    /** One of the talks of a scene after the other, for those that have several. */
    void saysNext(String scene) {
        Script.Scene s = Script.scene(scene);
        int next = count("next_" + scene);
        if (s != null && next < s.talks().size() && quiet()) {
            count("next_" + scene, next + 1);
            until = level.getServer().getTickCount() + s.ticks(next) + 14;
            for (ServerPlayer p : all) {
                Story.show(p, scene, next, this::who);
            }
        }
    }

    /** The same, before anything else that waits. */
    void shouts(String scene) {
        if (!said(scene) && Script.scene(scene) != null) {
            waiting.remove(scene);
            waiting.addFirst(scene);
            until = Math.min(until, level.getServer().getTickCount() + 10);
        }
    }

    boolean quiet() {
        return waiting.isEmpty() && level.getServer().getTickCount() >= until;
    }

    /** Who of those who are here says a line. */
    private int who(Script.Line line) {
        Entity e = person(line.who());
        return e == null || all.isEmpty() || e.distanceTo(all.getFirst()) > 48.0 ? Talk.NOBODY : e.getId();
    }

    /**
     * Plays a scene that is a film, once; whoever has them off, or whose files do not have it, hears its words instead.
     *
     * @param talks what is said in it, for those
     * @return whether it is over
     */
    boolean plays(String film, Scout.Stand stand, String... talks) {
        String seen = "saw_" + film;
        if (flag(seen)) {
            return true;
        }
        if (all.isEmpty() || Cutscene.watching(all.getFirst())) {
            return false;
        }
        if (stand == null || stand.at() == null || !Campaign.cutscenesEnabled(level.getServer()) || CutsceneSpec.get(film) == null) {
            boolean over = true;
            for (String t : talks) {
                over &= says(t);
            }
            flag(seen, over);
            return over;
        }
        sweeps(stand);
        if (DAYLIGHT.contains(film)) {
            long hour = level.getOverworldClockTime() % 24000L;
            if (hour > 12700L && hour < 22900L) {
                hour(22900L, 23999L, 23100L); // it was a long way, and the sun comes up
            }
        }
        Cutscene.play(all.getFirst(), film, stand.at(), stand.yaw(), -1, () -> {
            flag(seen, true);
            for (String t : talks) {
                kept.putBoolean("said_" + t, true);
            }
        });
        return false;
    }

    /** No grass stands before the camera; whoever lies about there is not shown, see Film. */
    void sweeps(Scout.Stand stand) {
        Scout.mows(level, stand, new Vec3(-7.0, 0.0, -9.0), new Vec3(7.0, 0.0, 12.0));
    }

    // ------------------------------------------------------------------ those who come for a fight

    private List<UUID> band(String name) {
        List<UUID> out = new ArrayList<>();
        for (String id : kept.getStringOr("band_" + name, "").split(" ")) {
            if (!id.isEmpty()) {
                out.add(UUID.fromString(id));
            }
        }
        return out;
    }

    private void band(String name, List<UUID> now) {
        kept.putString("band_" + name, String.join(" ", now.stream().map(UUID::toString).toList()));
        saga.setDirty();
    }

    /** One more of them. */
    HaloMobEntity joins(String band, HaloMobEntity one) {
        if (one != null) {
            List<UUID> now = band(band);
            now.add(one.getUUID());
            band(band, now);
        }
        return one;
    }

    /** Has him do one of these over and over: sit wounded against a wall, bend over somebody. Names of whole motions of his own. */
    void stays(HaloMobEntity m, String... motions) {
        m.setPermanentlyInvulnerable(true);
        if (m.ordered() == null && !m.joined()) {
            m.hold(m.position());
        }
        var graph = m.stage().graph();
        if (graph == null || m.stage().busy()) {
            return;
        }
        var what = graph.named(motions[level.getRandom().nextInt(motions.length)]);
        if (what != null) {
            m.stage().play(what, false, null);
        }
    }

    /** Some of them, on the ground about a place. */
    List<HaloMobEntity> comes(String band, Vec3 about, double round, String... kinds) {
        List<HaloMobEntity> out = new ArrayList<>();
        for (int i = 0; i < kinds.length; i++) {
            double a = (i + level.getRandom().nextDouble() * 0.6) / kinds.length * Math.PI * 2.0, far = round * (0.45 + level.getRandom().nextDouble() * 0.55);
            Vec3 at = ground(about.x + Math.cos(a) * far, about.z + Math.sin(a) * far);
            HaloMobEntity m = at == null ? null : joins(band, HaloWeapons.spawnFaction(level, kinds[i], at));
            if (m != null) {
                out.add(m);
            }
        }
        return out;
    }

    /** The same, and they hold that place, line by line. */
    List<HaloMobEntity> guard(String band, Vec3 about, double round, String... kinds) {
        List<HaloMobEntity> out = comes(band, about, round, kinds);
        dev.halo3mc.mind.Lines.hold(level, about, round + 4.0, out.stream().map(HaloMobEntity::getUUID).toList());
        return out;
    }

    /** They make for a place, in bounds. */
    void push(List<HaloMobEntity> some, Vec3 to) {
        dev.halo3mc.mind.Lines lines = dev.halo3mc.mind.Lines.take(level, to);
        some.forEach(m -> {
            m.order(to);
            lines.joins(m);
        });
    }

    /** Those of them who are alive and here. Whoever has not been seen for a while, with somebody close by, has gone. */
    List<HaloMobEntity> left(String band) {
        List<UUID> ids = band(band);
        List<HaloMobEntity> out = new ArrayList<>();
        int before = ids.size();
        ids.removeIf(id -> {
            net.minecraft.world.entity.Entity e = level.getEntity(id);
            if (e instanceof HaloMobEntity m && m.isAlive()) {
                out.add(m);
                return false;
            }
            return e != null || since > 8 * SECOND;
        });
        if (ids.size() != before) {
            band(band, ids);
        }
        return out;
    }

    /** Whether nobody of them is left. */
    boolean over(String band) {
        left(band);
        return band(band).isEmpty();
    }

    private final java.util.Map<String, List<HaloDropship>> ships = new java.util.HashMap<>();

    /**
     * Has one of their ships bring some of them, who then make for a place.
     *
     * @param side which way from that place they come down, as a yaw; @param far how far off
     * @return whether one is on its way
     */
    boolean ship(String band, String kind, Team team, Vec3 to, double side, double far, String load) {
        double a = Math.toRadians(side);
        Vec3 zone = Dropships.zone(level, to.add(-Math.sin(a) * far, 0.0, Math.cos(a) * far), 0.0, 14.0);
        if (zone == null) {
            return false;
        }
        dev.halo3mc.mind.Lines lines = dev.halo3mc.mind.Lines.take(level, to);
        HaloDropship ship = Dropships.send(level, kind, team, zone, yaw(zone, to), Loads.of(kind, load), 60, mob -> {
            joins(band, mob);
            mob.order(to);
            lines.joins(mob);
        });
        if (ship == null) {
            return false;
        }
        ships.computeIfAbsent(band, k -> new ArrayList<>()).add(ship);
        return true;
    }

    /** Whether one of those ships still has somebody to bring. */
    boolean coming(String band) {
        List<HaloDropship> flying = ships.get(band);
        if (flying != null) {
            flying.removeIf(s -> s.isRemoved() || !s.fightsOn());
        }
        return flying != null && !flying.isEmpty();
    }

    private int alone;

    /**
     * Wave after wave for a place. Whoever dies or runs finds the last one again when he is back.
     *
     * @param sends sends the one with that number, from 0 on. @return whether it came
     * @return whether the last one is beaten
     */
    boolean waves(String band, Vec3 about, double reach, int many, int rest, java.util.function.IntPredicate sends) {
        int wave = count("wave_" + band);
        if (near(about, reach) == null) {
            if (++alone == 45 * SECOND && wave > 0) {
                leaves(band);
                count("wave_" + band, wave - 1);
            }
            return false;
        }
        alone = 0;
        last(band, 3);
        int left = left(band).size();
        boolean beaten = wave == 0 || !coming(band) && since > 10 * SECOND && (over(band) || left <= 1 && since > 90 * SECOND);
        if (!beaten) {
            return false;
        }
        if (wave >= many) {
            leaves(band);
            return true;
        }
        if (wave == 0 || since > rest * SECOND) {
            if (sends.test(wave)) {
                count("wave_" + band, wave + 1);
                since = 1;
            }
        }
        return false;
    }

    /** Takes them away, as far as nobody sees it. */
    void leaves(String band) {
        for (HaloMobEntity m : left(band)) {
            if (near(m.position(), 48.0) == null) {
                m.discard();
            }
        }
        band(band, List.of());
    }

    /** Points out the last of them, who come to him by themselves. */
    void last(String band, int most) {
        List<HaloMobEntity> left = left(band);
        if (left.isEmpty() || left.size() > most) {
            return;
        }
        for (HaloMobEntity m : left) {
            also(Marks.Mark.on("foe" + m.getId(), m, "", 0.4f, Marks.Icon.TARGET, Marks.Tone.ENEMY, ""));
            ServerPlayer to = near(m.position(), 200.0);
            if (to != null && since % 100 == 0) {
                m.order(to.position());
            }
        }
    }

    // ------------------------------------------------------------------ people with a name

    /** One of them, if he is here. */
    HaloMobEntity person(String who) {
        String id = kept.getStringOr("is_" + who, "");
        return !id.isEmpty() && level.getEntity(UUID.fromString(id)) instanceof HaloMobEntity m && m.isAlive() ? m : null;
    }

    /**
     * Sees to it that one of them is here.
     *
     * @param where where he comes from when he is not, or null for not now
     */
    HaloMobEntity person(String who, String kind, String gun, String name, Supplier<Vec3> where) {
        HaloMobEntity there = person(who);
        int missed = there != null ? 0 : kept.getIntOr("lost_" + who, 0) + 1;
        kept.putInt("lost_" + who, missed);
        if (there != null && FACES.containsKey(who) && !there.guise().equals(FACES.get(who))) {
            there.guise(FACES.get(who));
        }
        if (there != null || missed < (kept.contains("is_" + who) ? 3 * SECOND : 1) || missed % 10 != 1) {
            return there;
        }
        Vec3 at = where.get();
        HaloMobEntity m = at == null ? null : HaloWeapons.spawnFaction(level, kind, at);
        if (m == null) {
            return null;
        }
        gone(who);
        if (FACES.containsKey(who)) {
            m.guise(FACES.get(who));
        }
        m.wield(gun);
        m.setCustomName(Component.literal(name));
        m.setCustomNameVisible(false);
        m.addTag(NAMED + who);
        m.setPersistenceRequired();
        kept.putString("is_" + who, m.getStringUUID());
        kept.putInt("lost_" + who, 0);
        saga.setDirty();
        return m;
    }

    /** Humble Corner, who floats and cannot be hurt. */
    HaloMobEntity corner(Vec3 at) {
        HaloMobEntity c = person("corner", "monitor", "", Script.name("corner"), () -> at);
        if (c != null) {
            c.removeFreeWill();
            c.setPermanentlyInvulnerable(true);
            c.setNoGravity(true);
        }
        return c;
    }

    /** Lets him float over there, looking at whoever is with him. */
    void glides(HaloMobEntity c, Vec3 to) {
        Vec3 way = to.subtract(c.position());
        double far = way.length(), step = Math.min(far, far > 24.0 ? far : 0.16 + far * 0.03);
        double bob = Math.sin(level.getGameTime() * 0.08) * 0.008;
        Vec3 next = far < 0.05 ? c.position() : c.position().add(way.scale(step / far));
        ServerPlayer with = near(c.position(), 40.0);
        float yaw = far > 3.0 ? yaw(c.position(), to) : with == null ? c.getYRot() : yaw(c.position(), with.position());
        float turned = net.minecraft.util.Mth.approachDegrees(c.getYRot(), yaw, 9.0f);
        c.snapTo(next.x, next.y + bob, next.z, turned, 0.0f);
        c.setYHeadRot(turned);
        c.setYBodyRot(turned);
        c.setDeltaMovement(Vec3.ZERO);
    }

    /** Somebody with that name is not anywhere any more, wherever another mission has left him. */
    void gone(String who) {
        List<Entity> were = new ArrayList<>();
        level.getAllEntities().forEach(e -> {
            if (e.entityTags().contains(NAMED + who)) {
                were.add(e);
            }
        });
        were.forEach(Entity::discard);
        kept.putString("is_" + who, NOBODY);
        saga.setDirty();
    }

    /** Whether one of them, who has just been loaded, is not the one that counts any more. */
    boolean stray(Entity e) {
        for (String tag : e.entityTags()) {
            if (tag.startsWith(NAMED)) {
                String id = kept.getStringOr("is_" + tag.substring(NAMED.length()), "");
                return !id.isEmpty() && !id.equals(e.getStringUUID());
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ the hour and the ground

    /** Has it be some time of the day for a scene, when it is not about that already; the clock only ever goes on. */
    void hour(long from, long to, long then) {
        if (!all.isEmpty() && Cutscene.watching(all.getFirst())) {
            return; // the sun does not jump while somebody looks at it
        }
        var server = level.getServer();
        var clock = server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK).getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD);
        long now = server.clockManager().getInstance(clock).totalTicks(), hour = Math.floorMod(now, 24000L);
        if (hour < from || hour > to) {
            server.clockManager().setTotalTicks(clock, now - hour + (hour > then ? 24000L : 0L) + then);
        }
    }

    /** Has the land about a place be there for as long as this is asked for. @return whether it is */
    boolean keeps(Vec3 at, int chunks) {
        int x = (int) Math.floor(at.x) >> 4, z = (int) Math.floor(at.z) >> 4;
        if (since % SECOND == 0 || since < 3) {
            level.getChunkSource().addTicketWithRadius(Finale.KEEP, new net.minecraft.world.level.ChunkPos(x, z), chunks);
        }
        return Scout.there(level, x - chunks + 1 << 4, z - chunks + 1 << 4, (x + chunks - 1 << 4) + 15, (z + chunks - 1 << 4) + 15);
    }

    private final java.util.Map<String, Levels> evens = new java.util.HashMap<>();

    /** Evens the ground out about a place, once; @see Levels. @return whether that is done */
    boolean evens(String name, double flat, double blend) {
        if (flag("even_" + name)) {
            return true;
        }
        if (evens.computeIfAbsent(name, n -> new Levels(level, place(n), flat, blend)).done()) {
            evens.remove(name);
            flag("even_" + name, true);
        }
        return flag("even_" + name);
    }

    /** On the ground there, or null when nobody can know. */
    Vec3 ground(double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        return level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) == null ? null : new Vec3(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz), z);
    }

    /** Somewhere behind somebody, where he does not see who comes. */
    Vec3 behind(ServerPlayer p, double far) {
        double a = Math.toRadians(p.getYRot() + 180.0 + (level.getRandom().nextDouble() - 0.5) * 70.0);
        return ground(p.getX() - Math.sin(a) * far, p.getZ() + Math.cos(a) * far);
    }

    /** Who is nearest to a place, or null when nobody is that near. */
    ServerPlayer near(Vec3 at, double reach) {
        ServerPlayer best = null;
        double far = reach;
        for (ServerPlayer p : all) {
            double d = Math.hypot(p.getX() - at.x, p.getZ() - at.z);
            if (d < far) {
                far = d;
                best = p;
            }
        }
        return best;
    }

}
