package dev.halo3mc.client.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.story.Script;
import java.util.List;
import org.junit.jupiter.api.Test;

class HudFrontierTest {
    /** Every line of the story fits on the visor, and nothing of it is lost. */
    @Test
    void longLinesAreBroken() {
        for (Script.Scene s : Script.scenes().values()) {
            for (List<Script.Line> talk : s.talks()) {
                for (Script.Line l : talk) {
                    String all = Script.name(l.who()) + ": " + l.says();
                    List<String> pages = HudFrontier.pages(all);
                    assertEquals(all, String.join(" ", pages));
                    for (String page : pages) {
                        List<String> lines = HudFrontier.broken(page);
                        assertEquals(page, String.join(" ", lines));
                        assertTrue(lines.size() <= 4 && lines.stream().allMatch(x -> x.length() <= 80), lines.toString());
                    }
                    assertEquals(pages.getFirst(), HudFrontier.page(all, 0.0f));
                    assertEquals(pages.getLast(), HudFrontier.page(all, 1.0f));
                }
            }
        }
    }
}
