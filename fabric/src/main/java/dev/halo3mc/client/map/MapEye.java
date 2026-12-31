package dev.halo3mc.client.map;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.GpuPass;
import java.nio.ByteBuffer;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import org.joml.Vector4fc;

/**
 * How bright what is seen really is, by the picture itself: a small copy of it comes back from the graphics card a few
 * pictures later, so that nobody waits for it. Snow blinds, a cave does not, whatever light falls on them.
 */
final class MapEye {
    private static final int WIDE = 64, HIGH = 36;
    /** Pictures from one look to the next. */
    private static final int EVERY = 24;
    /** Light for each of the 256 steps a picture has, as it was before {@code halo_shown.glsl}. */
    private static final float[] LIGHT = new float[256];
    private static RenderPipeline small;
    private static GpuTexture texture;
    private static GpuTextureView view;
    private static GpuBuffer back;
    private static GpuFence fence;
    private static float pendingOpen;
    private static int wait;
    private static double bright = Double.NaN;
    /** Pictures since that. */
    private static int old;

    static {
        for (int i = 0; i < 256; i++) {
            double shown = Math.pow(i / 255.0, 2.2), x = shown;
            for (int k = 0; k < 12; k++) {
                x -= (x * (1.0041494 - 0.15 * x * x) - shown) / Math.max(0.05, 1.0041494 - 0.45 * x * x);
                x = Math.clamp(x, 0.0, 1.4);
            }
            // What is all white may have been any amount brighter.
            LIGHT[i] = (float) (i >= 253 ? 2.4 : x);
        }
    }

    private MapEye() {
    }

    static void register() {
        small = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_small"))
                .withVertexShader(Identifier.withDefaultNamespace("core/screentriangle"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_small"))
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL))
                .withDepthStencilState(Optional.empty())
                .withCull(false));
    }

    /**
     * Has a look at the finished picture of the world, before anything is written over it.
     *
     * @param open how much light the eye let in for it
     */
    static void look(RenderTarget target, float open) {
        old++;
        if (fence != null) {
            if (!fence.awaitCompletion(0L)) {
                return;
            }
            fence.close();
            fence = null;
            try (var seen = back.map(true, false)) {
                bright = middle(seen.data()) / pendingOpen;
                old = 0;
            }
        }
        if (--wait > 0) {
            return;
        }
        wait = EVERY;
        GpuDevice device = RenderSystem.getDevice();
        if (texture == null) {
            texture = device.createTexture(() -> "halo small picture", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC, GpuFormat.RGBA8_UNORM, WIDE, HIGH, 1, 1);
            view = device.createTextureView(texture);
            back = device.createBuffer(() -> "halo small picture", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_HINT_CLIENT_STORAGE, WIDE * HIGH * 4);
        }
        CommandEncoder encoder = device.createCommandEncoder();
        try (RenderPass pass = encoder.createRenderPass(() -> "halo small picture", GpuPass.layout(view), view, Optional.<Vector4fc>empty())) {
            GpuPass.use(pass, small);
            pass.setUniform("Picture", target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.draw(3, 1, 0, 0);
        }
        pendingOpen = open;
        encoder.copyTextureToBuffer(texture, back, 0L, 0);
        fence = encoder.createFence();
    }

    /** The middle of it as eyes have it: twice the light is one step, wherever one is. */
    private static double middle(ByteBuffer picture) {
        double sum = 0.0;
        for (int i = 0; i < WIDE * HIGH; i++) {
            float light = 0.2126f * LIGHT[picture.get(i * 4) & 255] + 0.7152f * LIGHT[picture.get(i * 4 + 1) & 255] + 0.0722f * LIGHT[picture.get(i * 4 + 2) & 255];
            sum += Math.log(Math.max(light, 1.0e-3f));
        }
        return Math.exp(sum / (WIDE * HIGH));
    }

    /** The light of what was seen last, NaN when that is long ago. */
    static double bright() {
        return old > 180 ? Double.NaN : bright;
    }

    /** Somewhere else now. */
    static void forget() {
        bright = Double.NaN;
    }
}
