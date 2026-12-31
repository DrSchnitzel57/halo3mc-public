package dev.halo3mc;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The file of settings: what an old one says still counts, except for being hunted in creative, which it said without being asked. */
class HaloSettingsTest {

    @TempDir
    Path dir;

    @AfterEach
    void restoreDefaults() {
        HaloSettings.load(null);
        HaloSettings.setDestruction(HaloSettings.Mode.FULL);
        HaloSettings.set(HaloSettings.Rule.SPARTAN, true);
        HaloSettings.set(HaloSettings.Rule.STARTER_KIT, true);
        HaloSettings.set(HaloSettings.Rule.NATURAL_SPAWNS, true);
        HaloSettings.set(HaloSettings.Rule.CREATIVE_AGGRO, false);
        HaloSettings.set(HaloSettings.Rule.FOB_SITES, true);
    }

    private Path write(String body) throws Exception {
        Path file = dir.resolve("settings.json");
        Files.writeString(file, body);
        return file;
    }

    @Test
    void whatThereIsNoLongerIsPassedOver() throws Exception {
        HaloSettings.load(write("{\"settings_version\":2,\"creative_rapid_grenade\":true,\"creative_aggro\":true}"));
        assertTrue(HaloSettings.creativeAggro());
    }

    @Test
    void combatTerrainDefaultsOnAndRespectsExplicitOptOutAcrossOtherSetters() throws Exception {
        Path path = write("{\"destruction\":\"FULL\"}");
        HaloSettings.load(path);
        assertTrue(HaloSettings.combatTerrain());
        HaloSettings.set(HaloSettings.Rule.COMBAT_TERRAIN, false);
        HaloSettings.setDestruction(HaloSettings.Mode.SOFT_ONLY);
        HaloSettings.set(HaloSettings.Rule.STARTER_KIT, false);
        HaloSettings.load(null);
        assertTrue(HaloSettings.payload().is(HaloSettings.Rule.COMBAT_TERRAIN));
        HaloSettings.load(path);
        assertFalse(HaloSettings.payload().is(HaloSettings.Rule.COMBAT_TERRAIN));
        assertFalse(HaloSettings.isFullDestruction());
    }

    private static HaloNetworking.SettingsPayload told(String destruction, HaloSettings.Rule... on) {
        int bits = 0;
        for (HaloSettings.Rule r : on) {
            bits |= 1 << r.ordinal();
        }
        return new HaloNetworking.SettingsPayload(destruction, bits);
    }

    @Test
    void serverSyncDistinguishesEachFlag() {
        HaloSettings.load(null);
        HaloSettings.set(HaloSettings.Rule.SPARTAN, false);
        HaloSettings.set(HaloSettings.Rule.NATURAL_SPAWNS, false);
        HaloSettings.set(HaloSettings.Rule.CREATIVE_AGGRO, true);
        assertEquals(told("FULL", HaloSettings.Rule.HALO_HEALTH, HaloSettings.Rule.FOB_SITES, HaloSettings.Rule.STORY, HaloSettings.Rule.CAMPAIGN,
                        HaloSettings.Rule.CUTSCENES, HaloSettings.Rule.COMBAT_TERRAIN, HaloSettings.Rule.STARTER_KIT,
                        HaloSettings.Rule.CREATIVE_AGGRO),
                HaloSettings.payload());
        HaloSettings.setDestruction(HaloSettings.Mode.SOFT_ONLY);
        HaloSettings.set(HaloSettings.Rule.STARTER_KIT, false);
        HaloSettings.set(HaloSettings.Rule.CUTSCENES, false);
        HaloSettings.set(HaloSettings.Rule.NATURAL_SPAWNS, true);
        assertEquals(told("SOFT_ONLY", HaloSettings.Rule.HALO_HEALTH, HaloSettings.Rule.NATURAL_SPAWNS, HaloSettings.Rule.FOB_SITES, HaloSettings.Rule.STORY,
                        HaloSettings.Rule.CAMPAIGN, HaloSettings.Rule.COMBAT_TERRAIN, HaloSettings.Rule.CREATIVE_AGGRO),
                HaloSettings.payload());
    }

    @Test
    void partialWriteAndFailedMoveKeepLastReadableBytesAndCleanUp() throws Exception {
        String original = "{\"destruction\":\"soft\",\"fob_sites\":false}";
        Path file = write(original);
        for (boolean failWrite : new boolean[]{true, false}) {
            assertThrows(IOException.class, () -> HaloSettings.writeAtomically(file, temp -> {
                assertEquals(file.getParent(), temp.getParent());
                Files.writeString(temp, "{\"destruction\":");
                assertEquals(original, Files.readString(file));
                if (failWrite) throw new IOException("interrupted write");
                Files.delete(temp); // real move now fails with a missing source
            }));
            assertEquals(original, Files.readString(file));
            try (var entries = Files.list(dir)) {
                assertEquals(java.util.List.of(file), entries.toList());
            }
            HaloSettings.load(file);
            assertFalse(HaloSettings.isFullDestruction());
            assertFalse(HaloSettings.sites());
        }
    }

    @Test
    void realSetterReplacesRatherThanTruncatesAndReopensAllNondefaults() throws Exception {
        Path file = write("{}");
        Path previous = Files.createLink(dir.resolve("previous"), file);
        HaloSettings.load(file);
        HaloSettings.setDestruction(HaloSettings.Mode.SOFT_ONLY);
        HaloSettings.set(HaloSettings.Rule.SPARTAN, false);
        HaloSettings.set(HaloSettings.Rule.NATURAL_SPAWNS, false);
        HaloSettings.set(HaloSettings.Rule.STARTER_KIT, false);
        HaloSettings.set(HaloSettings.Rule.CREATIVE_AGGRO, true);
        HaloSettings.set(HaloSettings.Rule.FOB_SITES, false);
        assertEquals("{}", Files.readString(previous));
        HaloSettings.load(null);
        HaloSettings.load(file);
        assertFalse(HaloSettings.isFullDestruction());
        assertFalse(HaloSettings.spartan());
        assertFalse(HaloSettings.naturalSpawns());
        assertFalse(HaloSettings.starterKit());
        assertTrue(HaloSettings.creativeAggro());
        assertFalse(HaloSettings.sites());
    }

    @Test
    void malformedLateFieldCannotPublishEarlierChanges() throws Exception {
        HaloSettings.load(write("""
                {"settings_version":2,"destruction":"soft","natural_spawns":false,
                 "creative_aggro":true,"fob_sites":false}
                """));
        var before = HaloSettings.status();
        for (String bad : new String[]{"null", "{}", "[true]", "1", "\"false\"", "\"typo\""}) {
            String json = """
                    {"settings_version":2,"destruction":"FULL","spartan":false,
                     "starter_kit":false,"natural_spawns":true,"fob_sites":true,"creative_aggro":%s}
                    """.formatted(bad);
            Path path = write(json);
            HaloSettings.load(path);
            assertEquals(before, HaloSettings.status(), bad);
            assertEquals(json, Files.readString(path));
        }
        for (String bad : new String[]{"{\"destruction\":\"typo\"}", "{\"settings_version\":1.5}",
                "{\"settings_version\":\"2\"}", "{\"starter_kit\": false, \"fob_sites\":null}"}) {
            HaloSettings.load(write(bad));
            assertEquals(before, HaloSettings.status(), bad);
        }
    }

    @Test
    void sparseAndNewFilesUseShippedDefaultsInsteadOfPreviousProfile() throws Exception {
        HaloSettings.load(write("""
                {"settings_version":2,"destruction":"soft-only","starter_kit":false,
                 "spartan":false,"natural_spawns":false,"creative_aggro":true,"fob_sites":false}
                """));
        assertFalse(HaloSettings.isFullDestruction());
        HaloSettings.load(write("{\"starter_kit\":false}"));
        assertTrue(HaloSettings.isFullDestruction());
        assertTrue(HaloSettings.spartan());
        assertTrue(HaloSettings.naturalSpawns());
        assertTrue(HaloSettings.sites());
        assertFalse(HaloSettings.creativeAggro());
        assertFalse(HaloSettings.starterKit());
        HaloSettings.load(dir.resolve("new/settings.json"));
        assertTrue(HaloSettings.starterKit());
        assertTrue(Files.readString(HaloSettings.file()).contains("\"starter_kit\": true"));
    }

    /** A pre-version (v1) file: legacy default true migrates OFF; nothing else moves. */
    @Test
    void legacyFileMigratesCreativeAggroToOffAndPreservesEverythingElse() throws Exception {
        Path file = write("""
                {
                  "destruction": "SOFT_ONLY",
                  "spartan": false,
                  "starter_kit": false,
                  "natural_spawns": false,
                  "creative_aggro": true
                }
                """);
        HaloSettings.load(file);
        assertFalse(HaloSettings.creativeAggro(),
                "a v1 creative_aggro:true is the OLD saved default, not a decision — it must"
                        + " migrate to the shipped vanilla-parity OFF");
        assertEquals(HaloSettings.Mode.SOFT_ONLY, HaloSettings.destruction());
        assertFalse(HaloSettings.spartan(), "other persisted settings must survive migration");
        assertFalse(HaloSettings.starterKit());
        assertFalse(HaloSettings.naturalSpawns());
        assertFalse(Files.readString(file).contains("settings_version"),
                "loading must not rewrite the user's file — the version is stamped only by"
                        + " a real save() after a real change");
    }

    /** The deliberate opt-in: toggled ON post-flip, it round-trips through the v2 file. */
    @Test
    void deliberateOptInSurvivesSaveAndReloadOnceTheFileIsVersioned() throws Exception {
        Path file = write("""
                {
                  "destruction": "FULL",
                  "spartan": true,
                  "starter_kit": true,
                  "natural_spawns": true,
                  "creative_aggro": true
                }
                """);
        HaloSettings.load(file);
        assertFalse(HaloSettings.creativeAggro(), "legacy value migrated OFF on read");
        HaloSettings.set(HaloSettings.Rule.CREATIVE_AGGRO, true); // the DELIBERATE opt-in — save stamps v2
        String saved = Files.readString(file);
        assertTrue(saved.contains("\"settings_version\""),
                "save() must stamp the format version, got: " + saved);
        HaloSettings.setDestruction(HaloSettings.Mode.SOFT_ONLY);
        HaloSettings.set(HaloSettings.Rule.NATURAL_SPAWNS, false);
        HaloSettings.load(file);
        assertTrue(HaloSettings.creativeAggro(),
                "a creative_aggro:true inside a versioned file IS the opt-in: it must survive"
                        + " save/reload, not be re-migrated");
        assertEquals(HaloSettings.Mode.SOFT_ONLY, HaloSettings.destruction());
        assertFalse(HaloSettings.naturalSpawns());
    }

    /** A versioned file honours explicit values, including an explicit OFF. */
    @Test
    void versionedFileHonoursExplicitValues() throws Exception {
        Path file = write("""
                {
                  "settings_version": 2,
                  "destruction": "FULL",
                  "spartan": true,
                  "starter_kit": true,
                  "natural_spawns": true,
                  "creative_aggro": false
                }
                """);
        HaloSettings.load(file);
        assertFalse(HaloSettings.creativeAggro(), "an explicit v2 false is respected");
        Files.writeString(file, """
                {
                  "settings_version": 2,
                  "destruction": "FULL",
                  "spartan": true,
                  "starter_kit": true,
                  "natural_spawns": true,
                  "creative_aggro": true
                }
                """);
        HaloSettings.load(file);
        assertTrue(HaloSettings.creativeAggro(),
                "a v2 true is the deliberate opt-in and must NOT be re-migrated by later loads");
    }
}
