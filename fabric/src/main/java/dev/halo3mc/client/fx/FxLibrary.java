package dev.halo3mc.client.fx;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * Halo's effect files, read the first time something wants them. A file and everything it leads to are
 * read on a thread of their own, so the first shot of a new gun never stops the game.
 */
final class FxLibrary {
    private static final Map<String, JsonObject> READ = new ConcurrentHashMap<>();
    /** What has been asked for; true once it and everything below it is in {@link #READ} or missing. */
    private static final Map<String, Boolean> ASKED = new ConcurrentHashMap<>();
    private static final Map<String, Object> BUILT = new HashMap<>();
    private static final Set<String> KINDS = Set.of("effect", "particle", "contrail_system", "light_volume_system",
            "beam_system", "decal_system", "light", "lens_flare", "area_screen_effect", "material_effects");
    private static final Object MISSING = new Object();
    private static final ExecutorService READER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Halo effects");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    private FxLibrary() {
    }

    /**
     * Whether a file and all it uses can be had without waiting. Starts reading it when it cannot.
     */
    static boolean ready(String kind, String path) {
        String key = path + "." + kind;
        Boolean state = ASKED.get(key);
        if (state == null && ASKED.putIfAbsent(key, false) == null) {
            READER.execute(() -> read(key));
        }
        return Boolean.TRUE.equals(state);
    }

    private static void read(String first) {
        read(new ArrayDeque<>(java.util.List.of(first)), false);
        ASKED.put(first, true);
    }

    /** Reads these and everything they lead to; {@code all} takes in what lies behind surface tables, too. */
    private static Set<String> read(Deque<String> queue, boolean all) {
        Set<String> seen = new java.util.LinkedHashSet<>();
        while (!queue.isEmpty()) {
            String key = queue.poll();
            if (!seen.add(key)) {
                continue;
            }
            JsonObject json = READ.get(key);
            if (json == null) {
                try {
                    byte[] file = HaloFiles.read("effects/" + key + ".json");
                    if (file == null) {
                        continue;
                    }
                    json = JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject();
                    READ.put(key, json);
                } catch (Exception e) {
                    Halo3Mod.LOGGER.warn("Halo 3: effect {} cannot be read: {}", key, e.toString());
                    continue;
                }
            }
            leads(key, json, queue, all);
        }
        return seen;
    }

    // ------------------------------------------------------------------ ahead of time

    private static final java.util.concurrent.ConcurrentLinkedQueue<String> WARM = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static volatile boolean warmed;

    /**
     * Reads whatever any gun, shot, blow or machine can ever set off. A shell is where it is going within a tenth of a
     * second: by the time its trail had been fetched for the first time there would be nothing left to draw it behind.
     */
    static void warm() {
        if (warmed) {
            return;
        }
        warmed = true;
        READER.execute(() -> {
            Deque<String> queue = new ArrayDeque<>();
            for (String file : new String[] {"arms.json", "objects.json", "films/objects.json"}) {
                try {
                    byte[] data = HaloFiles.read(file);
                    if (data != null) {
                        roots("", JsonParser.parseString(new String(data, StandardCharsets.UTF_8)), queue);
                    }
                } catch (Exception e) {
                    Halo3Mod.LOGGER.warn("Halo 3: {} cannot be read for its effects: {}", file, e.toString());
                }
            }
            Set<String> seen = read(queue, true);
            seen.forEach(key -> ASKED.put(key, true));
            WARM.addAll(seen);
        });
    }

    private static void roots(String name, JsonElement from, Deque<String> queue) {
        if (from.isJsonObject()) {
            from.getAsJsonObject().entrySet().forEach(e -> roots(e.getKey(), e.getValue(), queue));
        } else if (from.isJsonArray()) {
            JsonArray a = from.getAsJsonArray();
            if (a.size() >= 2 && a.get(0).isJsonPrimitive() && KINDS.contains(a.get(0).getAsString()) && a.get(1).isJsonPrimitive()) {
                queue.add(a.get(1).getAsString() + "." + a.get(0).getAsString());
            } else {
                a.forEach(e -> roots(name, e, queue));
            }
        } else if (from.isJsonPrimitive() && from.getAsJsonPrimitive().isString()) {
            String text = from.getAsString();
            if (text.endsWith(".effect")) {
                queue.add(text);
            } else if (name.equals("surfaces") || name.equals("effects")) {
                queue.add(text + ".material_effects");
            }
        }
    }

    /** Makes a few more of those ready to play, on the thread that draws; stops after so many nanoseconds. */
    static void simmer(long most) {
        long until = System.nanoTime() + most;
        for (String key = WARM.poll(); key != null; key = System.nanoTime() < until ? WARM.poll() : null) {
            int dot = key.lastIndexOf('.');
            String path = key.substring(0, dot);
            switch (key.substring(dot + 1)) {
                case "effect" -> effect(path);
                case "particle" -> look(path);
                case "contrail_system" -> trails(path);
                case "beam_system" -> beams(path);
                case "light_volume_system" -> glows(path);
                case "decal_system" -> marks(path);
                case "light" -> lamp(path);
                case "lens_flare" -> flare(path);
                case "area_screen_effect" -> screens(path);
                default -> {
                }
            }
            if (BUILT.containsKey(key)) {
                READ.remove(key); // the text of it is of no more use
            }
        }
    }

    /** Everything a file starts, except what a surface table lists: that is hundreds and read when needed. */
    private static void leads(String key, JsonElement from, Deque<String> queue, boolean all) {
        if (!all && key.endsWith(".material_effects")) {
            return;
        }
        if (from.isJsonObject()) {
            for (var e : from.getAsJsonObject().entrySet()) {
                if (e.getKey().equals("particle") && e.getValue().isJsonPrimitive()) {
                    queue.add(e.getValue().getAsString() + ".particle");
                } else if (!e.getKey().equals("fn") && !e.getKey().equals("model")) {
                    leads(key, e.getValue(), queue, all);
                }
            }
        } else if (from.isJsonArray()) {
            JsonArray a = from.getAsJsonArray();
            if (a.size() == 2 && a.get(0).isJsonPrimitive() && a.get(0).getAsJsonPrimitive().isString()) {
                String kind = a.get(0).getAsString();
                if (KINDS.contains(kind)) {
                    queue.add(a.get(1).getAsString() + "." + kind);
                }
            } else {
                for (JsonElement e : a) {
                    if (e.isJsonObject() || e.isJsonArray()) {
                        leads(key, e, queue, all);
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T build(String kind, String path, Function<JsonObject, T> maker) {
        String key = path + "." + kind;
        Object built = BUILT.get(key);
        if (built == null) {
            JsonObject json = READ.get(key);
            if (json == null) {
                if (!Boolean.TRUE.equals(ASKED.get(key))) {
                    ready(kind, path);
                    return null;
                }
                built = MISSING;
            } else {
                try {
                    built = maker.apply(json);
                } catch (RuntimeException e) {
                    Halo3Mod.LOGGER.warn("Halo 3: effect {} cannot be used: {}", key, e.toString());
                    built = MISSING;
                }
            }
            BUILT.put(key, built);
        }
        return built == MISSING ? null : (T) built;
    }

    static FxTags.Effect effect(String path) {
        return build("effect", path, json -> {
            FxTags.Effect e = new FxTags.Effect(json);
            e.name = path;
            return e;
        });
    }

    static FxTags.Look look(String path) {
        return build("particle", path, FxTags.Look::new);
    }

    static FxTags.Trail[] trails(String path) {
        return build("contrail_system", path, j -> list(j, "trails", FxTags.Trail::new, FxTags.Trail[]::new));
    }

    static FxTags.Beam[] beams(String path) {
        return build("beam_system", path, j -> list(j, "beams", FxTags.Beam::new, FxTags.Beam[]::new));
    }

    static FxTags.Glow[] glows(String path) {
        return build("light_volume_system", path, j -> list(j, "volumes", FxTags.Glow::new, FxTags.Glow[]::new));
    }

    static FxTags.Marks marks(String path) {
        return build("decal_system", path, FxTags.Marks::new);
    }

    static FxTags.Lamp lamp(String path) {
        return build("light", path, FxTags.Lamp::new);
    }

    static FxTags.Flare flare(String path) {
        return build("lens_flare", path, FxTags.Flare::new);
    }

    static FxTags.Screen[] screens(String path) {
        return build("area_screen_effect", path, j -> list(j, "screens", FxTags.Screen::new, FxTags.Screen[]::new));
    }

    static <T> T[] list(JsonObject json, String name, Function<JsonObject, T> maker,
            java.util.function.IntFunction<T[]> array) {
        JsonArray rows = json.getAsJsonArray(name);
        T[] out = array.apply(rows == null ? 0 : rows.size());
        for (int i = 0; i < out.length; i++) {
            out[i] = maker.apply(rows.get(i).getAsJsonObject());
        }
        return out;
    }

    /** Forgets everything, as when the resource packs change. */
    static void clear() {
        READER.execute(() -> {
            READ.clear();
            ASKED.clear();
            WARM.clear();
            warmed = false;
        });
        BUILT.clear();
    }
}
