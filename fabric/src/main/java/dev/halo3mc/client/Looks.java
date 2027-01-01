package dev.halo3mc.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.halo3mc.Halo3Mod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** How somebody wants his own game to look, whatever world or server he is in; kept in {@code config/halo3mc/looks.json}. */
public final class Looks {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static boolean loaded, daylight = true, horizon = true;

    private Looks() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("halo3mc").resolve("looks.json");
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (Files.isRegularFile(file())) {
            try {
                JsonObject root = GSON.fromJson(Files.readString(file()), JsonObject.class);
                daylight = !root.has("daylight") || root.get("daylight").getAsBoolean();
                horizon = !root.has("horizon") || root.get("horizon").getAsBoolean();
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Could not read {}: {}", file(), e.toString());
            }
        }
    }

    /** Halo's sun and shadows on ordinary worlds. */
    public static boolean daylight() {
        load();
        return daylight;
    }

    public static void daylight(boolean on) {
        load();
        daylight = on;
        save();
    }

    /** The land beyond the chunks, as far as one can see. */
    public static boolean horizon() {
        load();
        return horizon;
    }

    public static void horizon(boolean on) {
        load();
        horizon = on;
        save();
    }

    private static void save() {
        JsonObject root = new JsonObject();
        root.addProperty("daylight", daylight);
        root.addProperty("horizon", horizon);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(root));
        } catch (IOException e) {
            Halo3Mod.LOGGER.warn("Could not write {}: {}", file(), e.toString());
        }
    }
}
