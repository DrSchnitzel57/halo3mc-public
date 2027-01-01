package dev.halo3mc.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One Bungie shader, compiled into the numbers and textures {@code halo_model.fsh} reads.
 *
 * <p>The block below is copied for every draw; anything that moves (glow, scrolling, ammo digits, rank
 * tints) is written over the copy. Offsets are in floats and match {@code halo_material.glsl}.
 *
 * <p>Colours in Bungie's shaders and paint are amounts of light, not screen colours: the numbers in the
 * finished campaign maps are the artists' own, passed to the graphics card unchanged. Only textures
 * are stored for the eye, and each says so itself.
 */
public final class HaloMaterial {
    /** vec4s in the block, the first being the integers of {@link #write}. */
    static final int VECTORS = 36;
    public static final int BLOCK_BYTES = VECTORS * 16;

    // Texture slots, in sampler order. Minecraft hands out twelve texture units and two are taken (bones
    // and lightmap), so maps no Bungie shader uses together share a slot.
    static final int BASE = 0;
    static final int DETAIL = 1;
    static final int DETAIL2 = 2;
    static final int MASK = 3;
    static final int BUMP = 4;
    static final int BUMP_DETAIL = 5;
    static final int ILLUM = 6;
    static final int ILLUM_A = 7;
    static final int ILLUM_B = 8;
    static final int ALPHA = DETAIL2;
    static final int SPECULAR = ILLUM_A;
    static final int OCCLUSION = 9;
    static final int SLOTS = 10;

    private static final int XFORM = 4;              // 12 vec4: scale and offset per slot
    private static final int ALBEDO = 52;            // rgb a
    private static final int ALBEDO2 = 56;
    private static final int ALBEDO3 = 60;
    private static final int DIFFUSE = 64;           // diffuse, area specular, analytic specular, environment
    private static final int SPEC_TINT = 68;         // rgb, specular coefficient
    private static final int FRESNEL = 72;           // rgb, roughness
    private static final int ENV_TINT = 76;          // rgb, albedo blend
    private static final int NORMAL_LOBE = 80;       // rgb, power
    private static final int GLANCING_LOBE = 84;     // rgb, power
    private static final int CURVES = 88;            // fresnel steepness, tint blend, bump detail, env roughness
    private static final int ILLUM_COLOUR = 92;      // rgb, intensity
    private static final int CHANNEL_A = 96;         // medium / channel a / meter off
    private static final int CHANNEL_B = 100;        // wide / channel b / meter on
    private static final int CHANNEL_C = 104;        // sharp / channel c
    private static final int THIN = 108;             // medium, wide, sharp thinness; meter value
    private static final int RIM = 112;              // rim tint, coefficient
    private static final int RIM_SHAPE = 116;        // power, start, transition, ambient coefficient
    private static final int AMBIENT = 120;          // ambient tint, subsurface coefficient
    private static final int SUBSURFACE = 124;       // subsurface tint, propagation bias
    private static final int FINAL = 128;            // final tint, height scale
    private static final int DIFFUSE_TINT = 132;     // diffuse tint, change colour blend of the glow
    private static final int EDGE = 136;             // edge fade tint, power
    private static final int CENTRE = 140;           // centre fade tint, fresnel bias

    // Flags.
    static final int FLAG_SPEC_FROM_DIFFUSE = 1;
    static final int FLAG_SPEC_FROM_TEXTURE = 2;
    static final int FLAG_MATERIAL_TEXTURE = 4;
    static final int FLAG_ENV = 8;
    static final int FLAG_BUMP = 16;
    static final int FLAG_BUMP_DETAIL = 32;
    static final int FLAG_ALPHA_TEST = 64;
    static final int FLAG_PARALLAX = 128;
    static final int FLAG_EDGE_FADE = 256;
    static final int FLAG_ADDITIVE = 512;
    static final int FLAG_BLEND = 1024;
    static final int FLAG_MULTIPLY = 2048;
    static final int FLAG_PREMULTIPLIED = 8192;
    /** The more its picture covers, the more shows through. */
    static final int FLAG_INVERSE = 16384;

    public enum Blend { OPAQUE, CLEAR, ADD, MULTIPLY }

    /** A texture and what it decodes as. */
    record Slot(String path, boolean normal, boolean clampX, boolean clampY) { }

    /** One moving value: where it lands in the block and what drives it. */
    private record Motion(int at, int kind, String input, String range, float period, HaloFunction function) { }

    private static final int WRITE = 0;
    private static final int WRITE_COLOUR = 1;
    private static final int WRITE_FRAME = 2;
    private static final int WRITE_SCALE = 3;

    private static final List<String> ALBEDOS = List.of("default", "detail_blend", "constant_color",
            "two_change_color", "four_change_color", "three_detail_blend", "two_detail_overlay", "two_detail",
            "color_mask", "two_detail_black_point", "change_color", "ground", "hologram", "suit");
    private static final List<String> ILLUMS = List.of("off", "simple", "3_channel_self_illum", "plasma",
            "from_diffuse", "illum_detail", "meter", "self_illum_times_diffuse", "simple_with_alpha_mask",
            "illum_change_color", "scope_blur", "multilayer_additive");

    public final String name;
    public final String shader;
    /** Bungie's surface type, for impacts and footsteps. */
    public final String surface;
    public final Blend blend;
    final Slot[] slots = new Slot[SLOTS];
    private final float[] block = new float[VECTORS * 4];
    private final int flags;
    private final int kinds;
    private final List<Motion> motions = new ArrayList<>();
    /** Whether anything in it depends on the object it is on rather than on the clock alone. */
    public final boolean personal;
    private final boolean paintsGlow;
    private final boolean ground;
    /** Cortana's own skin: seen through, with the lines of a screen across it and writing that runs deep inside of her. */
    public final boolean hologram;

    /** @param json as in the files */
    public HaloMaterial(JsonObject json) {
        shader = json.get("shader").getAsString();
        name = shader.substring(shader.lastIndexOf('/') + 1);
        surface = json.has("surface") ? json.get("surface").getAsString() : "";
        JsonObject opt = json.getAsJsonObject("opt");
        JsonObject vals = json.getAsJsonObject("vals");
        JsonObject maps = json.getAsJsonObject("maps");
        String albedo = option(opt, "albedo");
        String model = option(opt, "material_model");
        String illum = option(opt, "self_illumination");
        String bump = option(opt, "bump_mapping");
        String blending = option(opt, "blend_mode");
        boolean halogram = json.get("group").getAsString().equals("rmhg");
        // Bungie's ground shader: up to three kinds of stone or soil laid over each other by a painted picture.
        ground = json.get("group").getAsString().equals("rmtr");
        hologram = json.get("group").getAsString().equals("rmct");

        int f = 0;
        int kindAlbedo = Math.max(0, ALBEDOS.indexOf(ground ? "ground" : hologram ? json.has("suit") ? "suit" : "hologram" : albedo));
        slot(maps, "base_map", BASE, false);
        slot(maps, "detail_map", DETAIL, false);
        slot(maps, "detail_map2", DETAIL2, false);
        slot(maps, switch (albedo) {
            case "color_mask" -> "color_mask_map";
            case "three_detail_blend" -> "detail_map3";
            case "two_detail_overlay" -> "detail_map_overlay";
            default -> "change_color_map";
        }, MASK, false);
        if (!bump.equals("off") && !bump.isEmpty() && !json.has("suit") && slot(maps, "bump_map", BUMP, true)) {
            f |= FLAG_BUMP;
            if (!bump.equals("standard") && slot(maps, "bump_detail_map", BUMP_DETAIL, true)) {
                f |= FLAG_BUMP_DETAIL;
            }
        }
        if (ground) {
            slot(maps, "base_map_m_0", BASE, false);
            slot(maps, "detail_map_m_0", DETAIL, false);
            slot(maps, "bump_map_m_0", BUMP, true);
            slot(maps, "base_map_m_1", DETAIL2, false);
            slot(maps, "detail_map_m_1", ILLUM, false);
            slot(maps, "bump_map_m_1", BUMP_DETAIL, true);
            slot(maps, "base_map_m_2", ILLUM_A, false);
            slot(maps, "detail_map_m_2", ILLUM_B, false);
            slot(maps, "bump_map_m_2", OCCLUSION, true);
            slot(maps, "blend_map", MASK, false);
        }
        colour(vals, "albedo_color", ALBEDO, 1.0f);
        block[ALBEDO + 3] = number(vals, "albedo_color.a", 1.0f);
        if (kindAlbedo == 8) {
            float[] grey = new float[]{1.0f, 1.0f, 1.0f};
            if (vals.has("neutral_gray")) {
                grey = HaloFunction.floats(vals.getAsJsonArray("neutral_gray"));
            }
            colour(vals, "albedo_color2", ALBEDO2, 1.0f);
            colour(vals, "albedo_color3", ALBEDO3, 1.0f);
            for (int i = 0; i < 3; i++) {
                float g = Math.max(grey[i], 1e-3f);
                block[ALBEDO + i] /= g;
                block[ALBEDO2 + i] /= g;
                block[ALBEDO3 + i] /= g;
            }
        }

        int kindModel = switch (model) {
            case "diffuse_only", "foliage", "none" -> 0;
            case "two_lobe_phong", "two_lobe_phong_tint_map", "car_paint", "single_lobe_phong" -> 2;
            case "organism" -> 3;
            case "glass" -> 4;
            default -> 1;
        };
        if (halogram || model.isEmpty()) {
            kindModel = 0;
        }
        if (ground && option(opt, "material_0").startsWith("diffuse_plus_specular")) {
            // Only the first kind shines on any object there is.
            kindModel = 2;
            f |= FLAG_SPEC_FROM_DIFFUSE | FLAG_ENV;
            for (String key : List.of("diffuse_coefficient", "area_specular_contribution", "analytical_specular_contribution", "specular_tint", "specular_coefficient",
                    "albedo_specular_tint_blend", "fresnel_curve_steepness")) {
                if (vals.has(key + "_m_0")) {
                    vals.add(key, vals.get(key + "_m_0"));
                }
            }
            for (String[] key : new String[][] {{"normal_specular_power", "specular_power_m_0"}, {"glancing_specular_power", "specular_power_m_0"}, {"normal_specular_tint", "specular_tint_m_0"},
                    {"glancing_specular_tint", "specular_tint_m_0"}, {"environment_map_specular_contribution", "environment_specular_contribution_m_0"}}) {
                if (vals.has(key[1])) {
                    vals.add(key[0], vals.get(key[1]));
                }
            }
        }
        boolean unlit = halogram || model.equals("none");
        boolean pbr = model.equals("cook_torrance_pbr_maps");
        block[DIFFUSE] = unlit ? 0.0f : number(vals, "diffuse_coefficient", 1.0f);
        block[DIFFUSE + 1] = number(vals, kindModel == 3 ? "area_specular_coefficient" : "area_specular_contribution", 0.0f);
        block[DIFFUSE + 2] = number(vals, kindModel == 3 ? "analytical_specular_coefficient"
                : "analytical_specular_contribution", 0.0f);
        block[DIFFUSE + 3] = number(vals, kindModel == 3 ? "environment_map_coefficient"
                : "environment_map_specular_contribution", 0.0f);
        colour(vals, "specular_tint", SPEC_TINT, 1.0f);
        block[SPEC_TINT + 3] = number(vals, "specular_coefficient", kindModel == 3 ? 1.0f : 0.0f);
        colour(vals, "fresnel_color", FRESNEL, 0.5f);
        block[FRESNEL + 3] = number(vals, "roughness", 0.4f);
        colour(vals, kindModel == 3 ? "environment_map_tint" : "env_tint_color", ENV_TINT, 1.0f);
        block[ENV_TINT + 3] = number(vals, kindModel == 4 ? "fresnel_coefficient" : "albedo_blend", 0.0f);
        colour(vals, "normal_specular_tint", NORMAL_LOBE, 1.0f);
        block[NORMAL_LOBE + 3] = number(vals, kindModel == 3 ? "specular_power" : "normal_specular_power", 10.0f);
        colour(vals, "glancing_specular_tint", GLANCING_LOBE, 1.0f);
        block[GLANCING_LOBE + 3] = number(vals, "glancing_specular_power", 10.0f);
        block[CURVES] = number(vals, "fresnel_curve_steepness", 5.0f);
        block[CURVES + 1] = number(vals, "albedo_specular_tint_blend", 0.0f);
        block[CURVES + 2] = number(vals, "bump_detail_coefficient", 1.0f);
        block[CURVES + 3] = number(vals, "env_roughness_scale", 1.0f);
        block[CENTRE + 3] = number(vals, "fresnel_curve_bias", 0.0f);
        colour(vals, "rim_tint", RIM, 0.0f);
        block[RIM + 3] = number(vals, "rim_coefficient", 0.0f);
        block[RIM_SHAPE] = number(vals, "rim_power", 2.0f);
        block[RIM_SHAPE + 1] = number(vals, "rim_start", 0.7f);
        block[RIM_SHAPE + 2] = number(vals, "rim_maps_transition_ratio", 0.0f);
        block[RIM_SHAPE + 3] = number(vals, "ambient_coefficient", 0.0f);
        colour(vals, "ambient_tint", AMBIENT, 1.0f);
        block[AMBIENT + 3] = number(vals, "subsurface_coefficient", 0.0f);
        colour(vals, "subsurface_tint", SUBSURFACE, 1.0f);
        block[SUBSURFACE + 3] = number(vals, "subsurface_propagation_bias", 0.0f);
        colour(vals, "final_tint", FINAL, 1.0f);
        colour(vals, "diffuse_tint", DIFFUSE_TINT, 1.0f);

        String mask = option(opt, "specular_mask");
        if (mask.equals("specular_mask_from_diffuse") || hologram) {
            f |= FLAG_SPEC_FROM_DIFFUSE;
        } else if (mask.startsWith("specular_mask_from") && slot(maps, "specular_mask_texture", SPECULAR, false)) {
            f |= FLAG_SPEC_FROM_TEXTURE;
        }
        if (kindModel == 3) {
            if (slot(maps, "specular_map", SPECULAR, false)) {
                f |= FLAG_SPEC_FROM_TEXTURE;
            }
            slot(maps, "occlusion_parameter_map", OCCLUSION, false);
            slot(maps, "subsurface_map", ILLUM_B, false);
        } else if (pbr || number(vals, "use_material_texture", 0.0f) != 0.0f) {
            if (slots[SPECULAR] == null && slot(maps, "material_texture", SPECULAR, false)) {
                f |= FLAG_MATERIAL_TEXTURE;
            }
        }
        if (pbr) {
            slot(maps, "spec_tint_map", OCCLUSION, false);
        }
        String environment = option(opt, "environment_mapping");
        if (!environment.equals("none") && !environment.isEmpty()) {
            f |= FLAG_ENV;
        }
        if (option(opt, "alpha_test").equals("simple") && slot(maps, "alpha_test_map", ALPHA, false)) {
            f |= FLAG_ALPHA_TEST;
        }

        int kindIllum = Math.max(0, ILLUMS.indexOf(illum));
        colour(vals, "self_illum_color", ILLUM_COLOUR, 1.0f);
        block[ILLUM_COLOUR + 3] = number(vals, "self_illum_intensity", 1.0f);
        switch (illum) {
            case "plasma" -> {
                slot(maps, "noise_map_a", ILLUM_A, false);
                slot(maps, "noise_map_b", ILLUM_B, false);
                slot(maps, "alpha_mask_map", ILLUM, false);
                channel(vals, "color_medium", CHANNEL_A);
                channel(vals, "color_wide", CHANNEL_B);
                channel(vals, "color_sharp", CHANNEL_C);
                block[THIN] = number(vals, "thinness_medium", 16.0f);
                block[THIN + 1] = number(vals, "thinness_wide", 4.0f);
                block[THIN + 2] = number(vals, "thinness_sharp", 32.0f);
            }
            case "3_channel_self_illum" -> {
                slot(maps, "self_illum_map", ILLUM, false);
                channel(vals, "channel_a", CHANNEL_A);
                channel(vals, "channel_b", CHANNEL_B);
                channel(vals, "channel_c", CHANNEL_C);
            }
            case "meter" -> {
                slot(maps, "meter_map", ILLUM, false);
                channel(vals, "meter_color_off", CHANNEL_A);
                channel(vals, "meter_color_on", CHANNEL_B);
                block[THIN + 3] = number(vals, "meter_value", 0.5f);
            }
            case "multilayer_additive" -> {
                slot(maps, "self_illum_map", ILLUM, false);
                block[THIN] = number(vals, "layer_depth", 0.1f);
                block[THIN + 1] = number(vals, "layer_contrast", 4.0f);
                block[THIN + 2] = Math.clamp(number(vals, "layers_of_4", 4.0f) * 4.0f, 4.0f, 16.0f);
                block[THIN + 3] = number(vals, "depth_darken", 1.0f);
                block[CHANNEL_A] = number(vals, "texcoord_aspect_ratio", 1.0f);
            }
            default -> {
                slot(maps, "self_illum_map", ILLUM, false);
                slot(maps, "self_illum_detail_map", ILLUM_A, false);
                block[DIFFUSE_TINT + 3] = number(vals, "primary_change_color_blend", 0.0f);
                colour(vals, "self_illum_heat_color", CHANNEL_A, 0.0f);
            }
        }
        paintsGlow = illum.equals("illum_change_color") || illum.equals("self_illum_times_diffuse");

        if (halogram && !option(opt, "overlay").equals("none") && slot(maps, "overlay_map", DETAIL2, false)) {
            slot(maps, "overlay_detail_map", MASK, false);
            colour(vals, "overlay_tint", ALBEDO2, 1.0f);
            block[ALBEDO2 + 3] = number(vals, "overlay_intensity", 1.0f);
        }
        if (option(opt, "edge_fade").equals("simple")) {
            f |= FLAG_EDGE_FADE;
            colour(vals, "edge_fade_edge_tint", EDGE, 0.0f);
            block[EDGE + 3] = number(vals, "edge_fade_power", 1.0f);
            colour(vals, "edge_fade_center_tint", CENTRE, 1.0f);
        }
        if (hologram) {
            slot(maps, "scanline_map", MASK, false);
            channel(vals, "detail_color", ALBEDO2);
            block[THIN] = number(vals, "layer_depth", 0.1f);
            block[THIN + 1] = number(vals, "layer_contrast", 1.0f);
            block[THIN + 2] = number(vals, "layer_count", 8.0f);
            block[THIN + 3] = number(vals, "depth_darken", 1.0f);
            block[CHANNEL_A] = number(vals, "texcoord_aspect_ratio", 1.0f);
            block[CHANNEL_A + 1] = number(vals, "scanline_amount_opaque", 0.0f);
            block[CHANNEL_A + 2] = number(vals, "scanline_amount_transparent", 0.0f);
        }
        int height = kindModel == 3 ? DETAIL2 : OCCLUSION;
        if (!option(opt, "parallax").equals("off") && !option(opt, "parallax").isEmpty() && slots[height] == null
                && slot(maps, "height_map", height, false)) {
            f |= FLAG_PARALLAX;
            block[FINAL + 3] = number(vals, "height_scale", 0.1f);
        }
        blend = switch (blending) {
            case "additive" -> Blend.ADD;
            case "multiply", "double_multiply" -> Blend.MULTIPLY;
            case "alpha_blend", "pre_multiplied_alpha", "inv_alpha_blend" -> Blend.CLEAR;
            default -> hologram ? Blend.CLEAR : Blend.OPAQUE;
        };
        f |= switch (blend) {
            case ADD -> FLAG_ADDITIVE;
            case MULTIPLY -> FLAG_MULTIPLY;
            case CLEAR -> FLAG_BLEND | (hologram || blending.equals("pre_multiplied_alpha") ? FLAG_PREMULTIPLIED : blending.equals("inv_alpha_blend") ? FLAG_INVERSE : 0);
            case OPAQUE -> 0;
        };
        flags = f;
        kinds = kindAlbedo | kindModel << 8 | kindIllum << 16 | (halogram ? 1 << 24 : 0);

        for (JsonElement e : json.getAsJsonArray("anim")) {
            motion(e.getAsJsonObject(), kindModel);
        }
        personal = paintsGlow || kindAlbedo == 3 || kindAlbedo == 4 || motions.stream().anyMatch(m -> !m.input().isEmpty()
                || !m.range().isEmpty() || m.kind() == WRITE_FRAME);
    }

    private static String option(JsonObject opt, String key) {
        return opt.has(key) ? opt.get(key).getAsString() : "";
    }

    private static float number(JsonObject vals, String key, float or) {
        if (!vals.has(key)) {
            return or;
        }
        JsonElement e = vals.get(key);
        return e.isJsonArray() ? e.getAsJsonArray().get(0).getAsFloat() : e.getAsFloat();
    }


    private void colour(JsonObject vals, String key, int at, float or) {
        JsonElement e = vals.get(key);
        if (e != null && e.isJsonArray()) {
            System.arraycopy(HaloFunction.floats(e.getAsJsonArray()), 0, block, at, 3);
        } else {
            float v = e == null ? or : e.getAsFloat();
            block[at] = block[at + 1] = block[at + 2] = v;
        }
    }

    private void channel(JsonObject vals, String key, int at) {
        colour(vals, key, at, 1.0f);
        block[at + 3] = number(vals, key + ".a", 1.0f);
    }

    private boolean slot(JsonObject maps, String key, int slot, boolean normal) {
        int at = XFORM + slot * 4;
        if (!maps.has(key)) {
            if (slots[slot] == null) {
                block[at] = block[at + 1] = 1.0f;
            }
            return false;
        }
        JsonObject map = maps.getAsJsonObject(key);
        String path = map.get("tex").getAsString();
        if (normal && (path.endsWith("/color_white") || path.endsWith("/default_vector"))) {
            block[at] = block[at + 1] = 1.0f;
            return false;
        }
        boolean clampX = false;
        boolean clampY = false;
        JsonElement clamp = map.get("clamp");
        if (clamp.isJsonArray()) {
            clampX = clamp.getAsJsonArray().get(0).getAsInt() == 1;
            clampY = clamp.getAsJsonArray().get(1).getAsInt() == 1;
        } else if (clamp.getAsInt() == 1) {
            clampX = clampY = true;
        }
        slots[slot] = new Slot(path, normal, clampX, clampY);
        JsonArray xf = map.getAsJsonArray("xf");
        for (int i = 0; i < 4; i++) {
            block[at + i] = xf.get(i).getAsFloat();
        }
        return true;
    }

    private static final Map<String, Integer> SLOT_OF = Map.ofEntries(Map.entry("base_map", BASE),
            Map.entry("detail_map", DETAIL), Map.entry("detail_map2", DETAIL2), Map.entry("overlay_map", DETAIL2),
            Map.entry("change_color_map", MASK), Map.entry("color_mask_map", MASK), Map.entry("detail_map3", MASK),
            Map.entry("overlay_detail_map", MASK), Map.entry("bump_map", BUMP), Map.entry("bump_detail_map", BUMP_DETAIL),
            Map.entry("self_illum_map", ILLUM), Map.entry("meter_map", ILLUM), Map.entry("alpha_mask_map", ILLUM),
            Map.entry("self_illum_detail_map", ILLUM_A), Map.entry("noise_map_a", ILLUM_A),
            Map.entry("noise_map_b", ILLUM_B), Map.entry("subsurface_map", ILLUM_B), Map.entry("alpha_test_map", ALPHA),
            Map.entry("specular_mask_texture", SPECULAR), Map.entry("specular_map", SPECULAR),
            Map.entry("material_texture", SPECULAR), Map.entry("height_map", OCCLUSION),
            Map.entry("occlusion_parameter_map", OCCLUSION));

    private void motion(JsonObject json, int kindModel) {
        String p = json.get("p").getAsString();
        String on = json.get("on").getAsString();
        HaloFunction function = HaloFunction.parse(json.getAsJsonObject("fn"));
        int at;
        int kind;
        Integer slot = p.equals("height_map") && kindModel == 3 ? Integer.valueOf(DETAIL2) : SLOT_OF.get(p);
        if (slot != null) {
            if (slots[slot] == null) {
                return;
            }
            int base = XFORM + slot * 4;
            kind = on.equals("frame") ? WRITE_FRAME : on.equals("scale") ? WRITE_SCALE : WRITE;
            at = switch (on) {
                case "sy" -> base + 1;
                case "tx" -> base + 2;
                case "ty" -> base + 3;
                case "frame" -> slot;
                default -> base;
            };
        } else {
            kind = on.equals("color") ? WRITE_COLOUR : WRITE;
            at = switch (p) {
                case "albedo_color" -> ALBEDO;
                case "albedo_color2" -> ALBEDO2;
                case "albedo_color3" -> ALBEDO3;
                case "diffuse_coefficient" -> DIFFUSE;
                case "area_specular_contribution", "area_specular_coefficient" -> DIFFUSE + 1;
                case "analytical_specular_contribution", "analytical_specular_coefficient" -> DIFFUSE + 2;
                case "environment_map_specular_contribution", "environment_map_coefficient" -> DIFFUSE + 3;
                case "specular_tint" -> SPEC_TINT;
                case "specular_coefficient" -> SPEC_TINT + 3;
                case "fresnel_color" -> FRESNEL;
                case "roughness" -> FRESNEL + 3;
                case "env_tint_color", "environment_map_tint" -> ENV_TINT;
                case "albedo_blend", "fresnel_coefficient" -> ENV_TINT + 3;
                case "normal_specular_tint" -> NORMAL_LOBE;
                case "normal_specular_power", "specular_power" -> NORMAL_LOBE + 3;
                case "glancing_specular_tint" -> GLANCING_LOBE;
                case "glancing_specular_power" -> GLANCING_LOBE + 3;
                case "fresnel_curve_steepness" -> CURVES;
                case "albedo_specular_tint_blend" -> CURVES + 1;
                case "bump_detail_coefficient" -> CURVES + 2;
                case "self_illum_color" -> ILLUM_COLOUR;
                case "self_illum_intensity" -> ILLUM_COLOUR + 3;
                case "color_medium", "channel_a", "meter_color_off" -> CHANNEL_A;
                case "color_wide", "channel_b", "meter_color_on" -> CHANNEL_B;
                case "color_sharp", "channel_c" -> CHANNEL_C;
                case "thinness_medium" -> THIN;
                case "thinness_wide" -> THIN + 1;
                case "thinness_sharp" -> THIN + 2;
                case "meter_value" -> THIN + 3;
                case "rim_tint" -> RIM;
                case "rim_coefficient" -> RIM + 3;
                case "ambient_tint" -> AMBIENT;
                case "subsurface_tint" -> SUBSURFACE;
                case "subsurface_coefficient" -> AMBIENT + 3;
                case "final_tint" -> FINAL;
                case "height_scale" -> FINAL + 3;
                case "primary_change_color_blend" -> DIFFUSE_TINT + 3;
                case "overlay_tint" -> ALBEDO2;
                case "overlay_intensity" -> ALBEDO2 + 3;
                default -> -1;
            };
            if (at < 0) {
                return;
            }
            if (on.equals("alpha")) {
                at += 3;
            }
        }
        motions.add(new Motion(at, kind, json.get("in").getAsString(), json.get("range").getAsString(),
                json.get("period").getAsFloat(), function));
    }

    /** What kind of picture a slot holds here: ground has its own use for most of them. */
    int holds(int slot) {
        return !ground ? slot : switch (slot) {
            case DETAIL, ILLUM, ILLUM_B -> DETAIL;
            case BUMP, BUMP_DETAIL, OCCLUSION -> BUMP;
            default -> BASE;
        };
    }

    /** Integers the shader needs besides {@link #flags}. */
    int kinds() {
        return kinds;
    }

    int flags() {
        return flags;
    }

    boolean moves() {
        return !motions.isEmpty();
    }

    /**
     * Writes the block with every moving value at {@code seconds}.
     *
     * @param frames receives the picture number of each texture slot
     */
    void write(ByteBuffer out, int firstInstance, int extraFlags, int gamma, HaloObject object, HaloInputs inputs,
               double seconds, int[] frames, float[] scratch) {
        System.arraycopy(block, 0, scratch, 0, block.length);
        java.util.Arrays.fill(frames, 0);
        for (Motion m : motions) {
            double x = !m.input().isEmpty() ? inputs.get(m.input(), object, seconds)
                    : (seconds + inputs.phase) / (m.period() > 0.0f ? m.period() : 1.0f);
            if (m.input().isEmpty() && !m.function().waves()) {
                x -= Math.floor(x); // what goes by the clock begins anew when its time is over
            }
            float range = m.range().isEmpty() ? 0.0f : inputs.get(m.range(), object, seconds);
            switch (m.kind()) {
                case WRITE_COLOUR -> m.function().colour(x, range, scratch, m.at());
                case WRITE_FRAME -> frames[m.at()] = (int) Math.floor(m.function().value(x, range) + 1e-3);
                case WRITE_SCALE -> scratch[m.at()] = scratch[m.at() + 1] = m.function().value(x, range);
                default -> scratch[m.at()] = m.function().value(x, range);
            }
        }
        if (hologram) {
            scratch[CHANNEL_A + 3] = 1.5f * net.minecraft.client.Minecraft.getInstance().getWindow().getHeight() / 720.0f;
        }
        if (!inputs.isEmpty()) {
            scratch[ILLUM_COLOUR + 3] *= 1.0f - inputs.value("cold");
        }
        int start = out.position();
        for (float v : scratch) {
            out.putFloat(v);
        }
        out.putInt(start, firstInstance);
        out.putInt(start + 4, flags | extraFlags);
        out.putInt(start + 8, kinds);
        out.putInt(start + 12, gamma);
    }
}
