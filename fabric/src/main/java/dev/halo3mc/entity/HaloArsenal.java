package dev.halo3mc.entity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.combat.HaloWeaponItem;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** What Halo's creatures bring to a fight and where they stand aboard a Scarab, counted over the missions of the game itself. */
public final class HaloArsenal {
    /** Tests want to know beforehand who holds what. */
    private static final boolean PLAIN = Boolean.getBoolean("halo3mc.plainWeapons");

    /**
     * A place on a Scarab.
     *
     * @param at     on the machine as it was built: right, up, back
     * @param face   degrees to the right of straight ahead
     * @param weapon what he holds there
     */
    public record Post(String who, String weapon, Vec3 at, float face) {
    }

    private static HaloArsenal now;
    private static Arms read;

    private final Map<String, Map<String, Integer>> carries = new LinkedHashMap<>();
    private final Map<String, List<Post>> crews = new LinkedHashMap<>();

    public static synchronized HaloArsenal get() {
        // Both come out of the same conversion, so a new one of those means a new one of this.
        if (now == null || read != Arms.get()) {
            read = Arms.get();
            now = new HaloArsenal();
            now.load();
        }
        return now;
    }

    /** The missions a Scarab's crew is known from. */
    public List<String> missions() {
        return List.copyOf(crews.keySet());
    }

    public List<Post> crew(String mission) {
        return crews.getOrDefault(mission, List.of());
    }

    /**
     * A weapon for a creature, as likely as in Halo's missions; null leaves it the one it always has, and an empty name
     * sends it out with bare hands.
     */
    public String pick(HaloFactions faction, RandomSource random) {
        Map<String, Integer> its = PLAIN ? null : carries.get(faction.id());
        boolean forms = faction.isFlood();
        if (its == null || faction.weaponId() == null && !forms || faction.builtInWeaponId() != null) {
            return null;
        }
        int all = 0;
        for (var e : its.entrySet()) {
            all += fits(e.getKey(), forms) ? e.getValue() : 0;
        }
        int at = all <= 0 ? 0 : random.nextInt(all);
        for (var e : its.entrySet()) {
            if (all > 0 && fits(e.getKey(), forms) && (at -= e.getValue()) < 0) {
                return e.getKey();
            }
        }
        return null;
    }

    /** Whether somebody could fight with it here: a gun he can fire, or nothing at all for those who have claws. */
    private static boolean fits(String weapon, boolean claws) {
        if (weapon.isEmpty()) {
            return claws;
        }
        Arms.Weapon w = Arms.get().weapon(HaloWeaponItem.kitId(weapon));
        return w != null && !w.barrels.isEmpty() && !w.path.contains("/turret/");
    }

    private void load() {
        try {
            byte[] file = HaloFiles.read("crews.json");
            if (file == null) {
                return;
            }
            JsonObject all = JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var who : all.getAsJsonObject("carries").entrySet()) {
                Map<String, Integer> its = new LinkedHashMap<>();
                who.getValue().getAsJsonObject().entrySet().forEach(w -> its.put(w.getKey(), w.getValue().getAsInt()));
                carries.put(who.getKey(), its);
            }
            for (var mission : all.getAsJsonObject("scarab").entrySet()) {
                List<Post> posts = new ArrayList<>();
                for (JsonElement t : mission.getValue().getAsJsonArray()) {
                    JsonObject team = t.getAsJsonObject();
                    int left = team.get("count").getAsInt();
                    for (JsonElement p : team.getAsJsonArray("posts")) {
                        JsonObject post = p.getAsJsonObject();
                        JsonArray at = post.getAsJsonArray("at");
                        if (left-- > 0) {
                            posts.add(new Post(team.get("who").getAsString(), post.has("gun") ? post.get("gun").getAsString() : team.get("gun").getAsString(),
                                    new Vec3(at.get(0).getAsDouble(), at.get(1).getAsDouble(), at.get(2).getAsDouble()), post.get("face").getAsFloat()));
                        }
                    }
                }
                crews.put(mission.getKey(), posts);
            }
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.error("Could not read what Halo's creatures carry", e);
        }
    }
}
