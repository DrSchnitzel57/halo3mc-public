package dev.halo3mc.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.RenderPassLayouts;

/**
 * Shared RenderPearl pass layout and pipeline-binding helpers for Minecraft 26.4+.
 * Derives and caches {@link RenderPassLayout} instances directly from the actual attachment
 * {@link GpuFormat}s so off-screen passes and main-target hooks stay format-matched on both
 * Vulkan and OpenGL (and under shader pipelines).
 */
public final class GpuPass {
    private static final Map<List<GpuFormat>, RenderPassLayout> LAYOUTS = new ConcurrentHashMap<>();

    private GpuPass() {
    }

    /** Returns a cached pass layout matching the exact attachment formats in order. */
    public static RenderPassLayout layout(GpuTextureView... attachments) {
        List<GpuFormat> formats = new ArrayList<>(attachments.length);
        for (GpuTextureView view : attachments) {
            formats.add(view.texture().getFormat());
        }
        return LAYOUTS.computeIfAbsent(List.copyOf(formats), GpuPass::build);
    }

    private static RenderPassLayout build(List<GpuFormat> formats) {
        if (formats.size() == 1) {
            GpuFormat only = formats.getFirst();
            if (only == GpuFormat.RGBA8_UNORM) {
                return RenderPassLayouts.COLOR_ONLY;
            }
            if (only == GpuFormat.D32_FLOAT) {
                return RenderPassLayouts.DEPTH_ONLY;
            }
            return RenderPassLayout.simple("halo3mc:" + only, only);
        }
        if (formats.size() == 2 && formats.get(0) == GpuFormat.RGBA8_UNORM && formats.get(1) == GpuFormat.D32_FLOAT) {
            return RenderPassLayouts.COLOR_DEPTH;
        }
        GpuFormat[] rest = formats.subList(1, formats.size()).toArray(GpuFormat[]::new);
        return RenderPassLayout.simple("halo3mc:" + formats, formats.getFirst(), rest);
    }

    /** Binds a {@link RenderPipeline} compiled for the active subpass of {@code pass}. */
    public static void use(RenderPass pass, RenderPipeline pipeline) {
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
    }
}
