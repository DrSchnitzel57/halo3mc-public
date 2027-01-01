package dev.halo3mc.client.model;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.joml.Vector3f;

/**
 * Cortana wears something. Halo 3 drew lines on her skin and nothing else; here the same lines are on a suit that lies over her, smooth where cloth is smooth. Her body
 * is cut into slices, every slice gets the shortest line round it, and what was hollow between two slices is filled: that is how a suit falls. Nothing of her face,
 * her hair, her hands or her light is touched.
 */
final class Suit {
    /** Whom it was made for. */
    static final String WHOM = "objects/characters/cortana/cortana", PIECE = "body";

    /** Blocks between two slices, where they begin, and how many there are; ways round a slice. */
    private static final float STEP = 0.01f, LOW = 0.66f;
    private static final int SLICES = 86, WAYS = 96;
    /** Farther out than this are her arms: below her shoulders, and at them. */
    private static final float ARMS = 0.215f, SHOULDERS = 0.165f;

    private Suit() {
    }

    private static float smooth(float a, float b, float x) {
        float t = Math.clamp((x - a) / (b - a), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    /** @return the corners as they are with the suit on; @param all as in the files, which stays as it is; @param mesh the piece that is her body */
    static ByteBuffer over(ByteBuffer all, ByteBuffer indices, HaloModel.Mesh mesh) {
        ByteBuffer out = ByteBuffer.allocate(all.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        out.put(all.duplicate()).flip();
        int n = mesh.vertexCount();
        Vector3f[] at = new Vector3f[n], was = new Vector3f[n], up = new Vector3f[n];
        for (int i = 0; i < n; i++) {
            int o = (mesh.firstVertex() + i) * HaloModel.VERTEX_BYTES;
            was[i] = new Vector3f(out.getFloat(o), out.getFloat(o + 4), out.getFloat(o + 8));
            at[i] = new Vector3f(was[i]);
            up[i] = new Vector3f(out.getShort(o + 20), out.getShort(o + 22), out.getShort(o + 24)).normalize();
        }
        int count = Arrays.stream(mesh.parts()).mapToInt(HaloModel.Part::indexCount).sum(), k = 0;
        int[] faces = new int[count];
        for (HaloModel.Part p : mesh.parts()) {
            for (int i = 0; i < p.indexCount(); i++) {
                faces[k++] = indices.getShort((p.firstIndex() + i) * 2) & 0xFFFF;
            }
        }
        float[] middle = new float[SLICES];
        float[][] round = round(was, faces, middle);
        float[] much = new float[n];
        for (int i = 0; i < n; i++) {
            much[i] = put(at[i], up[i], round, middle);
        }
        // Which way the new faces look, shared by all corners that are in one place.
        Map<Long, Vector3f> ways = new HashMap<>();
        for (int i = 0; i < count; i += 3) {
            Vector3f a = at[faces[i]], way = new Vector3f(at[faces[i + 1]]).sub(a).cross(new Vector3f(at[faces[i + 2]]).sub(a));
            for (int j = 0; j < 3; j++) {
                ways.computeIfAbsent(place(was[faces[i + j]]), p -> new Vector3f()).add(way);
            }
        }
        for (int i = 0; i < n; i++) {
            if (much[i] <= 0.02f) {
                continue;
            }
            int o = (mesh.firstVertex() + i) * HaloModel.VERTEX_BYTES;
            out.putFloat(o, at[i].x).putFloat(o + 4, at[i].y).putFloat(o + 8, at[i].z);
            Vector3f way = ways.get(place(was[i]));
            if (way != null && way.lengthSquared() > 0.0f) {
                way = new Vector3f(way).normalize(way.dot(up[i]) < 0.0f ? -32767.0f : 32767.0f);
                out.putShort(o + 20, (short) way.x).putShort(o + 22, (short) way.y).putShort(o + 24, (short) way.z);
            }
        }
        return out;
    }

    private static long place(Vector3f p) {
        return Math.round(p.x * 10000.0) * 1_000_003L * 1_000_003L + Math.round(p.y * 10000.0) * 1_000_003L + Math.round(p.z * 10000.0);
    }

    /** How far it is from the middle of every slice to the suit, every way. Ways go round from +z over +x. */
    private static float[][] round(Vector3f[] at, int[] faces, float[] middle) {
        float[][] far = new float[SLICES][WAYS];
        float[] sin = new float[WAYS], cos = new float[WAYS];
        for (int w = 0; w < WAYS; w++) {
            sin[w] = (float) Math.sin(2.0 * Math.PI * w / WAYS);
            cos[w] = (float) Math.cos(2.0 * Math.PI * w / WAYS);
        }
        float[] own = new float[SLICES];
        for (int s = 0; s < SLICES; s++) {
            float y = LOW + s * STEP, most = y > 1.2f ? SHOULDERS : ARMS, back = -9.0f, front = 9.0f;
            Arrays.fill(far[s], -9.0f);
            for (int i = 0; i < faces.length; i++) {
                Vector3f a = at[faces[i]], b = at[faces[i % 3 == 2 ? i - 2 : i + 1]];
                float ya = a.y - y, yb = b.y - y;
                if (ya * yb >= 0.0f) {
                    continue;
                }
                float u = ya / (ya - yb), x = a.x + (b.x - a.x) * u, z = a.z + (b.z - a.z) * u;
                if (Math.abs(x) >= most) {
                    continue;
                }
                back = Math.max(back, z);
                front = Math.min(front, z);
                for (int w = 0; w < WAYS; w++) {
                    far[s][w] = Math.max(far[s][w], x * sin[w] + z * cos[w]);
                }
            }
            own[s] = (back + front) / 2.0f;
        }
        // All of it about a middle that goes up evenly.
        float[] even = along(own, 5.0f, false);
        for (int s = 0; s < SLICES; s++) {
            middle[s] = even[s];
            for (int w = 0; w < WAYS; w++) {
                far[s][w] -= even[s] * cos[w];
            }
        }
        // Hollows that are no higher than a hand are filled.
        float[][] filled = most(most(far, 5, 1.0f), 5, -1.0f);
        filled = both(filled, 2.4f, 2.0f);
        float[][] plain = both(filled, 4.5f, 6.0f);
        for (int s = 0; s < SLICES; s++) {
            float y = LOW + s * STEP, high = smooth(1.06f, 1.14f, y) * (1.0f - smooth(1.36f, 1.46f, y));
            for (int w = 0; w < WAYS; w++) {
                float chest = high * smooth(0.1f, 0.6f, -cos[w]);
                filled[s][w] += (plain[s][w] * 0.985f - filled[s][w]) * chest;
            }
        }
        // From the lines that touch it all round to how far off it is.
        float[][] out = new float[SLICES][WAYS];
        for (int s = 0; s < SLICES; s++) {
            for (int w = 0; w < WAYS; w++) {
                float near = 9.0f;
                for (int v = 0; v < WAYS; v++) {
                    float c = cos[Math.floorMod(v - w, WAYS)];
                    near = c > 0.15f ? Math.min(near, filled[s][v] / c) : near;
                }
                out[s][w] = near;
            }
        }
        return out;
    }

    /** The largest (or with {@code sign} below 0 the smallest) of the slices so many above and below. */
    private static float[][] most(float[][] in, int reach, float sign) {
        float[][] out = new float[SLICES][WAYS];
        for (int s = 0; s < SLICES; s++) {
            for (int w = 0; w < WAYS; w++) {
                float v = -9.0f;
                for (int o = -reach; o <= reach; o++) {
                    v = Math.max(v, in[Math.clamp(s + o, 0, SLICES - 1)][w] * sign);
                }
                out[s][w] = v * sign;
            }
        }
        return out;
    }

    private static float[][] both(float[][] in, float high, float wide) {
        float[][] out = new float[SLICES][WAYS];
        float[] up = new float[SLICES];
        for (int w = 0; w < WAYS; w++) {
            for (int s = 0; s < SLICES; s++) {
                up[s] = in[s][w];
            }
            float[] soft = along(up, high, false);
            for (int s = 0; s < SLICES; s++) {
                out[s][w] = soft[s];
            }
        }
        for (int s = 0; s < SLICES; s++) {
            out[s] = along(out[s], wide, true);
        }
        return out;
    }

    /** Evens out a row. @param soft over how many of it, @param ring whether its end is next to its beginning */
    private static float[] along(float[] in, float soft, boolean ring) {
        int reach = (int) Math.ceil(soft * 3.0f);
        float[] out = new float[in.length];
        for (int i = 0; i < in.length; i++) {
            float sum = 0.0f, all = 0.0f;
            for (int o = -reach; o <= reach; o++) {
                float w = (float) Math.exp(-0.5 * o * o / (soft * soft));
                sum += w * in[ring ? Math.floorMod(i + o, in.length) : Math.clamp(i + o, 0, in.length - 1)];
                all += w;
            }
            out[i] = sum / all;
        }
        return out;
    }

    /** Puts one corner onto the suit. @return how much of it is on it */
    private static float put(Vector3f at, Vector3f up, float[][] round, float[] middle) {
        float k = (at.y - LOW) / STEP, out = Math.abs(at.x);
        if (k < 1.0f || k > SLICES - 3 || out >= ARMS) {
            return 0.0f;
        }
        int s = (int) k;
        float f = k - s, z = at.z - middle[s] - (middle[s + 1] - middle[s]) * f, far = (float) Math.hypot(at.x, z);
        if (far < 1.0e-4f) {
            return 0.0f;
        }
        float dx = at.x / far, dz = z / far, way = (float) (Math.atan2(dx, dz) / (2.0 * Math.PI) * WAYS);
        int w = (int) Math.floor(way);
        float g = way - w;
        int a = Math.floorMod(w, WAYS), b = Math.floorMod(w + 1, WAYS);
        float want = (round[s][a] * (1.0f - g) + round[s][b] * g) * (1.0f - f) + (round[s + 1][a] * (1.0f - g) + round[s + 1][b] * g) * f;
        // Not what looks inwards, such as the insides of her legs, and softly into her neck, her arms and her legs.
        float much = smooth(0.71f, 0.80f, at.y) * (1.0f - smooth(1.38f, 1.46f, at.y)) * (1.0f - smooth(0.125f, SHOULDERS, out) * smooth(1.17f, 1.25f, at.y))
                * smooth(0.0f, 0.45f, up.x * dx + up.z * dz);
        at.add(dx * (want - far) * much, 0.0f, dz * (want - far) * much);
        return much;
    }
}
