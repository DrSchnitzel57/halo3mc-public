package dev.halo3mc.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One kind of water. Matches the {@code HaloWater} block of {@code halo_water.glsl}. */
final class WaterMaterial {
    static final int BYTES = 16 * 16;
    static final String[] SAMPLERS = {"SlopeSheet", "ColourMap", "ShapeMap", "FoamMap", "FoamFineMap", "Surroundings", "RiseSheet"};
    private static final String[] MAPS = {"wave_slope_array", "watercolor_texture", "global_shape_texture", "foam_texture", "foam_texture_detail",
            "environment_map", "wave_displacement_array"};

    /** Something that changes with time: a number, or a place on a picture. */
    private record Motion(String what, int part, float period, HaloFunction how) {
    }

    final HaloMaterial.Slot[] slots = new HaloMaterial.Slot[SAMPLERS.length];
    private final Map<String, float[]> places = new HashMap<>();
    private final Map<String, Float> numbers = new HashMap<>();
    private final Map<String, float[]> colours = new HashMap<>();
    private final List<Motion> motions = new ArrayList<>();
    private final int[] kinds = new int[8];

    WaterMaterial(JsonObject json) {
        JsonObject opt = json.getAsJsonObject("opt");
        JsonObject maps = json.getAsJsonObject("maps");
        for (int i = 0; i < MAPS.length; i++) {
            JsonObject m = maps.has(MAPS[i]) ? maps.getAsJsonObject(MAPS[i]) : null;
            if (m != null) {
                JsonElement c = m.get("clamp");
                boolean x = c != null && (c.isJsonArray() ? c.getAsJsonArray().get(0).getAsInt() : c.getAsInt()) == 1;
                boolean y = c != null && (c.isJsonArray() ? c.getAsJsonArray().get(1).getAsInt() : c.getAsInt()) == 1;
                slots[i] = new HaloMaterial.Slot(m.get("tex").getAsString(), false, x, y);
                places.put(MAPS[i], HaloFunction.floats(m.getAsJsonArray("xf")));
            }
        }
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("vals").entrySet()) {
            if (e.getValue().isJsonArray()) {
                colours.put(e.getKey(), HaloFunction.floats(e.getValue().getAsJsonArray()));
            } else {
                numbers.put(e.getKey(), e.getValue().getAsFloat());
            }
        }
        JsonArray anim = json.getAsJsonArray("anim");
        for (int i = 0; anim != null && i < anim.size(); i++) {
            JsonObject a = anim.get(i).getAsJsonObject();
            int part = switch (a.get("on").getAsString()) {
                case "value" -> -1;
                case "sx" -> 0;
                case "sy" -> 1;
                case "tx" -> 2;
                case "ty" -> 3;
                default -> -2;
            };
            if (part > -2 && a.get("in").getAsString().isEmpty()) {
                motions.add(new Motion(a.get("p").getAsString(), part, a.get("period").getAsFloat(), HaloFunction.parse(a.getAsJsonObject("fn"))));
            }
        }
        kinds[0] = is(opt, "watercolor", "texture") ? 1 : 0;
        kinds[1] = is(opt, "bankalpha", "paint") ? 1 : is(opt, "bankalpha", "depth") ? 2 : 0;
        kinds[2] = (is(opt, "foam", "auto") || is(opt, "foam", "both") ? 1 : 0) | (is(opt, "foam", "paint") || is(opt, "foam", "both") ? 2 : 0);
        kinds[4] = is(opt, "global_shape", "paint") ? 1 : is(opt, "global_shape", "depth") ? 2 : 0;
        kinds[5] = is(opt, "reflection", "none") || slots[5] == null ? 0 : 1;
        kinds[6] = is(opt, "waveshape", "default") && slots[0] != null && slots[6] != null ? 1 : 0;
    }

    private static boolean is(JsonObject opt, String key, String value) {
        return opt.has(key) && opt.get(key).getAsString().equals(value);
    }

    private float number(String key, float or) {
        return numbers.getOrDefault(key, or);
    }

    /** @param gamma a bit for each picture that is stored for the eye */
    void write(ByteBuffer out, int gamma, double seconds) {
        for (Motion m : motions) {
            float v = m.how.value(seconds / Math.max(m.period, 0.01f), 0.0f);
            if (m.part < 0) {
                numbers.put(m.what, v);
            } else if (places.containsKey(m.what)) {
                places.get(m.what)[m.part] = v;
            }
        }
        kinds[3] = gamma;
        for (int k : kinds) {
            out.putInt(k);
        }
        for (String p : new String[] {"wave_displacement_array", "wave_slope_array", "foam_texture", "foam_texture_detail"}) {
            float[] xf = places.get(p);
            put(out, xf == null ? 1 : xf[0], xf == null ? 1 : xf[1], xf == null ? 0 : xf[2], xf == null ? 0 : xf[3]);
        }
        put(out, number("displacement_range_x", 0.14f), number("displacement_range_y", 0.14f), number("displacement_range_z", 0.14f),
                number("wave_visual_damping_distance", 8));
        put(out, number("slope_range_x", 1.39f), number("slope_range_y", 0.84f), number("detail_slope_steepness", 0.3f), number("detail_slope_scale_z", 1));
        put(out, number("wave_height", 1), number("wave_height_aux", 0), number("time_warp", 0), number("time_warp_aux", 0));
        put(out, number("choppiness_forward", 1), number("choppiness_backward", 1), number("choppiness_side", 1), number("minimal_wave_disturbance", 0));
        put(out, number("detail_slope_scale_x", 1), number("detail_slope_scale_y", 1), number("globalshape_infuence_depth", 1),
                number("bankalpha_infuence_depth", 0.3f));
        put(out, colours.get("water_color_pure"), number("watercolor_coefficient", 1));
        put(out, number("reflection_coefficient", 1), number("sunspot_cut", 0.01f), number("shadow_intensity_mark", 0.5f), number("fresnel_coefficient", 0.1f));
        put(out, number("water_murkiness", 1), number("refraction_extinct_distance", 30), number("refraction_depth_dominant_ratio", 0), 0);
        put(out, colours.get("water_diffuse"), 0);
        put(out, number("foam_height", 0.5f), number("foam_pow", 2), 0, 0);
    }

    private static void put(ByteBuffer out, float a, float b, float c, float d) {
        out.putFloat(a).putFloat(b).putFloat(c).putFloat(d);
    }

    private static void put(ByteBuffer out, float[] c, float d) {
        put(out, c == null ? 0 : c[0], c == null ? 0 : c[1], c == null ? 0 : c[2], d);
    }
}
