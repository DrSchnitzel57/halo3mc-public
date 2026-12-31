package dev.halo3mc.match;

import dev.halo3mc.arena.Roads;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Whole matches with nobody but bots in them. */
public final class HaloMatchGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** What a match came to, for a look at how it went. */
    static final class Watch {
        final Map<String, Integer> news = new TreeMap<>();
        final Map<Seat, Vec3> was = new HashMap<>();
        final Map<Seat, Integer> still = new HashMap<>();
        double walked;
        int stuck;
        int alive;
        int looks;
    }

    /** Plays one after the other in the same map and looks at each when it is over. */
    static void play(GameTestHelper h, List<Setup> all, int most, java.util.function.BiConsumer<Match, Watch> then) {
        if (MapLevels.get(h.getLevel().getServer(), all.getFirst().map()) == null) {
            h.succeed();
            return;
        }
        List<Setup> left = new ArrayList<>(all);
        List<String> bad = new ArrayList<>();
        Match[] m = new Match[1];
        Watch[] watch = new Watch[1];
        long[] began = new long[2];
        Setup[] coming = new Setup[1];
        h.onEachTick(() -> {
            if (m[0] == null && coming[0] != null) {
                // Land has to be made first.
                m[0] = Matches.of(dev.halo3mc.arena.Wilds.level(h.getLevel().getServer(), coming[0].map()));
                h.assertTrue(m[0] != null || dev.halo3mc.arena.Wilds.share(h.getLevel().getServer()) >= 0.0f, Component.literal(coming[0] + ": no land"));
                if (m[0] == null) {
                    return;
                }
                coming[0] = null;
                System.out.println("MATCH land after " + (System.nanoTime() - began[0]) / 1000000 + " ms");
                Watch w = watch[0] = new Watch();
                m[0].listener = what -> w.news.merge(what, 1, Integer::sum);
                began[0] = System.nanoTime();
                began[1] = 0;
            }
            if (m[0] == null) {
                if (left.isEmpty()) {
                    h.assertTrue(bad.isEmpty(), Component.literal(String.join("; ", bad)));
                    h.succeed();
                    return;
                }
                Setup setup = left.removeFirst();
                ServerLevel level = MapLevels.get(h.getLevel().getServer(), setup.map());
                Roads.now(level);
                String wrong = Matches.begin(h.getLevel().getServer(), setup, List.of(), Map.of());
                h.assertTrue(wrong == null, Component.literal(setup + ": " + wrong));
                if (dev.halo3mc.arena.Wilds.made(setup.map())) {
                    coming[0] = setup;
                    began[0] = System.nanoTime();
                    return;
                }
                m[0] = Matches.of(level);
                Watch w = watch[0] = new Watch();
                m[0].listener = what -> w.news.merge(what, 1, Integer::sum);
                began[0] = System.nanoTime();
                began[1] = 0;
            }
            Match now = m[0];
            began[1]++;
            if (now.stage == Match.Stage.PLAY && began[1] % 20 == 0) {
                look(now, watch[0]);
            }
            if (now.stage == Match.Stage.OVER || began[1] >= most) {
                tell(now, watch[0], began[1], (System.nanoTime() - began[0]) / 1000000 / began[1]);
                try {
                    check(h, now.stage == Match.Stage.OVER, "did not end");
                    then.accept(now, watch[0]);
                } catch (net.minecraft.gametest.framework.GameTestAssertException e) {
                    bad.add(now.map + " " + now.rules.title + ": " + e.getMessage());
                }
                Matches.end(now);
                m[0] = null;
            }
        });
    }

    private static void look(Match m, Watch w) {
        for (Seat s : m.seats) {
            w.looks++;
            if (!s.alive()) {
                w.was.remove(s);
                continue;
            }
            w.alive++;
            Vec3 now = s.body.position();
            Vec3 before = w.was.put(s, now);
            if (before == null) {
                continue;
            }
            double far = now.distanceTo(before);
            w.walked += far;
            int still = far < 0.4 ? w.still.merge(s, 1, Integer::sum) : 0;
            if (still == 0) {
                w.still.put(s, 0);
            }
            if (still == 15 && !((Rival) s.body).brain().describe().contains("errand")
                    && !(s.body.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity v && dev.halo3mc.vehicle.Machines.isStaticTurret(v.vehicleId()))) {
                w.stuck++;
                System.out.println("MATCH stuck " + m.map + " " + ((Rival) s.body).brain().describe() + " at " + now + (s.body.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity v ? " in " + v.vehicleId() + " seat " + v.seatIndexOf(s.body) + " driven " + (v.getControllingPassenger() != null) + " up " + v.attitude() + " others " + v.getPassengers().size() : ""));
            }
        }
    }

    private static void tell(Match m, Watch w, long ticks, long each) {
        StringBuilder text = new StringBuilder("MATCH " + m.map + " " + m.rules.title + " " + m.stage + " after " + ticks / 20 + " s, " + each + " ms a tick, score "
                + java.util.Arrays.toString(m.points) + " walked " + String.format("%.1f", w.walked / Math.max(1, w.alive)) + ", alive " + w.alive * 100 / Math.max(1, w.looks)
                + "%, stuck " + w.stuck + " ");
        for (Seat s : m.order().subList(0, Math.min(3, m.seats.size()))) {
            text.append(s.total()).append(" (").append(s.kills).append('/').append(s.deaths).append(") ");
        }
        System.out.println(text);
        System.out.println("MATCH news " + w.news);
    }

    private static void check(GameTestHelper h, boolean good, String what) {
        h.assertTrue(good, Component.literal(what));
    }

    /** Every game takes a quarter of an hour; without {@code -Dhalo3mc.matches=all} each map has some, which together are all kinds. */
    private static List<Setup> some(String map) {
        List<Setup> all = all(map);
        String only = System.getProperty("halo3mc.match"); // assault, say
        if (only != null) {
            List<Setup> one = all.stream().filter(s -> s.kind().equals(only)).toList();
            return java.util.stream.IntStream.range(0, Integer.getInteger("halo3mc.times", 1)).boxed().flatMap(i -> one.stream()).toList();
        }
        return "all".equals(System.getProperty("halo3mc.matches")) ? all : switch (map) {
            case "guardian" -> List.of(all.get(0), all.get(2), all.get(9));
            case "the_pit" -> List.of(all.get(4), all.get(5), all.get(7));
            case "valhalla" -> List.of(all.get(1), all.get(8));
            default -> List.of(all.get(3), all.get(6), all.get(10));
        };
    }

    private static List<Setup> all(String map) {
        Setup s = Setup.USUAL.on(map).with(8, 2);
        return List.of(s.playing("slayer", 0).to(8, 0), s.playing("slayer", 1).to(12, 0), s.playing("oddball", 1).to(30, 0), s.playing("koth", 1).to(30, 0),
                s.playing("ctf", 0).to(1, 0), s.playing("infection", 0), s.playing("firefight", 0).to(0, 3),
                s.playing("assault", 0).to(1, 0), s.playing("territories", 1), s.playing("juggernaut", 0).to(5, 0), s.playing("vip", 0).to(4, 0));
    }

    private static void everything(GameTestHelper h, String map) {
        if (!System.getProperty("halo3mc.map", map).equals(map)) {
            h.succeed();
            return;
        }
        play(h, some(map), 14000, (m, w) -> check(h, w.stuck <= 8, w.stuck + " times somebody stood about"));
    }

    @GameTest(structure = EMPTY, maxTicks = 90000)
    public void everyGameIsPlayedToTheEndOnGuardian(GameTestHelper h) {
        everything(h, "guardian");
    }

    @GameTest(structure = EMPTY, maxTicks = 90000)
    public void everyGameIsPlayedToTheEndInThePit(GameTestHelper h) {
        everything(h, "the_pit");
    }

    @GameTest(structure = EMPTY, maxTicks = 90000)
    public void everyGameIsPlayedToTheEndInValhalla(GameTestHelper h) {
        everything(h, "valhalla");
    }

    @GameTest(structure = EMPTY, maxTicks = 90000)
    public void everyGameIsPlayedToTheEndAtLastResort(GameTestHelper h) {
        everything(h, "last_resort");
    }
}
