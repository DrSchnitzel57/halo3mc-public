package dev.halo3mc.client.model;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.couch.Seats;
import dev.halo3mc.combat.HaloEquipment;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Active camouflage the way Bungie draws it: whoever wears it is a bent piece of what is behind him. Every shot he fires
 * shows some of him, as much as the gun's file says, and that heals.
 */
public final class Camo {
    public static final Camo INSTANCE = new Camo();
    private static RenderPipeline pipeline;

    /** How far somebody is hidden, and when that was so. */
    private static final class Cover {
        float amount;
        double at = Pictures.clock();
    }

    /** By who sees him and by his number. */
    private final Map<Long, Cover> covers = new HashMap<>();
    private final Reskin hidden = new Reskin();
    private float wearing;

    private Camo() {
    }

    static void register() {
        pipeline = dev.halo3mc.client.GpuPass.build(Reskin.pipeline("halo_camo", "Picture").withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(DepthStencilState.DEFAULT));
        dev.halo3mc.client.GpuPass.expect(pipeline, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
    }

    /**
     * How far somebody is hidden just now, 0 to 1. Ask once a picture.
     *
     * @param worn whether his camouflage is on
     */
    public float over(int entity, boolean worn) {
        long key = Seats.mine(entity);
        Cover c = covers.get(key);
        if (c == null) {
            if (!worn) {
                return 0.0f;
            }
            covers.put(key, c = new Cover());
        }
        double now = Pictures.clock();
        float passed = (float) (now - c.at) * HaloEquipment.CLOAKS_IN;
        c.at = now;
        c.amount = Math.clamp(c.amount + (worn ? passed : -passed * 2.0f), 0.0f, 1.0f);
        if (!worn && c.amount <= 0.0f) {
            covers.remove(key);
        }
        return c.amount;
    }

    /** Somebody has fired. */
    public void shown(int entity, float much) {
        long key = Seats.mine(entity);
        Cover c = covers.get(key);
        if (c != null) {
            c.amount = Math.max(0.0f, c.amount - much);
        }
    }

    /** Whatever {@code body} draws is hidden so far. */
    public void under(float amount, Runnable body) {
        float before = wearing;
        wearing = amount;
        try {
            body.run();
        } finally {
            wearing = before;
        }
    }

    /**
     * Notes a model that is about to be drawn.
     *
     * @param submit null when it is only for a shadow
     * @return how far it is hidden
     */
    float hides(HaloModelFeature.Submit submit, boolean hand) {
        if (wearing > 0.0f && submit != null) {
            hidden.add(submit, hand, wearing);
        }
        return wearing;
    }

    public boolean any(boolean hand) {
        return hidden.any(hand);
    }

    /** @param still makes a copy of the picture without them */
    public void draw(CommandEncoder encoder, boolean hand, Supplier<GpuTextureView> still, RenderPassDescriptor onto) {
        if (any(hand)) {
            GpuTextureView behind = still.get();
            hidden.draw(encoder, hand, pipeline, onto,
                    pass -> pass.setUniform("Picture", behind, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)));
        }
    }
}
