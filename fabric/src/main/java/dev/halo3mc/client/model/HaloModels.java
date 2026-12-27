package dev.halo3mc.client.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The library of Halo models: the game's ids, the objects behind them and the models they share.
 *
 * <p>Everything is read from {@code assets/halo3mc/halo} in the resource packs. A model is read once and
 * shared by every rank that wears it.
 */
public final class HaloModels {
    /** What one of the game's ids stands for. {@code object} is null for bare models (first-person arms). */
    public record Entry(String id, HaloObject object, String variant, String modelPath) { }

    private static Map<String, Entry> entries = Map.of();
    private static Map<String, HaloObject> objects = Map.of();
    private static boolean loaded;
    private static final Map<String, HaloModel> MODELS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> FAILED = new ConcurrentHashMap<>();

    private HaloModels() {
    }

    private static ResourceManager resources() {
        Minecraft mc = Minecraft.getInstance();
        return mc == null ? null : mc.getResourceManager();
    }

    public static byte[] read(String path) throws IOException {
        try (InputStream in = open(path)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    public static InputStream open(String path) throws IOException {
        ResourceManager manager = resources();
        if (manager == null) {
            return null;
        }
        var resource = manager.getResource(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "halo/" + path));
        return resource.isEmpty() ? null : resource.get().open();
    }

    private static synchronized void load() {
        if (loaded || resources() == null) {
            return;
        }
        loaded = true;
        try {
            byte[] text = read("objects.json");
            if (text == null) {
                Halo3Mod.LOGGER.info("Halo 3: no kit model library in the resource packs");
                return;
            }
            index(JsonParser.parseString(new String(text, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: the model library cannot be read", e);
        }
    }

    /** Fills the library from {@code objects.json}. */
    static void index(JsonObject json) {
        Map<String, HaloObject> found = new HashMap<>();
        json.getAsJsonObject("objects").entrySet().forEach(e ->
                found.put(e.getKey(), new HaloObject(e.getKey(), e.getValue().getAsJsonObject())));
        Map<String, Entry> ids = new HashMap<>();
        json.getAsJsonObject("ids").entrySet().forEach(e -> {
            JsonObject row = e.getValue().getAsJsonObject();
            HaloObject object = row.has("object") ? found.get(row.get("object").getAsString()) : null;
            String variant = row.has("variant") ? row.get("variant").getAsString() : "";
            ids.put(e.getKey(), new Entry(e.getKey(), object, variant,
                    object != null ? object.modelPath : row.get("model").getAsString()));
        });
        objects = Map.copyOf(found);
        entries = Map.copyOf(ids);
    }

    /**
     * The entry for one of the game's ids, or for any object by its key ({@code objects/.../chaingun.vehicle});
     * null when the kit library does not have it.
     */
    public static Entry entry(String id) {
        if (!loaded) {
            load();
        }
        int cut = id.indexOf('@');
        if (cut >= 0) {
            Entry plain = entry(id.substring(0, cut)); // one of the variants that is not the usual one
            return plain == null || plain.object() == null ? plain : new Entry(id, plain.object(), id.substring(cut + 1), plain.modelPath());
        }
        Entry entry = entries.get(id);
        HaloObject object = entry == null ? objects.get(id) : null;
        return object == null ? entry : new Entry(id, object, object.defaultVariant, object.modelPath);
    }

    /** Every id there is, for whoever goes through them all. */
    public static java.util.Collection<Entry> all() {
        if (!loaded) {
            load();
        }
        return entries.values();
    }

    /** An object by kit path and type ({@code objects/.../warthog.vehicle}). */
    public static HaloObject object(String key) {
        if (!loaded) {
            load();
        }
        return objects.get(key);
    }

    /** A model by kit path, or null when it is missing or broken (reported once). */
    public static HaloModel model(String path) {
        HaloModel model = MODELS.get(path);
        if (model != null || FAILED.containsKey(path)) {
            return model;
        }
        try {
            byte[] file = read("models/" + path + ".hkm");
            if (file == null) {
                throw new IOException("not in the resource packs");
            }
            model = HaloModel.parse(path, file);
            MODELS.put(path, model);
            return model;
        } catch (IOException | RuntimeException e) {
            FAILED.put(path, true);
            Halo3Mod.LOGGER.warn("Halo 3: model {} cannot be shown: {}", path, e.toString());
            return null;
        }
    }

    /** Forget everything after a resource reload. Runs on the render thread. */
    public static void clear() {
        MODELS.values().forEach(HaloModel::release);
        MODELS.clear();
        FAILED.clear();
        entries = Map.of();
        objects = Map.of();
        loaded = false;
        HaloLook.clear();
        dev.halo3mc.client.fx.FxWorld.INSTANCE.reload();
        HaloTextures.clear();
    }
}
