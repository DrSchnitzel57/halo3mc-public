package dev.halo3mc.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.client.Pictures;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The plasma that runs over a shield when it is hit, and over one that is stronger than it should be. What it looks like
 * is in Bungie's {@code .shield_impact} tags, one of them for everybody and others for Elites and for one's own hands.
 */
public final class Shimmer {
    public static final Shimmer INSTANCE = new Shimmer();
    private static final String EVERYBODY = "globals/global_shield_impact_settings";
    /** What was lost is seen all of it at first and goes to a third in so many seconds. */
    private static final float FADES = 0.3f;
    private static RenderPipeline pipeline;

    /** What the shader reads of a tag, and its two pictures. */
    private record Kind(float[] numbers, String one, String two) { }

    private static final class Shield {
        float full = Float.NaN;
        float lost;
        double at = Pictures.clock();
    }

    private Map<String, Kind> kinds;
    /** By who sees it and by whose it is. */
    private final Map<Long, Shield> shields = new HashMap<>();
    private final Reskin glowing = new Reskin();
    private Kind kind;
    private float hit;
    private float over;

    private Shimmer() {
    }

    static void register() {
        Optional<BlendFunction> added = Optional.of(new BlendFunction(BlendFactor.ONE, BlendFactor.ONE, BlendFactor.ZERO, BlendFactor.ONE));
        pipeline = dev.halo3mc.client.GpuPass.build(Reskin.pipeline("halo_shimmer", "NoiseOne", "NoiseTwo")
                .withColorTargetState(0, new ColorTargetState(added, ColorTargetState.WRITE_COLOR))
                .withColorTargetState(1, new ColorTargetState(added, ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)));
        dev.halo3mc.client.GpuPass.expect(pipeline, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, com.mojang.renderpearl.api.GpuFormat.RGBA16_FLOAT, com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
    }

    /** Forgets what the resource packs said. */
    public void reload() {
        kinds = null;
    }

    private Kind kind(HaloObject object, boolean first) {
        if (kinds == null) {
            kinds = new HashMap<>();
            try {
                byte[] file = HaloFiles.read("shimmers.json");
                if (file != null) {
                    for (var e : JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()) {
                        kinds.put(e.getKey(), read(e.getValue().getAsJsonObject()));
                    }
                }
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: how shields shimmer cannot be read", e);
            }
        }
        String own = object == null ? "" : first ? object.shimmerFirst : object.shimmer;
        return kinds.getOrDefault(own, kinds.get(EVERYBODY));
    }

    private static Kind read(JsonObject o) {
        float[] n = new float[15 + 4 * 6];
        int at = 0;
        n[at++] = number(o, "extrusion_distance") * Arms.BLOCKS;
        at += 2; // how much was lost, how much there is too much
        n[at++] = number(o, "texture_scale");
        n[at++] = number(o, "scroll_speed");
        at += 2;
        for (int i = 1; i <= 2; i++) {
            n[at++] = number(o, "plasma_sharpness_" + i);
            n[at++] = number(o, "plasma_scale_" + i);
            n[at++] = number(o, "plasma_threshold_" + i);
            at++;
        }
        for (String what : new String[] {"impact_color_1/impact_intensity_1", "impact_color_2/impact_intensity_2",
                "impact_ambient_color/impact_ambient_intensity_2", "overshield_color_1/overshield_intensity_1",
                "overshield_color_2/overshield_intensity_2", "overshield_ambient_color/overshield_ambient_intensity"}) {
            JsonElement colour = o.get(what.substring(0, what.indexOf('/')));
            float much = number(o, what.substring(what.indexOf('/') + 1));
            for (int i = 0; i < 3; i++) {
                n[at++] = colour == null ? 0.0f : ((JsonArray) colour).get(i).getAsFloat() * much;
            }
            at++;
        }
        return new Kind(n, picture(o, 1), picture(o, 2));
    }

    private static float number(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsFloat() : 0.0f;
    }

    private static String picture(JsonObject o, int i) {
        String path = o.get("shield_impact_noise_texture_" + i).getAsString();
        return path.substring(0, path.lastIndexOf('.'));
    }

    /**
     * Whatever {@code body} draws has a shield.
     *
     * @param entity whose, or the player's own hands' as a number below zero
     * @param object what he is, for how his shimmers
     * @param full   how much of it is left; over 1 when it is stronger than it should be
     */
    public void around(int entity, HaloObject object, float full, boolean first, Runnable body) {
        Shield s = shields.computeIfAbsent(dev.halo3mc.client.couch.Seats.mine(entity), k -> new Shield());
        double now = Pictures.clock();
        s.lost *= (float) Math.exp((s.at - now) / FADES);
        s.at = now;
        if (full < s.full) {
            s.lost = Math.min(1.0f, s.lost + s.full - full);
        }
        s.full = full;
        if (shields.size() > 400) {
            shields.values().removeIf(old -> now - old.at > 10.0);
        }
        hit = s.lost;
        over = Math.clamp(full - 1.0f, 0.0f, 1.0f);
        kind = hit < 0.004f && over < 0.004f ? null : kind(object, first);
        try {
            body.run();
        } finally {
            kind = null;
        }
    }

    /** Notes a model that is about to be drawn. */
    void wraps(HaloModelFeature.Submit submit, boolean hand) {
        if (kind != null) {
            float[] own = kind.numbers().clone();
            own[1] = hit;
            own[2] = over;
            own[5] = (float) (Pictures.clock() % 3600.0);
            glowing.add(submit, hand, own);
        }
    }

    public boolean any(boolean hand) {
        return glowing.any(hand);
    }

    public void draw(CommandEncoder encoder, boolean hand, RenderPassDescriptor onto) {
        Kind pictures = kind(null, false);
        if (pictures == null) {
            glowing.clear();
            return;
        }
        HaloTextures.Entry one = HaloTextures.get(pictures.one()), two = HaloTextures.get(pictures.two());
        if (!one.ready() || !two.ready()) {
            glowing.clear();
            return;
        }
        glowing.draw(encoder, hand, pipeline, onto, pass -> {
            pass.setUniform("NoiseOne", one.view(0), HaloTextures.sampler(false, false));
            pass.setUniform("NoiseTwo", two.view(0), HaloTextures.sampler(false, false));
        });
    }

    /** Has its pictures ready before anybody is hit. */
    public void ready() {
        Kind pictures = kind(null, false);
        if (pictures != null) {
            HaloTextures.get(pictures.one()).ready();
            HaloTextures.get(pictures.two()).ready();
        }
    }
}
