package dev.halo3mc.client.fx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryUtil;

/** Halo's last touch on a finished picture: glow, colours and curve, over everything at once. */
public final class FxPicture {
    public static final FxPicture INSTANCE = new FxPicture();

    /** How much of a picture glows: from what brightness on, what share of everything, and how strongly. */
    public record Bloom(float from, float of, float strength) {
        public static final Bloom NONE = new Bloom(1.0f, 0.0f, 0.0f);
    }

    private static final int SMALLER = 5;
    private static RenderPipeline show;
    private static RenderPipeline pick;

    private GpuTexture copy;
    private GpuTextureView copyView;
    private final GpuTexture[] glow = new GpuTexture[SMALLER];
    private final GpuTextureView[] glowViews = new GpuTextureView[SMALLER];
    private int width;
    private int height;

    private FxPicture() {
    }

    static void register() {
        BindGroupLayout layout = BindGroupLayout.builder()
                .withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Glowing", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("HaloGrade", UniformType.UNIFORM_BUFFER).build();
        show = FxRenderer.screen(layout, "grade", "halo_grade", Optional.empty(), GpuFormat.RGBA8_UNORM);
        pick = FxRenderer.screen(layout, "grade_glow", "halo_grade", Optional.empty(), GpuFormat.RGBA16_FLOAT);
    }

    private void resize(RenderTarget target) {
        if (copy != null && width == target.width && height == target.height) {
            return;
        }
        close();
        width = target.width;
        height = target.height;
        var device = RenderSystem.getDevice();
        copy = device.createTexture(() -> "halo picture", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                target.getColorTexture().getFormat(), width, height, 1, 1);
        copyView = device.createTextureView(copy);
        for (int i = 0; i < SMALLER; i++) {
            int level = i;
            glow[i] = device.createTexture(() -> "halo picture glow " + level, GpuTexture.USAGE_RENDER_ATTACHMENT
                    | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA16_FLOAT, side(width, i), side(height, i), 1, 1);
            glowViews[i] = device.createTextureView(glow[i]);
        }
    }

    private static int side(int of, int level) {
        return Math.max(1, of >> level + 2);
    }

    void close() {
        if (copy == null) {
            return;
        }
        copyView.close();
        copy.close();
        copy = null;
        for (int i = 0; i < SMALLER; i++) {
            glowViews[i].close();
            glow[i].close();
        }
    }

    /** Changes a finished picture. */
    public void develop(RenderTarget target, ScreenLook look, Bloom bloom) {
        resize(target);
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToTexture(target.getColorTexture(), copy, 0, 0, 0, 0, 0, width, height);
        if (bloom.strength > 0.0f) {
            pass(encoder, pick, glowViews[0], look, bloom, true);
            FxRenderer.blur(encoder, glowViews, i -> side(width, i), i -> side(height, i));
        }
        pass(encoder, show, target.getColorTextureView(), look, bloom, false);
    }

    /** What is on a picture now; it lasts until something else is asked for here. */
    GpuTextureView still(RenderTarget target) {
        resize(target);
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(target.getColorTexture(), copy, 0, 0, 0, 0, 0, width, height);
        return copyView;
    }

    /** A soft copy of what is on a picture now, as amounts of light four times over; it lasts until the next one is made. */
    public GpuTextureView soften(RenderTarget target) {
        resize(target);
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToTexture(target.getColorTexture(), copy, 0, 0, 0, 0, 0, width, height);
        pass(encoder, pick, glowViews[0], new ScreenLook(), new Bloom(0.0f, 1.0f, 1.0f), true);
        FxRenderer.blur(encoder, glowViews, i -> side(width, i), i -> side(height, i));
        return glowViews[1];
    }

    private void pass(CommandEncoder encoder, RenderPipeline pipeline, GpuTextureView to, ScreenLook look, Bloom bloom, boolean source) {
        float[][] rows = look.rows();
        ByteBuffer block = MemoryUtil.memAlloc(80).order(ByteOrder.nativeOrder());
        GpuBufferSlice slice;
        try {
            for (float[] row : rows) {
                for (float v : row) {
                    block.putFloat(v);
                }
            }
            block.putFloat((float) Math.pow(2.0, look.exposure)).putFloat(look.curve()).putFloat(source ? 0.0f : bloom.strength).putFloat(source ? 1.0f : 0.0f);
            block.putFloat(bloom.from).putFloat(bloom.of).putFloat(0.0f).putFloat(0.0f).flip();
            slice = encoder.transientMemory().uploadGpu(block, 256, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(block);
        }
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        // Its own source cannot be bound while it is drawn into.
        GpuTextureView glowing = source || bloom.strength <= 0.0f ? copyView : glowViews[1];
        try (RenderPass pass = encoder.createRenderPass(() -> "halo picture", to, Optional.<Vector4fc>empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            pass.setUniform("Picture", copyView, sampler);
            pass.setUniform("Glowing", glowing, sampler);
            pass.setUniform("HaloGrade", slice);
            pass.draw(3, 1, 0, 0);
        }
    }
}
