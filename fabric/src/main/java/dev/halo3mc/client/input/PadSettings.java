package dev.halo3mc.client.input;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.halo3mc.Halo3Mod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

/** How somebody likes his controller; kept in {@code config/halo3mc-controller.json}. */
public final class PadSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    static final PadSettings MINE = new PadSettings();

    /** How fast it turns; 1 is as Halo has it in the middle of its scale. */
    float speed = 1.0f;
    boolean inverted;
    boolean help = true;
    boolean rumble = true;
    private final Map<Act, Integer> buttons = new EnumMap<>(Act.class);

    PadSettings() {
        usual();
    }

    public static PadSettings mine() {
        return MINE;
    }

    public float speed() {
        return speed;
    }

    public void speed(float is) {
        speed = is;
        save();
    }

    public boolean inverted() {
        return inverted;
    }

    public void inverted(boolean is) {
        inverted = is;
        save();
    }

    public boolean help() {
        return help;
    }

    public void help(boolean is) {
        help = is;
        save();
    }

    public boolean rumble() {
        return rumble;
    }

    public void rumble(boolean is) {
        rumble = is;
        save();
    }

    public void choose(Act act, int button) {
        put(act, button);
        save();
    }

    /** Every button as it was at first. */
    public void again() {
        usual();
        save();
    }

    void usual() {
        for (Act act : Act.values()) {
            buttons.put(act, act.usual);
        }
    }

    public int button(Act act) {
        return buttons.get(act);
    }

    /** Gives an act another button. Whatever had that one gets the old one, so that nothing is ever left without. */
    void put(Act act, int button) {
        int before = buttons.get(act);
        for (Act other : Act.values()) {
            if (buttons.get(other) == button) {
                buttons.put(other, before);
            }
        }
        buttons.put(act, button);
    }

    // ------------------------------------------------------------------ the file

    JsonObject written() {
        JsonObject root = new JsonObject();
        root.addProperty("speed", speed);
        root.addProperty("inverted", inverted);
        root.addProperty("aim_help", help);
        root.addProperty("rumble", rumble);
        JsonObject all = new JsonObject();
        buttons.forEach((act, button) -> all.addProperty(act.name().toLowerCase(Locale.ROOT), button));
        root.add("buttons", all);
        return root;
    }

    /** What makes no sense in it is left as it usually is. */
    void read(JsonObject root) {
        speed = root.has("speed") ? Math.clamp(root.get("speed").getAsFloat(), 0.2f, 4.0f) : 1.0f;
        inverted = root.has("inverted") && root.get("inverted").getAsBoolean();
        help = !root.has("aim_help") || root.get("aim_help").getAsBoolean();
        rumble = !root.has("rumble") || root.get("rumble").getAsBoolean();
        usual();
        if (root.has("buttons")) {
            JsonObject all = root.getAsJsonObject("buttons");
            for (Act act : Act.values()) {
                String key = act.name().toLowerCase(Locale.ROOT);
                if (all.has(key) && all.get(key).getAsInt() >= 0 && all.get(key).getAsInt() < Act.BUTTONS) {
                    put(act, all.get(key).getAsInt());
                }
            }
        }
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("halo3mc-controller.json");
    }

    void load() {
        if (Files.exists(file())) {
            try {
                read(GSON.fromJson(Files.readString(file()), JsonObject.class));
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: the controller's settings cannot be read", e);
            }
        }
    }

    void save() {
        try {
            Files.writeString(file(), GSON.toJson(written()));
        } catch (IOException e) {
            Halo3Mod.LOGGER.warn("Halo 3: the controller's settings cannot be kept", e);
        }
    }
}
