package dev.halo3mc.client.sound;

import com.google.gson.JsonObject;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.MapThings;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** What one of Halo's own maps sounds like: the air of each of its rooms with its echo, and every creek, lamp and gull at its place. */
final class MapAir {
    /** At most so many at once; the nearest ones. */
    private static final int MOST = 14;
    private static final Map<MapThings.Noise, HaloSound.Going> GOING = new HashMap<>();
    private static MapThings things;
    private static MapThings.Place here;
    private static String room = "";
    private static int look;

    private MapAir() {
    }

    /** Whether the player is in a map whose airs are known. */
    static boolean here() {
        return here != null && here.airs != null && place(room) != null;
    }

    private static JsonObject place(String name) {
        JsonObject file = Air.file();
        JsonObject levels = file == null || things == null ? null : file.getAsJsonObject("levels");
        JsonObject level = levels == null || !levels.has(things.level) ? null : levels.getAsJsonObject(things.level);
        return level == null || !level.has(name) ? null : level.getAsJsonObject(name);
    }

    private static String text(JsonObject o, String name) {
        return o != null && o.has(name) ? o.get(name).getAsString() : "";
    }

    /** The echo of the room the player is in; empty when there is none of Halo's. */
    static String echo() {
        return here() ? text(place(room), "echo") : "";
    }

    /** Hands over what is heard all around in it, and how much of each. */
    static void beds(BiConsumer<String, Float> want) {
        JsonObject p = place(room);
        want.accept(text(p, "bed"), 1.0f);
        want.accept(text(p, "more"), 1.0f);
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        String map = mc.level == null || mc.player == null ? null : Arenas.mapOf(mc.level);
        MapThings now = map == null ? null : MapThings.get(map);
        if (now != things) {
            clear();
            things = now;
        }
        if (things == null || mc.isPaused() || look-- > 0) {
            return;
        }
        look = 4;
        Vec3 ear = mc.gameRenderer.mainCamera().position();
        here = things.place(ear.x, ear.y, ear.z, here);
        if (here.airs != null) {
            String name = here.airs.at(ear.x, ear.y, ear.z);
            // Where nothing is said it goes on as it was.
            if (place(name) != null) {
                room = name;
            } else if (place(room) == null) {
                room = here.airs.names.stream().filter(n -> place(n) != null).findFirst().orElse("");
            }
        }
        for (Iterator<Map.Entry<MapThings.Noise, HaloSound.Going>> it = GOING.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getKey().at().distanceTo(ear) > reach(e.getKey()) * 1.2f) {
                e.getValue().stop();
                it.remove();
            }
        }
        if (GOING.size() >= MOST) {
            MapThings.Noise last = GOING.keySet().stream().max(java.util.Comparator.comparingDouble(n -> n.at().distanceTo(ear) / reach(n))).orElseThrow();
            boolean nearer = things.noises.stream().anyMatch(n -> !GOING.containsKey(n) && n.at().distanceTo(ear) / reach(n) < last.at().distanceTo(ear) / reach(last) * 0.7);
            if (!nearer) {
                return;
            }
            GOING.remove(last).stop();
        }
        things.noises.stream().filter(n -> !GOING.containsKey(n) && n.at().distanceTo(ear) < reach(n))
                .sorted(java.util.Comparator.comparingDouble(n -> n.at().distanceTo(ear) / reach(n))).limit(MOST - GOING.size())
                .forEach(n -> GOING.put(n, HaloSound.loop(n.loop(), HaloSound.at(n.at().x, n.at().y, n.at().z), 1.0f, false, n.hashCode()).carries(n.near(), n.far())));
    }

    private static float reach(MapThings.Noise n) {
        return n.far() > 0.0f ? n.far() : 48.0f;
    }

    /** In words, for whoever wants to know. */
    static String now() {
        return things == null ? "" : " | " + things.level + " '" + room + "' " + GOING.keySet().stream().map(n -> n.loop().substring(n.loop().lastIndexOf('/') + 1)).sorted().toList();
    }

    static void clear() {
        GOING.values().forEach(HaloSound.Going::stop);
        GOING.clear();
        room = "";
        here = null;
        things = null;
        look = 0;
    }
}
