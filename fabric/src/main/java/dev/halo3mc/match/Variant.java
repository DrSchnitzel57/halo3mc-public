package dev.halo3mc.match;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** One way of playing: a kind of match with all its rules set, as Bungie made it. */
public final class Variant {
    public final String kind;
    public final int number;
    public final String title;
    public final String about;
    private final JsonObject rules;

    Variant(String kind, int number, JsonObject rules) {
        this.kind = kind;
        this.number = number;
        this.rules = rules;
        String t = MatchFile.text(rules, "title");
        title = t.equals("Eliminatio") ? "Elimination" : t;
        about = MatchFile.text(rules, "about");
    }

    private JsonElement find(String path) {
        JsonObject o = rules;
        String[] parts = path.split("/");
        for (int i = 0; i < parts.length - 1; i++) {
            if (!(o.get(parts[i]) instanceof JsonObject in)) {
                return null;
            }
            o = in;
        }
        return o.get(parts[parts.length - 1]);
    }

    public boolean has(String path) {
        return find(path) != null;
    }

    public String text(String path) {
        JsonElement e = find(path);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }

    public float number(String path, float otherwise) {
        String t = text(path);
        return t.isEmpty() ? otherwise : MatchFile.number(t, otherwise);
    }

    public int whole(String path, int otherwise) {
        return Math.round(number(path, otherwise));
    }

    /** A time such as {@code 30}, {@code "30 seconds"} or {@code "1 minute"}, in seconds; 0 for never. */
    public float seconds(String path) {
        String t = text(path).toLowerCase(java.util.Locale.ROOT);
        return MatchFile.number(t, 0.0f) * (t.contains("minute") ? 60.0f : 1.0f);
    }

    /** The maps it is made for; empty for all of them. */
    public java.util.List<String> maps() {
        return find("maps") instanceof JsonArray all ? all.asList().stream().map(JsonElement::getAsString).toList() : java.util.List.of();
    }

    /** What is chosen, with as many people as it wants and on a map it is made for. */
    public Setup suit(Setup s, java.util.List<String> there) {
        Setup out = whole("places", 0) > 0 ? s.with(whole("places", 0), s.skill()) : s;
        java.util.List<String> maps = maps().stream().filter(there::contains).toList();
        return maps.isEmpty() || maps.contains(s.map()) || dev.halo3mc.arena.Wilds.made(s.map()) ? out : out.on(maps.getFirst());
    }

    /** Whether a flag is set, in a group of rules or among the kind's own. */
    public boolean flag(String group, String name) {
        JsonElement e = find(group.isEmpty() ? "flags" : group + "/flags");
        if (e instanceof JsonArray all) {
            for (JsonElement f : all) {
                if (f.getAsString().equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean teams() {
        return flag("miscellaneous_options", "teams enabled");
    }

    /** What it takes to win a round, 0 when only the clock decides. */
    public int goal() {
        return whole(has("score_to_win") ? "score_to_win" : "score_to_win_round", 0);
    }

    @Override
    public String toString() {
        return kind + ":" + number;
    }
}
