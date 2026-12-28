package dev.halo3mc.story;

import org.junit.jupiter.api.Test;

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
}
