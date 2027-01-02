package dev.halo3mc.story;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Every line of the story of the blocky ring; {@code tools/story} has them as they were written. */
public final class Script {
    /** Ticks between one line and the next. */
    private static final int BREATH = 9;

    /** @param file what its sound is called, @param rest seconds nobody says anything after it */
    public record Line(String who, String says, String file, float rest) {
        /** How long it takes to say: as long as its sound, or about that where nobody has made one. */
        public float seconds() {
            return LONG.computeIfAbsent(file, f -> {
                try (InputStream in = HaloFiles.open("sounds/story/" + f + ".hks")) {
                    if (in != null) {
                        ByteBuffer head = ByteBuffer.wrap(in.readNBytes(8)).order(ByteOrder.LITTLE_ENDIAN);
                        JsonObject sound = JsonParser.parseString(new String(in.readNBytes(head.getInt(4)), StandardCharsets.UTF_8)).getAsJsonObject()
                                .getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("sounds").get(0).getAsJsonObject();
                        return sound.get("samples").getAsFloat() / sound.get("rate").getAsFloat();
                    }
                } catch (IOException | RuntimeException e) {
                    Halo3Mod.LOGGER.warn("Halo 3: how long {} is cannot be read", f, e);
                }
                return 0.7f + says.split("\\s+").length * 0.33f;
            });
        }
    }

    /** One scene; most have several talks, either one after the other or one instead of the other. */
    public record Scene(String name, List<List<Line>> talks) {
        /** Ticks one of them takes. */
        public int ticks(int talk) {
            float all = 0.0f;
            for (Line l : talks.get(talk)) {
                all += (l.seconds() + l.rest()) * 20.0f + BREATH;
            }
            return Math.round(all);
        }
    }

    private static final Map<String, Float> LONG = new ConcurrentHashMap<>();
    private static final Map<String, Scene> SCENES = new LinkedHashMap<>();
    private static final Map<String, String> NAMES = new LinkedHashMap<>();

    static {
        try (InputStream in = Script.class.getResourceAsStream("/halo3mc/story.json")) {
            JsonObject all = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            all.getAsJsonObject("names").entrySet().forEach(e -> NAMES.put(e.getKey(), e.getValue().getAsString()));
            all.getAsJsonObject("scenes").entrySet().forEach(e -> {
                List<List<Line>> talks = new ArrayList<>();
                for (JsonElement talk : e.getValue().getAsJsonArray()) {
                    List<Line> lines = new ArrayList<>();
                    for (JsonElement one : (JsonArray) talk) {
                        JsonObject l = one.getAsJsonObject();
                        String who = l.get("who").getAsString();
                        // The old campaign borrows its lines from the new one.
                        lines.add(new Line(who, l.get("says").getAsString(), l.has("sound") ? l.get("sound").getAsString()
                                : who + "_" + e.getKey() + "_" + (char) ('a' + talks.size()) + (lines.size() + 1), l.has("rest") ? l.get("rest").getAsFloat() : 0.0f));
                    }
                    talks.add(List.copyOf(lines));
                }
                SCENES.put(e.getKey(), new Scene(e.getKey(), List.copyOf(talks)));
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Script() {
    }

    /** Null when there is no such scene. */
    public static Scene scene(String name) {
        return SCENES.get(name);
    }

    public static Map<String, Scene> scenes() {
        return SCENES;
    }

    public static String name(String who) {
        return NAMES.getOrDefault(who, who);
    }

    /** Who somebody is by what stands over his head, whatever his rank is by now; empty for nobody the story knows. */
    public static String who(String shown) {
        if (shown.isEmpty()) {
            return "";
        }
        String last = shown.substring(shown.lastIndexOf(' ') + 1);
        return NAMES.entrySet().stream().filter(e -> e.getValue().substring(e.getValue().lastIndexOf(' ') + 1).equals(last)).map(Map.Entry::getKey).findFirst().orElse("");
    }
}
