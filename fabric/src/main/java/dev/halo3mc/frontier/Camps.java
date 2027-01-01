package dev.halo3mc.frontier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Camps, wrecks and gun positions the way Bungie set them up in the campaign ({@code camps.json}). */
public final class Camps {
    /**
     * Something that stands there.
     *
     * @param what the kit's path of it
     * @param kind which of a level's lists it was in: crates, scenery, machines, weapons ...
     * @param at   from the middle; the height is that above the ground below it
     */
    public record Thing(String what, String kind, Vec3 at, Quaternionf turn, String variant) {
        /** The last part of its path. */
        public String name() {
            return what.substring(what.lastIndexOf('/') + 1);
        }
    }

    /** Somebody who stood there. @param gun Halo's name of what he had, or empty */
    public record Person(String who, Vec3 at, float yaw, String gun, String squad) {
    }

    /** @param wide blocks from its middle to the farthest of it */
    public record Camp(String name, float wide, List<Thing> things, List<Person> people) {
    }

    private static volatile Map<String, Camp> all;

    private Camps() {
    }

    public static Camp get(String name) {
        return all().get(name);
    }

    /** All there are; empty without the player's own files. */
    public static Map<String, Camp> all() {
        Map<String, Camp> now = all;
        if (now == null) {
            synchronized (Camps.class) {
                now = all;
                if (now == null) {
                    all = now = read();
                }
            }
        }
        return now;
    }

    private static Map<String, Camp> read() {
        Map<String, Camp> out = new LinkedHashMap<>();
        try {
            byte[] file = HaloFiles.read("camps.json");
            if (file == null) {
                return out;
            }
            for (Map.Entry<String, JsonElement> e : JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                List<Thing> things = new ArrayList<>();
                // Files made before 2027 have their turns in the wrong axes, so that everything lay on its side.
                boolean lies = !o.has("stands") && !e.getKey().startsWith("flood");
                for (JsonElement t : o.getAsJsonArray("things")) {
                    JsonObject i = t.getAsJsonObject();
                    JsonArray q = i.getAsJsonArray("turn");
                    things.add(new Thing(i.get("what").getAsString(), i.get("kind").getAsString(), place(i),
                            lies ? new Quaternionf(-q.get(2).getAsFloat(), -q.get(0).getAsFloat(), q.get(1).getAsFloat(), q.get(3).getAsFloat())
                                    : new Quaternionf(q.get(0).getAsFloat(), q.get(1).getAsFloat(), q.get(2).getAsFloat(), q.get(3).getAsFloat()),
                            i.has("variant") ? i.get("variant").getAsString() : ""));
                }
                List<Person> people = new ArrayList<>();
                for (JsonElement p : o.getAsJsonArray("people")) {
                    JsonObject i = p.getAsJsonObject();
                    people.add(new Person(i.get("who").getAsString(), place(i), i.get("yaw").getAsFloat(), i.has("gun") ? i.get("gun").getAsString() : "",
                            i.get("squad").getAsString()));
                }
                out.put(e.getKey(), new Camp(e.getKey(), o.get("wide").getAsFloat(), List.copyOf(things), List.copyOf(people)));
            }
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: the camps cannot be read", e);
        }
        return out;
    }

    private static Vec3 place(JsonObject o) {
        JsonArray a = o.getAsJsonArray("at");
        return new Vec3(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
    }
}
