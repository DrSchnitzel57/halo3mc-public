package dev.halo3mc.client.sound;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * How a mouth goes with a line. Halo keeps that beside its own lines as one curve for each shape a mouth takes; {@code tools/story/lips.py}
 * makes the same for ours. Everybody with a face has those shapes as poses in a graph of his own.
 */
@FunctionalInterface
public interface Lips {
    /** Silence, fifteen shapes, raised eyebrows and closed eyes, in the order Halo has them. */
    int SHAPES = 18;

    /** @param into how much there is of each of them so many seconds into the line; all of it is written */
    void at(double seconds, float[] into);

    /** Halo's own curves: a shape, and then times and how much there is of it. @return null when there are none */
    static Lips of(JsonArray curves) {
        if (curves == null || curves.isEmpty()) {
            return null;
        }
        float[][] all = new float[SHAPES][];
        curves.forEach(c -> {
            JsonArray row = c.getAsJsonArray();
            float[] keys = new float[row.size() - 1];
            for (int i = 0; i < keys.length; i++) {
                keys[i] = row.get(i + 1).getAsFloat();
            }
            all[row.get(0).getAsInt()] = keys;
        });
        return (t, into) -> {
            for (int s = 0; s < SHAPES; s++) {
                into[s] = all[s] == null ? 0.0f : curve(all[s], (float) t);
            }
        };
    }

    private static float curve(float[] keys, float t) {
        if (t <= keys[0]) {
            return keys[1];
        }
        for (int i = 2; i < keys.length; i += 2) {
            if (t < keys[i]) {
                float u = (t - keys[i - 2]) / Math.max(keys[i] - keys[i - 2], 1.0e-4f);
                u = u * u * (3.0f - 2.0f * u);
                return keys[i - 1] + (keys[i + 1] - keys[i - 1]) * u;
            }
        }
        return keys[keys.length - 1];
    }

    /** How it goes with a line of ours. @param file as in {@code Script.Line.file()} @return null when nobody has recorded it */
    static Lips own(String file) {
        String said = Ours.ALL.has(file) ? Ours.ALL.get(file).getAsString() : null;
        return said == null ? null : (t, into) -> {
            java.util.Arrays.fill(into, 0.0f);
            // Each letter holds in the middle of its time and goes over into the next.
            double at = t * Ours.A_SECOND - 0.5;
            int i = (int) Math.floor(at);
            float u = (float) (at - i);
            add(said, i, 1.0f - u, into);
            add(said, i + 1, u, into);
        };
    }

    private static void add(String said, int i, float much, float[] into) {
        if (i >= 0 && i * 2 + 1 < said.length()) {
            into[said.charAt(i * 2) - 'a'] += much * (said.charAt(i * 2 + 1) - '0') / 9.0f;
        }
    }

    /** {@code halo3mc/lips.json}: two characters for every 20th of a second. */
    final class Ours {
        static final int A_SECOND = 20;
        static final JsonObject ALL = read();

        private Ours() {
        }

        private static JsonObject read() {
            try (var in = new InputStreamReader(Objects.requireNonNull(Lips.class.getResourceAsStream("/halo3mc/lips.json")), StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(in).getAsJsonObject();
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Nobody's mouth will move", e);
                return new JsonObject();
            }
        }
    }

    /** What somebody's face does by itself when nothing else moves it: his lids, and now and then he blinks. @param who so that not all do at once */
    static void lids(HaloPose pose, String id, double seconds, int who) {
        float[] how = new float[SHAPES];
        double beat = (seconds + who * 1.37) % 4.3, second = (seconds + who * 1.37) % 11.7;
        float shut = (float) Math.max(0.0, 1.0 - Math.min(Math.abs(beat - 0.2), Math.abs(second - 7.1)) / 0.11);
        how[17] = Math.max(0.45f, shut);
        wear(pose, id, how);
    }

    /** Where the shapes of a mood begin in {@code facial_animation_overlay}; the first mood is none. */
    int FIRST = 4, SILENCE = 16, BROWS = 17, BLINK = 19;

    /**
     * Gives somebody's face these shapes, on top of whatever he does.
     *
     * @param id of his body, which the graph with his shapes lies beside
     * @param how {@link #SHAPES} shares
     */
    static void wear(HaloPose pose, String id, float[] how) {
        // The Arbiter has an Elite's face, bone for bone, and nothing of his own for it.
        HaloMotions graph = HaloMotions.get((id.endsWith("/dervish") ? id.replace("/dervish", "/elite") : id) + "/lipsync/lipsync");
        HaloMotions.Motion faces = graph == null ? null : graph.named("facial_animation_overlay");
        if (faces == null) {
            return;
        }
        for (int s = 0; s < SHAPES; s++) {
            int picture = FIRST + (s == 0 ? SILENCE : s < 16 ? s : s == 16 ? BROWS : BLINK);
            pose.add(faces, picture, Math.clamp(how[s], 0.0f, 1.2f));
        }
    }
}
