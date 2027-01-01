package dev.halo3mc.client.film;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.sound.Lips;
import dev.halo3mc.story.Script;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Our own scenes, {@code halo3mc/films/<name>.json}, put together from whatever Halo's have: actors, motions, places and cameras.
 *
 * <pre>
 * {"room": map, or empty for the world itself, "scenes": [{"at": "film/scene" or [x, y, z] or nothing in the world, "talk": scene of the script,
 *   "cast": {name: {"id": of objects.json, "graph": his motions, "holds": a gun, "floats": whether he does not go up and down with the ground, "do": what he does when a shot says nothing of him}},
 *   "shots": [{"seconds": at least, "cut": exactly, and whoever talks goes on over the next one, "lines": [numbers in the talk], "wait": before the first of them, "rest": after the last,
 *     "eye": {"film": "film/scene/shot", "from": picture, "rate"} or {"keys": [[seconds, [at], [looks at], degrees wide, roll]], "hand": how unsteady},
 *       "on": who it looks at, out in the world where everybody stands as high as the ground does,
 *     "do": {name: what he does, or null for not there}, "light": as in Halo's, "values": {"name.function": [[seconds, value, over]]},
 *     "sounds": [[seconds, path, or "-" and the path to end it]], "fades": [[seconds, 1 for black, over]], "shake": [[seconds, how hard, over]],
 *     "space": {"sun": [towards it], "through": [the way through the ring], "ring": [[seconds, [where its middle is from us, in its own blocks]]],
 *       "radius", "half": its width, "turned", "turns": a second, "open": the eye, "alone": without the rooms},
 *     "title": words in the middle of a black picture}]}]}
 * </pre>
 *
 * What somebody does is {@code {"motion", "from", "rate", "loop", "at", "turn", "drift", "pull", "after", "spin"}}: a motion from a picture on, or only a place,
 * with the way it drifts in a second, how that grows from a second on, and how it turns. Places are blocks from the scene's own; turns are degrees. A shot is as long
 * as its lines need. Time is never stretched.
 */
final class Cut {
    private static final Map<String, Reel> MADE = new java.util.HashMap<>();
    /** Seconds between two lines. */
    private static final float BREATH = 0.45f;

    private Cut() {
    }

    /** Where they are read anew whenever one begins, while somebody works on them. */
    private static final String BENCH = System.getProperty("halo3mc.films", "");

    private static InputStream open(String name) throws IOException {
        Path own = Path.of(BENCH, name + ".json");
        return !BENCH.isEmpty() && Files.isRegularFile(own) ? Files.newInputStream(own) : Cut.class.getResourceAsStream("/halo3mc/films/" + name + ".json");
    }

    static boolean known(String name) {
        try (InputStream in = open(name.split(":")[0])) {
            return in != null;
        } catch (IOException e) {
            return false;
        }
    }

    static Reel get(String name) {
        if (!BENCH.isEmpty()) {
            MADE.clear();
        }
        // landing:m02_landing_bare is the scene with other words in its first part.
        String file = name.split(":")[0], words = name.length() > file.length() ? name.substring(file.length() + 1) : "";
        return MADE.computeIfAbsent(name, n -> {
            try (InputStream in = open(file)) {
                return read(n, words, JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not put {} together", n, e);
                return null;
            }
        });
    }

    static void forget() {
        MADE.clear();
    }

    private static Reel.Scene scene(String path) {
        String[] way = path.split("/");
        Reel film = Reel.get(way[0]);
        if (film == null) {
            throw new IllegalStateException("Halo's files lack " + way[0]);
        }
        return film.scenes.get(Integer.parseInt(way[1]));
    }

    private static Reel read(String name, String words, JsonObject o) {
        List<Reel.Scene> scenes = new ArrayList<>();
        for (JsonObject s : Reel.all(o, "scenes")) {
            Vec3 at;
            Quaternionf turn = new Quaternionf();
            if (!s.has("at")) {
                at = Vec3.ZERO; // wherever it is played
            } else if (s.get("at").isJsonArray()) {
                float[] p = Reel.numbers(s.getAsJsonArray("at"));
                at = new Vec3(p[0], p[1], p[2]);
            } else {
                Reel.Scene like = scene(s.get("at").getAsString());
                at = like.at();
                turn.set(like.turn());
            }
            List<Reel.Actor> actors = new ArrayList<>();
            List<JsonObject> cast = new ArrayList<>();
            for (Map.Entry<String, JsonElement> e : s.getAsJsonObject("cast").entrySet()) {
                cast.add(e.getValue().getAsJsonObject());
                actors.add(new Reel.Actor(e.getKey(), Reel.text(cast.getLast(), "id"), cast.getLast().has("holds") ? Reel.text(cast.getLast(), "holds") : "",
                        cast.getLast().has("floats") && cast.getLast().get("floats").getAsBoolean()));
            }
            List<List<Script.Line>> talks = s.has("talk") ? Script.scene(scenes.isEmpty() && !words.isEmpty() ? words : s.get("talk").getAsString()).talks() : List.of(List.of());
            List<Reel.Shot> shots = new ArrayList<>();
            for (JsonObject x : Reel.all(s, "shots")) {
                shots.add(shot(x, actors, cast, talks.getFirst()));
            }
            scenes.add(new Reel.Scene(name + scenes.size(), at, turn, List.copyOf(actors), List.copyOf(shots)));
        }
        return new Reel(name, o.get("room").getAsString(), scenes);
    }

    private static int who(List<Reel.Actor> actors, String name) {
        for (int i = 0; i < actors.size(); i++) {
            if (actors.get(i).name().equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException("nobody is called " + name);
    }

    private static float number(JsonObject o, String name, float or) {
        return o.has(name) ? o.get(name).getAsFloat() : or;
    }

    private static int frames(double seconds) {
        return (int) Math.round(seconds * Reel.RATE);
    }

    private static Reel.Shot shot(JsonObject x, List<Reel.Actor> actors, List<JsonObject> cast, List<Script.Line> talk) {
        List<Reel.Cue> lines = new ArrayList<>();
        double now = number(x, "wait", 0.0f);
        if (x.has("lines")) {
            for (JsonElement e : x.getAsJsonArray("lines")) {
                Script.Line line = talk.get(e.getAsInt() - 1);
                lines.add(new Reel.Cue(frames(now), "story/" + line.file(), Script.name(line.who()) + ": " + line.says(), line.who(), Lips.own(line.file())));
                now += line.seconds() + line.rest() + BREATH;
            }
            now += number(x, "rest", 0.4f) - BREATH;
        }
        int long_ = x.has("cut") ? frames(number(x, "cut", 0.0f)) : frames(Math.max(now, number(x, "seconds", 0.0f)));
        List<Reel.Play> plays = new ArrayList<>();
        JsonObject now_ = x.has("do") ? x.getAsJsonObject("do") : new JsonObject();
        for (int i = 0; i < actors.size(); i++) {
            JsonElement does = now_.has(actors.get(i).name()) ? now_.get(actors.get(i).name()) : cast.get(i).get("do");
            if (does != null && !does.isJsonNull()) {
                plays.add(play(i, cast.get(i), does.getAsJsonObject()));
            }
        }
        now_.keySet().forEach(n -> who(actors, n));
        List<Reel.Value> values = new ArrayList<>();
        if (x.has("values")) {
            for (Map.Entry<String, JsonElement> e : x.getAsJsonObject("values").entrySet()) {
                String[] of = e.getKey().split("\\.");
                List<float[]> keys = new ArrayList<>();
                for (JsonElement k : e.getValue().getAsJsonArray()) {
                    float[] key = Reel.numbers(k.getAsJsonArray());
                    keys.add(new float[] {key[0] * Reel.RATE, key[1], key[2] * Reel.RATE});
                }
                values.add(new Reel.Value(who(actors, of[0]), of[1], keys.toArray(float[][]::new)));
            }
        }
        List<Reel.Cue> sounds = new ArrayList<>();
        if (x.has("sounds")) {
            x.getAsJsonArray("sounds").forEach(e -> sounds.add(new Reel.Cue(frames(e.getAsJsonArray().get(0).getAsDouble()), e.getAsJsonArray().get(1).getAsString())));
        }
        List<Reel.Fade> fades = new ArrayList<>();
        if (x.has("fades")) {
            for (JsonElement e : x.getAsJsonArray("fades")) {
                float[] f = Reel.numbers(e.getAsJsonArray());
                // Below 0 it is counted from the end.
                fades.add(new Reel.Fade(f[0] < 0.0f ? long_ + frames(f[0]) : frames(f[0]), f[1] > 0.0f, frames(f[2])));
            }
        }
        List<Reel.Light> light = Reel.lights(x, l -> who(actors, l.get("on").getAsString()));
        Reel.Eye eye = on(eye(x.getAsJsonObject("eye")), x.getAsJsonObject("eye"), actors);
        return new Reel.Shot(long_, x.has("shake") ? shaken(eye, x.getAsJsonArray("shake")) : eye, List.copyOf(plays), light, List.copyOf(lines), List.copyOf(sounds), List.of(),
                List.copyOf(values), List.copyOf(fades), x.has("space") ? space(x.getAsJsonObject("space")) : null, x.has("title") ? Reel.text(x, "title") : "");
    }

    private static Reel.Out space(JsonObject o) {
        List<Key> keys = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("ring")) {
            float[] at = Reel.numbers(e.getAsJsonArray().get(1).getAsJsonArray());
            keys.add(new Key(e.getAsJsonArray().get(0).getAsFloat(), new Vector3f(at[0], at[1], at[2]), new Vector3f(), 0.0f, 0.0f));
        }
        Vector3f sun = three(o, "sun"), through = three(o, "through");
        float radius = number(o, "radius", 128.0f), half = number(o, "half", 6.0f), turned = number(o, "turned", 0.0f), turns = number(o, "turns", 0.0f);
        float open = number(o, "open", 1.0f);
        boolean alone = o.has("alone") && o.get("alone").getAsBoolean();
        return frame -> {
            float t = (float) (frame / Reel.RATE);
            int i = between(keys, t);
            Vector3f at = curve(keys.get(Math.max(i - 1, 0)), keys.get(i), keys.get(Math.min(i + 1, keys.size() - 1)), keys.get(Math.min(i + 2, keys.size() - 1)),
                    part(keys, i, t), Key::from, new Vector3f());
            return new dev.halo3mc.client.sky.HaloSky.Space(new Vector3f(sun), at, new Vector3f(through), radius, half, turned + turns * t, open, alone);
        };
    }

    private static Reel.Play play(int who, JsonObject cast, JsonObject does) {
        Reel.Place place = null;
        if (does.has("at")) {
            Vector3f at = three(does, "at"), turn = three(does, "turn"), drift = three(does, "drift"), pull = three(does, "pull"), spin = three(does, "spin");
            float after = number(does, "after", 0.0f);
            place = frame -> {
                float t = (float) (frame / Reel.RATE), u = Math.max(t - after, 0.0f);
                return new Matrix4f().translation(at.x + drift.x * t + pull.x * u * u / 2, at.y + drift.y * t + pull.y * u * u / 2, at.z + drift.z * t + pull.z * u * u / 2)
                        .rotateYXZ((float) Math.toRadians(turn.x + spin.x * t), (float) Math.toRadians(turn.y + spin.y * t), (float) Math.toRadians(turn.z + spin.z * t));
            };
        }
        boolean moves = does.has("motion");
        return new Reel.Play(who, moves ? does.has("graph") ? Reel.text(does, "graph") : Reel.text(cast, "graph") : "", moves ? Reel.text(does, "motion") : "",
                number(does, "from", 0.0f), number(does, "rate", 1.0f), does.has("loop") && does.get("loop").getAsBoolean(), place);
    }

    private static Vector3f three(JsonObject o, String name) {
        if (!o.has(name)) {
            return new Vector3f();
        }
        float[] v = Reel.numbers(o.getAsJsonArray(name));
        return new Vector3f(v[0], v[1], v[2]);
    }

    // ------------------------------------------------------------------ the camera

    private record Key(float at, Vector3f from, Vector3f to, float wide, float roll) {
    }

    private static Reel.Eye on(Reel.Eye eye, JsonObject o, List<Reel.Actor> actors) {
        if (!o.has("on")) {
            return eye;
        }
        int who = who(actors, o.get("on").getAsString());
        return new Reel.Eye() {
            @Override
            public float at(double frame, Vector3f at, Quaternionf turn) {
                return eye.at(frame, at, turn);
            }

            @Override
            public int on() {
                return who;
            }
        };
    }

    private static Reel.Eye eye(JsonObject o) {
        if (o.has("film")) {
            String path = o.get("film").getAsString();
            Reel.Shot like = scene(path).shots().get(Integer.parseInt(path.split("/")[2]));
            float from = number(o, "from", 0.0f), rate = number(o, "rate", 1.0f);
            return (frame, at, turn) -> like.eye().at(from + frame * rate, at, turn);
        }
        List<Key> keys = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("keys")) {
            JsonArray k = e.getAsJsonArray();
            float[] from = Reel.numbers(k.get(1).getAsJsonArray()), to = Reel.numbers(k.get(2).getAsJsonArray());
            keys.add(new Key(k.get(0).getAsFloat(), new Vector3f(from[0], from[1], from[2]), new Vector3f(to[0], to[1], to[2]), k.get(3).getAsFloat(),
                    k.size() > 4 ? k.get(4).getAsFloat() : 0.0f));
        }
        float hand = number(o, "hand", 0.0f);
        return (frame, at, turn) -> {
            float t = (float) (frame / Reel.RATE);
            int i = between(keys, t);
            Key b = keys.get(i), c = keys.get(Math.min(i + 1, keys.size() - 1)), a = keys.get(Math.max(i - 1, 0)), d = keys.get(Math.min(i + 2, keys.size() - 1));
            float u = part(keys, i, t);
            curve(a, b, c, d, u, Key::from, at);
            Vector3f to = curve(a, b, c, d, u, Key::to, new Vector3f());
            if (hand > 0.0f) {
                to.add(hand * sway(t, 0.31f, 0.0f), hand * sway(t, 0.37f, 2.0f), hand * sway(t, 0.29f, 4.0f));
            }
            Vector3f behind = new Vector3f(at).sub(to).normalize();
            turn.identity().lookAlong(behind, new Vector3f(0.0f, 1.0f, 0.0f)).conjugate();
            turn.rotateZ((float) Math.toRadians(b.roll() + (c.roll() - b.roll()) * u + hand * 12.0f * sway(t, 0.23f, 1.0f)));
            double across = Math.toRadians(b.wide() + (c.wide() - b.wide()) * u);
            return (float) (2.0 * Math.atan(Math.tan(across / 2.0) * 9.0 / 16.0));
        };
    }

    /** @return the last key that has been passed, never the very last one unless it is the only one */
    private static int between(List<Key> keys, float t) {
        int i = 0;
        while (i < keys.size() - 2 && t >= keys.get(i + 1).at()) {
            i++;
        }
        return i;
    }

    private static float part(List<Key> keys, int i, float t) {
        float from = keys.get(i).at(), to = keys.get(Math.min(i + 1, keys.size() - 1)).at();
        return to <= from ? 0.0f : Math.clamp((t - from) / (to - from), 0.0f, 1.0f);
    }

    /** The same camera on a ship that shakes. @param how hard, as a value's keys in seconds; 1 is a blow that nobody stays on his feet in */
    private static Reel.Eye shaken(Reel.Eye still, JsonArray how) {
        List<float[]> keys = new ArrayList<>();
        how.forEach(k -> keys.add(Reel.numbers(k.getAsJsonArray())));
        Reel.Value hard = new Reel.Value(0, "", keys.toArray(float[][]::new));
        return (frame, at, turn) -> {
            float wide = still.at(frame, at, turn), t = (float) (frame / Reel.RATE), much = hard.at(t);
            at.add(much * 0.05f * sway(t, 2.3f, 1.0f), much * 0.07f * sway(t, 2.9f, 3.0f), much * 0.05f * sway(t, 2.5f, 5.0f));
            float one = (float) Math.toRadians(1.6f * much);
            turn.rotateXYZ(one * sway(t, 2.1f, 0.3f), one * sway(t, 1.9f, 2.2f), one * 1.4f * sway(t, 1.3f, 4.1f));
            return wide;
        };
    }

    /** Goes through all of its places without a corner, however far apart in time they are. */
    private static Vector3f curve(Key a, Key b, Key c, Key d, float u, java.util.function.Function<Key, Vector3f> of, Vector3f out) {
        float whole = c.at() - b.at();
        Vector3f in = slope(a, b, c, of).mul(whole), on = slope(b, c, d, of).mul(whole);
        float u2 = u * u, u3 = u2 * u;
        return out.set(of.apply(b)).mul(2 * u3 - 3 * u2 + 1).add(in.mul(u3 - 2 * u2 + u)).add(new Vector3f(of.apply(c)).mul(-2 * u3 + 3 * u2)).add(on.mul(u3 - u2));
    }

    private static Vector3f slope(Key before, Key at, Key after, java.util.function.Function<Key, Vector3f> of) {
        float whole = after.at() - before.at();
        return whole <= 0.0f || before == at || after == at ? new Vector3f() : new Vector3f(of.apply(after)).sub(of.apply(before)).div(whole);
    }

    private static float sway(float t, float speed, float off) {
        return (float) (Math.sin(t * speed * 6.28 + off) * 0.6 + Math.sin(t * speed * 14.1 + off * 1.7) * 0.3 + Math.sin(t * speed * 23.0 + off * 0.6) * 0.1);
    }
}
