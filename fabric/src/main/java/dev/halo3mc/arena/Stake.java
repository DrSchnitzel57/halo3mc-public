package dev.halo3mc.arena;

import dev.halo3mc.arena.MapThings.Thing;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * A mark somebody sets in his world where a map is to have something for a game: a flag, a hill, a place to come back at.
 * It stands there as Halo's own Forge shows it, and says with what it is used what it is for.
 *
 * @param team   0 red, 1 blue and so on, 8 for nobody's
 * @param number which one of its kind, for hills and territories
 * @param size   how far it goes to every side, in blocks; 0 where that does not matter
 * @param name   what an area or the whole map is called
 */
public record Stake(String kind, int team, int number, float size, String name) {
    /** What stands in {@link HaloProp#use} before the rest. */
    public static final String USE = "mark ";

    /**
     * One sort of them.
     *
     * @param model what of Halo's it looks like
     * @param teams whether it can belong to a team, and whether it may be nobody's
     * @param size  how large it is to begin with, 0 when it has no size
     */
    public record Kind(String title, String about, String model, boolean teams, boolean free, boolean numbered, float size) {
    }

    public static final Map<String, Kind> KINDS = new LinkedHashMap<>();
    /** How far a map can go to each side. */
    public static final int[] SIZES = {32, 48, 64, 90, 120};
    public static final String[] SIZE_NAMES = {"Tiny", "Small", "Medium", "Large", "Huge"};

    static {
        kind("map", "Middle of the map", "Everything around it becomes the map. Set this one first, then choose its size and its name.", "slayer/slayer_initial_spawn_point", false, true, false, 48);
        kind("start", "Team start", "Where a team stands when a round begins, and near which it comes back.", "slayer/slayer_initial_spawn_point", true, false, false, 0);
        kind("spawn", "Respawn point", "Somebody can come back here, looking the way you look. Set many.", "spawning/respawn_point", false, true, false, 0);
        kind("flag", "Flag stand", "A team's flag, and where it wants the others'.", "ctf/ctf_flag_spawn_point", true, false, false, 0);
        kind("bomb", "Bomb", "Where a team's bomb lies, or the one everybody fights for.", "assault/assault_bomb_spawn_point", true, true, false, 0);
        kind("goal", "Bomb goal", "Where the others want to bring their bomb.", "assault/assault_bomb_goal_area", true, false, false, 0);
        kind("ball", "Skull", "The skull of Oddball appears here.", "oddball/oddball_ball_spawn_point", false, true, false, 0);
        kind("hill", "Hill", "One of the hills. They are used in turn.", "koth/koth_hill_static", false, true, true, 5);
        kind("territory", "Territory", "One of the territories. Five are usual.", "territories/territory_static", false, true, true, 5);
        kind("goalpost", "Destination", "Where the VIP or the Juggernaut has to go.", "vip/vip_destination_static", false, true, true, 0);
        kind("area", "Named area", "Whoever comes here reads its name.", "infection/infection_haven_static", false, true, false, 8);
    }

    private static void kind(String id, String title, String about, String model, boolean teams, boolean free, boolean numbered, float size) {
        KINDS.put(id, new Kind(title, about, "objects/multi/" + model, teams, free, numbered, size));
    }

    private static final List<String> GAMES = List.of("slayer", "ctf", "koth", "oddball", "territories", "assault", "vip", "infection", "juggernaut");

    public Kind sort() {
        return KINDS.get(kind);
    }

    /** What a prop is a mark of, or null when it is none. */
    public static Stake of(HaloProp prop) {
        String use = prop.use();
        if (!use.startsWith(USE)) {
            return null;
        }
        String[] w = use.substring(USE.length()).split(" ", 5);
        try {
            return KINDS.containsKey(w[0]) ? new Stake(w[0], Integer.parseInt(w[1]), Integer.parseInt(w[2]), Float.parseFloat(w[3]), w.length > 4 ? w[4] : "") : null;
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return null;
        }
    }

    public String use() {
        return USE + kind + " " + team + " " + number + " " + size + " " + name;
    }

    /** Sets a new one down, for the team or with the number that has none yet. */
    public static HaloProp set(ServerLevel level, String kind, Vec3 at, float yaw) {
        Kind k = KINDS.get(kind);
        List<Stake> there = new ArrayList<>();
        for (HaloProp p : level.getEntitiesOfClass(HaloProp.class, net.minecraft.world.phys.AABB.ofSize(at, 300.0, 300.0, 300.0), p -> p.use().startsWith(USE + kind + " "))) {
            Stake s = of(p);
            if (s != null) {
                there.add(s);
            }
        }
        int team = 8, number = 0;
        for (int t = 0; k.teams && t < 4 && team == 8; t++) {
            int mine = t;
            team = there.stream().noneMatch(s -> s.team == mine) ? t : 8;
        }
        while (k.numbered && number < there.size() && has(there, number)) {
            number++;
        }
        HaloProp prop = HaloProp.set(level, "map:" + k.model, at, new Quaternionf().rotationY((float) Math.toRadians(180.0f - yaw)), -1);
        prop.use(new Stake(kind, k.teams && !k.free && team == 8 ? 0 : team, number, k.size, "").use());
        return prop;
    }

    private static boolean has(List<Stake> all, int number) {
        return all.stream().anyMatch(s -> s.number == number);
    }

    /** What the games see in it. @param at from the middle of the map */
    List<Thing> things(Vec3 at, org.joml.Quaternionfc turn) {
        List<Thing> out = new ArrayList<>();
        switch (kind) {
            case "start" -> {
                for (String game : GAMES) {
                    out.add(mark(game + "/" + game + "_initial_spawn_point", at, turn, 0, 0.0f));
                    out.add(mark(game + "/" + game + "_respawn_zone", at, turn, 1, 30.0f));
                }
            }
            case "spawn" -> out.add(mark("spawning/respawn_point", at, turn, 0, 0.0f));
            case "flag" -> {
                out.add(mark("ctf/ctf_flag_spawn_point", at, turn, 0, 0.0f));
                out.add(mark("ctf/ctf_flag_return_area", at, turn, 0, 0.0f));
            }
            case "goalpost" -> {
                out.add(mark("vip/vip_destination_static", at, turn, 0, 0.0f));
                out.add(mark("juggernaut/juggernaut_destination_static", at, turn, 0, 0.0f));
            }
            case "hill", "territory" -> out.add(mark(sort().model.substring("objects/multi/".length()), at, turn, 2, size));
            case "area" -> out.add(new Thing("area:" + name, "areas", at, new Quaternionf(turn), 1.0f, "", 0, 0, 8, 0, 0, 0, 0, 0, 0, 2, size, 0.0f, 8.0f, 4.0f, null));
            case "map" -> { }
            default -> out.add(mark(sort().model.substring("objects/multi/".length()), at, turn, 0, 0.0f));
        }
        return out;
    }

    private Thing mark(String what, Vec3 at, org.joml.Quaternionfc turn, int shape, float wide) {
        return new Thing("objects/multi/" + what, "crates", at, new Quaternionf(turn), 1.0f, "", 0, 0, team, number, 0, 0, 0, 0, 0, shape, wide, 0.0f, shape == 2 ? 5.0f : 0.0f, shape == 2 ? 2.0f : 0.0f, null);
    }
}
