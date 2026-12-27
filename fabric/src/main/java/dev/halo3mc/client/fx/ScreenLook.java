package dev.halo3mc.client.fx;

import org.joml.Vector3f;

/**
 * What is done to the whole picture before it is shown: Halo's screen effects, the flash of a blast, the blue of a
 * power drain, the look of a place. Where several overlap the strongest of each counts.
 */
public final class ScreenLook {
    /** Doublings of the light. */
    public float exposure;
    /** Degrees red is turned towards green, and the other way. */
    public float left, right;
    public float saturation, desaturation;
    public float contrast;
    public float darker, lighter;
    public final Vector3f filter = new Vector3f(1.0f);
    public final Vector3f floor = new Vector3f();
    private float filtered;

    /** The look of a place, as the converter writes one of Halo's screen effects. */
    public static ScreenLook of(com.google.gson.JsonObject json) {
        ScreenLook look = new ScreenLook();
        look.add(new FxTags.Screen(json), 1.0f);
        return look;
    }

    public void clear() {
        exposure = left = right = saturation = desaturation = contrast = darker = lighter = filtered = 0.0f;
        filter.set(1.0f);
        floor.zero();
    }

    /** Whether it changes nothing. */
    public boolean nothing() {
        return Math.abs(exposure) < 0.003f && left + right < 0.1f && saturation + desaturation + contrast + darker + lighter < 0.003f
                && filter.x > 0.998f && filter.y > 0.998f && filter.z > 0.998f && floor.lengthSquared() < 1.0e-6f;
    }

    void add(FxTags.Screen s, float share) {
        if (Math.abs(s.exposure * share) > Math.abs(exposure)) {
            exposure = s.exposure * share;
        }
        left = Math.max(left, s.left * share);
        right = Math.max(right, s.right * share);
        saturation = Math.max(saturation, s.saturation * share);
        desaturation = Math.max(desaturation, s.desaturation * share);
        contrast = Math.max(contrast, s.contrast * share);
        darker = Math.max(darker, s.darker * share);
        lighter = Math.max(lighter, s.lighter * share);
        if (share > filtered) {
            filtered = share;
            filter.set(1.0f).lerp(s.filter, share);
        }
        floor.max(new Vector3f(s.floor).mul(share));
    }

    /** The colours' part of it: what red, green and blue become, row by row, and what is taken away. */
    float[][] rows() {
        // Each colour towards its own brightness, or away from it.
        float keep = Math.max(0.0f, (1.0f + saturation) * (1.0f - desaturation));
        float[] light = {0.299f, 0.587f, 0.114f};
        float[][] m = new float[3][3];
        // Around the greys by an angle.
        double turn = Math.toRadians(left - right);
        float c = (float) Math.cos(turn);
        float s = (float) Math.sin(turn) * 0.57735f;
        float t = (1.0f - c) / 3.0f;
        float[][] hue = {{c + t, t - s, t + s}, {t + s, c + t, t - s}, {t - s, t + s, c + t}};
        float[] by = {filter.x, filter.y, filter.z};
        float[] off = {floor.x, floor.y, floor.z};
        float[][] out = new float[3][4];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                m[row][col] = (row == col ? keep : 0.0f) + (1.0f - keep) * light[col];
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                float v = 0.0f;
                for (int k = 0; k < 3; k++) {
                    v += hue[row][k] * m[k][col];
                }
                out[row][col] = v * by[row];
            }
            out[row][3] = -off[row];
        }
        return out;
    }

    /** What the brightness of a colour is raised to. */
    float curve() {
        return (1.0f + contrast + darker) / (1.0f + lighter);
    }
}
