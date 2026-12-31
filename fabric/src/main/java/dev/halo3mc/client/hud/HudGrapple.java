package dev.halo3mc.client.hud;

import dev.halo3mc.client.grapple.Tether;
import org.joml.Matrix3x2f;

/** Two small marks beside the reticle: they close when the hook would reach what one looks at, and fill up again after it was used. */
final class HudGrapple {
    private static final float OUT = 40.0f, IN = 32.0f, HIGH = 15.0f, WIDE = 1.8f;
    private static final Matrix3x2f TO = new Matrix3x2f();
    private static final HudCanvas.Paint PAINT = new HudCanvas.Paint();
    private static float close;
    private static float shown;

    private HudGrapple() {
    }

    static void draw(HudCanvas canvas, HudFile.Skin skin, float dt) {
        float ready = Tether.ready();
        boolean want = ready >= 0.0f && (ready < 1.0f || Tether.reaches());
        shown = Math.clamp(shown + (want ? dt : -dt) / 0.12f, 0.0f, 1.0f);
        close = Math.clamp(close + (Tether.reaches() || Tether.out() ? dt : -dt) / 0.09f, 0.0f, 1.0f);
        if (shown <= 0.0f) {
            return;
        }
        int colour = 0xFF000000 | skin.colour("highlight");
        float x = canvas.wide * 0.5f, y = HudFile.HIGH * 0.5f, off = OUT + (IN - OUT) * close * close * (3.0f - 2.0f * close);
        for (int side = -1; side <= 1; side += 2) {
            float at = x + side * off;
            bar(canvas, at, y - HIGH * 0.5f, y + HIGH * 0.5f, colour, shown * 0.28f);
            bar(canvas, at, y + HIGH * (0.5f - Math.clamp(ready, 0.0f, 1.0f)), y + HIGH * 0.5f, colour, shown * (Tether.throwable() ? 0.95f : 0.6f));
        }
    }

    private static void bar(HudCanvas canvas, float x, float top, float foot, int colour, float alpha) {
        canvas.quad(null, false, TO.identity(), 0.0f, x - WIDE * 0.5f, top, x + WIDE * 0.5f, foot, 0.0f, 0.0f, 1.0f, 1.0f, PAINT.set(HudCanvas.Kind.SOLID, alpha, colour));
    }
}
