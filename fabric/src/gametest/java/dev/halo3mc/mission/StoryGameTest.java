package dev.halo3mc.mission;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.match.MapLevels;
import dev.halo3mc.mission.Script.Node;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Plays a level from its first word to its last without anybody at the controls: whatever its scripts are waiting for just
 * then is seen to, as somebody who plays it would in the end. Goes wrong where the story stands still.
 */
public final class StoryGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";
    private static final String LEVEL = "the_covenant";
    /** Ticks without anything new after which a story stands still. */
    private static final int PATIENCE = 4000;

    private static final class Pilot {
        final ServerLevel level;
        final Mission mission;
        final MapThings things;
        final ServerPlayer player;
        final Set<String> places = new LinkedHashSet<>();
        final Set<String> kills = new LinkedHashSet<>();
        final Set<Object> boards = new LinkedHashSet<>();
        final Map<String, Long> been = new HashMap<>();
        /** What is to move, and whether to its far end. */
        final Map<String, Boolean> pulls = new HashMap<>();
        long ticks;
        long news;
        /** Stays where he is for so long, until things around him are there. */
        long until;
        long turn;
        long slow;
        Runnable waiting;
        final Map<String, Long> pulled = new HashMap<>();
        final Set<String> seen = new HashSet<>();

        Pilot(ServerLevel level, Mission mission, MapThings things, ServerPlayer player) {
            this.level = level;
            this.mission = mission;
            this.things = things;
            this.player = player;
        }

        private static String word(Node n, int i) {
            return n.all != null && i < n.all.size() ? n.all.get(i).word == null ? "" : n.all.get(i).word : "";
        }

        /** Finds out what would make something so, or not so. */
        private void wants(Node n, boolean so, int deep) {
            if (n.all == null || deep > 6) {
                return;
            }
            List<Node> parts = n.all.subList(Math.min(1, n.all.size()), n.all.size());
            switch (n.head()) {
                case "and", "or", "begin", "if", "unit", "player_count" -> parts.forEach(p -> wants(p, so, deep + 1));
                case "not" -> parts.forEach(p -> wants(p, !so, deep + 1));
                case "volume_test_players", "volume_test_players_all" -> {
                    if (so) {
                        places.add(word(n, 1));
                    }
                }
                case "any_players_in_vehicle" -> boards.add("");
                case "vehicle_test_seat_list", "vehicle_test_seat" -> {
                    if (so) {
                        boards.add(mission.teller().ask(parts.getFirst()));
                    }
                }
                case "object_model_target_destroyed", "object_model_targets_destroyed" -> kills.add(word(n, 1));
                case "<", "<=", "=", ">", ">=" -> {
                    Node what = parts.getFirst();
                    String how = what.head(), which = word(what, 1);
                    boolean less = n.head().startsWith("<") || n.head().equals("=");
                    if (how.startsWith("current_zone_set")) {
                        Object to = parts.size() > 1 ? parts.get(1).value : null;
                        for (MissionFile.Switch s : mission.file.switches) {
                            if (to instanceof Number k && (s.begin() == k.intValue() || s.commit() == k.intValue())) {
                                places.add(mission.file.volumes.get(s.volume()));
                            }
                        }
                    } else if (how.endsWith("_count") && how.startsWith("ai_") && less == so) {
                        kills.add(which);
                    } else if (how.equals("object_get_health") && less == so) {
                        kills.add(which.isEmpty() ? String.valueOf(mission.teller().ask(what.all.get(1))) : which);
                    } else if (how.startsWith("device_")) {
                        boolean end = parts.size() > 1 && parts.get(1).value instanceof Number to && to.doubleValue() > 0.5;
                        pulls.put(which, n.head().equals("=") ? end == so : less != so);
                    }
                }
                default -> {
                    Script.One own = mission.file.script.all.get(n.head());
                    if (own != null && !own.body().isEmpty()) {
                        wants(own.body().getLast(), so, deep + 1);
                    }
                }
            }
        }

        private void go(Vec3 to) {
            if (player.getVehicle() != null) {
                player.stopRiding();
            }
            player.teleportTo(level, to.x, to.y, to.z, Set.of(), 0.0f, 0.0f, true);
            player.getAbilities().flying = true;
            level.getChunkSource().move(player);
            slow = 0;
        }

        private Vec3 middle(String volume) {
            float[] v = things.volumes.get(volume);
            return v == null ? null : new Vec3(v[0] + (v[3] + v[6] + v[9]) * 0.5, v[1] + (v[4] + v[7] + v[10]) * 0.5 - 0.9, v[2] + (v[5] + v[8] + v[11]) * 0.5);
        }

        private void kill(String name) {
            List<Entity> all = new ArrayList<>();
            mission.meant(name).forEach(m -> {
                if (level.getEntity(m.id) == null) {
                    go(m.seen); // out of sight, so there first
                }
                all.add(level.getEntity(m.id));
                all.add(mission.entity(mission.ride(m.id)));
            });
            mission.stock.called(name, false).forEach(i -> all.add(mission.stock.here(i)));
            all.add(mission.entity(mission.ride(name)));
            try {
                all.add(level.getEntity(java.util.UUID.fromString(name)));
            } catch (IllegalArgumentException e) {
                // a name after all
            }
            for (Entity e : all) {
                if (e instanceof LivingEntity l && !(e instanceof ServerPlayer)) {
                    l.setPermanentlyInvulnerable(false);
                    l.kill(level);
                } else if (e != null && !(e instanceof ServerPlayer)) {
                    e.kill(level);
                }
            }
        }

        /** Every switch that would help. */
        private List<MapThings.Thing> helpful() {
            List<MapThings.Thing> out = new ArrayList<>();
            pulls.forEach((name, far) -> {
                for (int number : mission.stock.called(name, false)) {
                    MapThings.Called c = things.things.get(number).called();
                    double now = c.position() >= 0 ? mission.settings.getOrDefault(c.position(), 0.0f) : mission.positions.getOrDefault(number, 0.0f);
                    if (now > 0.5 != far && ticks - pulled.getOrDefault(name, -5000L) > 1200) {
                        things.things.stream().filter(t -> t.kind().equals("controls") && t.called() != null
                                && (t.called() == c || c.position() >= 0 && t.called().position() == c.position())).forEach(out::add);
                    }
                }
            });
            return out;
        }

        private void pull(MapThings.Thing one) {
            if (player.position().distanceToSqr(one.at()) > 4.0) {
                go(one.at().add(0.0, 0.5, 0.0));
            }
            if (ticks < until - 16) {
                return; // nobody is quicker than the lights that come on for him
            }
            for (HaloProp p : level.getEntitiesOfClass(HaloProp.class, new AABB(one.at(), one.at()).inflate(2.0), HaloProp::offers)) {
                if (p.interact(player, net.minecraft.world.InteractionHand.MAIN_HAND, p.position()).consumesAction()) {
                    System.out.println("STORY " + ticks + " pulls " + one.called().name() + ", around it " + level.getEntitiesOfClass(HaloProp.class, new AABB(one.at(), one.at()).inflate(6.0))
                            .stream().map(e -> e.what().substring(e.what().lastIndexOf('/') + 1) + " " + e.position(0.0f)).toList());
                    until = 0;
                    pulls.keySet().forEach(name -> mission.stock.called(name, false).forEach(n -> {
                        MapThings.Called c = things.things.get(n).called();
                        if (c == one.called() || c.position() >= 0 && c.position() == one.called().position()) {
                            pulled.put(name, ticks);
                        }
                    }));
                    return;
                }
            }
        }

        private void board(Object what) {
            HaloVehicleEntity v = what instanceof java.util.UUID id && level.getEntity(id) instanceof HaloVehicleEntity found ? found : null;
            if (v == null && "".equals(what)) {
                v = level.getEntitiesOfClass(HaloVehicleEntity.class, player.getBoundingBox().inflate(120.0), e -> e.isAlive()).stream().findFirst().orElse(null);
            }
            if (v != null && player.getVehicle() != v) {
                go(v.position());
                for (int seat = 0; seat < 6 && player.getVehicle() == null; seat++) {
                    if (v.crew().at(seat) == null) {
                        v.crew().take(player, seat, HaloCrew.Act.SIT);
                    }
                }
            }
        }

        void step() {
            // A test runs faster than the ground can be read.
            for (int i = 0; i < 9; i++) {
                if (!level.isPositionEntityTicking(player.blockPosition().offset((i % 3 - 1) * 16, 0, (i / 3 - 1) * 16)) && slow++ < 600) {
                    return;
                }
            }
            ticks++;
            if (ticks % 8 != 0) {
                return;
            }
            places.clear();
            kills.clear();
            boards.clear();
            pulls.clear();
            Map<String, Node> waits = mission.teller().waits();
            waits.values().forEach(n -> wants(n, true, 0));
            String state = mission.set + " " + mission.teller().going() + " " + (waits.containsKey("mission_citadel") ? waits.get("mission_citadel").id : -1);
            if (seen.add(state)) {
                System.out.println("STORY " + ticks + " " + mission.said());
                news = ticks;
            }
            if (ticks < until && waiting != null) {
                waiting.run();
                return;
            }
            waiting = null;
            turn++;
            if (turn % 5 == 1 && !kills.isEmpty()) {
                until = ticks + 40;
                waiting = () -> List.copyOf(kills).forEach(this::kill);
                waiting.run();
            } else if (turn % 4 == 2 && !helpful().isEmpty()) {
                List<MapThings.Thing> all = helpful();
                MapThings.Thing one = all.get((int) (turn / 4 % all.size()));
                until = ticks + 40;
                waiting = () -> pull(one);
                waiting.run();
            } else if (turn % 11 == 7 && !boards.isEmpty()) {
                board(new ArrayList<>(boards).get((int) (turn / 11 % boards.size())));
            } else {
                // Wherever he has not been for the longest time.
                places.stream().filter(v -> middle(v) != null).min(java.util.Comparator.comparingLong(v -> been.getOrDefault(v, 0L))).ifPresent(v -> {
                    been.put(v, ticks);
                    go(middle(v));
                    until = ticks + 32; // most scripts look once a second
                    waiting = () -> { };
                });
            }
        }
    }

    @GameTest(structure = EMPTY, maxTicks = 120000)
    @SuppressWarnings("removal")
    public void aLevelCanBePlayedToItsEnd(GameTestHelper h) {
        ServerLevel level = "all".equals(System.getProperty("halo3mc.story")) ? MapLevels.get(h.getLevel().getServer(), LEVEL) : null;
        if (level == null || Mission.of(level) == null) {
            h.succeed(); // takes long; for whoever has changed something about it
            return;
        }
        // A test's own server looks no further than one piece of ground.
        level.getServer().getPlayerList().setViewDistance(8);
        level.getServer().getPlayerList().setSimulationDistance(8);
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        p.setPermanentlyInvulnerable(true);
        h.assertTrue(Arenas.visit(p, LEVEL), Component.literal("nobody can go there"));
        Mission m = Mission.of(level);
        m.again(Integer.getInteger("halo3mc.story.from", 0));
        Pilot pilot = new Pilot(level, m, MapThings.get(LEVEL), p);
        Set<Integer> sets = new HashSet<>();
        Words.ear = (who, line) -> {
            if (level.dimension().equals(m.level.dimension())) {
                System.out.println("SAYS " + pilot.ticks + " " + line.substring(line.lastIndexOf('/') + 1) + (who == null ? " over the radio" : " by " + who.getName().getString()));
            }
        };
        h.onEachTick(() -> {
            pilot.step();
            sets.add(m.set);
            if (m.ended()) {
                System.out.println("STORY over after " + pilot.ticks / 20 + " s, through " + sets.size() + " sets of sections");
                h.succeed();
            } else if (pilot.ticks - pilot.news > PATIENCE) {
                StringBuilder t = new StringBuilder("the story stands still in " + m.said() + ", waiting for");
                m.teller().waits().forEach((name, n) -> t.append("\n  ").append(name).append(": ").append(text(n)));
                System.out.println("STORY " + t);
                h.fail(t.length() > 1200 ? t.substring(0, 1200) : t.toString());
            }
        });
    }

    private static String text(Node n) {
        return n.all == null ? String.valueOf(n.word) : "(" + String.join(" ", n.all.stream().map(StoryGameTest::text).toList()) + ")";
    }
}
