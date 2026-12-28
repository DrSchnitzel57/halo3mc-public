package dev.halo3mc.client.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.ByteBuffer;

/** Ground made of up to four kinds of soil laid over each other. Matches the {@code HaloGround} block of {@code halo_ground.fsh}. */
final class GroundMaterial {
    static final int BYTES = 16 * (2 + 16 + 12);
    /** The picture that says what lies where, then colour, detail, bumps and fine bumps of the kinds. */
    static final String[] SAMPLERS = {"BlendMap", "Base0", "Detail0", "Bump0", "Fine0", "Base1", "Detail1", "Bump1", "Fine1", "Base2", "Detail2", "Bump2", "Fine2"};
    private static final String[] MAPS = {"base_map_m_", "detail_map_m_", "bump_map_m_", "detail_bump_m_"};

    final HaloMaterial.Slot[] slots = new HaloMaterial.Slot[SAMPLERS.length];
    private final float[] block = new float[BYTES / 4];
    private final int used;
    private final int shines;
    private final boolean four;

    GroundMaterial(JsonObject json) {
        JsonObject opt = json.getAsJsonObject("opt");
        JsonObject vals = json.getAsJsonObject("vals");
        JsonObject maps = json.getAsJsonObject("maps");
        int in = 0;
        int bright = 0;
        for (int i = 0; i < 4; i++) {
            String kind = opt.has("material_" + i) ? opt.get("material_" + i).getAsString() : "off";
            in |= kind.equals("off") ? 0 : 1 << i;
            bright |= kind.startsWith("diffuse_plus_specular") ? 1 << i : 0;
        }
        used = in;
        shines = bright;
        four = in == 15 || (in & 8) != 0;
        slots[0] = slot(maps, "blend_map", 4, false);
        for (int i = 0; i < 4; i++) {
            for (int m = 0; m < 4; m++) {
                int at = 8 + (i * 4 + m) * 4;
                HaloMaterial.Slot s = slot(maps, MAPS[m] + i, at, m >= 2);
                if (i < 3 && !(four && m == 3)) {
                    slots[1 + i * 4 + m] = s;
                } else if (i == 3 && m < 3) {
                    slots[4 + m * 4] = s;    // the fourth kind sits where the fine bumps are not
                }
            }
            int shine = 8 + 64 + i * 4;
            block[shine] = (bright & 1 << i) != 0 ? number(vals, "diffuse_coefficient_m_" + i, 1.0f) : 1.0f;
            block[shine + 1] = number(vals, "specular_coefficient_m_" + i, 0.0f);
            block[shine + 2] = number(vals, "specular_power_m_" + i, 10.0f);
            block[shine + 3] = number(vals, "fresnel_curve_steepness_m_" + i, 5.0f);
            int share = shine + 16;
            block[share] = number(vals, "area_specular_contribution_m_" + i, 0.0f);
            block[share + 1] = number(vals, "analytical_specular_contribution_m_" + i, 0.0f);
            block[share + 2] = number(vals, "environment_specular_contribution_m_" + i, 0.0f);
            block[share + 3] = number(vals, "albedo_specular_tint_blend_m_" + i, 0.0f);
            int tint = shine + 32;
            block[tint] = block[tint + 1] = block[tint + 2] = 1.0f;
            if (vals.has("specular_tint_m_" + i)) {
                float[] c = HaloFunction.floats(vals.getAsJsonArray("specular_tint_m_" + i));
                System.arraycopy(c, 0, block, tint, 3);
            }
            block[tint + 3] = number(vals, "global_albedo_tint", 1.0f);
        }
    }

    private static float number(JsonObject vals, String key, float or) {
        JsonElement e = vals.get(key);
        return e == null || !e.isJsonPrimitive() ? or : e.getAsFloat();
    }

    private HaloMaterial.Slot slot(JsonObject maps, String key, int at, boolean normal) {
        block[at] = block[at + 1] = 1.0f;
        if (!maps.has(key)) {
            return null;
        }
        JsonObject m = maps.getAsJsonObject(key);
        float[] place = HaloFunction.floats(m.getAsJsonArray("xf"));
        System.arraycopy(place, 0, block, at, 4);
        boolean x = false;
        boolean y = false;
        JsonElement clamp = m.get("clamp");
        if (clamp != null && clamp.isJsonArray()) {
            x = clamp.getAsJsonArray().get(0).getAsInt() == 1;
            y = clamp.getAsJsonArray().get(1).getAsInt() == 1;
        } else if (clamp != null) {
            x = y = clamp.getAsInt() == 1;
        }
        return new HaloMaterial.Slot(m.get("tex").getAsString(), normal, x, y);
    }

    int like(int slot) {
        if (four && (slot == 4 || slot == 8)) {
            return slot == 4 ? HaloMaterial.BASE : HaloMaterial.DETAIL;
        }
        return slot == 0 ? HaloMaterial.BASE : switch ((slot - 1) % 4) {
            case 0 -> HaloMaterial.BASE;
            case 1 -> HaloMaterial.DETAIL;
            default -> HaloMaterial.BUMP;
        };
    }

    /** @param gamma a bit for each picture that is stored for the eye */
    void write(ByteBuffer out, int gamma) {
        int start = out.position();
        for (float v : block) {
            out.putFloat(v);
        }
        out.putInt(start, used).putInt(start + 4, shines).putInt(start + 8, gamma).putInt(start + 12, four ? 1 : 0);
    }
}
