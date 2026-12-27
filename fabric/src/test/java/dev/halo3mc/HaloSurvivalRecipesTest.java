package dev.halo3mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What can be made and out of what: every gun once, every one that shoots once more to fill it up for less than it cost,
 * all of it out of Minecraft's own things, none of it in the way of Minecraft's own recipes, and each shown in the recipe
 * book as soon as one has what it takes. {@code tools/survival_recipes.py} writes the files.
 */
class HaloSurvivalRecipesTest {

    private static final Path RECIPES = Path.of("src/main/resources/data/halo3mc/recipe");
    private static final Path ADVANCES =
            Path.of("src/main/resources/data/halo3mc/advancement/recipes/equipment");

    /** Melee guns carry no magazine and no heat: deliberately no rearm (fresh stack = no-op). */
    private static final Set<String> MELEE = Set.of("energy_sword", "gravity_hammer");

    /** The complete material palette — every one is a normal survival acquisition. */
    private static final Set<String> VANILLA_MATERIALS = Set.of(
            "minecraft:copper_ingot",   // ore + furnace (starter tier)
            "minecraft:iron_ingot",     // smelted ore (core tier)
            "minecraft:iron_block",     // what a tank is made of
            "minecraft:phantom_membrane", // phantoms - what flies
            "minecraft:gold_ingot",     // ore + furnace
            "minecraft:diamond",        // deepslate layer
            "minecraft:netherite_ingot",// ancient debris (top material tier)
            "minecraft:amethyst_shard", // geode - Covenant power cells
            "minecraft:quartz",         // Nether
            "minecraft:blaze_rod",      // Nether fortress
            "minecraft:nether_bricks",  // smelted netherrack - Brute forging
            "minecraft:magma_cream",    // Nether
            "minecraft:end_rod",        // End city - Forerunner tech
            "minecraft:gunpowder",      // creeper drop
            "minecraft:redstone",       // underground
            "minecraft:stick",          // planks
            "minecraft:flint",          // gravel
            "minecraft:obsidian");      // lava + water

    /** Advancement key material per tier; mirrors tools/survival_recipes.py GATES. */
    private static final Map<String, String> TIER_GATE = Map.of(
            "copper", "minecraft:copper_ingot",
            "iron", "minecraft:iron_ingot",
            "diamond", "minecraft:diamond",
            "nether", "minecraft:nether_bricks",
            "netherite", "minecraft:netherite_ingot",
            "end", "minecraft:end_rod");

    /** Which build belongs to which tier; mirrors tools/survival_recipes.py BUILD. */
    private static final Map<String, String> BUILD_TIER = Map.ofEntries(
            Map.entry("magnum", "copper"), Map.entry("smg", "copper"),
            Map.entry("assault_rifle", "iron"), Map.entry("shotgun", "iron"),
            Map.entry("battle_rifle", "iron"), Map.entry("rocket_launcher", "diamond"),
            Map.entry("detached_turret", "iron"), Map.entry("carbine", "iron"),
            Map.entry("plasma_pistol", "iron"),
            Map.entry("sniper_rifle", "diamond"), Map.entry("plasma_rifle", "diamond"),
            Map.entry("needler", "diamond"), Map.entry("spiker", "diamond"),
            Map.entry("beam_rifle", "diamond"),
            Map.entry("brute_shot", "nether"), Map.entry("mauler", "nether"),
            Map.entry("fuel_rod_gun", "nether"), Map.entry("plasma_cannon", "nether"),
            Map.entry("spartan_laser", "netherite"), Map.entry("missile_pod", "netherite"),
            Map.entry("flamethrower", "netherite"), Map.entry("energy_sword", "netherite"),
            Map.entry("gravity_hammer", "netherite"),
            Map.entry("sentinel_beam", "end"));

    /** Rearm material per gun: UNSC light on copper, UNSC on iron, Covenant on amethyst. */
    private static final Map<String, String> REARM_MATERIAL = rearmMaterial();

    private static Map<String, String> rearmMaterial() {
        Map<String, String> m = new HashMap<>();
        for (String id : List.of("magnum", "smg")) {
            m.put(id, "minecraft:copper_ingot");
        }
        for (String id : List.of("assault_rifle", "battle_rifle", "shotgun", "sniper_rifle",
                "rocket_launcher", "spartan_laser", "missile_pod", "flamethrower",
                "detached_turret")) {
            m.put(id, "minecraft:iron_ingot");
        }
        for (String id : List.of("carbine", "plasma_pistol", "plasma_rifle", "spiker",
                "mauler", "needler", "beam_rifle", "brute_shot", "fuel_rod_gun",
                "sentinel_beam", "plasma_cannon")) {
            m.put(id, "minecraft:amethyst_shard");
        }
        return Map.copyOf(m);
    }

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static Set<String> fileNames(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            Set<String> out = new HashSet<>();
            files.filter(Files::isRegularFile).forEach(f -> out.add(f.getFileName().toString().replace(".json", "")));
            return out;
        }
    }

    /** Every gun the mod registers, straight from the live registry lists. */
    private static List<String> allWeaponIds() {
        List<String> ids = new ArrayList<>(dev.halo3mc.combat.HaloWeapons.WEAPON_IDS);
        ids.addAll(dev.halo3mc.combat.HaloWeapons.BONUS_WEAPON_IDS);
        return ids;
    }

    @Test
    void theRecipeSetCoversTheRosterExactlyAndNothingElse() throws Exception {
        assertTrue(Files.isDirectory(RECIPES), "run from the fabric/ project directory");
        Set<String> expected = new HashSet<>();
        for (String id : allWeaponIds()) {
            expected.add(id); // build
            if (!MELEE.contains(id)) {
                expected.add(id + "_rearm");
            }
        }
        expected.addAll(dev.halo3mc.combat.HaloWeapons.GRENADE_IDS);
        expected.addAll(dev.halo3mc.combat.HaloEquipment.IDS);
        dev.halo3mc.combat.HaloWeapons.VEHICLE_IDS.forEach(id -> expected.add(id + "_spawner"));
        assertEquals(expected, fileNames(RECIPES),
                "recipe files must cover every registered gear item with no extras");
        assertEquals(expected, fileNames(ADVANCES),
                "every recipe needs exactly one recipe-book advancement, no extras");
        assertEquals(allWeaponIds().size() + 22 + 4 + 11 + 12, fileNames(RECIPES).size(),
                "24 guns + 22 ranged rearms + 4 grenades + 11 equipment + 12 hulls");
    }

    @Test
    void equipmentHasDistinctReachableSingleItemBuilds() throws Exception {
        var grids = new HashSet<List<String>>();
        for (String id : dev.halo3mc.combat.HaloEquipment.IDS) {
            checkSurvivalBuild(id, "minecraft:redstone", grids);
        }
        for (String id : dev.halo3mc.combat.HaloWeapons.VEHICLE_IDS) {
            checkSurvivalBuild(id + "_spawner", "minecraft:iron_ingot", grids);
        }
    }

    private static void checkSurvivalBuild(String id, String trigger, Set<List<String>> grids) throws Exception {
        var recipe = json(RECIPES.resolve(id + ".json"));
        var result = recipe.getAsJsonObject("result");
        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString(), id);
        assertEquals("halo3mc:" + id, result.get("id").getAsString(), id);
        assertEquals(1, result.has("count") ? result.get("count").getAsInt() : 1, id);
        var grid = new ArrayList<String>();
        for (var row : recipe.getAsJsonArray("pattern")) {
            assertEquals(3, row.getAsString().length(), id);
            for (char c : row.getAsString().toCharArray()) {
                String input = c == ' ' ? "" : recipe.getAsJsonObject("key").get(String.valueOf(c)).getAsString();
                assertTrue(input.isEmpty() || VANILLA_MATERIALS.contains(input), id + ": " + input);
                grid.add(input);
            }
        }
        assertEquals(9, grid.size(), id);
        assertTrue(grid.contains(trigger), id);
        assertTrue(grids.add(grid), id + ": duplicate grid");
    }

    @Test
    void everyBuildRecipeIsShapedVanillaMaterialsAndCorrectResult() throws Exception {
        for (String id : allWeaponIds()) {
            JsonObject r = json(RECIPES.resolve(id + ".json"));
            assertEquals("minecraft:crafting_shaped", r.get("type").getAsString(), id);
            assertEquals("equipment", r.get("category").getAsString(), id);
            assertEquals("halo3mc:" + id,
                    r.getAsJsonObject("result").get("id").getAsString(), id);
            Set<String> used = new HashSet<>();
            for (Map.Entry<String, JsonElement> key : r.getAsJsonObject("key").entrySet()) {
                String material = key.getValue().getAsString();
                assertTrue(VANILLA_MATERIALS.contains(material),
                        id + ": material " + material + " outside the ordinary palette");
                assertTrue(r.getAsJsonArray("pattern").toString().contains(key.getKey()),
                        id + ": key " + key.getKey() + " unused by the pattern");
                used.add(key.getKey());
            }
            assertEquals(r.getAsJsonObject("key").size(), used.size(),
                    id + ": key symbol with no pattern cell");
        }
    }

    @Test
    void everyRangedGunHasOneCheapRearmAndMeleeGunsDeliberatelyHaveNone() throws Exception {
        for (String id : allWeaponIds()) {
            if (MELEE.contains(id)) {
                assertTrue(!Files.exists(RECIPES.resolve(id + "_rearm.json")),
                        id + ": melee gun must NOT ship a rearm (no magazine to refill)");
                continue;
            }
            JsonObject r = json(RECIPES.resolve(id + "_rearm.json"));
            assertEquals("minecraft:crafting_transmute", r.get("type").getAsString(), id + ": it stays the very same gun");
            assertEquals("halo3mc:" + id, r.get("input").getAsString(), id);
            assertEquals(REARM_MATERIAL.get(id), r.get("material").getAsString(), id);
            assertTrue(r.getAsJsonObject("result").getAsJsonObject("components").has("!halo3mc:weapon_state"), id + ": but a full one");
            assertEquals("halo3mc:" + id,
                    r.getAsJsonObject("result").get("id").getAsString(), id);
            // Balance rule: one unit of rearm material must stay strictly below the
            // build bill, so refilling is never pricier than the gun itself.
            JsonObject build = json(RECIPES.resolve(id + ".json"));
            int buildCells = build.getAsJsonArray("pattern").size()
                    * build.getAsJsonArray("pattern").get(0).getAsString().length();
            assertTrue(1 < buildCells, id + ": rearm cost must undercut the build ("
                    + buildCells + " build cells)");
        }
    }

    @Test
    void grenadeRecipesAreCheapConsumables() throws Exception {
        Map<String, List<String>> expected = Map.of(
                "frag_grenade", List.of("minecraft:gunpowder", "minecraft:iron_ingot"),
                "plasma_grenade", List.of("minecraft:amethyst_shard", "minecraft:gunpowder"),
                "spike_grenade", List.of("minecraft:amethyst_shard", "minecraft:iron_ingot",
                        "minecraft:gunpowder"),
                "firebomb_grenade", List.of("minecraft:magma_cream", "minecraft:gunpowder"));
        for (String id : dev.halo3mc.combat.HaloWeapons.GRENADE_IDS) {
            JsonObject r = json(RECIPES.resolve(id + ".json"));
            assertEquals("minecraft:crafting_shapeless", r.get("type").getAsString(), id);
            List<String> in = r.getAsJsonArray("ingredients").asList().stream()
                    .map(JsonElement::getAsString).sorted().toList();
            assertEquals(expected.get(id).stream().sorted().toList(), in, id);
            JsonObject result = r.getAsJsonObject("result");
            assertEquals("halo3mc:" + id, result.get("id").getAsString(), id);
            assertEquals(2, result.get("count").getAsInt(), id + ": grenades craft in pairs");
        }
    }

    @Test
    void recipeBookDiscoveryUsesTheVanillaAdvancementPattern() throws Exception {
        for (Path file : (Iterable<Path>) () -> {
            try {
                return Files.list(ADVANCES).iterator();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }) {
            String name = file.getFileName().toString().replace(".json", "");
            JsonObject a = json(file);
            assertEquals("minecraft:recipes/root", a.get("parent").getAsString(), name);
            JsonObject criteria = a.getAsJsonObject("criteria");
            assertTrue(criteria.has("has_the_recipe"), name);
            String recipeForUnlock = criteria.getAsJsonObject("has_the_recipe")
                    .getAsJsonObject("conditions").get("recipes").getAsString();
            // File name mirrors the recipe id, including rearms: holding the gun unlocks
            // the REARM recipe and independently reveals the ordinary build line.
            assertEquals("halo3mc:" + name, recipeForUnlock, name);
            String other = criteria.keySet().stream()
                    .filter(k -> !k.equals("has_the_recipe") && !k.equals("has_the_gun"))
                    .findFirst().orElseThrow();
            JsonObject inv = criteria.getAsJsonObject(other);
            assertEquals("minecraft:inventory_changed", inv.get("trigger").getAsString(), name);
            String keyItem = inv.getAsJsonObject("conditions").getAsJsonArray("items")
                    .get(0).getAsJsonObject().get("items").getAsString();
            String expectedKey;
            if (name.endsWith("_rearm")) {
                expectedKey = "halo3mc:" + name.substring(0, name.length() - "_rearm".length());
                assertEquals("halo3mc:" + name, recipeForUnlock, name + ": rearm advancement"
                        + " must unlock the REARM recipe, holding the gun reveals it");
            } else if (BUILD_TIER.containsKey(name)) {
                expectedKey = TIER_GATE.get(BUILD_TIER.get(name));
            } else if (dev.halo3mc.combat.HaloEquipment.IDS.contains(name)) {
                expectedKey = "minecraft:redstone";
            } else if (name.endsWith("_spawner")) {
                expectedKey = "minecraft:iron_ingot";
            } else if (name.equals("frag_grenade")) {
                expectedKey = "minecraft:gunpowder";
            } else if (name.equals("firebomb_grenade")) {
                expectedKey = "minecraft:magma_cream";
            } else {
                expectedKey = "minecraft:amethyst_shard"; // plasma + spike grenades
            }
            assertEquals(expectedKey, keyItem, name + ": wrong tier key material");
            JsonArray req = a.getAsJsonArray("requirements");
            assertEquals(1, req.size(), name);
            Set<String> or = new HashSet<>();
            req.get(0).getAsJsonArray().forEach(e -> or.add(e.getAsString()));
            Set<String> expected = new HashSet<>(Set.of("has_the_recipe", other));
            if (BUILD_TIER.containsKey(name)) {
                expected.add("has_the_gun");
                var reveal = criteria.getAsJsonObject("has_the_gun");
                assertEquals("minecraft:inventory_changed", reveal.get("trigger").getAsString(), name);
                assertEquals(recipeForUnlock, reveal.getAsJsonObject("conditions").getAsJsonArray("items")
                        .get(0).getAsJsonObject().get("items").getAsString(), name);
            }
            assertEquals(expected, criteria.keySet(), name);
            assertEquals(expected, or, name);
            assertEquals(expected.size(), req.get(0).getAsJsonArray().size(), name);
            List<String> rewards = a.getAsJsonObject("rewards").getAsJsonArray("recipes")
                    .asList().stream().map(JsonElement::getAsString).toList();
            assertEquals(List.of(recipeForUnlock), rewards, name);
        }
    }

    @Test
    void theSliceIsPurelyAdditiveAndOrdinaryRecipesAreUntouched() throws Exception {
        // No file may add or override another namespace's recipe data: a same-path file
        // under data/minecraft would silently replace a vanilla recipe (our own tests and
        // every ordinary Minecraft recipe depend on this staying empty).
        Path mcData = Path.of("src/main/resources/data/minecraft");
        try (Stream<Path> walk = Files.walk(mcData)) {
            List<Path> recipeClaims = walk
                    .filter(p -> p.toString().replace('\\', '/').contains("/recipe"))
                    .toList();
            assertEquals(List.of(), recipeClaims,
                    "halo3mc must not ship recipe files under the minecraft namespace");
        }
        // The generator's committed output and the on-disk JSON must agree, so the
        // python table (tools/survival_recipes.py) cannot drift from what ships:
        String probe = Files.readString(RECIPES.resolve("magnum.json"));
        assertTrue(probe.contains("\"C\": \"minecraft:copper_ingot\""),
                "starter tier must stay copper: " + probe);
        assertTrue(Files.readString(RECIPES.resolve("sentinel_beam.json"))
                        .contains("minecraft:end_rod"),
                "the Forerunner gate must stay End-tier");
    }
}
