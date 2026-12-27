package dev.halo3mc.client.map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** The light of one of Halo's maps for whoever moves about in it, every two blocks: what Bungie baked on the surfaces around. */
final class MapLight {
    private static final int TERMS = 16;
    private final int lowX, lowY, lowZ;
    private final int nx, ny, nz;
    private final float step;
    private final short[] terms;
    /** What lies in the light high over it all, as skies and what is far off do. */
    final float open;

    private MapLight(byte[] file) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        int length = in.getInt(4);
        JsonObject head = JsonParser.parseString(new String(file, 8, length, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray low = head.getAsJsonArray("low"), size = head.getAsJsonArray("size");
        lowX = low.get(0).getAsInt();
        lowY = low.get(1).getAsInt();
        lowZ = low.get(2).getAsInt();
        nx = size.get(0).getAsInt();
        ny = size.get(1).getAsInt();
        nz = size.get(2).getAsInt();
        step = head.get("step").getAsFloat();
        byte[] raw = dev.halo3mc.client.model.Packed.bytes(new java.io.ByteArrayInputStream(file, 8 + length, file.length - 8 - length), nx * ny * nz, TERMS * 2);
        terms = new short[nx * ny * nz * TERMS];
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(terms);
        float[] over = new float[nx * nz];
        for (int i = 0, from = (ny - 1) * 19 / 20 * nx * nz; i < over.length; i++) {
            over[i] = upwards((from + i) * TERMS);
        }
        java.util.Arrays.sort(over);
        open = over[over.length / 2];
    }

    /** How brightly a white floor would be lit at a spot. */
    private float upwards(int at) {
        // What comes from above, with the brightest light by itself, as halo_probe.glsl has it.
        float[] t = new float[TERMS];
        for (int k = 0; k < TERMS; k++) {
            t[k] = Float.float16ToFloat(terms[at + k]);
        }
        float[] share = {0.212656f, 0.715158f, 0.0721856f};
        float x = 0, y = 0, z = 0;
        for (int c = 0; c < 3; c++) {
            x += t[4 + c * 4] * share[c];
            y += t[5 + c * 4] * share[c];
            z += t[6 + c * 4] * share[c];
        }
        float up = y / Math.max((float) Math.sqrt(x * x + y * y + z * z), 1.0e-5f), all = 0;
        for (int c = 0; c < 3; c++) {
            float bright = Math.max(t[3 + c * 4], 0.0f);
            all += share[c] * (Math.max((0.886227f * (t[c] - 0.2820948f * bright) + 1.023328f * (t[5 + c * 4] - 0.4886025f * up * bright)) / (float) Math.PI, 0.0f)
                    + bright * 0.281f * Math.max(up, 0.0f));
        }
        return all;
    }

    /** Null when there is none. */
    static MapLight read(String map) {
        try {
            byte[] file = HaloFiles.read("maps/" + map + ".light");
            return file == null ? null : new MapLight(file);
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: the light of {} cannot be read", map, e);
            return null;
        }
    }

    /** The light at a place, evenly mixed from the eight spots around it. */
    void at(double x, double y, double z, float[] into) {
        double px = Math.clamp((x - lowX) / step - 0.5, 0.0, nx - 1.0), py = Math.clamp((y - lowY) / step - 0.5, 0.0, ny - 1.0);
        double pz = Math.clamp((z - lowZ) / step - 0.5, 0.0, nz - 1.0);
        int ix = Math.min((int) px, nx - 2), iy = Math.min((int) py, ny - 2), iz = Math.min((int) pz, nz - 2);
        float fx = (float) (px - ix), fy = (float) (py - iy), fz = (float) (pz - iz);
        java.util.Arrays.fill(into, 0.0f);
        for (int i = 0; i < 8; i++) {
            float w = ((i & 1) == 0 ? 1 - fx : fx) * ((i & 2) == 0 ? 1 - fy : fy) * ((i & 4) == 0 ? 1 - fz : fz);
            if (w <= 0) {
                continue;
            }
            int at = (((iy + (i >> 1 & 1)) * nz + iz + (i >> 2)) * nx + ix + (i & 1)) * TERMS;
            for (int k = 0; k < TERMS; k++) {
                into[k] += Float.float16ToFloat(terms[at + k]) * w;
            }
        }
    }

    /** How bright it is around a place, as a wall of middling grey would show it. */
    float bright(double x, double y, double z, float[] scratch) {
        at(x, y, z, scratch);
        return 0.2f * 0.886227f / (float) Math.PI * (scratch[0] * 0.212656f + scratch[1] * 0.715158f + scratch[2] * 0.0721856f);
    }
}
