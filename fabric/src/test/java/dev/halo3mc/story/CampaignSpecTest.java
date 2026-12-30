package dev.halo3mc.story;

import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Validates campaign.json and cutscenes.json cross-references against story.json. */
class CampaignSpecTest {
    @Test
    void everyCampaignMilestoneHasValidCutsceneAndStorySlug() {
        var milestones = Campaign.milestones();
        assertFalse(milestones.isEmpty(), "campaign.json must define milestones");
        for (Campaign.Milestone m : milestones) {
            if (!m.cutscene().isEmpty()) {
                CutsceneSpec.Definition def = CutsceneSpec.get(m.cutscene());
                assertNotNull(def, "missing cutscene " + m.cutscene() + " for milestone " + m.id());
                assertFalse(def.shots().isEmpty(), "cutscene " + def.id() + " has no shots");
                assertTrue(def.duration() > 0.0, "cutscene " + def.id() + " duration must be positive");
                if (!def.scene().isEmpty()) {
                    assertNotNull(Script.scene(def.scene()), "cutscene " + def.id() + " references unknown story scene " + def.scene());
                }
            }
            if (!m.scene().isEmpty()) {
                assertNotNull(Script.scene(m.scene()), "milestone " + m.id() + " references unknown story scene " + m.scene());
            }
        }
    }

    @Test
    void everyCutsceneInSpecReferencesValidStoryScene() {
        var all = CutsceneSpec.all();
        assertFalse(all.isEmpty(), "cutscenes.json must define cutscenes");
        for (CutsceneSpec.Definition def : all.values()) {
            assertFalse(def.shots().isEmpty(), "cutscene " + def.id() + " must have at least one shot");
            if (!def.scene().isEmpty()) {
                assertNotNull(Script.scene(def.scene()), "cutscene " + def.id() + " references unknown story scene " + def.scene());
            }
        }
    }

    @Test
    void mainPermutationSupportsTheDeck() {
        var panel = new dev.halo3mc.physics.hull.HullSpec.Part("root", "deck", "frigate", "main",
                "steel", dev.halo3mc.physics.hull.HullSpec.Zone.SOLID, new float[0], 0, null, null);
        var spec = new dev.halo3mc.physics.hull.HullSpec("test", 0, List.of(panel));
        assertEquals(List.of(panel), spec.standing(false));
    }

    @Test
    void theEndingIsToldOneWayOnly() {
        // The fourth talk of the scene is for whoever settles it with a gun instead.
        assertEquals(List.of(0, 1, 2), CutsceneSpec.get("control_room_end").said());
        for (CutsceneSpec.Definition def : CutsceneSpec.all().values()) {
            for (int talk : def.said()) {
                assertTrue(talk >= 0 && talk < Script.scene(def.scene()).talks().size(), def.id() + " has no talk " + talk);
            }
        }
    }

    @Test
    void openingLandsThenPlaysTheInteriorExactlyOnce() {
        var first = CutsceneSpec.get("dawn_orbit");
        assertEquals(List.of("dawn_orbit", "dawn_interior"),
                first.sequence().stream().map(CutsceneSpec.Definition::id).toList());
        assertTrue(first.offset(0).y > first.offset(7).y);
        assertTrue(first.offset(7).y > first.offset(12).y);
        assertEquals(Vec3.ZERO, first.offset(first.duration()));
        assertEquals(first.shots().getLast(), first.shot(7));
    }

    @Test
    void timelinesCoverEveryFrameAndRejectGapsAndLoops() {
        for (var scene : CutsceneSpec.all().values()) {
            for (int i = 0; i <= 200; i++) {
                double t = scene.duration() * i / 200;
                var shot = scene.shot(t);
                assertTrue(shot.start() <= t && t <= shot.end());
                assertTrue(Double.isFinite(shot.blend(t)));
            }
        }
        var shot = new CutsceneSpec.Shot(0, 1, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, 1);
        var loop = new CutsceneSpec.Definition("a", "", "", 1, 0, 0, List.of(shot), List.of(), "a");
        var gap = new CutsceneSpec.Definition("a", "", "", 2, 0, 0, List.of(shot), List.of(), "");
        assertThrows(IllegalArgumentException.class, () -> CutsceneSpec.validate(Map.of("a", loop)));
        assertThrows(IllegalArgumentException.class, () -> CutsceneSpec.validate(Map.of("a", gap)));
    }
}
