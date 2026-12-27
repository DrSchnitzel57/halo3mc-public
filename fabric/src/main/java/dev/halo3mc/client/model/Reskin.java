package dev.halo3mc.client.model;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import dev.halo3mc.Halo3Mod;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;

/** Draws some of a picture's models once more with a shader of their own: camouflage, the shimmer of a shield. */
final class Reskin {
    /** What a shader is told about each model: its first bone, then whatever it wants. */
    private static final int BLOCK = 256;

    /** @param own what the shader wants to know, after the number of the first bone */
    private record Worn(HaloModelFeature.Submit submit, boolean hand, float[] own) { }

    private final List<Worn> all = new ArrayList<>();
    private final TexelBuffers buffers = new TexelBuffers();

    /** A pipeline without its colours and depth. */
    static RenderPipeline.Builder pipeline(String name, String... pictures) {
        BindGroupLayout.Builder layout = BindGroupLayout.builder().withUniform("HaloOwn", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloScene", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT);
        for (String picture : pictures) {
            layout.withUniform(picture, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/" + name))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/" + name))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/" + name))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(layout.build())
                .withVertexBinding(0, HaloModelFeature.FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(true);
    }

    void add(HaloModelFeature.Submit submit, boolean hand, float... own) {
        all.add(new Worn(submit, hand, own));
    }

    void clear() {
        all.clear();
    }

    boolean any(boolean hand) {
        for (Worn w : all) {
            if (w.hand() == hand) {
                return true;
            }
        }
        return false;
    }

    /** Draws what is in the world or in the hands, and forgets it. */
    void draw(CommandEncoder encoder, boolean hand, RenderPipeline pipeline, RenderPassDescriptor onto, Consumer<RenderPass> pictures) {
        List<Worn> now = all.stream().filter(w -> w.hand() == hand).toList();
        all.removeAll(now);
        ByteBuffer bones = MemoryUtil.memAlloc(now.stream().mapToInt(w -> w.submit().bones() * 48).sum()).order(ByteOrder.nativeOrder());
        ByteBuffer blocks = MemoryUtil.memCalloc(now.size() * BLOCK).order(ByteOrder.nativeOrder());
        GpuBuffer scene;
        GpuBufferSlice places;
        try {
            for (int i = 0; i < now.size(); i++) {
                Worn w = now.get(i);
                blocks.position(i * BLOCK);
                blocks.putFloat(bones.position() / 16);
                for (float v : w.own()) {
                    blocks.putFloat(v);
                }
                bones.asFloatBuffer().put(w.submit().palette(), 0, w.submit().bones() * 12);
                bones.position(bones.position() + w.submit().bones() * 48);
            }
            scene = buffers.take(bones.flip().remaining());
            encoder.writeToBuffer(scene.slice(0, bones.remaining()), bones);
            places = encoder.transientMemory().uploadGpu(blocks.clear(), BLOCK, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(bones);
            MemoryUtil.memFree(blocks);
        }
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy());
        try (RenderPass pass = encoder.createRenderPass(onto)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.setUniform("HaloScene", scene.slice());
            pictures.accept(pass);
            for (int i = 0; i < now.size(); i++) {
                HaloLook look = now.get(i).submit().look();
                pass.setUniform("HaloOwn", places.slice(i * BLOCK, BLOCK));
                pass.setVertexBuffer(0, look.model.vertices().slice());
                pass.setIndexBuffer(look.model.indices(), IndexType.SHORT);
                for (int number : look.meshes) {
                    HaloModel.Mesh mesh = look.model.meshes[number];
                    for (HaloModel.Part part : mesh.parts()) {
                        if (!part.clear()) {
                            pass.drawIndexed(part.indexCount(), 1, part.firstIndex(), mesh.firstVertex(), 0);
                        }
                    }
                }
            }
        }
    }
}
