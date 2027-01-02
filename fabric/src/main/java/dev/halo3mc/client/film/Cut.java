package dev.halo3mc.client.film;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.film.act.Screenplay;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Our own scenes, {@code halo3mc/films/<name>.film}. What may be written in them is in docs/CUTSCENES.md, and {@link Screenplay} reads it. */
final class Cut {
    private static final Map<String, Reel> MADE = new java.util.concurrent.ConcurrentHashMap<>();
    /** Where they are read anew whenever one begins, while somebody works on them. */
    private static final String BENCH = System.getProperty("halo3mc.films", "");

    private Cut() {
    }

    private static InputStream open(String name) throws IOException {
        Path own = Path.of(BENCH, name + ".film");
        return !BENCH.isEmpty() && Files.isRegularFile(own) ? Files.newInputStream(own) : Cut.class.getResourceAsStream("/halo3mc/films/" + name + ".film");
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
                return Screenplay.read(n, words, new String(in.readAllBytes(), StandardCharsets.UTF_8), Cut::scene);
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

    static void shake(float much, float t, Vector3f at, Quaternionf turn) {
        at.add(much * 0.05f * sway(t, 2.3f, 1.0f), much * 0.07f * sway(t, 2.9f, 3.0f), much * 0.05f * sway(t, 2.5f, 5.0f));
        float one = (float) Math.toRadians(1.6f * much);
        turn.rotateXYZ(one * sway(t, 2.1f, 0.3f), one * sway(t, 1.9f, 2.2f), one * 1.4f * sway(t, 1.3f, 4.1f));
    }

    private static float sway(float t, float speed, float off) {
        return (float) (Math.sin(t * speed * 6.28 + off) * 0.6 + Math.sin(t * speed * 14.1 + off * 1.7) * 0.3 + Math.sin(t * speed * 23.0 + off * 0.6) * 0.1);
    }
}
