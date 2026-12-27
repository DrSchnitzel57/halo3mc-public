package dev.halo3mc.client.hud;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.joml.Vector2f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Halo's HUD as the converter wrote it, and the sums the visor does with it. */
class HudTest {
    private static final Path HALO = Path.of("run/resourcepacks/Halo3-Converted/assets/halo3mc/halo");

    private static HudFile file() throws Exception {
        Path json = HALO.resolve("hud.json");
        Assumptions.assumeTrue(Files.exists(json), "converted pack");
        return HudFile.read(Files.readString(json));
    }

    @Test
    void everyGunHasItsOwnBoardAndItsWords() throws Exception {
        HudFile f = file();
        for (String gun : List.of("rifle/assault_rifle/assault_rifle", "rifle/battle_rifle/battle_rifle", "pistol/magnum/magnum",
                "pistol/needler/needler", "support_high/rocket_launcher/rocket_launcher", "melee/energy_blade/energy_blade")) {
            assertNotNull(f.board("objects/weapons/" + gun), gun);
            assertTrue(f.says("objects/weapons/" + gun, "picked_up").startsWith("Picked up "), gun);
        }
        assertEquals("Picked up a Battle Rifle", f.says("objects/weapons/rifle/battle_rifle/battle_rifle", "picked_up"));
        assertNotNull(f.board("objects/characters/masterchief/mp_masterchief/mp_masterchief"));
        assertNotNull(f.seat("warthog_d"));
        assertTrue(f.saysSeat("warthog_g").contains("Warthog turret"));
    }

    @Test
    void everyPictureAndMovementABoardNamesIsThere() throws Exception {
        HudFile f = file();
        for (HudFile.Board b : f.boards.values()) {
            for (HudFile.Widget g : b.groups) {
                for (HudFile.Widget w : g.inside) {
                    assertTrue(w.sheet != null || !w.input.isEmpty(), b.path + " " + g.name + " " + w.name);
                    if (w.sheet != null) {
                        float[] s = w.sheet.sprite(w.sequence, 0);
                        assertTrue(s[2] > 0.0f && s[3] > 0.0f, b.path + " " + w.name);
                    }
                }
            }
        }
    }

    @Test
    void aPartShowsOnlyWhenItsStatesHold() throws Exception {
        HudFile f = file();
        HudFile.Widget reticle = f.board("objects/weapons/rifle/assault_rifle/assault_rifle").groups.stream()
                .filter(g -> g.name.equals("crosshair")).findFirst().orElseThrow();
        HudState s = new HudState().set("unit_zoom_state/unzoomed").set("weapon_armed_state/right_hand");
        assertTrue(s.allows(reticle) && s.allows(reticle.inside.getFirst()));
        s.set("weapon_armed_state/right_hand", false).set("weapon_armed_state/backpack");
        assertFalse(s.allows(reticle.inside.getFirst()), "nobody aims a gun on his back");
        s.clear().set("unit_zoom_state/zoom_lvl_1");
        assertFalse(s.allows(reticle), "nor by the crosshair in a scope");
    }

    @Test
    void theVisorBendsTheSheetButKeepsItsMiddleAndCorners() throws Exception {
        HudCanvas c = new HudCanvas();
        c.begin(file().skins.get("default"), 1920, 1080);
        assertEquals(1280.0f, c.wide, 0.01f);
        Vector2f out = new Vector2f();
        c.bend(640, 360, out);
        assertEquals(640, out.x, 0.01f);
        assertEquals(360, out.y, 0.01f);
        c.bend(0, 0, out);
        assertEquals(0, out.x, 0.01f);
        assertEquals(0, out.y, 0.01f);
        c.bend(640, 0, out);
        assertTrue(out.y > 2.0f && out.y < 12.0f, "its upper edge bows down in the middle: " + out.y);
    }

    @Test
    void numbersAreWrittenAsHaloWritesThem() {
        assertEquals("36", HudText.number(List.of("string_is_a_number"), "chud_out_a", 36.0f, false));
        assertEquals("+2", HudText.number(List.of("string_is_a_number", "kudos"), "chud_out_a", 2.0f, true));
        assertEquals("21.48m", HudText.number(List.of("string_is_a_number", "decimal_2_digits", "postfix_m_for_meters"), "", 21.48f, false));
        assertEquals("1:05", HudText.number(List.of("string_is_a_number", "format_as_time"), "", 65.0f, false));
    }

    @Test
    void theTrackerTurnsWithTheOneWhoWearsIt() {
        // Looking south, which is towards +z.
        assertArrayEquals(new float[] {0.0f, -0.5f}, HudSensor.place(0.0, 12.5, 0.0f, 25.0), 1e-4f);
        assertArrayEquals(new float[] {-0.5f, 0.0f}, HudSensor.place(12.5, 0.0, 0.0f, 25.0), 1e-4f);
        assertArrayEquals(new float[] {0.0f, -0.5f}, HudSensor.place(-12.5, 0.0, 90.0f, 25.0), 1e-4f);
        assertNull(HudSensor.place(30.0, 0.0, 0.0f, 25.0));
        assertTrue(HudSensor.moves(0.1, 0.0));
        assertFalse(HudSensor.moves(0.02, 0.02));
    }

    @Test
    void lettersStandOnTheirLine() throws Exception {
        Path sheet = HALO.resolve("fonts.hkf");
        Assumptions.assumeTrue(Files.exists(sheet), "converted pack");
        HudFont.read(Files.readAllBytes(sheet));
        HudFont f = HudFont.of("hud_number");
        assertEquals("conduit-18", f.name);
        HudFont.Glyph one = f.glyph('1');
        assertEquals(0.0f, one.y() + one.high(), 0.7f);
        assertEquals(f.width("11"), f.width("1") * 2.0f, 0.5f);
        assertTrue(f.width("Battle Rifle") > 60.0f && f.width("Battle Rifle") < 110.0f, "at 720 lines: " + f.width("Battle Rifle"));
    }
}
