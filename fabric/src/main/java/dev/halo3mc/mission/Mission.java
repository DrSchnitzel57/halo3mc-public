package dev.halo3mc.mission;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.MapStock;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Bases;
import dev.halo3mc.frontier.Squads;
import dev.halo3mc.mission.MissionFile.Start;
import dev.halo3mc.mission.MissionFile.Task;
import dev.halo3mc.mission.MissionFile.Team;
import dev.halo3mc.mission.MissionFile.Who;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.Scarabs;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What goes on in one of Halo's campaign levels: Bungie's own scripts bring the squads as somebody gets to where they are,
 * and every squad does what its objective has for it, just as it was written for the game itself.
 */
public final class Mission {
    /** Somebody or something a squad brought. */
    /** Holds the ground under whoever takes part. */
    private static final TicketType KEEP = Registry.register(BuiltInRegistries.TICKET_TYPE, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "mission"),
            new TicketType(60L, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION));
    /** Blocks from the players to where nothing goes on any more. */
    private static final double FAR = 420.0;

    static final class Member {
        final UUID id;
        final int squad;
        final String start;
        boolean dead;
        int objective;
        int task = -1;
        /** What he came in, or null. */
        UUID ride;
        /** Where he was told to be, and when. */
        Vec3 spot;
        long since;
        /** Where he was last seen. */
        Vec3 seen;

        Member(UUID id, int squad, String start, int objective, Vec3 seen) {
            this.seen = seen;
            this.id = id;
            this.squad = squad;
            this.start = start;
            this.objective = objective;
        }
    }

    private static final class Kept extends SavedData {
        private static final Codec<Kept> CODEC = Codec.STRING.xmap(Kept::new, k -> k.now == null ? k.text : k.now.kept().toString()).fieldOf("mission").codec();
        static final SavedDataType<Kept> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "mission"), () -> new Kept(""), CODEC, null);

        String text;
        Mission now;

        private Kept(String text) {
            this.text = text;
        }
    }

    private static final Map<ServerLevel, Mission> ALL = new WeakHashMap<>();

    final ServerLevel level;
    final MissionFile file;
    final MapThings things;
    final MapStock stock;
    private final Kept kept;
    private Teller teller;
    private Words words;

    private final Map<UUID, Member> members = new LinkedHashMap<>();
    /** What came with which start of which squad. */
    final Map<String, UUID> rides = new HashMap<>();
    /** Whom Halo's players and marines get along with. */
    final Set<String> allies = new HashSet<>();
    private final Map<Integer, Integer> fallen = new HashMap<>();
    /** Tasks that were on once, or off once, and stay so; and what scripts say of them. */
    private final Set<Integer> latched = new HashSet<>();
    final Map<Integer, Boolean> decided = new HashMap<>();
    private final Set<Integer> open = new HashSet<>();
    /** Which set of the level's sections is on, which volumes do not switch it, and how each device is. */
    int set;
    final Set<String> quiet = new HashSet<>();
    /** Those that fly about in the distance. */
    final Set<String> flocks = new HashSet<>();
    final Map<Integer, Float> settings = new HashMap<>();
    final Map<Integer, Float> positions = new HashMap<>();
    final Set<Integer> powerless = new HashSet<>();
    final Set<Integer> told = new HashSet<>();
    /** Switches that can be pulled only once more, and whether that has still to be done. */
    final Map<Integer, Boolean> once = new HashMap<>();
    /** Who has had what the level begins with. */
    private final Set<UUID> fitted = new LinkedHashSet<>();
    /** Things that hang on others, by their numbers. @param on a name or the id of somebody */
    record Hang(Object on, String there, String here) {
    }

    final Map<Integer, Hang> hangs = new LinkedHashMap<>();
    /** Values of their own things have been given. */
    final Map<Integer, String> values = new HashMap<>();
    private final List<Integer> switches = new ArrayList<>();
    private final List<Integer> machines = new ArrayList<>();
    private boolean over;
    private boolean rests;
    /** Nobody tells a story here: it is a world, and every door and lift in it works. */
    private boolean free;
    /** What of the sky everybody has been told is not there. */
    private String clear = "";
    /** Where somebody comes back who has died, or null for where it all begins. */
    private MapThings.Start back;

    private Mission(ServerLevel level, MissionFile file, MapThings things, MapStock stock) {
        this.level = level;
        this.file = file;
        this.things = things;
        this.stock = stock;
        for (int i = 0; i < things.things.size(); i++) {
            if (things.things.get(i).called() != null) {
                switch (things.things.get(i).kind()) {
                    case "controls" -> switches.add(i);
                    case "machines" -> machines.add(i);
                    default -> { }
                }
            }
        }
        kept = level.getDataStorage().computeIfAbsent(Kept.TYPE);
        fresh();
        if (!kept.text.isEmpty()) {
            try {
                if (!resume(JsonParser.parseString(kept.text).getAsJsonObject())) {
                    fresh();
                }
            } catch (RuntimeException e) {
                Halo3Mod.LOGGER.error("Halo 3: how far {} was cannot be read; it begins anew", things.title, e);
                fresh();
            }
        }
        kept.now = this;
    }

    private void fresh() {
        members.clear();
        rides.clear();
        fallen.clear();
        latched.clear();
        decided.clear();
        settings.clear();
        positions.clear();
        once.clear();
        powerless.clear();
        told.clear();
        fitted.clear();
        hangs.clear();
        values.clear();
        quiet.clear();
        flocks.clear();
        open.clear();
        allies.clear();
        set = 0;
        over = false;
        back = null;
        for (int i = 0; i < file.settings.size(); i++) {
            settings.put(i, file.settings.get(i));
            if (file.once.get(i)) {
                once.put(i, true);
            }
        }
        for (int i = 0; i < things.things.size(); i++) {
            Set<String> how = things.things.get(i).called() == null ? Set.of() : things.things.get(i).called().device();
            if (how.contains("off")) {
                powerless.add(i);
            }
            if (how.contains("told")) {
                told.add(i);
            }
            if (how.contains("open")) {
                positions.put(i, 1.0f);
            }
        }
        words = new Words(this);
        teller = new Teller(file.script, words, level.getSeed());
        words.teller = teller;
    }

    /** What goes on in a level, or null when nothing does. */
    public static Mission of(ServerLevel level) {
        String map = Arenas.mapOf(level);
        if (map == null || !Arenas.LEVELS.containsKey(map) || Terrain.mapOf(level) == null) {
            return null;
        }
        return ALL.computeIfAbsent(level, l -> {
            MissionFile file = MissionFile.get(map);
            MapThings things = MapThings.get(map);
            MapStock stock = MapStock.of(l);
            Mission m = file == null || things == null || stock == null ? null : new Mission(l, file, things, stock);
            if (m != null && !Arenas.STORIED.contains(map)) {
                m.alone();
            }
            return m;
        });
    }

    public static void register() {
        MissionNet.register();
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            Mission m = ALL.get(level);
            if (m != null && entity.getRemovalReason() != null && entity.getRemovalReason().shouldDestroy()) {
                m.lost(entity.getUUID());
            }
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            Mission m = entity.level() instanceof ServerLevel level ? ALL.get(level) : null;
            if (m != null) {
                m.lost(entity.getUUID());
            }
        });
    }

    /** Where one may begin, as Halo's own menu has it. */
    public static final List<String> POINTS = List.of("The beginning", "Rally point Alpha", "Rally point Bravo");
    /** Which of those it began at. */
    int from;

    /** How far they have got, or false while everything is as it was at first. */
    public boolean under() {
        return back != null;
    }

    /**
     * Has it all begin again: nobody is where he was, and everything stands as it did.
     *
     * @param from one of {@link #POINTS}
     */
    public void again(int from) {
        stock.resetScript();
        stock.restock();
        free = false;
        this.from = Math.clamp(from, 0, POINTS.size() - 1);
        for (Member m : List.copyOf(members.values())) {
            Entity e = level.getEntity(m.id);
            if (e != null) {
                e.discard();
            }
        }
        for (UUID id : List.copyOf(rides.values())) {
            Entity e = level.getEntity(id);
            if (e != null) {
                e.discard();
            }
        }
        fresh();
        kept.setDirty();
        if (!free && !Arenas.STORIED.contains(Arenas.mapOf(level))) {
            quiet();
        }
    }

    // ------------------------------------------------------------------ one tick

    public void tick() {
        List<ServerPlayer> players = players();
        if (players.isEmpty()) {
            return;
        }
        if (over || rests) {
            if (level.getGameTime() % 10 == 0) {
                devices();
            }
            return;
        }
        switches(players);
        teller.tick();
        long now = level.getGameTime();
        for (int i = 0; i < file.objectives.size(); i++) {
            if ((now + i) % 20 == 0) {
                assign(i);
            }
        }
        if (now % 10 == 0) {
            devices();
        }
        if (now % 20 == 0) {
            awake(players);
            fit(players);
        }
        words.tick();
        kept.setDirty();
    }

    /** Goes on with everybody who is not too far off, also where nobody sees it: a battle does not wait behind a hill. */
    private void awake(List<ServerPlayer> players) {
        Set<ChunkPos> all = new HashSet<>();
        for (Member m : members.values()) {
            if (m.dead) {
                continue;
            }
            Entity e = level.getEntity(m.id);
            if (e != null) {
                m.seen = e.position();
            }
            if (players.stream().anyMatch(p -> p.distanceToSqr(m.seen) < FAR * FAR)) {
                all.add(ChunkPos.containing(net.minecraft.core.BlockPos.containing(m.seen)));
            }
        }
        all.forEach(at -> level.getChunkSource().addTicketWithRadius(KEEP, at, 2));
    }

    /** Hands out what the level begins with, once to everybody who is there before it is well under way. */
    private void fit(List<ServerPlayer> players) {
        for (ServerPlayer p : players) {
            if (file.kits.isEmpty() || p.isCreative() || !HaloSpartanMode.isOn(p) || !fitted.add(p.getUUID()) || set > 2) {
                continue;
            }
            MissionFile.Kit kit = file.kits.get(Math.min(fitted.size() - 1, file.kits.size() - 1));
            for (String gun : kit.guns()) {
                String id = Squads.gun(gun);
                if (id != null && p.getInventory().countItem(HaloWeapons.get(id)) == 0) {
                    Bases.give(p, HaloGroundWeaponEntity.freshStack(id));
                }
            }
            grenades(p, "frag_grenade", kit.frags());
            grenades(p, "plasma_grenade", kit.plasmas());
        }
    }

    private static void grenades(ServerPlayer p, String kind, int many) {
        int need = many - p.getInventory().countItem(HaloWeapons.get(kind));
        if (need > 0) {
            Bases.give(p, new ItemStack(HaloWeapons.get(kind), need));
        }
    }

    /** Whoever plays it. */
    List<ServerPlayer> players() {
        return level.players().stream().filter(p -> !p.isSpectator() && p.isAlive()).toList();
    }

    /** Whether the story has made a place safe that kills whoever comes into it. */
    public static boolean spares(ServerLevel level, AABB pit) {
        Mission m = of(level);
        return m != null && m.quiet.stream().anyMatch(name -> m.things.in(name, pit.getCenter()));
    }

    /** The set of sections somebody has got to. */
    private void switches(List<ServerPlayer> players) {
        for (MissionFile.Switch s : file.switches) {
            String name = file.volumes.get(s.volume());
            boolean last = s.commit() >= 0;
            int to = last ? s.commit() : s.begin();
            // A set gets ready in one place and is on in another; where there is no other the first will do.
            if (to == set || to < 0 || quiet.contains(name) || !last && file.switches.stream().anyMatch(o -> o.commit() == to)
                    || last && file.switches.stream().anyMatch(o -> o.begin() == to) && file.switches.stream().allMatch(o -> o.begin() != to || quiet.contains(file.volumes.get(o.volume())))) {
                continue;
            }
            if (players.stream().anyMatch(p -> things.in(name, middle(p)))) {
                set = to;
            }
        }
    }

    static Vec3 middle(Entity e) {
        return e.position().add(0.0, e.getBbHeight() * 0.5, 0.0);
    }

    void end() {
        over = true;
    }

    /** Has one of the level's own scripts run now; Bungie left a few in with which to try out one part of it. */
    public String tell(String script) {
        if (!teller.has(script)) {
            return "The level knows no script of the name " + script;
        }
        teller.wake(script);
        return "It goes on with " + script;
    }

    public boolean ended() {
        return over;
    }

    /** They have got so far: from now on whoever dies comes back here. */
    void save() {
        for (ServerPlayer p : players()) {
            Entity on = p.getRootVehicle();
            if (on.onGround() || on instanceof HaloVehicleEntity) {
                Vec3 at = Arenas.stand(level, p.position());
                back = new MapThings.Start(at, p.getYRot());
                return;
            }
        }
    }

    /** Where somebody who comes to a level now is set down: by whoever is there already, or as far as they had got. */
    public static MapThings.Start arrives(ServerLevel level, ServerPlayer who) {
        Mission m = of(level);
        if (m == null) {
            return null;
        }
        for (ServerPlayer p : m.players()) {
            if (p != who && p.onGround() && p.getVehicle() == null) {
                Vec3 behind = p.position().add(Vec3.directionFromRotation(0.0f, p.getYRot()).scale(-2.0));
                return new MapThings.Start(level.noCollision(who.getDimensions(who.getPose()).makeBoundingBox(behind)) ? behind : p.position(), p.getYRot());
            }
        }
        return m.back;
    }

    // ------------------------------------------------------------------ who there is

    private void lost(UUID id) {
        Member m = members.get(id);
        if (m != null && !m.dead) {
            m.dead = true;
            teller.drop(id);
            if (m.task >= 0) {
                fallen.merge(m.objective << 12 | m.task, 1, Integer::sum);
            }
        }
    }

    Member member(UUID id) {
        return members.get(id);
    }

    /** Everybody alive who is meant by a name: a squad, one of a squad, a group of squads, an objective or a task of it. */
    List<Member> meant(Object what) {
        List<Member> out = new ArrayList<>();
        if (what instanceof List<?> some) {
            some.forEach(one -> out.addAll(meant(one)));
        } else if (what instanceof UUID id) {
            Member m = members.get(id);
            if (m != null && !m.dead) {
                out.add(m);
            }
        } else if (what instanceof String name) {
            int cut = name.indexOf('/');
            String first = cut < 0 ? name : name.substring(0, cut), second = cut < 0 ? "" : name.substring(cut + 1);
            Integer squad = file.squad.get(first), objective = file.objective.get(first);
            int group = file.groups.indexOf(first);
            for (Member m : members.values()) {
                if (m.dead) {
                    continue;
                }
                boolean in = squad != null && m.squad == squad && (second.isEmpty() || m.start.equals(second));
                if (!in && objective != null && m.objective == objective) {
                    in = second.isEmpty() || within(objective, m.task, second);
                }
                if (!in && group >= 0) {
                    for (int g = file.squads.get(m.squad).group(); g >= 0 && !in; g = file.above.get(g)) {
                        in = g == group;
                    }
                }
                if (in) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** Whether a task is the one called so, or part of it. */
    private boolean within(int objective, int task, String name) {
        List<Task> tasks = file.objectives.get(objective).tasks();
        for (int t = task; t >= 0 && t < tasks.size(); t = tasks.get(t).parent) {
            if (tasks.get(t).name.equals(name)) {
                return true;
            }
        }
        return false;
    }

    Entity entity(Object what) {
        return what instanceof UUID id ? level.getEntity(id) : null;
    }

    /** The machine a start of a squad brought, or that whoever started there is in. */
    UUID ride(Object what) {
        if (what instanceof String name) {
            UUID id = rides.get(name);
            if (id == null && name.indexOf('/') < 0) {
                id = rides.entrySet().stream().filter(e -> e.getKey().startsWith(name + "/")).map(Map.Entry::getValue).findFirst().orElse(null);
            }
            if (id != null) {
                return id;
            }
        }
        for (Member m : meant(what)) {
            Entity e = level.getEntity(m.id);
            if (e instanceof HaloVehicleEntity) {
                return m.id;
            }
            if (e != null && e.getVehicle() instanceof HaloVehicleEntity v) {
                return v.getUUID();
            }
            if (m.ride != null) {
                return m.ride;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ bringing them

    /** Brings a squad. @param many how many of it, 0 for as many as belong to it */
    void place(String name, int many) {
        int cut = name.indexOf('/');
        Integer number = file.squad.get(cut < 0 ? name : name.substring(0, cut));
        if (number == null) {
            Halo3Mod.LOGGER.debug("Halo 3: nobody is called {}", name);
            return;
        }
        String only = cut < 0 ? "" : name.substring(cut + 1);
        int left = many > 0 ? many : Integer.MAX_VALUE;
        for (Team team : file.squads.get(number).teams()) {
            List<Start> starts = only.isEmpty() ? team.starts() : team.starts().stream().filter(s -> s.name().equals(only)).toList();
            int count = Math.min(left, many > 0 ? many : team.count() > 0 && only.isEmpty() ? team.count() : starts.size());
            for (int i = 0; i < count && !starts.isEmpty(); i++) {
                bring(number, team, starts.get(i % starts.size()));
            }
            left -= starts.isEmpty() ? 0 : count;
        }
    }

    private void bring(int number, Team team, Start start) {
        MissionFile.Squad squad = file.squads.get(number);
        Who who = start.who().over(team.who());
        String key = squad.name() + "/" + start.name();
        level.getChunkAt(net.minecraft.core.BlockPos.containing(start.at()));
        if (who.vehicle().equals("phantom") || who.vehicle().equals("pelican")) {
            HaloDropship ship = HaloDropship.place(level, who.vehicle(), who.vehicle().equals("pelican") ? HaloFactions.Team.UNSC : HaloFactions.Team.COVENANT, start.at(), start.yaw());
            if (ship != null) {
                rides.put(key, ship.getUUID());
                Member m = join(ship, number, start);
                m.ride = ship.getUUID();
                begin(m, who);
            }
            return;
        }
        if (who.who().equals("scarab")) {
            Set<HaloScarab> before = Set.copyOf(Scarabs.in(level));
            String wrong = Scarabs.drop(level, start.at(), start.yaw());
            Scarabs.in(level).stream().filter(x -> !before.contains(x)).findFirst().ifPresent(x -> {
                join(x, number, start);
                file.giants.entrySet().stream().min(java.util.Comparator.comparingDouble(g -> g.getValue().distanceToSqr(start.at())))
                        .ifPresent(g -> rides.put(g.getKey(), x.getUUID()));
            });
            if (!wrong.isEmpty()) {
                Halo3Mod.LOGGER.warn("Halo 3: no Scarab comes: {}", wrong);
            }
            return;
        }
        HaloVehicleEntity machine = null;
        int seat = 0;
        if (!who.vehicle().isEmpty() && !start.seat().equals("none")) {
            String id = MapStock.ride(who.vehicle(), who.variant());
            machine = id == null ? null : Dropships.machine(level, id, start.at().add(0.0, 0.1, 0.0), start.yaw());
            if (machine != null) {
                rides.put(key, machine.getUUID());
            }
            if (start.seat().equals("empty")) {
                return;
            }
        } else if (start.seat().equals("gunner") || start.seat().equals("passenger")) {
            for (Map.Entry<String, UUID> e : rides.entrySet()) {
                if (e.getKey().startsWith(squad.name() + "/") && level.getEntity(e.getValue()) instanceof HaloVehicleEntity v
                        && (machine == null || v.distanceToSqr(start.at()) < machine.distanceToSqr(start.at()))) {
                    int free = free(v, start.seat().equals("gunner"));
                    if (free >= 0) {
                        machine = v;
                        seat = free;
                    }
                }
            }
        }
        HaloMobEntity mob = HaloWeapons.spawnFaction(level, rank(Squads.who(who.who()), team.major()), Arenas.stand(level, start.at()));
        if (mob == null) {
            return;
        }
        mob.setPersistenceRequired();
        if (allies.contains(kin(who.who()))) {
            mob.befriend();
        }
        String gun = Squads.gun(who.gun());
        if (gun != null) {
            mob.wield(gun);
        }
        mob.setYRot(start.yaw());
        mob.setYBodyRot(start.yaw());
        mob.setYHeadRot(start.yaw());
        mob.hold(mob.position());
        Member m = join(mob, number, start);
        if (machine != null && machine.crew().take(mob, seat, HaloCrew.Act.SIT)) {
            m.ride = machine.getUUID();
        }
        begin(m, who);
    }

    private Member join(Entity e, int squad, Start start) {
        Member m = new Member(e.getUUID(), squad, start.name(), file.squads.get(squad).objective(), e.position());
        members.put(m.id, m);
        return m;
    }

    private void begin(Member m, Who who) {
        if (!who.script().isEmpty()) {
            teller.act(m.id, who.script());
        }
    }

    /** A seat for somebody who shoots or who only comes along, or -1. */
    static int free(HaloVehicleEntity v, boolean gunner) {
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(v.vehicleId());
        for (int i = 1; seats != null && i < seats.length; i++) {
            if (seats[i].turret() == gunner && v.crew().at(i) == null) {
                return i;
            }
        }
        return -1;
    }

    /** Whom Bungie counts somebody among. */
    static String kin(String who) {
        return who.startsWith("elite") || who.equals("dervish") ? "covenant" : who.startsWith("sentinel") ? "sentinel" : who.startsWith("flood") ? "flood"
                : who.equals("monitor") ? "guilty" : who.startsWith("marine") || who.equals("worker") ? "human" : "brute";
    }

    /** Some of a squad are of a higher rank than the rest, the more the harder it is. */
    private String rank(String who, int major) {
        String higher = who + "_major";
        if (!HaloFactions.isKnown(higher)) {
            return who;
        }
        double share = switch (major) {
            case 1 -> 0.08;
            case 2 -> 0.5;
            case 3 -> 0.0;
            case 4 -> 1.0;
            default -> 0.12 + 0.12 * HaloDifficulty.current(level.getDifficulty()).ordinal();
        };
        return level.getRandom().nextDouble() < share ? higher : who;
    }

    // ------------------------------------------------------------------ what they are to do

    void aim(Object whom, String objective) {
        Integer to = file.objective.get(objective);
        for (Member m : to == null ? List.<Member>of() : meant(whom)) {
            if (m.objective != to) {
                m.objective = to;
                m.task = -1;
            }
        }
    }

    /** Whether a task is there to be done. */
    boolean on(int objective, int task) {
        int key = objective << 12 | task;
        Boolean said = decided.get(key);
        if (said != null) {
            return said;
        }
        Task t = file.objectives.get(objective).tasks().get(task);
        if (t.condition == null) {
            return true;
        }
        if (latched.contains(key)) {
            return (t.flags & Task.LATCH_ON) != 0;
        }
        boolean so = teller.so(t.condition);
        // On once and for all, or off once and for all as soon as it has been on.
        if ((t.flags & Task.LATCH_ON) != 0 && so || (t.flags & Task.LATCH_OFF) != 0 && !so && open.contains(key)) {
            latched.add(key);
        }
        if (so) {
            open.add(key);
        }
        return so;
    }

    private void assign(int objective) {
        List<Member> all = new ArrayList<>();
        for (Member m : members.values()) {
            if (!m.dead && m.objective == objective) {
                all.add(m);
            }
        }
        if (all.isEmpty()) {
            return;
        }
        Map<Member, Integer> to = new HashMap<>();
        share(objective, file.objectives.get(objective).first(), all, to);
        for (Member m : to.keySet()) {
            int task = to.get(m);
            boolean other = m.task != task;
            m.task = task;
            if (other && task >= 0 && !file.objectives.get(objective).tasks().get(task).script.isEmpty()) {
                teller.act(m.id, file.objectives.get(objective).tasks().get(task).script);
            }
            if (task >= 0 && teller.acts(m.id) == null) {
                words.post(m, file.objectives.get(objective).tasks().get(task), other);
            }
        }
    }

    /** Gives everybody the first thing that is on, that is for him and that still takes somebody. */
    private void share(int objective, List<Integer> tasks, Collection<Member> all, Map<Member, Integer> to) {
        List<Task> known = file.objectives.get(objective).tasks();
        List<Member> left = new ArrayList<>(all);
        for (int number : tasks) {
            if (left.isEmpty()) {
                return;
            }
            Task t = known.get(number);
            int key = objective << 12 | number;
            if (t.bodies > 0 && fallen.getOrDefault(key, 0) >= t.bodies || !on(objective, number)) {
                continue;
            }
            List<Member> fit = new ArrayList<>(left.stream().filter(m -> words.suits(m, t.suits)).toList());
            // Whoever does it already goes on with it.
            fit.sort(java.util.Comparator.comparingInt(m -> within(objective, m.task, t.name) ? 0 : 1));
            if (t.most > 0 && fit.size() > t.most) {
                fit = fit.subList(0, t.most);
            }
            Map<Member, Integer> below = new HashMap<>();
            if (!t.children.isEmpty()) {
                share(objective, t.children, fit, below);
            }
            if ((t.flags & Task.GATE) == 0 && (!t.areas.isEmpty() || !t.follow.isEmpty() || t.children.isEmpty())) {
                fit.forEach(m -> below.putIfAbsent(m, number));
            }
            to.putAll(below);
            left.removeAll(below.keySet());
        }
    }

    // ------------------------------------------------------------------ machines and switches

    /** Has every device that is there be as it should. */
    private void devices() {
        for (Map.Entry<Integer, Float> e : settings.entrySet()) {
            for (int number : stock.moved(e.getKey())) {
                if (stock.here(number) instanceof HaloProp p) {
                    p.move(e.getValue());
                }
            }
        }
        positions.forEach((number, where) -> {
            if (stock.here(number) instanceof HaloProp p) {
                p.move(where);
            }
        });
        for (int number : switches) {
            if (stock.here(number) instanceof HaloProp p) {
                p.spent(!answers(number));
            }
        }
        // What was too far away when a script said so is told as soon as it is there.
        hangs.forEach((number, how) -> {
            Entity on = how.on instanceof String name ? stock.called(name, false).stream().map(stock::here).filter(java.util.Objects::nonNull).findFirst().orElse(null) : entity(how.on);
            if (on != null && stock.here(number) instanceof HaloProp p && !p.hangs()) {
                p.hang(on, how.there, how.here);
            }
        });
        values.forEach((number, what) -> {
            if (stock.here(number) instanceof HaloProp p && p.value().isEmpty()) {
                String[] w = what.split(" ");
                p.value(w[0], Float.parseFloat(w[1]), 0);
            }
        });
        for (int number : machines) {
            if (stock.here(number) instanceof HaloProp p) {
                p.dead(powerless.contains(number));
                p.alone(!told.contains(number) && !powerless.contains(number));
            }
        }
        // What of the sky is not to be seen; told again and again for whoever has just come.
        StringBuilder gone = new StringBuilder();
        for (int number : things.hung.keySet()) {
            if (stock.away().contains(number) || powerless.contains(number)) {
                gone.append(gone.isEmpty() ? "" : " ").append(number);
            }
        }
        if (!things.hung.isEmpty() && (!gone.toString().equals(clear) || level.getGameTime() % 40 == 0)) {
            clear = gone.toString();
            MissionNet.send(players(), new MissionNet.Cue("sky", clear, -1, 1.0f));
        }
    }

    /** Whether something comes of pulling a switch. */
    private boolean answers(int number) {
        MapThings.Called c = things.things.get(number).called();
        if (powerless.contains(number)) {
            return false;
        }
        return c.position() < 0 ? !c.device().contains("once") || positions.getOrDefault(number, 0.0f) < 0.5f : once.getOrDefault(c.position(), true);
    }

    /** Somebody pulls a switch. @return false when nothing comes of it */
    public boolean pull(HaloProp what) {
        int number = what.place();
        if (!switches.contains(number) || !answers(number)) {
            return false;
        }
        int group = things.things.get(number).called().position();
        once.computeIfPresent(group, (k, still) -> false);
        (group < 0 ? positions : settings).merge(group < 0 ? number : group, 1.0f, (old, one) -> old > 0.5f ? 0.0f : 1.0f);
        devices();
        return true;
    }

    // ------------------------------------------------------------------ keeping it

    private JsonObject kept() {
        JsonObject out = new JsonObject();
        out.add("scripts", teller.kept());
        JsonArray all = new JsonArray();
        for (Member m : members.values()) {
            if (m.dead) {
                continue;
            }
            JsonObject o = new JsonObject();
            o.addProperty("id", m.id.toString());
            o.addProperty("squad", m.squad);
            o.addProperty("start", m.start);
            o.addProperty("objective", m.objective);
            o.addProperty("task", m.task);
            o.addProperty("seen", m.seen.x + " " + m.seen.y + " " + m.seen.z);
            if (m.ride != null) {
                o.addProperty("ride", m.ride.toString());
            }
            all.add(o);
        }
        out.add("members", all);
        JsonObject r = new JsonObject();
        rides.forEach((name, id) -> r.addProperty(name, id.toString()));
        out.add("rides", r);
        out.add("allies", texts(allies));
        out.add("quiet", texts(quiet));
        out.add("flocks", texts(flocks));
        out.add("latched", numbers(latched));
        out.add("open", numbers(open));
        out.add("powerless", numbers(powerless));
        out.add("told", numbers(told));
        out.add("away", numbers(stock.away()));
        out.add("fallen", pairs(fallen));
        out.add("settings", pairs(settings));
        out.add("positions", pairs(positions));
        JsonObject said = new JsonObject();
        decided.forEach((k, v) -> said.addProperty(k.toString(), v));
        out.add("decided", said);
        JsonObject last = new JsonObject();
        once.forEach((k, v) -> last.addProperty(k.toString(), v));
        out.add("once", last);
        JsonArray hung = new JsonArray();
        hangs.forEach((k, v) -> hung.add(texts(List.of(k.toString(), v.on.toString(), v.there, v.here))));
        out.add("hangs", hung);
        out.add("fitted", texts(fitted.stream().map(UUID::toString).toList()));
        JsonObject valued = new JsonObject();
        values.forEach((k, v) -> valued.addProperty(k.toString(), v));
        out.add("values", valued);
        out.addProperty("from", from);
        out.addProperty("set", set);
        out.addProperty("over", over);
        out.addProperty("rests", rests);
        out.addProperty("free", free);
        if (back != null) {
            out.addProperty("back", back.at().x + " " + back.at().y + " " + back.at().z + " " + back.yaw());
        }
        return out;
    }

    private static JsonArray texts(Collection<String> all) {
        JsonArray out = new JsonArray();
        all.forEach(out::add);
        return out;
    }

    private static JsonArray numbers(Collection<Integer> all) {
        JsonArray out = new JsonArray();
        all.forEach(out::add);
        return out;
    }

    private static JsonObject pairs(Map<Integer, ? extends Number> all) {
        JsonObject out = new JsonObject();
        all.forEach((k, v) -> out.addProperty(k.toString(), v));
        return out;
    }

    private static Vec3 place(String[] of) {
        return new Vec3(Double.parseDouble(of[0]), Double.parseDouble(of[1]), Double.parseDouble(of[2]));
    }

    private boolean resume(JsonObject from) {
        if (!teller.resume(from.getAsJsonObject("scripts"))) {
            return false;
        }
        for (JsonElement e : from.getAsJsonArray("members")) {
            JsonObject o = e.getAsJsonObject();
            int squad = o.get("squad").getAsInt();
            Member m = new Member(UUID.fromString(o.get("id").getAsString()), squad, o.get("start").getAsString(), o.get("objective").getAsInt(),
                    place(o.get("seen").getAsString().split(" ")));
            m.task = o.get("task").getAsInt();
            m.ride = o.has("ride") ? UUID.fromString(o.get("ride").getAsString()) : null;
            if (squad < file.squads.size()) {
                members.put(m.id, m);
            }
        }
        from.getAsJsonObject("rides").entrySet().forEach(e -> rides.put(e.getKey(), UUID.fromString(e.getValue().getAsString())));
        from.getAsJsonArray("allies").forEach(e -> allies.add(e.getAsString()));
        from.getAsJsonArray("quiet").forEach(e -> quiet.add(e.getAsString()));
        if (from.has("flocks")) {
            from.getAsJsonArray("flocks").forEach(e -> flocks.add(e.getAsString()));
        }
        from.getAsJsonArray("latched").forEach(e -> latched.add(e.getAsInt()));
        from.getAsJsonArray("open").forEach(e -> open.add(e.getAsInt()));
        powerless.clear();
        told.clear();
        positions.clear();
        once.clear();
        from.getAsJsonArray("powerless").forEach(e -> powerless.add(e.getAsInt()));
        from.getAsJsonArray("told").forEach(e -> told.add(e.getAsInt()));
        stock.away(from.getAsJsonArray("away").asList().stream().map(JsonElement::getAsInt).toList());
        from.getAsJsonObject("fallen").entrySet().forEach(e -> fallen.put(Integer.valueOf(e.getKey()), e.getValue().getAsInt()));
        from.getAsJsonObject("settings").entrySet().forEach(e -> settings.put(Integer.valueOf(e.getKey()), e.getValue().getAsFloat()));
        from.getAsJsonObject("positions").entrySet().forEach(e -> positions.put(Integer.valueOf(e.getKey()), e.getValue().getAsFloat()));
        from.getAsJsonObject("decided").entrySet().forEach(e -> decided.put(Integer.valueOf(e.getKey()), e.getValue().getAsBoolean()));
        from.getAsJsonObject("once").entrySet().forEach(e -> once.put(Integer.valueOf(e.getKey()), e.getValue().getAsBoolean()));
        for (JsonElement e : from.has("hangs") ? from.getAsJsonArray("hangs") : new JsonArray()) {
            JsonArray h = e.getAsJsonArray();
            String on = h.get(1).getAsString();
            hangs.put(Integer.valueOf(h.get(0).getAsString()), new Hang(on.matches("[0-9a-f]{8}-[0-9a-f-]{27}") ? UUID.fromString(on) : on, h.get(2).getAsString(), h.get(3).getAsString()));
        }
        if (from.has("fitted")) {
            from.getAsJsonArray("fitted").forEach(e -> fitted.add(UUID.fromString(e.getAsString())));
        }
        if (from.has("values")) {
            from.getAsJsonObject("values").entrySet().forEach(e -> values.put(Integer.valueOf(e.getKey()), e.getValue().getAsString()));
        }
        this.from = from.has("from") ? from.get("from").getAsInt() : 0;
        set = from.get("set").getAsInt();
        over = from.get("over").getAsBoolean();
        rests = from.get("rests").getAsBoolean();
        free = from.has("free") && from.get("free").getAsBoolean();
        if (from.has("back")) {
            String[] b = from.get("back").getAsString().split(" ");
            back = new MapThings.Start(place(b), Float.parseFloat(b[3]));
        }
        return true;
    }

    // ------------------------------------------------------------------ for whoever wants to have a say

    /** Has nothing more happen by itself, or everything go on. */
    public String rest(boolean now) {
        if (!now && !Arenas.STORIED.contains(Arenas.mapOf(level))) {
            return things.title + " has no story to go on with yet";
        }
        if (free && !now) {
            again(0);
        }
        rests = now;
        return things.title + (now ? " rests: nobody comes any more" : " goes on");
    }

    private void quiet() {
        free = rests = true;
        powerless.clear();
        told.clear();
        once.clear();
        devices();
        kept.setDirty();
    }

    /** Leaves nothing but the world: nobody comes, nothing is told, and nothing in it is locked. */
    public String alone() {
        if (!free) {
            again(0);
            quiet();
        }
        return things.title + " is a world of its own now, without a story";
    }

    /** All places with a name. */
    public List<String> places() {
        return file.flags.keySet().stream().sorted().toList();
    }

    public String go(ServerPlayer who, String place) {
        MissionFile.Flag f = file.flags.get(place);
        if (f == null || who == null) {
            return "There is no such place";
        }
        Vec3 at = Arenas.stand(level, f.at());
        who.teleportTo(level, at.x, at.y, at.z, Set.of(), f.yaw(), 0.0f, true);
        return place;
    }

    // ------------------------------------------------------------------ in words

    /** How things stand, for whoever wants to know. */
    public String said() {
        long living = members.values().stream().filter(m -> !m.dead).count();
        return things.title + ": " + file.sets.get(Math.clamp(set, 0, file.sets.size() - 1)) + ", " + living + " about, scripts " + teller.going();
    }

    Teller teller() {
        return teller;
    }

    static boolean lives(Entity e) {
        return e != null && !e.isRemoved() && (!(e instanceof LivingEntity l) || l.isAlive());
    }
}
