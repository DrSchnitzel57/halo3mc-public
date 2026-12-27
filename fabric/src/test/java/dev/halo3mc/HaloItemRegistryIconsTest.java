package dev.halo3mc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Everything there is to hold has a name and a picture, even without Halo's files, and there are no pictures of what is not there. */
class HaloItemRegistryIconsTest {

    /** The deprecated old-save compatibility alias (registered, never in the creative tab). */
    private static final String LEGACY_TURRET_ALIAS = "warthog_turret_spawner";

    private static List<String> registeredIds() {
        List<String> ids = new ArrayList<>(dev.halo3mc.combat.HaloWeapons.WEAPON_IDS);
        ids.addAll(dev.halo3mc.combat.HaloWeapons.BONUS_WEAPON_IDS);
        ids.addAll(dev.halo3mc.combat.HaloWeapons.BURDEN_IDS);
        ids.addAll(dev.halo3mc.combat.HaloWeapons.GRENADE_IDS);
        ids.addAll(dev.halo3mc.combat.HaloEquipment.IDS);
        for (String faction : dev.halo3mc.entity.HaloFactions.ids()) {
            ids.add(faction + "_spawn_egg");
        }
        for (String vehicle : dev.halo3mc.combat.HaloWeapons.VEHICLE_IDS) {
            ids.add(vehicle + "_spawner");
        }
        ids.add("scarab_spawn_egg");
        ids.add("scarab_spawner");
        ids.add(LEGACY_TURRET_ALIAS);
        return ids;
    }

    private static List<String> blocks() throws Exception {
        List<String> names = new ArrayList<>();
        JsonParser.parseString(Files.readString(Path.of("src/main/resources/halo_blocks.json"))).getAsJsonArray()
                .forEach(b -> names.add(b.getAsJsonObject().get("name").getAsString()));
        return names;
    }

    @Test
    void everyBlockHasANameAndCanBeMadeAndBroken() throws Exception {
        JsonObject lang = classpathJson("/assets/halo3mc/lang/en_us.json");
        Path data = Path.of("src/main/resources/data");
        StringBuilder made = new StringBuilder(), broken = new StringBuilder();
        for (Path dir : List.of(data.resolve("halo3mc/recipe/blocks"), data.resolve("minecraft/tags/block/mineable"))) {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path p : files.toList()) {
                    (dir.endsWith("blocks") ? made : broken).append(Files.readString(p));
                }
            }
        }
        for (String name : blocks()) {
            assertTrue(lang.has("block.halo3mc." + name), name + " has no name");
            assertTrue(made.toString().contains("\"id\": \"halo3mc:" + name + "\""), "nothing makes " + name);
            assertTrue(broken.toString().contains("\"halo3mc:" + name + "\""), "no tool is right for " + name);
            assertTrue(Files.isRegularFile(Path.of("src/main/resources/assets/halo3mc/models/item", name + ".json")), name + " has no picture");
        }
    }

    private static JsonObject classpathJson(String path) throws Exception {
        try (InputStream in = HaloItemRegistryIconsTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path + " missing from the mod classpath");
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }

    @Test
    void registryEnumerationIsSane() {
        List<String> ids = registeredIds();
        assertEquals(ids.size(), Set.copyOf(ids).size(), "duplicate registered id");
        assertTrue(ids.size() > 80, "registry enumeration looks truncated: " + ids.size());
    }

    @Test
    void everyRegisteredItemHasBundledArtAndName() throws Exception {
        JsonObject lang = classpathJson("/assets/halo3mc/lang/en_us.json");
        List<String> missing = new ArrayList<>();
        for (String id : registeredIds()) {
            for (String rel : new String[]{
                    "/assets/halo3mc/items/" + id + ".json",
                    "/assets/halo3mc/models/item/" + id + ".json",
                    "/assets/halo3mc/textures/item/" + id + ".png"}) {
                try (InputStream in = HaloItemRegistryIconsTest.class.getResourceAsStream(rel)) {
                    if (in == null) {
                        missing.add(rel);
                    }
                }
            }
            if (!lang.has("item.halo3mc." + id)) {
                missing.add("lang item.halo3mc." + id);
            }
        }
        assertEquals(List.of(), missing, "registered items missing bundled art or names");
    }

    @Test
    void bundledItemDefinitionsMatchTheRegistryExactly() throws Exception {
        Path dir = Path.of("src/main/resources/assets/halo3mc/items");
        assertTrue(Files.isDirectory(dir), "run from the fabric/ project directory");
        Set<String> shipped;
        try (Stream<Path> files = Files.list(dir)) {
            shipped = files.map(p -> p.getFileName().toString().replace(".json", ""))
                    .collect(java.util.stream.Collectors.toSet());
        }
        Set<String> registered = new java.util.HashSet<>(registeredIds());
        registered.addAll(blocks());
        assertTrue(shipped.containsAll(registered),
                "registered items with no bundled definition: "
                        + registered.stream().filter(id -> !shipped.contains(id)).toList());
        assertTrue(registered.containsAll(shipped),
                "bundled definitions for unregistered ids: "
                        + shipped.stream().filter(id -> !registered.contains(id)).toList());
    }
}
