package dev.halo3mc.arms;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.halo3mc.HaloComponents;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.combat.HaloWeaponItem;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.world.item.ItemStack;

/**
 * Guns of which there is only one: Halo's own, each with a few numbers of its file changed. Whoever is known by name out in
 * the world carries one, and nobody can craft them.
 */
public final class Trophies {
    /**
     * One of them.
     *
     * @param gun   which of the game's guns it is
     * @param about what is different about it
     * @param how   changes its file
     */
    public record Trophy(String id, String gun, String title, String about, Consumer<JsonObject> how) {
    }

    private static final Map<String, Trophy> ALL = new LinkedHashMap<>();
    private static final Map<String, Weapon> MADE = new HashMap<>();
    private static Arms from;

    static {
        add("long_watch", "assault_rifle", "Long Watch", "Twice the magazine, and it does not climb.", w -> {
            rounds(w, 64, 64, 640);
            spread(w, 0.45f);
        });
        add("oathkeeper", "battle_rifle", "Oathkeeper", "Five rounds to a burst.", w -> {
            firing(w).add("shots_per_fire", pair(5, 5));
            rounds(w, 45, 45, 180);
        });
        add("last_word", "shotgun", "Last Word", "Twelve shells, and hardly a pause between them.", w -> {
            rounds(w, 12, 1, 60);
            firing(w).addProperty("fire_recovery_time", 0.55f);
        });
        add("far_herald", "sniper_rifle", "Far Herald", "Eight rounds, a quicker bolt, and it sees farther.", w -> {
            rounds(w, 8, 8, 40);
            firing(w).addProperty("fire_recovery_time", 0.45f);
            w.add("magnification_range", pair(5, 14));
        });
        add("twin_thunder", "rocket_launcher", "Twin Thunder", "Four rockets, as fast as you can pull the trigger.", w -> {
            rounds(w, 4, 4, 16);
            firing(w).addProperty("fire_recovery_time", 0.45f);
        });
        add("red_tide", "needler", "Red Tide", "Twice the needles, and every one of them in a hurry.", w -> {
            rounds(w, 38, 38, 190);
            firing(w).add("rounds_per_second", pair(11, 15));
        });
        add("stormcaller", "plasma_rifle", "Stormcaller", "It never runs hot.", w -> barrel(w).addProperty("heat_generated_per_round", 0.03f));
        add("hailstorm", "brute_shot", "Hailstorm", "Ten grenades to the belt.", w -> {
            rounds(w, 10, 10, 40);
            firing(w).addProperty("fire_recovery_time", 0.22f);
        });
        add("warlords_maul", "gravity_hammer", "Warlord's Maul", "It never tires.", w -> {
            w.addProperty("external_aging_amount", 0.0001f);
            w.addProperty("campaign_external_aging_amount", 0.0001f);
        });
        add("long_dark", "beam_rifle", "Long Dark", "Four shots before it needs a rest.", w -> {
            barrel(w).addProperty("heat_generated_per_round", 0.3f);
            barrel(w).addProperty("age_generated_per_round", 0.05f);
        });
        add("cutthroat", "mauler", "Cutthroat", "Ten shells, twice as fast.", w -> {
            rounds(w, 10, 10, 50);
            firing(w).addProperty("fire_recovery_time", 0.4f);
        });
        add("sunfall", "fuel_rod_gun", "Sunfall", "Ten rods in the drum.", w -> {
            rounds(w, 10, 10, 50);
            firing(w).addProperty("fire_recovery_time", 0.3f);
        });
    }

    private Trophies() {
    }

    private static void add(String id, String gun, String title, String about, Consumer<JsonObject> how) {
        ALL.put(id, new Trophy(id, gun, title, about, how));
    }

    public static List<Trophy> all() {
        return List.copyOf(ALL.values());
    }

    /** Which one an item is, or null for one like any other. */
    public static Trophy of(ItemStack stack) {
        String id = stack.get(HaloComponents.TROPHY);
        return id == null ? null : ALL.get(id);
    }

    /** One of them, loaded; empty when there is none of that name. */
    public static ItemStack stack(String id) {
        Trophy t = ALL.get(id);
        var item = t == null ? null : dev.halo3mc.combat.HaloWeapons.weaponItem(t.gun);
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack out = new ItemStack(item);
        out.set(HaloComponents.TROPHY, id);
        out.set(HaloComponents.WEAPON_STATE, Guns.full(out));
        return out;
    }

    /** The gun behind an item that is one, or null. */
    static synchronized Weapon gun(ItemStack stack) {
        Trophy t = of(stack);
        if (t == null) {
            return null;
        }
        Arms arms = Arms.get();
        if (arms != from) {
            from = arms;
            MADE.clear();
        }
        return MADE.computeIfAbsent(t.id, id -> {
            Weapon like = arms.weapon(HaloWeaponItem.kitId(t.gun));
            if (like == null) {
                return null;
            }
            JsonObject file = like.row.json().deepCopy();
            t.how.accept(file);
            return new Weapon(like.path, new Row(file));
        });
    }

    // ------------------------------------------------------------------ what can be changed

    private static JsonArray pair(float low, float high) {
        JsonArray a = new JsonArray();
        a.add(low);
        a.add(high);
        return a;
    }

    private static JsonObject barrel(JsonObject w) {
        return w.getAsJsonArray("barrels").get(0).getAsJsonObject();
    }

    private static JsonObject firing(JsonObject w) {
        return barrel(w).getAsJsonObject("firing");
    }

    private static void rounds(JsonObject w, int loaded, int reloaded, int most) {
        JsonObject m = w.getAsJsonArray("magazines").get(0).getAsJsonObject();
        m.addProperty("rounds_loaded_maximum", loaded);
        m.addProperty("rounds_reloaded", reloaded);
        m.addProperty("rounds_total_initial", most / 2);
        m.addProperty("rounds_total_maximum", most);
    }

    private static void spread(JsonObject w, float share) {
        JsonArray a = barrel(w).getAsJsonArray("error_angle");
        barrel(w).add("error_angle", pair(a.get(0).getAsFloat() * share, a.get(1).getAsFloat() * share));
    }
}
