package dev.halo3mc.client.map;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.client.model.HaloTextures;
import java.nio.ByteBuffer;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryUtil;

/** Halo's mist in patches, laid over a finished picture of a level by how far away everything in it is. */
public final class MapMist {
    private static final int BLOCK = 16 * 3;
    private static RenderPipeline pipeline;
    private static GpuTexture behind;
    private static GpuTextureView behindView;
    private static int width;
    private static int height;

    private static Vec3 eye = Vec3.ZERO;
    private static double gone;

    private MapMist() {
    }

    public static void register() {
        BindGroupLayout look = BindGroupLayout.builder().withUniform("HaloMap", UniformType.UNIFORM_BUFFER).withUniform("HaloMist", UniformType.UNIFORM_BUFFER)
                .withUniform("Behind", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Patches", UniformType.COMBINED_IMAGE_SAMPLER).build();
        pipeline = RenderPipelines.register(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_mist"))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_mist"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_mist"))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(look)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(Optional.empty())
                .withCull(false)
                .build());
    }

    static void draw(RenderTarget target, GpuTextureView depth, GpuBufferSlice map, MapThings.Mist mist) {
        HaloTextures.Entry patches = HaloTextures.get(mist.picture());
        if (!patches.ready()) {
            return;
        }
        if (behind == null || width != target.width || height != target.height) {
            if (behind != null) {
                behindView.close();
                behind.close();
            }
            width = target.width;
            height = target.height;
            behind = RenderSystem.getDevice().createTexture(() -> "halo behind the mist", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    target.getColorTexture().getFormat(), width, height, 1, 1);
            behindView = RenderSystem.getDevice().createTextureView(behind);
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToTexture(target.getColorTexture(), behind, 0, 0, 0, 0, 0, width, height);
        // The sheets keep their places as the camera goes ahead through them; turning it moves none.
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Vector3f ahead = new Vector3f(0.0f, 0.0f, -1.0f).rotate(camera.rotation());
        Vec3 went = camera.position().subtract(eye);
        eye = camera.position();
        if (went.lengthSqr() < 64.0) {
            gone += (went.x * ahead.x + went.y * ahead.y + went.z * ahead.z) / mist.apart();
        }
        float first = (float) (1.0 - (gone - Math.floor(gone)));
        ByteBuffer block = MemoryUtil.memAlloc(BLOCK);
        GpuBufferSlice slice;
        try {
            double seconds = System.nanoTime() / 1.0e9 % 36000.0;
            block.putFloat(1.0f / mist.repeat()).putFloat(mist.apart()).putFloat(mist.fade()).putFloat(mist.dense());
            block.putFloat(mist.full()).putFloat(mist.thins()).putFloat(first).putFloat(0.0f);
            for (int i = 0; i < 3; i++) {
                // It repeats, so that only what is left over counts.
                block.putFloat((float) (mist.wind()[i] * seconds % (mist.repeat() * 60.0)));
            }
            block.putFloat(0.0f).flip();
            slice = encoder.transientMemory().uploadGpu(block, 256, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(block);
        }
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy());
        var exact = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (RenderPass pass = encoder.createRenderPass(() -> "halo mist", target.getColorTextureView(), Optional.<Vector4fc>empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.setUniform("HaloMap", map);
            pass.setUniform("HaloMist", slice);
            pass.setUniform("Behind", behindView, exact);
            pass.setUniform("SceneDepth", depth, exact);
            pass.setUniform("Patches", patches.view(0), HaloTextures.sampler(false, false));
            pass.draw(3, 1, 0, 0);
        }
    }
}
