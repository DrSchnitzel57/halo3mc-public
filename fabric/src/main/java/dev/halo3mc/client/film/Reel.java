package dev.halo3mc.client.film;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.story.Script;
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

    /** @param id what of {@code objects.json} he is */
    /** @param holds the gun in his right hand, by the name the game has for it; "" for none; @param floats whether the ground does not lift him */
    public record Actor(String name, String id, String holds, boolean floats, int paint) {
        public Actor(String name, String id, String holds, boolean floats) {
            this(name, id, holds, floats, -1);
        }
    }

    /**
     * What somebody does in a shot.
     *
     * @param from the picture of the motion he begins with, @param rate how fast it goes, below 0 for backwards; it stands still at either end
     */
    public record Play(int who, String graph, String motion, float from, float rate) {
    }

    /** The camera of a shot. */
    @FunctionalInterface
    public interface Eye {
        /**
         * Where it is, counted from the scene's own place.
         *
         * @param frame within the shot
         * @return how wide it sees from top to bottom, in radians
         */
        float at(double frame, Vector3f at, Quaternionf turn);
        }

    /** Light from all around or from one side. @param round degrees round the camera's axis, @param front and from in front of it; @param from where it comes from on the stage instead, or null */
    public record Around(float round, float front, Vector3f colour, float soft, Vector3f from) {
        public Around(float round, float front, Vector3f colour, float soft) {
            this(round, front, colour, soft, null);
        }
    }

    /** @param far how far off it is; @param worn whether it goes by the marker it hangs on and not by the camera */
    public record Lamp(float round, float front, float far, boolean worn, String light) {
    }

    /** How one of them is lit. @param room how much of the light of the room he stands in is left */
    public record Light(int on, String marker, float room, List<Around> around, List<Lamp> lamps) {
    }

    /** @param says the words, for whoever reads them; empty for a noise. @param who says them, @param mouth how his goes with them, or null */
    public record Cue(int at, String sound, String says, String who, dev.halo3mc.client.sound.Lips mouth) {
        public Cue(int at, String sound) {
            this(at, sound, "", "", null);
        }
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

    /** What is out there at a picture of the shot, all ways counted from the scene's own axes. */
    @FunctionalInterface
    public interface Out {
        dev.halo3mc.client.sky.HaloSky.Space at(double frame);
    }

    /** @param out open space instead of the map's sky; null for that */
    public record Shot(int frames, Eye eye, List<Play> plays, List<Light> light, List<Cue> lines, List<Cue> sounds, List<Effect> effects, List<Value> values, List<Fade> fades,
            Out out, String title) {
    }

    /** @param troupe those who act it by themselves, or null where everybody has his motions; @param line the side of them that the camera keeps to */
    public record Scene(String name, Vec3 at, Quaternionf turn, List<Actor> actors, List<Shot> shots, dev.halo3mc.client.film.act.Troupe troupe, dev.halo3mc.client.film.act.Lens.Line line, dev.halo3mc.client.film.act.Lamps lamps) {
        public Scene(String name, Vec3 at, Quaternionf turn, List<Actor> actors, List<Shot> shots) {
            this(name, at, turn, actors, shots, null, null, null);
        }

        public int frames() {
            return shots.stream().mapToInt(Shot::frames).sum();
        }
    }

    private static final Map<String, Reel> READ = new java.util.concurrent.ConcurrentHashMap<>();

    public final String name;
    /** The map it plays in. */
    public final String room;
    public final List<Scene> scenes = new ArrayList<>();

    /** One that is put together elsewhere. */
    public Reel(String name, String room, List<Scene> scenes) {
        this.name = name;
        this.room = room;
        this.scenes.addAll(scenes);
    }

    private Reel(String name, JsonObject o, byte[] eye) {
        this.name = name;
        FloatBuffer pictures = ByteBuffer.wrap(eye).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        room = o.get("room").getAsString();
        for (JsonElement e : o.getAsJsonArray("scenes")) {
            JsonObject s = e.getAsJsonObject();
            JsonArray at = s.getAsJsonArray("at"), turn = s.getAsJsonArray("turn");
            List<Actor> actors = new ArrayList<>();
            for (JsonObject a : all(s, "actors")) {
                actors.add(new Actor(text(a, "name"), text(a, "id"), "", false));
            }
            List<Shot> shots = new ArrayList<>();
            for (JsonObject x : all(s, "shots")) {
                List<Play> plays = new ArrayList<>();
                int who = 0;
                for (JsonObject a : all(s, "actors")) {
                    if ((a.get("shots").getAsInt() >> shots.size() & 1) != 0) {
                        plays.add(new Play(who, text(a, "graph"), text(a, "motion") + "_" + (shots.size() + 1), 0.0f, 1.0f));
                    }
                    who++;
                }
                shots.add(shot(x, pictures, plays));
            }
            scenes.add(new Scene(text(s, "name"), new Vec3(at.get(0).getAsDouble(), at.get(1).getAsDouble(), at.get(2).getAsDouble()),
                    new Quaternionf(turn.get(0).getAsFloat(), turn.get(1).getAsFloat(), turn.get(2).getAsFloat(), turn.get(3).getAsFloat()).normalize(),
                    List.copyOf(actors), List.copyOf(shots)));
        }
    }

    private static Shot shot(JsonObject x, FloatBuffer eye, List<Play> plays) {
        List<Light> light = lights(x, l -> l.get("on").getAsInt());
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
        int frames = x.get("frames").getAsInt(), first = x.get("first").getAsInt();
        return new Shot(frames, (frame, at, turn) -> eye(eye, first, frames, frame, at, turn), List.copyOf(plays), light, cues(x, "lines"), cues(x, "sounds"),
                List.copyOf(effects), List.copyOf(values), List.copyOf(fades), null, "");
    }

    /** @param who which of the actors one is for */
    static List<Light> lights(JsonObject x, java.util.function.ToIntFunction<JsonObject> who) {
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
            light.add(new Light(who.applyAsInt(l), text(l, "marker"), l.get("room").getAsFloat(), List.copyOf(around), List.copyOf(lamps)));
        }
        return List.copyOf(light);
    }

    static List<JsonObject> all(JsonObject o, String name) {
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
            for (JsonElement e : o.getAsJsonArray(name)) {
                JsonArray cue = e.getAsJsonArray();
                String who = cue.size() > 3 ? cue.get(2).getAsString() : "";
                out.add(new Cue(cue.get(0).getAsInt(), cue.get(1).getAsString(), cue.size() > 3 ? (who.isEmpty() ? "" : Script.name(who) + ": ") + cue.get(3).getAsString() : "",
                        who, cue.size() > 4 ? dev.halo3mc.client.sound.Lips.of(cue.get(4).getAsJsonArray()) : null));
            }
        }
        return List.copyOf(out);
    }

    static float[] numbers(JsonArray a) {
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsFloat();
        }
        return out;
    }

    static String text(JsonObject o, String name) {
        return o.get(name).getAsString();
    }

    /** @return null when the files lack it */
    public static Reel get(String name) {
        if (Cut.known(name)) {
            return Cut.get(name);
        }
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
        Cut.forget();
    }

    /** The pictures between two of Halo's lie between them. */
    private static float eye(FloatBuffer eye, int first, int frames, double frame, Vector3f at, Quaternionf turn) {
        double f = Math.clamp(frame, 0.0, frames - 1.0);
        int a = (first + (int) f) * EYE, b = (first + Math.min((int) f + 1, frames - 1)) * EYE;
        float t = (float) (f - (int) f);
        at.set(eye.get(a), eye.get(a + 1), eye.get(a + 2)).lerp(new Vector3f(eye.get(b), eye.get(b + 1), eye.get(b + 2)), t);
        turn.set(eye.get(a + 3), eye.get(a + 4), eye.get(a + 5), eye.get(a + 6)).nlerp(new Quaternionf(eye.get(b + 3), eye.get(b + 4), eye.get(b + 5), eye.get(b + 6)), t);
        return eye.get(a + 7) + (eye.get(b + 7) - eye.get(a + 7)) * t;
    }
}
