package dev.halo3mc.match;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.Roads;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** People find their way about Halo's maps. */
public final class HaloRoadsGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** From every flag, hill, ball and place to come back to all the others. */
    @GameTest(structure = EMPTY, maxTicks = 2000)
    public void everyPlaceThatMattersCanBeReached(GameTestHelper h) {
        List<String> wrong = new ArrayList<>();
        for (String map : Arenas.MAPS.keySet()) {
            ServerLevel level = MapLevels.get(h.getLevel().getServer(), map);
            if (level == null) {
                continue;
            }
            Roads roads = Roads.now(level);
            if (roads == null) {
                wrong.add(map + " has none");
                continue;
            }
            List<MapThings.Thing> marks = MapThings.get(map).things.stream().filter(t -> t.name().equals("respawn_point") || t.name().endsWith("_flag_spawn_point")
                    || t.name().equals("koth_hill_static") || t.name().endsWith("_ball_spawn_point") || t.kind().equals("weapons")).toList();
            List<Vec3> homes = marks.stream().filter(t -> t.name().endsWith("_flag_spawn_point")).map(MapThings.Thing::at).toList();
            int lost = 0;
            double longest = 0;
            long begin = System.nanoTime();
            int asked = 0;
            for (MapThings.Thing t : marks) {
                for (Vec3 home : homes) {
                    for (int way = 0; way < 2; way++) {
                        Vec3 a = way == 0 ? home : t.at(), b = way == 0 ? t.at() : home;
                        List<Roads.Step> steps = roads.way(a, b, asked++, 0);
                        double off = steps == null || steps.isEmpty() ? 99 : steps.getLast().at().distanceTo(b);
                        if (off > 3.5) {
                            lost++;
                            if (lost < 12) {
                                System.out.println("LOST " + map + " " + t.name() + " " + t.kind() + (way == 0 ? " to " : " from ") + t.at() + " off " + off);
                            }
                        } else {
                            longest = Math.max(longest, steps.size());
                        }
                    }
                }
            }
            System.out.println("ROADS " + map + " " + roads.size() + " kinds " + java.util.Arrays.toString(roads.kinds()) + " asked " + asked + " lost " + lost
                    + " longest " + longest + " each " + (System.nanoTime() - begin) / 1000 / asked + " us");
            if (lost > asked / 50) {
                wrong.add(map + ": " + lost + " of " + asked);
            }
        }
        h.assertTrue(wrong.isEmpty(), net.minecraft.network.chat.Component.literal(String.join("; ", wrong)));
        h.succeed();
    }
}
