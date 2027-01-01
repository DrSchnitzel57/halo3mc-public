package dev.halo3mc.story;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.arena.Arenas;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * What is said in a survival world: Chief and Cortana about what they find, the Commander over the radio, the ring's
 * Monitor, and everybody else who came down there. It follows what the player does and never asks for anything. Who has
 * heard what is kept with the world; {@link Moments} notices when something is worth a word.
 */
public final class Story extends SavedData {
    /** How much a talk matters: what matters more waits for its turn, what matters less is left out when somebody is talking. */
    /** ALERT is what he has to know now: who comes, and that somebody great has fallen. */
    public enum Rank { IDLE, FIGHT, ALERT, FIRST, STORY }

    /** Blocks within which others hear a talk along with whom it is for. */
    private static final double ALONG = 40.0;
    /** Ticks a talk waits for its turn at most, by its rank. */
    private static final long[] WAITS = {0, 0, 20 * 8, 20 * 40, 20 * 240};
    /** Ticks of quiet between two talks, by the rank of the later one. */
    private static final long[] QUIET = {20 * 60, 20 * 18, 20 * 4, 20 * 6, 20 * 4};

    private static final Codec<Story> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.STRING.listOf()).fieldOf("heard").forGetter(s -> {
                Map<UUID, List<String>> out = new HashMap<>();
                s.heard.forEach((who, what) -> out.put(who, what.stream().sorted().toList()));
                return out;
            }), Codec.unboundedMap(Codec.STRING, Codec.LONG).fieldOf("when").forGetter(s -> Map.copyOf(s.when)),
            UUIDUtil.STRING_CODEC.optionalFieldOf("chief").forGetter(s -> java.util.Optional.ofNullable(s.first)),
            net.minecraft.core.BlockPos.CODEC.optionalFieldOf("citadel").forGetter(s -> java.util.Optional.ofNullable(s.hall))).apply(i, Story::new));
    private static final SavedDataType<Story> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "story"), () -> new Story(Map.of(), Map.of(), java.util.Optional.empty(), java.util.Optional.empty()), CODEC, null);

    private final Map<UUID, Set<String>> heard = new HashMap<>();
    /** When things of the world's own story happened, in its game time. */
    private final Map<String, Long> when = new HashMap<>();
    private final Map<UUID, Ear> ears = new HashMap<>();
    /** On a server nobody owns: who came first, and who is the Chief just now. */
    private UUID first;
    UUID chief;
    /** Where the way into the control room is, once the Commander has found it. */
    net.minecraft.core.BlockPos hall;

    /** One who waits for his turn. */
    private record Due(String scene, int talk, Function<Script.Line, Integer> by, Rank rank, long from, long until) {
    }

    /** What one player hears just now. */
    private static final class Ear {
        private long busy;
        private Rank last = Rank.IDLE;
        private final Deque<Due> queue = new ArrayDeque<>();
        /** When each scene, and each talk of it, was heard last. */
        private final Map<String, Long> used = new HashMap<>();
    }

    private Story(Map<UUID, List<String>> heard, Map<String, Long> when, java.util.Optional<UUID> first, java.util.Optional<net.minecraft.core.BlockPos> hall) {
        this.first = first.orElse(null);
        this.hall = hall.orElse(null);
        heard.forEach((who, what) -> this.heard.put(who, new HashSet<>(what)));
        this.when.putAll(when);
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Talk.TYPE, Talk.CODEC);
        Cutscene.init();
        Fall.init();
        Wreck.init();
        Inside.init();
        Arrival.init();
        Saga.init();
        Campaign.init();
        Together.init();
        Moments.init();
        Finale.init();
    }

    static Story of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    /** Whether anybody talks to him at all: in a world that is lived in, and not in a match or one of Halo's levels. */
    static boolean hears(ServerPlayer p) {
        var mode = p.gameMode.getGameModeForPlayer();
        boolean allowMode = mode != net.minecraft.world.level.GameType.SPECTATOR && (mode != net.minecraft.world.level.GameType.CREATIVE || Campaign.active(p.level().getServer()));
        return !Cutscene.watching(p) && HaloSettings.is(HaloSettings.Rule.STORY) && p.isAlive() && allowMode && (!Arenas.apart(p.level()) || Arenas.mapOf(p.level()) != null && Arenas.ROOMS.containsKey(Arenas.mapOf(p.level())))
                && !dev.halo3mc.match.Matches.plays(p) && !dev.halo3mc.match.Lobby.holds(p);
    }

    /**
     * Whether the story waits for him: he whose world it is. On a server of its own it is who came first of all, or while he
     * is away another, who then stays it until he leaves. Everybody looks like the Chief.
     */
    public static boolean isChief(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        if (server.getSingleplayerProfile() != null) {
            return server.isSingleplayerOwner(p.nameAndId());
        }
        Story story = of(server);
        var players = server.getPlayerList();
        if (story.chief == null || players.getPlayer(story.chief) == null) {
            story.chief = story.first != null && players.getPlayer(story.first) != null ? story.first
                    : players.getPlayers().isEmpty() ? p.getUUID() : players.getPlayers().getFirst().getUUID();
            if (story.first == null) {
                story.first = story.chief;
                story.setDirty();
            }
        }
        return p.getUUID().equals(story.chief);
    }

    /**
     * Whether a talk can be had with him at all, and with those who are there. Everybody is the Chief, and has Cortana with him.
     */
    private static boolean suits(ServerPlayer p, List<Script.Line> talk, Function<Script.Line, Integer> by) {
        return talk.stream().anyMatch(l -> by.apply(l) != Talk.LEFT_OUT);
    }

    // ------------------------------------------------------------------ what has been

    boolean knows(ServerPlayer p, String what) {
        return heard.getOrDefault(p.getUUID(), Set.of()).contains(what);
    }

    /** @return whether it was new */
    boolean note(ServerPlayer p, String what) {
        boolean fresh = heard.computeIfAbsent(p.getUUID(), u -> new HashSet<>()).add(what);
        if (fresh) {
            setDirty();
        }
        return fresh;
    }

    /** When something of the world's own story happened, or -1. */
    long since(String what) {
        return when.getOrDefault(what, -1L);
    }

    void happened(ServerPlayer p, String what) {
        happened(p.level(), what);
    }

    void happened(net.minecraft.server.level.ServerLevel level, String what) {
        when.putIfAbsent(what, level.getGameTime());
        setDirty();
    }

    /** What is known of the way into the control room. */
    private static final Set<String> HALL = Set.of("control", "citadel", "open", "end");

    void forgetHall() {
        hall = null;
        HALL.forEach(when::remove);
        heard.values().forEach(all -> all.removeIf(s -> s.startsWith("control") || s.startsWith("end")));
        setDirty();
    }

    void forget(ServerPlayer p) {
        heard.remove(p.getUUID());
        when.keySet().retainAll(HALL);
        ears.remove(p.getUUID());
        setDirty();
    }

    // ------------------------------------------------------------------ what is said

    private static final Function<Script.Line, Integer> UNSEEN = l -> Talk.NOBODY;

    /** Has all talks of a scene said, once ever. @return whether it had not been before */
    boolean once(ServerPlayer p, String scene, Rank rank) {
        return once(p, scene, rank, UNSEEN);
    }

    boolean once(ServerPlayer p, String scene, Rank rank, Function<Script.Line, Integer> by) {
        List<List<Script.Line>> talks = Script.scene(scene).talks();
        if (talks.stream().noneMatch(t -> suits(p, t, by)) || !note(p, scene)) {
            return false;
        }
        for (int i = 0; i < talks.size(); i++) {
            if (suits(p, talks.get(i), by)) {
                say(p, scene, i, by, rank, i * 20 * 5);
            }
        }
        return true;
    }

    /** The same for one of its talks. */
    boolean onceOf(ServerPlayer p, String scene, int talk, Rank rank, Function<Script.Line, Integer> by) {
        return suits(p, Script.scene(scene).talks().get(talk), by) && note(p, talk == 0 ? scene : scene + "." + talk) && say(p, scene, talk, by, rank, 0);
    }

    /**
     * Has the talk of a scene said that has not been heard for longest, unless the scene itself was just heard.
     *
     * @param rests ticks until the scene may come again
     */
    boolean some(ServerPlayer p, String scene, Rank rank, long rests) {
        return some(p, scene, rank, rests, UNSEEN);
    }

    boolean some(ServerPlayer p, String scene, Rank rank, long rests, Function<Script.Line, Integer> by) {
        Ear ear = ears.computeIfAbsent(p.getUUID(), u -> new Ear());
        long now = p.level().getServer().getTickCount();
        return now - ear.used.getOrDefault(scene, -1_000_000L) >= rests && !busy(ear, rank, now) && freshest(p, ear, scene, rank, by);
    }

    /** Something great is over: said now, or as soon as whoever is talking has done, if that is soon enough. */
    boolean soon(ServerPlayer p, String scene, long rests) {
        Ear ear = ears.computeIfAbsent(p.getUUID(), u -> new Ear());
        return p.level().getServer().getTickCount() - ear.used.getOrDefault(scene, -1_000_000L) >= rests && ear.queue.stream().noneMatch(d -> d.scene.equals(scene))
                && freshest(p, ear, scene, Rank.ALERT, UNSEEN);
    }

    private boolean freshest(ServerPlayer p, Ear ear, String scene, Rank rank, Function<Script.Line, Integer> by) {
        List<List<Script.Line>> talks = Script.scene(scene).talks();
        int best = -1;
        double oldest = Double.MAX_VALUE;
        for (int i = 0; i < talks.size(); i++) {
            if (!suits(p, talks.get(i), by)) {
                continue;
            }
            // Those never heard first, in any order.
            double age = ear.used.getOrDefault(scene + i, -1_000_000L) + p.getRandom().nextDouble();
            if (age < oldest) {
                oldest = age;
                best = i;
            }
        }
        return best >= 0 && say(p, scene, best, by, rank, 0);
    }

    private static boolean busy(Ear ear, Rank rank, long now) {
        return now < ear.busy + QUIET[rank.ordinal()] || !ear.queue.isEmpty();
    }

    /** @param after ticks from now on that it should not come before */
    private boolean say(ServerPlayer p, String scene, int talk, Function<Script.Line, Integer> by, Rank rank, int after) {
        Ear ear = ears.computeIfAbsent(p.getUUID(), u -> new Ear());
        long now = p.level().getServer().getTickCount();
        // Priority queue: main story beats clear stale low-priority ambient banter waiting in line.
        if (rank == Rank.STORY) {
            ear.queue.removeIf(d -> d.rank.compareTo(Rank.STORY) < 0);
        }
        if (after == 0 && !busy(ear, rank, now)) {
            begin(p, ear, scene, talk, by, rank, now);
            return true;
        }
        if (WAITS[rank.ordinal()] == 0) {
            return false;
        }
        ear.queue.add(new Due(scene, talk, by, rank, now + after, now + after + WAITS[rank.ordinal()]));
        return true;
    }

    private void begin(ServerPlayer p, Ear ear, String scene, int talk, Function<Script.Line, Integer> by, Rank rank, long now) {
        Script.Scene s = Script.scene(scene);
        int[] who = s.talks().get(talk).stream().mapToInt(by::apply).toArray();
        Talk message = new Talk(scene, talk, who);
        List<ServerPlayer> all = new ArrayList<>(p.level().players());
        // What the story itself has to say goes over the radio.
        all.removeIf(o -> o != p && (o.distanceTo(p) > ALONG && rank != Rank.STORY || !hears(o)));
        for (ServerPlayer o : all) {
            Ear his = ears.computeIfAbsent(o.getUUID(), u -> new Ear());
            his.busy = now + s.ticks(talk);
            his.last = rank;
            his.used.put(scene, now);
            his.used.put(scene + talk, now);
            if (rank.compareTo(Rank.FIRST) >= 0) {
                note(o, talk == 0 ? scene : scene + "." + talk);
            }
            if (ServerPlayNetworking.canSend(o, Talk.TYPE)) {
                ServerPlayNetworking.send(o, message);
            }
        }
    }

    void interrupt(ServerPlayer p, String scene, int talk, Function<Script.Line, Integer> by) {
        Ear ear = ears.computeIfAbsent(p.getUUID(), u -> new Ear());
        ear.queue.clear();
        begin(p, ear, scene, talk, by, Rank.STORY, p.level().getServer().getTickCount());
    }

    /** Playback owns the dialogue clock so loading and skipping cannot leave queued lines behind. */
    void startPlayback(ServerPlayer p, List<CutsceneSpec.Definition> sequence) {
        Ear ear = ears.computeIfAbsent(p.getUUID(), u -> new Ear());
        ear.queue.clear();
        long now = p.level().getServer().getTickCount();
        ear.busy = now;
        for (var part : sequence) {
            Script.Scene scene = Script.scene(part.scene());
            if (scene == null) continue;
            ear.used.put(part.scene(), now);
            for (int i : part.said()) {
                ear.used.put(part.scene() + i, now);
                note(p, i == 0 ? part.scene() : part.scene() + "." + i);
            }
        }
    }

    /** Those who wait get their turn. */
    void tick(ServerPlayer p) {
        Ear ear = ears.get(p.getUUID());
        if (ear == null || ear.queue.isEmpty()) {
            return;
        }
        long now = p.level().getServer().getTickCount();
        ear.queue.removeIf(d -> now > d.until);
        Due next = null;
        for (Due d : ear.queue) {
            if (d.from <= now && (next == null || d.rank.compareTo(next.rank) > 0)) {
                next = d;
            }
        }
        if (next != null && now >= ear.busy + QUIET[next.rank.ordinal()]) {
            ear.queue.remove(next);
            begin(p, ear, next.scene, next.talk, next.by, next.rank, now);
        }
    }

    /** Whether he has heard any of it since he came. */
    boolean said(ServerPlayer p, String scene) {
        Ear ear = ears.get(p.getUUID());
        return ear != null && ear.used.containsKey(scene);
    }

    /** Whether it is quiet enough for something new. */
    boolean quiet(ServerPlayer p, long ticks) {
        Ear ear = ears.get(p.getUUID());
        return ear == null || ear.queue.isEmpty() && p.level().getServer().getTickCount() > ear.busy + ticks;
    }

    /** For {@code /halo3 story say}: at once, whatever else goes on. */
    public static boolean show(ServerPlayer p, String scene, int talk) {
        return show(p, scene, talk, l -> Moments.voice(p, l.who()));
    }

    /** @param by who of those around says each line */
    public static boolean show(ServerPlayer p, String scene, int talk, Function<Script.Line, Integer> by) {
        Script.Scene s = Script.scene(scene);
        if (s == null || talk < 0 || talk >= s.talks().size()) {
            return false;
        }
        Story story = of(p.level().getServer());
        story.begin(p, story.ears.computeIfAbsent(p.getUUID(), u -> new Ear()), scene, talk, by, Rank.STORY, p.level().getServer().getTickCount());
        return true;
    }

    /** For {@code /halo3 story again}: from the beginning. */
    public static void again(ServerPlayer p) {
        Story story = of(p.level().getServer());
        story.forgetHall();
        story.forget(p);
    }

    /** Somebody seen saying it, or nobody. */
    static Function<Script.Line, Integer> by(Entity who) {
        return l -> who == null ? Talk.NOBODY : who.getId();
    }
}
