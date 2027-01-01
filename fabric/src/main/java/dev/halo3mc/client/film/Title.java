package dev.halo3mc.client.film;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.halo3mc.client.hud.HudCanvas;
import dev.halo3mc.client.hud.HudFont;
import dev.halo3mc.client.menu.Board;
import org.joml.Matrix3x2f;

/** Words in the middle of a black picture between two scenes, in Halo's own letters. @param seen how much of them, 0 to 1 */
public record Title(String words, float seen) {
    private static final HudCanvas CANVAS = new HudCanvas();
    private static final String LETTERS = "large_body_text";

    /** Whether Halo's letters are there; otherwise whoever shows the film writes them himself. */
    public static boolean drawn() {
        return HudFont.of(LETTERS) != null;
    }

    public static void paint(RenderTarget target) {
        Title now = Film.now() == null ? null : Film.now().title();
        if (now == null || !drawn()) {
            return;
        }
        // A flat picture is 720 high, whatever the window is.
        float high = 720.0f, wide = high * target.width / Math.max(1, target.height);
        CANVAS.beginFlat(target.width, target.height);
        CANVAS.quad(null, false, new Matrix3x2f(), 0.0f, 0.0f, 0.0f, wide, high, 0.0f, 0.0f, 1.0f, 1.0f,
                new HudCanvas.Paint().set(HudCanvas.Kind.SOLID, 1.0f, 0xFF000000));
        HudFont letters = HudFont.of(LETTERS);
        CANVAS.text(letters, now.words, new Matrix3x2f().translate(wide * 0.5f, high * 0.5f).scale(1.6f).translate(0.0f, -14.0f), 0.0f, -1.0f,
                new HudCanvas.Paint().set(HudCanvas.Kind.LETTERS, now.seen, Board.colour("ice") | 0xFF000000));
        CANVAS.endFlat(target);
    }
}
