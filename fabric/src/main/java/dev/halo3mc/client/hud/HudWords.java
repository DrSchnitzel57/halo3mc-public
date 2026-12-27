package dev.halo3mc.client.hud;

import java.util.ArrayList;
import java.util.List;

/** What Halo writes on the visor: news down the left, and what can be done here near the top. */
public final class HudWords {
    private static final float STAYS = 4.0f;
    private static final float FADES = 0.6f;
    private static final int MOST = 5;

    private static final class Line {
        final String text;
        final float since;

        Line(String text, float since) {
            this.text = text;
            this.since = since;
        }
    }

    private static final List<Line> NEWS = new ArrayList<>();
    private static String prompt = "";
    /** The player's own clock when somebody last had something to say; a slow picture must not make it flicker. */
    private static int prompted = -1000;
    private static float promptShown;

    private HudWords() {
    }

    static void clear() {
        NEWS.clear();
        prompt = "";
        promptShown = 0.0f;
    }

    /** Something that has just happened. */
    public static void news(String text) {
        if (!text.isEmpty()) {
            NEWS.add(new Line(text.replace('\n', ' '), HaloVisor.now()));
            if (NEWS.size() > MOST) {
                NEWS.removeFirst();
            }
        }
    }

    /** Something the player could do; it goes away unless said again every tick. */
    public static void prompt(String text) {
        if (!text.isEmpty()) {
            prompt = text;
            prompted = ticks();
        }
    }

    private static int ticks() {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        return player == null ? 0 : player.tickCount;
    }

    static void draw(HudCanvas canvas, HudFile.Skin skin, float now, float dt) {
        HudFont font = HudFont.of("full_screen_hud_message");
        if (font == null) {
            return;
        }
        int colour = 0xFF000000 | skin.colour("highlight");
        NEWS.removeIf(l -> now - l.since > STAYS + FADES || now < l.since);
        float y = HudFile.HIGH * skin.messages;
        for (int i = NEWS.size() - 1; i >= 0; i--) {
            Line l = NEWS.get(i);
            float age = now - l.since;
            float alpha = Math.clamp((STAYS + FADES - age) / FADES, 0.0f, 1.0f) * Math.min(1.0f, age / 0.1f);
            canvas.text(font, l.text, canvas.wide * skin.safeX, y, 1.0f, -1.0f, 1.0f, colour, alpha);
            y -= skin.messageHeight;
        }
        boolean on = Math.abs(ticks() - prompted) <= 2 && !HudFrontier.speaks();
        promptShown = Math.clamp(promptShown + (on ? dt : -dt) / 0.12f, 0.0f, 1.0f);
        if (promptShown > 0.0f) {
            float down = HudFile.HIGH * (skin.safeY + skin.prompts);
            for (String line : prompt.split("\n")) {
                canvas.text(font, line, canvas.wide * 0.5f, down, skin.promptScale, 0.0f, -1.0f, colour, promptShown);
                down += skin.messageHeight * skin.promptScale;
            }
        }
    }
}
