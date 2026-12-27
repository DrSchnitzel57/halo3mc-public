package dev.halo3mc.arena;

import java.util.Arrays;

/** Cutting flat shapes along the walls of blocks. */
final class Faces {
    private Faces() {
    }

    /** The part of a flat shape between two heights along one axis; fewer than nine numbers when none is. */
    static float[] between(float[] shape, int axis, float low, float high) {
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int i = axis; i < shape.length; i += 3) {
            lo = Math.min(lo, shape[i]);
            hi = Math.max(hi, shape[i]);
        }
        if (lo >= low && hi <= high) {
            return shape;
        }
        if (hi < low || lo > high) {
            return new float[0];
        }
        float[] out = lo < low ? side(shape, axis, low, 1.0f) : shape;
        return hi > high && out.length >= 9 ? side(out, axis, high, -1.0f) : out;
    }

    private static float[] side(float[] s, int axis, float at, float sign) {
        float[] out = new float[(s.length / 3 + 2) * 3];
        int n = 0;
        for (int i = 0; i < s.length; i += 3) {
            int j = i + 3 == s.length ? 0 : i + 3;
            float a = (s[i + axis] - at) * sign, b = (s[j + axis] - at) * sign;
            if (a >= 0) {
                n = put(out, n, s[i], s[i + 1], s[i + 2]);
            }
            if (a > 0 && b < 0 || a < 0 && b > 0) {
                float t = a / (a - b);
                n = put(out, n, s[i] + (s[j] - s[i]) * t, s[i + 1] + (s[j + 1] - s[i + 1]) * t, s[i + 2] + (s[j + 2] - s[i + 2]) * t);
                out[n - 3 + axis] = at;
            }
        }
        return Arrays.copyOf(out, n);
    }

    private static int put(float[] out, int n, float x, float y, float z) {
        out[n] = x;
        out[n + 1] = y;
        out[n + 2] = z;
        return n + 3;
    }
}
