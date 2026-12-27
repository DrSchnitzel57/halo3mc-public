package dev.halo3mc.arms;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** One structure of a kit file. Whatever is missing there was nothing: zero, empty, not set. */
public record Row(JsonObject json) {
    private static final Row NONE = new Row(new JsonObject());

    /** The first line of a list some way into a body's own file, or null. */
    public static Row first(Arms.Body body, String part, String list) {
        java.util.List<Row> all = body == null || !part.equals("gear") ? java.util.List.of() : body.gear.rows(list);
        return all.isEmpty() ? null : all.getFirst();
    }

    public boolean has(String name) {
        return json.has(name);
    }

    public float number(String name) {
        return number(name, 0.0f);
    }

    public float number(String name, float otherwise) {
        JsonElement e = json.get(name);
        return e == null ? otherwise : e.getAsFloat();
    }

    public int whole(String name) {
        return whole(name, 0);
    }

    public int whole(String name, int otherwise) {
        JsonElement e = json.get(name);
        return e == null ? otherwise : e.getAsInt();
    }

    public String text(String name) {
        JsonElement e = json.get(name);
        return e == null ? "" : e.getAsString();
    }

    /** A kit file without its kind: {@code a/b.effect} is {@code a/b}. */
    public String path(String name) {
        String file = text(name);
        int dot = file.lastIndexOf('.');
        return dot < 0 ? file : file.substring(0, dot);
    }

    /** One of a pair of numbers. */
    public float pair(String name, int which) {
        JsonArray a = json.getAsJsonArray(name);
        return a == null || a.size() <= which ? 0.0f : a.get(which).getAsFloat();
    }

    public Set<String> flags(String name) {
        JsonArray a = json.getAsJsonArray(name);
        if (a == null) {
            return Set.of();
        }
        Set<String> out = new HashSet<>();
        a.forEach(e -> out.add(e.getAsString()));
        return Set.copyOf(out);
    }

    /** A structure inside; an empty one when there is none. */
    public Row in(String name) {
        JsonElement e = json.get(name);
        return e == null ? NONE : new Row(e.getAsJsonObject());
    }

    public List<Row> rows(String name) {
        JsonArray a = json.getAsJsonArray(name);
        if (a == null) {
            return List.of();
        }
        List<Row> out = new ArrayList<>(a.size());
        a.forEach(e -> out.add(new Row(e.getAsJsonObject())));
        return out;
    }

    public <T> List<T> rows(String name, Function<Row, T> read) {
        return rows(name).stream().map(read).toList();
    }

    /** Everything in it by name, for tables whose names mean something. */
    public <T> Map<String, T> all(Function<Row, T> read) {
        Map<String, T> out = new LinkedHashMap<>();
        for (var e : json.entrySet()) {
            out.put(e.getKey(), read.apply(new Row(e.getValue().getAsJsonObject())));
        }
        return out;
    }

    public Map<String, String> texts() {
        Map<String, String> out = new LinkedHashMap<>();
        for (var e : json.entrySet()) {
            out.put(e.getKey(), e.getValue().getAsString());
        }
        return out;
    }

    public Map<String, Float> numbers() {
        Map<String, Float> out = new LinkedHashMap<>();
        for (var e : json.entrySet()) {
            out.put(e.getKey(), e.getValue().getAsFloat());
        }
        return out;
    }
}
