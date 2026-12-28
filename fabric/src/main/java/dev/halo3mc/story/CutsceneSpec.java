package dev.halo3mc.story;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Data-driven live cutscene definitions loaded from {@code halo3mc/cutscenes.json}. */
public final class CutsceneSpec {
    public record Shot(double start, double end, double[] from, double[] to, double[] look, float fov) {
    }

    public record Definition(String id, String title, String scene, double duration, double fadeIn, double fadeOut, List<Shot> shots) {
    }

    private static final String RESOURCE = "/halo3mc/cutscenes.json";
    private static Map<String, Definition> loaded;

    private CutsceneSpec() {
    }

    public static Map<String, Definition> all() {
        if (loaded != null) {
            return loaded;
        }
        Map<String, Definition> out = new LinkedHashMap<>();
        try (InputStream in = CutsceneSpec.class.getResourceAsStream(RESOURCE)) {
            if (in != null) {
                JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                for (JsonElement el : root.getAsJsonArray("cutscenes")) {
                    JsonObject o = el.getAsJsonObject();
                    List<Shot> shots = new ArrayList<>();
                    for (JsonElement sEl : o.getAsJsonArray("shots")) {
                        JsonObject s = sEl.getAsJsonObject();
                        shots.add(new Shot(
                                s.get("start").getAsDouble(),
                                s.get("end").getAsDouble(),
                                vec(s, "from"),
                                vec(s, "to"),
                                vec(s, "look"),
                                s.has("fov") ? s.get("fov").getAsFloat() : 0.9f
                        ));
                    }
                    String id = o.get("id").getAsString();
                    out.put(id, new Definition(
                            id,
                            o.has("title") ? o.get("title").getAsString() : "",
                            o.has("scene") ? o.get("scene").getAsString() : "",
                            o.get("duration").getAsDouble(),
                            o.has("fadeIn") ? o.get("fadeIn").getAsDouble() : 0.5,
                            o.has("fadeOut") ? o.get("fadeOut").getAsDouble() : 0.6,
                            List.copyOf(shots)
                    ));
                }
            }
        } catch (Exception ignored) {
        }
        loaded = Collections.unmodifiableMap(out);
        return loaded;
    }

    public static Definition get(String id) {
        return all().get(id);
    }

    private static double[] vec(JsonObject o, String key) {
        var arr = o.getAsJsonArray(key);
        return new double[] {arr.get(0).getAsDouble(), arr.get(1).getAsDouble(), arr.get(2).getAsDouble()};
    }
}
