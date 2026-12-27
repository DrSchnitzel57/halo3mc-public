package dev.halo3mc.arms;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.arms.Arms.Material;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** What happens when one kind of thing touches each kind of surface: rows of effects and sounds by action. */
public final class Touches {
    public static final int WALK = 0;
    public static final int RUN = 1;
    public static final int SLIDE = 2;
    public static final int SHUFFLE = 3;
    public static final int JUMP = 4;
    public static final int LAND = 5;
    public static final int DASH = 6;
    /** A body that does not hold itself up any more comes down. */
    public static final int COLLAPSE = 7;
    public static final int LAND_HARD = 8;
    public static final int KNOCK_SMALL = 10;
    public static final int KNOCK_MEDIUM = 11;
    public static final int KNOCK_LARGE = 12;
    public static final int GRIND = 13;
    public static final int ROLL = 14;
    public static final int MELEE = 22;

    /** @param kind effect, sound or sound_looping */
    public record Ref(String kind, String path) {
    }

    private final List<Map<String, List<Ref>>> actions = new ArrayList<>();
    private static final Map<String, Touches> LOADED = new ConcurrentHashMap<>();
    private static final Touches NONE = new Touches();

    private Touches() {
    }

    private Touches(String json) {
        var root = JsonParser.parseString(json).getAsJsonObject();
        if (!root.has("actions")) {
            return;
        }
        for (JsonElement action : root.getAsJsonArray("actions")) {
            Map<String, List<Ref>> rows = new HashMap<>();
            for (var row : action.getAsJsonObject().entrySet()) {
                List<Ref> all = new ArrayList<>();
                for (JsonElement line : row.getValue().getAsJsonArray()) {
                    for (JsonElement ref : line.getAsJsonArray()) {
                        if (ref.isJsonArray()) {
                            all.add(new Ref(ref.getAsJsonArray().get(0).getAsString(), ref.getAsJsonArray().get(1).getAsString()));
                        }
                    }
                }
                rows.put(row.getKey(), List.copyOf(all));
            }
            actions.add(rows);
        }
    }

    /** Never null; empty for tables that are not there. */
    public static Touches get(String path) {
        if (path.isEmpty()) {
            return NONE;
        }
        return LOADED.computeIfAbsent(path, p -> {
            try {
                byte[] file = HaloFiles.read("effects/" + p + ".material_effects.json");
                return file == null ? NONE : new Touches(new String(file, StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: surface effects {} cannot be read: {}", p, e.toString());
                return NONE;
            }
        });
    }

    /** What an action does on a material, or on the nearest thing to it the table knows. Effects and sounds may differ in that. */
    public List<Ref> on(int action, Material material) {
        if (action < 0 || action >= actions.size() || actions.get(action).isEmpty()) {
            return List.of();
        }
        Map<String, List<Ref>> rows = actions.get(action);
        List<Ref> out = new ArrayList<>();
        boolean seen = false;
        boolean heard = false;
        for (Material m = material; m != null && !(seen && heard); m = m.parent) {
            List<Ref> row = rows.get(m.name);
            if (row == null) {
                continue;
            }
            boolean anySeen = seen;
            boolean anyHeard = heard;
            for (Ref r : row) {
                boolean effect = r.kind().equals("effect");
                if (effect ? !seen : !heard) {
                    out.add(r);
                    anySeen |= effect;
                    anyHeard |= !effect;
                }
            }
            seen = anySeen;
            heard = anyHeard;
        }
        return out;
    }

    public static void clear() {
        LOADED.clear();
    }
}
