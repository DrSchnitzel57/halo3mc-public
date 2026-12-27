package dev.halo3mc.client.hud;

import dev.halo3mc.arms.Arms.Shake.Glow;
import dev.halo3mc.client.arms.Jolts;
import dev.halo3mc.client.model.HaloTextures;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2f;

/** Where the last few hits came from, glowing on that side of the visor. */
public final class HudHits {
    private static final int MOST = 4;
    private static final Matrix3x2f STILL = new Matrix3x2f();
    private static final List<Hit> HITS = new ArrayList<>();
    private static final HudCanvas.Paint PAINT = new HudCanvas.Paint();

    private static final class Hit {
        private final Glow glow;
        /** Towards where it came from, seen from above. */
        private final double x;
        private final double z;
        private float age;

        private Hit(Glow glow, double x, double z) {
            this.glow = glow;
            this.x = x;
            this.z = z;
        }
    }

    private HudHits() {
    }

    /** @param way the way the blow went */
    public static void add(Glow glow, Vec3 way) {
        double flat = Math.hypot(way.x, way.z);
        HITS.add(flat < 1.0e-4 ? new Hit(glow, 0.0, 0.0) : new Hit(glow, -way.x / flat, -way.z / flat));
        if (HITS.size() > MOST) {
            HITS.removeFirst();
        }
    }

    static void clear() {
        HITS.clear();
    }

    static void draw(HudCanvas canvas, String comb, float cell, float yaw, float dt) {
        double turn = yaw * Mth.DEG_TO_RAD;
        for (Hit h : HITS) {
            float left = Jolts.left(h.glow.fade(), h.age, h.glow.seconds());
            h.age += dt;
            double ahead = h.x * -Math.sin(turn) + h.z * Math.cos(turn);
            double right = h.x * -Math.cos(turn) + h.z * -Math.sin(turn);
            PAINT.set(HudCanvas.Kind.HIT, 1.0f, h.glow.colour() | Math.round(Math.clamp(h.glow.inner() * left, 0.0f, 1.0f) * 255.0f) << 24);
            PAINT.scalar[0] = 0.5f + 0.5f * (float) right;
            PAINT.scalar[1] = 0.5f - 0.5f * (float) ahead;
            PAINT.scalar[2] = h.glow.size();
            PAINT.scalar[3] = cell;
            PAINT.scalar[4] = h.glow.outer() * left;
            // A little beyond the sheet, whose sides bow inwards.
            canvas.quad(HaloTextures.get(comb), true, STILL, 0.0f, -canvas.wide * 0.05f, -HudFile.HIGH * 0.05f, canvas.wide * 1.05f,
                    HudFile.HIGH * 1.05f, -0.05f, -0.05f, 1.05f, 1.05f, PAINT);
        }
        HITS.removeIf(h -> h.age >= h.glow.seconds());
    }
}
