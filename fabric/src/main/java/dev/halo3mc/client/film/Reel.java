package dev.halo3mc.client.film;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One of Halo's own cutscenes as {@code converter/h3ek/films.py} wrote it: who is in it, how they move, and the camera of every picture. */
public final class Reel {
    /** Pictures a second. */
    public static final float RATE = 30.0f;
    private static final int EYE = 8;

    /** @param motion what his motions are called; the number of the shot comes behind it */
    public record Actor(String name, String id, String graph, String motion, int shots) {
    }

    /** Light from all around or from one side. @param round degrees round the camera's axis, @param front and from in front of it */
    public record Around(float round, float front, Vector3f colour, float soft) {
    }

    /** @param far how far off it is; @param worn whether it goes by the marker it hangs on and not by the camera */
    public record Lamp(float round, float front, float far, boolean worn, String light) {
    }

    /** How one of them is lit. @param room how much of the light of the room he stands in is left */
    public record Light(int on, String marker, float room, List<Around> around, List<Lamp> lamps) {
    }

    public record Cue(int at, String sound) {
    }

    public record Effect(int at, String effect, int on, String marker) {
    }

    /** A value of an actor's own, such as how bright his lamps are, over the shot. Each key is a picture, a value and how long it takes. */
    public record Value(int on, String name, float[][] keys) {
        public float at(double frame) {
            float now = keys[0][1];
            for (float[] key : keys) {
                if (frame < key[0]) {
                    break;
                }
                now += (key[1] - now) * (key[2] <= 0.0f ? 1.0f : (float) Math.min((frame - key[0]) / key[2], 1.0));
            }
            return now;
        }
    }

    public record Fade(int at, boolean out, int over) {
    }

    public record Shot(int frames, int first, List<Light> light, List<Cue> lines, List<Cue> sounds, List<Effect> effects, List<Value> values, List<Fade> fades) {
    }

    public record Scene(String name, Vec3 at, Quaternionf turn, List<Actor> actors, List<Shot> shots) {
        public int frames() {
            return shots.stream().mapToInt(Shot::frames).sum();
        }
    }

    private static final Map<String, Reel> READ = new HashMap<>();

    public final String name;
    /** The map it plays in. */
    public final String room;
    public final List<Scene> scenes = new ArrayList<>();
    private final FloatBuffer eye;

    private Reel(String name, JsonObject o, byte[] eye) {
        this.name = name;
        this.eye = ByteBuffer.wrap(eye).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        room = o.get("room").getAsString();
        for (JsonElement e : o.getAsJsonArray("scenes")) {
            JsonObject s = e.getAsJsonObject();
            JsonArray at = s.getAsJsonArray("at"), turn = s.getAsJsonArray("turn");
            List<Actor> actors = new ArrayList<>();
            for (JsonObject a : all(s, "actors")) {
                actors.add(new Actor(text(a, "name"), text(a, "id"), text(a, "graph"), text(a, "motion"), a.get("shots").getAsInt()));
            }
            List<Shot> shots = new ArrayList<>();
            for (JsonObject x : all(s, "shots")) {
                shots.add(shot(x));
            }
            scenes.add(new Scene(text(s, "name"), new Vec3(at.get(0).getAsDouble(), at.get(1).getAsDouble(), at.get(2).getAsDouble()),
                    new Quaternionf(turn.get(0).getAsFloat(), turn.get(1).getAsFloat(), turn.get(2).getAsFloat(), turn.get(3).getAsFloat()).normalize(),
                    List.copyOf(actors), List.copyOf(shots)));
        }
    }

    private static Shot shot(JsonObject x) {
        List<Light> light = new ArrayList<>();
        for (JsonObject l : all(x, "light")) {
            List<Around> around = new ArrayList<>();
            for (JsonObject a : all(l, "around")) {
                float[] way = numbers(a.getAsJsonArray("way")), c = numbers(a.getAsJsonArray("colour"));
                around.add(new Around(way[0], way[1], new Vector3f(c[0], c[1], c[2]), a.get("soft").getAsFloat()));
            }
            List<Lamp> lamps = new ArrayList<>();
            for (JsonObject a : all(l, "lamps")) {
                float[] way = numbers(a.getAsJsonArray("way"));
                lamps.add(new Lamp(way[0], way[1], a.get("far").getAsFloat(), a.get("flags").getAsInt() != 0, text(a, "light")));
            }
            light.add(new Light(l.get("on").getAsInt(), text(l, "marker"), l.get("room").getAsFloat(), List.copyOf(around), List.copyOf(lamps)));
        }
        List<Effect> effects = new ArrayList<>();
        for (JsonObject e : all(x, "effects")) {
            effects.add(new Effect(e.get("at").getAsInt(), text(e, "effect"), e.get("on").getAsInt(), text(e, "marker")));
        }
        List<Value> values = new ArrayList<>();
        for (JsonObject v : all(x, "values")) {
            List<float[]> keys = new ArrayList<>();
            v.getAsJsonArray("keys").forEach(k -> keys.add(numbers(k.getAsJsonArray())));
            values.add(new Value(v.get("on").getAsInt(), text(v, "name"), keys.toArray(float[][]::new)));
        }
        List<Fade> fades = new ArrayList<>();
        for (float[] f : rows(x, "fades")) {
            fades.add(new Fade((int) f[0], f[1] > 0.0f, (int) f[2]));
        }
        return new Shot(x.get("frames").getAsInt(), x.get("first").getAsInt(), List.copyOf(light), cues(x, "lines"), cues(x, "sounds"),
                List.copyOf(effects), List.copyOf(values), List.copyOf(fades));
    }

    private static List<JsonObject> all(JsonObject o, String name) {
        List<JsonObject> out = new ArrayList<>();
        if (o.has(name)) {
            o.getAsJsonArray(name).forEach(e -> out.add(e.getAsJsonObject()));
        }
        return out;
    }

    private static List<float[]> rows(JsonObject o, String name) {
        List<float[]> out = new ArrayList<>();
        if (o.has(name)) {
            o.getAsJsonArray(name).forEach(e -> out.add(numbers(e.getAsJsonArray())));
        }
        return out;
    }

    private static List<Cue> cues(JsonObject o, String name) {
        List<Cue> out = new ArrayList<>();
        if (o.has(name)) {
            o.getAsJsonArray(name).forEach(e -> out.add(new Cue(e.getAsJsonArray().get(0).getAsInt(), e.getAsJsonArray().get(1).getAsString())));
        }
        return List.copyOf(out);
    }

    private static float[] numbers(JsonArray a) {
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsFloat();
        }
        return out;
    }

    private static String text(JsonObject o, String name) {
        return o.get(name).getAsString();
    }

    /** @return null when the files lack it */
    public static Reel get(String name) {
        return READ.computeIfAbsent(name, n -> {
            try {
                byte[] text = HaloFiles.read("films/" + n + ".json"), eye = HaloFiles.read("films/" + n + ".eye");
                return text == null || eye == null ? null : new Reel(n, JsonParser.parseString(new String(text, StandardCharsets.UTF_8)).getAsJsonObject(), eye);
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read Halo's cutscene {}", n, e);
                return null;
            }
        });
    }

    /** The files changed. */
    public static void forget() {
        READ.clear();
    }

    /**
     * Where the camera is, counted from the scene's own place.
     *
     * @param frame within the shot; the pictures between two of Halo's lie between them
     * @return how wide it sees from top to bottom, in radians
     */
    public float eye(Shot shot, double frame, Vector3f at, Quaternionf turn) {
        double f = Math.clamp(frame, 0.0, shot.frames() - 1.0);
        int a = (shot.first() + (int) f) * EYE, b = (shot.first() + Math.min((int) f + 1, shot.frames() - 1)) * EYE;
        float t = (float) (f - (int) f);
        at.set(eye.get(a), eye.get(a + 1), eye.get(a + 2)).lerp(new Vector3f(eye.get(b), eye.get(b + 1), eye.get(b + 2)), t);
        turn.set(eye.get(a + 3), eye.get(a + 4), eye.get(a + 5), eye.get(a + 6)).nlerp(new Quaternionf(eye.get(b + 3), eye.get(b + 4), eye.get(b + 5), eye.get(b + 6)), t);
        return eye.get(a + 7) + (eye.get(b + 7) - eye.get(a + 7)) * t;
    }
}
