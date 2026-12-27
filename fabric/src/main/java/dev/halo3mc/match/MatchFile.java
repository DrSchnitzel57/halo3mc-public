package dev.halo3mc.match;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bungie's own rules for matches between players, out of the player's files: games, traits, spawning, words and voices. */
public final class MatchFile {
    /**
     * What somebody is told when something happens.
     *
     * @param to    who hears it: {@code all}, {@code cause player}, {@code effect team} ...
     * @param text  the name of a line of text, or the line itself; empty for none
     * @param medal the picture in the medal sheet, or empty
     * @param sound what the announcer says, or empty
     */
    public record Row(String what, String to, String text, String medal, String sound, String context) {
    }

    /** How much something near a place speaks for or against somebody coming back there. */
    public record Pull(float whole, float fades, float up, float down, float weight) {
        /** @param aside how far it is on the flat, @param above how much higher than the place it is */
        public float at(double aside, double above) {
            if (weight == 0.0f || above > up || above < down) {
                return 0.0f;
            }
            return aside <= whole ? weight : aside >= fades ? 0.0f : weight * (float) ((fades - aside) / (fades - whole));
        }
    }

    /** What the one who carries a weapon looks at. */
    public record Aim(String what, float whole, float fades, float wide, float weight) {
    }

    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
    private static volatile MatchFile file;
    private static volatile boolean looked;

    public final Map<String, List<Variant>> kinds = new LinkedHashMap<>();
    public final Map<String, Traits> traits = new HashMap<>();
    public final Map<String, List<Row>> events = new HashMap<>();
    public final Map<String, String> words = new HashMap<>();
    public final Map<String, Pull> pulls = new HashMap<>();
    public final List<Aim> aims = new ArrayList<>();
    /** Red, blue, green, orange, purple, gold, brown, pink, white, black, zombie. */
    public final float[][] teams;
    /** What lies where in a set of weapons: the usual name to the one there is instead. */
    public final Map<String, Map<String, String>> weapons = new LinkedHashMap<>();
    public final Map<String, Map<String, String>> vehicles = new LinkedHashMap<>();

    /** What it looks like when the bomb goes off, and what it does. */
    public final List<String> bomb = new ArrayList<>();

    /** The kit's paths for the names those tables use. */
    public final Map<String, String> weaponNames = new HashMap<>();
    public final Map<String, String> vehicleNames = new HashMap<>();

    private MatchFile(JsonObject o) {
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("traits").entrySet()) {
            traits.put(e.getKey(), Traits.of(e.getValue().getAsJsonObject()));
        }
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("kinds").entrySet()) {
            List<Variant> all = new ArrayList<>();
            for (JsonElement v : e.getValue().getAsJsonArray()) {
                all.add(new Variant(e.getKey(), all.size(), v.getAsJsonObject()));
            }
            kinds.put(e.getKey(), all);
        }
        kinds.put("firefight", Siege.variants());
        kinds.put(Royale.KIND, Royale.variants());
        presets(o.getAsJsonObject("kinds"));
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("events").entrySet()) {
            List<Row> all = new ArrayList<>();
            for (JsonElement r : e.getValue().getAsJsonArray()) {
                JsonObject x = r.getAsJsonObject();
                all.add(new Row(text(x, "what"), text(x, "to"), text(x, "text"), text(x, "medal"), text(x, "sound"), text(x, "context")));
            }
            events.put(e.getKey(), all);
        }
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("words").entrySet()) {
            words.put(e.getKey(), e.getValue().getAsString());
        }
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("back").entrySet()) {
            if (e.getValue().isJsonObject()) {
                JsonObject x = e.getValue().getAsJsonObject();
                if (x.has("whole")) {
                    pulls.put(e.getKey(), new Pull(x.get("whole").getAsFloat(), x.get("fades").getAsFloat(), x.get("up").getAsFloat(),
                            x.get("down").getAsFloat(), x.get("weight").getAsFloat()));
                }
            }
        }
        if (o.getAsJsonObject("back").get("weapons") instanceof JsonArray rows) {
            for (JsonElement r : rows) {
                JsonObject x = r.getAsJsonObject();
                aims.add(new Aim(text(x, "what"), x.get("full_weight_range").getAsFloat(), x.get("fall_off_range").getAsFloat(),
                        x.get("fall_off_cone_radius").getAsFloat(), x.get("weight").getAsFloat()));
            }
        }
        JsonArray t = o.getAsJsonArray("teams");
        teams = new float[t.size()][];
        for (int i = 0; i < teams.length; i++) {
            JsonArray c = t.get(i).getAsJsonArray();
            teams[i] = new float[] {c.get(0).getAsFloat(), c.get(1).getAsFloat(), c.get(2).getAsFloat()};
        }
        if (o.get("bomb") instanceof JsonArray b) {
            b.forEach(e -> bomb.add(e.getAsString()));
        }
        sets(o.getAsJsonObject("sets"), "weapons", weapons);
        sets(o.getAsJsonObject("sets"), "vehicles", vehicles);
        names(o.getAsJsonObject("sets"), "weapon_names", weaponNames);
        names(o.getAsJsonObject("sets"), "vehicle_names", vehicleNames);
    }

    /** Ways of playing that Halo 3 had in its playlists, but not on the disc: one of its own games with other rules in some places. */
    private void presets(JsonObject own) {
        try (java.io.InputStream in = MatchFile.class.getResourceAsStream("/halo3mc/presets.json")) {
            for (JsonElement e : JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray()) {
                JsonObject p = e.getAsJsonObject();
                String kind = text(p, "kind");
                JsonObject rules = own.getAsJsonArray(kind).get(p.get("like").getAsInt()).getAsJsonObject().deepCopy();
                for (Map.Entry<String, JsonElement> r : p.entrySet()) {
                    if (r.getKey().equals("traits")) {
                        r.getValue().getAsJsonObject().entrySet().forEach(t -> traits.put(t.getKey(), Traits.of(t.getValue().getAsJsonObject())));
                    } else if (r.getValue().isJsonObject() && rules.get(r.getKey()) instanceof JsonObject group) {
                        r.getValue().getAsJsonObject().entrySet().forEach(x -> group.add(x.getKey(), x.getValue()));
                    } else {
                        rules.add(r.getKey(), r.getValue());
                    }
                }
                List<Variant> all = kinds.get(kind);
                all.add(new Variant(kind, all.size(), rules));
            }
        } catch (IOException e) {
            throw new IllegalStateException("the presets are missing", e);
        }
    }

    private static void sets(JsonObject from, String name, Map<String, Map<String, String>> into) {
        if (from == null || !from.has(name)) {
            return;
        }
        for (JsonElement s : from.getAsJsonArray(name)) {
            Map<String, String> table = new HashMap<>();
            JsonObject set = s.getAsJsonObject();
            if (set.has("remap_table")) {
                for (JsonElement r : set.getAsJsonArray("remap_table")) {
                    table.put(text(r.getAsJsonObject(), "placed_object_name"), text(r.getAsJsonObject(), "remapped_object_name"));
                }
            }
            into.put(text(set, "name"), table);
        }
    }

    private static void names(JsonObject from, String name, Map<String, String> into) {
        if (from != null && from.has(name)) {
            from.getAsJsonObject(name).entrySet().forEach(e -> into.put(e.getKey(), e.getValue().getAsString()));
        }
    }

    static String text(JsonObject o, String name) {
        JsonElement e = o.get(name);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    /** The first number in a text such as {@code "150 percent"} or {@code "2x"}. */
    static float number(String text, float otherwise) {
        Matcher m = NUMBER.matcher(text);
        return m.find() ? Float.parseFloat(m.group()) : otherwise;
    }

    /** Null when the player's files do not have it; then there are no matches. */
    public static MatchFile get() {
        if (!looked) {
            synchronized (MatchFile.class) {
                if (!looked) {
                    try {
                        byte[] data = HaloFiles.read("match.json");
                        file = data == null ? null : new MatchFile(JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject());
                    } catch (IOException | RuntimeException e) {
                        Halo3Mod.LOGGER.error("Could not read the rules for matches", e);
                    }
                    looked = true;
                }
            }
        }
        return file;
    }

    public static void clear() {
        looked = false;
    }

    /** One of Halo's own games by its kind and place in the list; the first of its kind when there is no such place. */
    public Variant variant(String kind, int number) {
        List<Variant> all = kinds.get(kind);
        return all == null ? null : all.get(number >= 0 && number < all.size() ? number : 0);
    }

    public Traits traits(String name) {
        return traits.getOrDefault(name, Traits.SAME);
    }

    public Pull pull(String name) {
        return pulls.getOrDefault(name, NONE);
    }

    private static final Pull NONE = new Pull(0, 0, 0, 0, 0);
}
