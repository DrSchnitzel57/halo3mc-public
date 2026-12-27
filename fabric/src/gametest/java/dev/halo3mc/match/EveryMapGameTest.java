package dev.halo3mc.match;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.arena.Roads;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * What a map needs, looked for on every one the player's files have: room at each place where somebody comes back, ways
 * from there to everywhere, and what each game is about. {@code -Dhalo3mc.maps=narrows,foundry} asks for only some.
 */
public final class EveryMapGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    static List<String> asked() {
        String some = System.getProperty("halo3mc.maps", "");
        return some.isEmpty() ? List.copyOf(Arenas.MAPS.keySet()) : List.of(some.split(","));
    }

    @GameTest(structure = EMPTY, maxTicks = 20000)
    public void everyMapHasWhatItsGamesNeed(GameTestHelper h) {
        List<String> left = new ArrayList<>(asked());
        StringBuilder wrong = new StringBuilder();
        h.onEachTick(() -> {
            if (left.isEmpty()) {
                h.assertTrue(wrong.isEmpty(), Component.literal(wrong.toString()));
                h.succeed();
                return;
            }
            String map = left.removeFirst();
            ServerLevel level = dev.halo3mc.arena.Wilds.made(map) ? null : MapLevels.get(h.getLevel().getServer(), map);
            if (level != null) {
                String why = look(level, map);
                if (!why.isEmpty()) {
                    wrong.append(map).append(": ").append(why).append("; ");
                }
            }
        });
    }

    /**
     * Takes long, so only for maps that are asked for: a short match of two teams of bots, with {@code -Dhalo3mc.matches=all} one for a flag, or with
     * {@code -Dhalo3mc.games=assault:0:1,vip:2:3} the games, their numbers and what it takes to win that are asked for.
     */
    @GameTest(structure = EMPTY, maxTicks = 900000)
    public void botsPlayOnTheMapsAskedFor(GameTestHelper h) {
        List<Setup> all = new ArrayList<>();
        for (String map : System.getProperty("halo3mc.maps", "").isEmpty() ? List.<String>of() : asked()) {
            Setup s = Setup.USUAL.on(map).with(8, 2);
            String games = System.getProperty("halo3mc.games", "");
            for (String g : games.isEmpty() ? new String[0] : games.split(",")) {
                String[] part = g.split(":");
                all.add(s.playing(part[0], Integer.parseInt(part[1])).to(Integer.parseInt(part[2]), part.length > 3 ? Integer.parseInt(part[3]) : 0));
            }
            if (!games.isEmpty()) {
                continue;
            }
            all.add(s.playing("slayer", 1).to(8, 0));
            if ("all".equals(System.getProperty("halo3mc.matches"))) {
                all.add(s.playing("ctf", 0).to(1, 0));
            }
        }
        if (all.isEmpty()) {
            h.succeed();
            return;
        }
        HaloMatchGameTest.play(h, all, 13000, (m, w) -> h.assertTrue(w.stuck <= 8, Component.literal(w.stuck + " times somebody stood about")));
    }

    private static String look(ServerLevel level, String map) {
        List<Thing> things = MapThings.get(map).things;
        Roads roads = Roads.now(level);
        List<Vec3> places = new ArrayList<>();
        int spawns = 0;
        for (Thing t : things) {
            if (t.name().equals("respawn_point")) {
                spawns++;
                int node = roads.near(t.at(), 2.0);
                if (node >= 0) {
                    places.add(roads.at(node));
                } else if (things.stream().anyMatch(o -> o.kind().equals("crates") && o.at().y < t.at().y && o.at().distanceTo(t.at()) < 14.0)) {
                    spawns--; // up on something made of crates
                }
            }
        }
        // From the one in the middle of the list to all others, and back again.
        int there = 0, back = 0;
        Vec3 from = places.isEmpty() ? Vec3.ZERO : places.get(places.size() / 2);
        List<String> lost = new ArrayList<>();
        for (Vec3 to : places) {
            boolean goes = roads.way(from, to, 0, 0) != null, comes = roads.way(to, from, 0, 0) != null;
            there += goes ? 1 : 0;
            back += comes ? 1 : 0;
            if (!goes || !comes) {
                lost.add(String.format("%.0f %.0f %.0f", to.x, to.y, to.z));
            }
        }
        long flags = count(things, "ctf_flag_spawn_point"), hills = count(things, "koth_hill_static"), balls = count(things, "oddball_ball_spawn_point"),
                homes = things.stream().filter(t -> t.name().endsWith("_initial_spawn_point")).count(),
                guns = things.stream().filter(t -> t.kind().equals("weapons")).count(), rides = things.stream().filter(t -> t.kind().equals("vehicles")).count();
        System.out.println("MAP " + map + ": " + spawns + " places to come back, " + places.size() + " on the ground, ways to " + there + " and from " + back + ", " + homes + " to begin, "
                + flags + " flags, " + hills + " hills, " + balls + " balls, " + guns + " guns, " + rides + " vehicles, " + roads.size() + " steps of road; cut off " + lost.stream().limit(6).toList());
        StringBuilder why = new StringBuilder();
        if (places.size() < Math.max(8, spawns * 0.9)) {
            why.append("only ").append(places.size()).append(" of ").append(spawns).append(" places to come back are on the ground, ");
        }
        if (there < places.size() * 0.9 || back < places.size() * 0.9) {
            why.append(places.size() - Math.min(there, back)).append(" of ").append(places.size()).append(" are cut off, ");
        }
        if (flags < 2 || hills < 1 || balls < 1) {
            why.append(flags).append(" flags, ").append(hills).append(" hills, ").append(balls).append(" balls");
        }
        return why.toString();
    }

    private static long count(List<Thing> things, String name) {
        return things.stream().filter(t -> t.name().equals(name)).count();
    }
}
