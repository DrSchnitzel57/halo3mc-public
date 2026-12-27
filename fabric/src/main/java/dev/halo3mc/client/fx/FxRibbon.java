package dev.halo3mc.client.fx;

import org.joml.Vector3f;

/** Turns a row of points into the ribbon, cross or tube Halo draws through them. */
final class FxRibbon {
    static final FxRibbon INSTANCE = new FxRibbon();
    private static final int STRIDE = 14;

    private float[] p = new float[64 * STRIDE];
    private int count;
    private int shape;
    private int sides;
    private float tileU;
    private float tileV;
    private float shiftU;
    private float shiftV;
    private float edgeRange;
    private float edgeCutoff;

    private final Vector3f way = new Vector3f();
    private final Vector3f b0 = new Vector3f();
    private final Vector3f b1 = new Vector3f();
    private final Vector3f w0 = new Vector3f();
    private final Vector3f w1 = new Vector3f();
    private final Vector3f t = new Vector3f();
    private float[] ring = new float[64 * 16];

    void begin(int shape, int sides, float tileU, float tileV, float shiftU, float shiftV, float edgeRange, float edgeCutoff) {
        this.shape = shape;
        this.sides = sides;
        this.tileU = tileU;
        this.tileV = tileV;
        this.shiftU = shiftU;
        this.shiftV = shiftV;
        this.edgeRange = edgeRange;
        this.edgeCutoff = edgeCutoff;
        count = 0;
    }

    /** @param turn how far it is twisted, in turns; {@code offX}, {@code offY} how far it is moved sideways */
    void point(float x, float y, float z, float size, float turn, float offX, float offY, float length, float r, float g, float b,
               float alpha, float black, float palette) {
        if ((count + 1) * STRIDE > p.length) {
            p = java.util.Arrays.copyOf(p, p.length * 2);
        }
        int at = count++ * STRIDE;
        p[at] = x;
        p[at + 1] = y;
        p[at + 2] = z;
        p[at + 3] = size;
        p[at + 4] = turn;
        p[at + 5] = offX;
        p[at + 6] = offY;
        p[at + 7] = length;
        p[at + 8] = r;
        p[at + 9] = g;
        p[at + 10] = b;
        p[at + 11] = alpha;
        p[at + 12] = Math.clamp(black, 0.0f, 0.9999f);
        p[at + 13] = Math.clamp(palette, 0.0f, 0.9999f);
    }

    /** Across the way it runs: the first one level, the second upright. */
    private void upright(Vector3f d, Vector3f x, Vector3f y) {
        // Halo's up is our y.
        x.set(d).cross(0.0f, 1.0f, 0.0f);
        if (x.lengthSquared() < 1e-9f) {
            x.set(-1.0f, 0.0f, 0.0f);
            y.set(0.0f, 0.0f, -1.0f);
        } else {
            x.normalize();
            x.cross(d, y).normalize();
        }
    }

    void end(FxFrame frame, FxTags.Material material, boolean hand, FxSpot place) {
        int strips = shape == 0 ? 1 : shape == 1 ? 2 : sides;
        int each = strips * 2;
        if (ring.length < count * each * 3) {
            ring = new float[count * each * 3 * 2];
        }
        float nearest = Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            int at = i * STRIDE;
            int to = i < count - 1 ? at + STRIDE : at - STRIDE;
            float sign = i < count - 1 ? 1.0f : -1.0f;
            way.set((p[to] - p[at]) * sign, (p[to + 1] - p[at + 1]) * sign, (p[to + 2] - p[at + 2]) * sign);
            if (way.lengthSquared() < 1e-12f) {
                place.turn.getColumn(2, way).negate();
            }
            way.normalize();
            upright(way, w0, w1);
            if (shape == 0) {
                b0.set(p[at], p[at + 1], p[at + 2]).cross(way);
                if (b0.lengthSquared() < 1e-9f) {
                    b0.set(w0);
                }
                b0.normalize();
                b0.cross(way, b1).normalize();
            } else {
                b0.set(w0);
                b1.set(w1);
            }
            float turn = p[at + 4] * (float) (Math.PI * 2.0);
            float s = (float) Math.sin(turn);
            float c = (float) Math.cos(turn);
            if (edgeRange > 0.0f || edgeCutoff > 0.0f) {
                b0.cross(b1, t).normalize();
                float angle = (float) Math.acos(Math.min(1.0f, Math.abs(t.dot(frame.forward))));
                p[at + 11] *= Math.clamp((angle - edgeCutoff) / Math.max(edgeRange, 1e-3f), 0.0f, 1.0f);
            }
            float x = p[at] + w0.x * p[at + 5] + w1.x * p[at + 6];
            float y = p[at + 1] + w0.y * p[at + 5] + w1.y * p[at + 6];
            float z = p[at + 2] + w0.z * p[at + 5] + w1.z * p[at + 6];
            nearest = Math.min(nearest, x * frame.forward.x + y * frame.forward.y + z * frame.forward.z);
            for (int k = 0; k < each; k++) {
                float ox;
                float oy;
                if (shape == 0 || k < 2 && shape == 1) {
                    ox = k % 2 == 0 ? -0.5f : 0.5f;
                    oy = 0.0f;
                } else if (shape == 1) {
                    ox = 0.0f;
                    oy = k % 2 == 0 ? -0.5f : 0.5f;
                } else {
                    double around = Math.PI * 2.0 * (k / 2 + k % 2) / sides;
                    ox = 0.5f * (float) Math.cos(around);
                    oy = -0.5f * (float) Math.sin(around);
                }
                float qx = (ox * c - oy * s) * p[at + 3];
                float qy = (ox * s + oy * c) * p[at + 3];
                int o = (i * each + k) * 3;
                ring[o] = x + b0.x * qx + b1.x * qy;
                ring[o + 1] = y + b0.y * qx + b1.y * qy;
                ring[o + 2] = z + b0.z * qx + b1.z * qy;
            }
        }
        int first = frame.corners();
        for (int strip = 0; strip < strips; strip++) {
            for (int i = 0; i < count - 1; i++) {
                corner(frame, i, strip, 0, each, place);
                corner(frame, i, strip, 1, each, place);
                corner(frame, i + 1, strip, 1, each, place);
                corner(frame, i + 1, strip, 0, each, place);
            }
        }
        FxFrame.Batch batch = frame.add(material, nearest, hand);
        batch.first = first;
        batch.count = frame.corners() - first;
    }

    private void corner(FxFrame frame, int i, int strip, int side, int each, FxSpot place) {
        int at = i * STRIDE;
        int o = (i * each + strip * 2 + side) * 3;
        float across = shape == 2 ? (strip + side) / (float) sides - 0.5f : side - 0.5f;
        frame.corner(ring[o], ring[o + 1], ring[o + 2], p[at + 7] * tileU + shiftU, across * tileV + 0.5f + shiftV,
                p[at + 8], p[at + 9], p[at + 10], p[at + 11], p[at + 12], p[at + 13], 0.0f, 1.0f, 0.0f,
                place.blockLight, place.skyLight);
    }
}
