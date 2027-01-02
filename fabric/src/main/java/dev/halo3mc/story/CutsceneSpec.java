package dev.halo3mc.story;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import net.minecraft.world.phys.Vec3;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Data-driven live cutscene definitions loaded from {@code halo3mc/cutscenes.json}. */
public final class CutsceneSpec {
    public record Shot(double start, double end, Vec3 from, Vec3 to, Vec3 look, Vec3 lookTo, float fov) {
        public double blend(double time) {
            double u = Math.clamp((time - start) / (end - start), 0.0, 1.0);
            return u * u * (3.0 - 2.0 * u);
        }
    }

    /** Local offsets from the prop's permanent resting place, in authored seconds. */
    public record Key(double time, Vec3 offset) {}

    /**
     * @param film one of Halo's own cutscenes, which brings its own camera, actors and sounds; or empty
     * @param room the map that one plays in
     * @param mission whose it is, so that whoever goes on that can have it ready
     * @param dark  whether he comes to it from somewhere else and leaves for somewhere else, so that it is black before and after
     */
    public record Definition(String id, String title, String scene, double duration, double fadeIn, double fadeOut,
                             List<Shot> shots, List<Key> motion, String next, List<Integer> talks, String film, String room, String mission, boolean dark) {
        public Definition(String id, String title, String scene, double duration, double fadeIn, double fadeOut,
                          List<Shot> shots, List<Key> motion, String next, List<Integer> talks) {
            this(id, title, scene, duration, fadeIn, fadeOut, shots, motion, next, talks, "", "", "", false);
        }

        public Definition(String id, String title, String scene, double duration, double fadeIn, double fadeOut,
                          List<Shot> shots, List<Key> motion, String next) {
            this(id, title, scene, duration, fadeIn, fadeOut, shots, motion, next, List.of());
        }

        /** Which talks of its scene are said, in order: all of them, unless it names some. */
        public List<Integer> said() {
            Script.Scene sc = Script.scene(scene);
            return sc == null ? List.of() : !talks.isEmpty() ? talks
                    : java.util.stream.IntStream.range(0, sc.talks().size()).boxed().toList();
        }

        public Shot shot(double time) {
            for (Shot shot : shots) if (time < shot.end) return shot;
            return shots.getLast();
        }

        public Vec3 offset(double time) {
            if (motion.isEmpty()) return Vec3.ZERO;
            Key a = motion.getFirst();
            for (int i = 1; i < motion.size(); i++) {
                Key b = motion.get(i);
                if (time <= b.time) {
                    return a.offset.lerp(b.offset, Math.clamp((time - a.time) / (b.time - a.time), 0.0, 1.0));
                }
                a = b;
            }
            return a.offset;
        }

        public double playbackSeconds() {
            Script.Scene sc = Script.scene(scene);
            if (sc == null) return duration;
            int ticks = 0;
            for (int talk : said()) ticks += sc.ticks(talk) + (ticks > 0 ? 20 : 0);
            return Math.max(duration, ticks / 20.0 + 1.5);
        }

        public List<Definition> sequence() {
            List<Definition> result = new ArrayList<>();
            for (Definition part = this; part != null; part = get(part.next)) result.add(part);
            return List.copyOf(result);
        }
    }

    private static final String RESOURCE = "/halo3mc/cutscenes.json";
    private static final Map<String, Definition> ALL = load();

    private CutsceneSpec() {}

    public static Map<String, Definition> all() {
        return ALL;
    }

    private static Map<String, Definition> load() {
        Map<String, Definition> out = new LinkedHashMap<>();
        try (InputStream in = CutsceneSpec.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException(RESOURCE);
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement el : root.getAsJsonArray("cutscenes")) {
                JsonObject o = el.getAsJsonObject();
                List<Shot> shots = new ArrayList<>();
                double duration = o.get("duration").getAsDouble();
                if (o.has("film")) {
                    shots.add(new Shot(0.0, duration, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, 1.0f));
                }
                for (JsonElement sEl : o.has("film") ? new com.google.gson.JsonArray() : o.getAsJsonArray("shots")) {
                    JsonObject s = sEl.getAsJsonObject();
                    shots.add(new Shot(
                            s.get("start").getAsDouble(),
                            s.get("end").getAsDouble(),
                            vec(s, "from"),
                            vec(s, "to"),
                            vec(s, "look"),
                            vec(s, s.has("lookTo") ? "lookTo" : "look"),
                            s.has("fov") ? s.get("fov").getAsFloat() : 0.9f
                    ));
                }
                String id = o.get("id").getAsString();
                List<Integer> talks = new ArrayList<>();
                if (o.has("talks")) o.getAsJsonArray("talks").forEach(t -> talks.add(t.getAsInt()));
                if (out.containsKey(id) || id.isBlank() || id.length() > 64) throw new IllegalArgumentException(id);
                List<Key> motion = new ArrayList<>();
                if (o.has("motion")) {
                    for (JsonElement key : o.getAsJsonArray("motion")) {
                        JsonObject k = key.getAsJsonObject();
                        motion.add(new Key(k.get("time").getAsDouble(), vec(k, "offset")));
                    }
                }
                out.put(id, new Definition(
                        id,
                        o.has("title") ? o.get("title").getAsString() : "",
                        o.has("scene") ? o.get("scene").getAsString() : "",
                        duration,
                        o.has("fadeIn") ? o.get("fadeIn").getAsDouble() : 0.5,
                        o.has("fadeOut") ? o.get("fadeOut").getAsDouble() : 0.6,
                        List.copyOf(shots), List.copyOf(motion), o.has("next") ? o.get("next").getAsString() : "", List.copyOf(talks),
                        o.has("film") ? o.get("film").getAsString() : "", o.has("room") ? o.get("room").getAsString() : "",
                        o.has("mission") ? o.get("mission").getAsString() : "", o.has("dark") && o.get("dark").getAsBoolean()
                ));
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException(RESOURCE, e);
        }
        validate(out);
        return Collections.unmodifiableMap(out);
    }

    static void validate(Map<String, Definition> defs) {
        for (Definition d : defs.values()) {
            double at = 0;
            for (Shot shot : d.shots) {
                if (shot.start != at || !(shot.end > at) || !Float.isFinite(shot.fov) || shot.fov <= 0)
                    throw new IllegalArgumentException("Invalid shot in " + d.id);
                at = shot.end;
            }
            if (at != d.duration || at == 0 || !Double.isFinite(at) || !(d.fadeIn >= 0 && d.fadeOut >= 0 && d.fadeIn + d.fadeOut <= at))
                throw new IllegalArgumentException("Invalid timeline in " + d.id);
            double last = -1;
            for (Key k : d.motion) {
                if (!(k.time > last && k.time <= at) || (last < 0 && k.time != 0))
                    throw new IllegalArgumentException("Invalid motion in " + d.id);
                last = k.time;
            }
            if (!d.motion.isEmpty() && d.motion.getLast().offset.lengthSqr() != 0)
                throw new IllegalArgumentException("Motion must land at rest in " + d.id);
            var seen = new HashSet<String>();
            for (String id = d.id; !id.isEmpty(); id = defs.get(id).next) {
                if (!seen.add(id) || !defs.containsKey(id)) throw new IllegalArgumentException("Invalid sequence at " + id);
            }
        }
    }

    public static Definition get(String id) {
        return all().get(id);
    }

    private static Vec3 vec(JsonObject o, String key) {
        var arr = o.getAsJsonArray(key);
        Vec3 v = new Vec3(arr.get(0).getAsDouble(), arr.get(1).getAsDouble(), arr.get(2).getAsDouble());
        if (arr.size() != 3 || !Double.isFinite(v.lengthSqr())) throw new IllegalArgumentException(key);
        return v;
    }
}
