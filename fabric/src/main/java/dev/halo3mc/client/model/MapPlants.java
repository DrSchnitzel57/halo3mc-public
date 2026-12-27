package dev.halo3mc.client.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.FrustumIntersection;
import org.lwjgl.system.MemoryUtil;

/** What grows and lies about in one of Halo's levels by the thousands. It sways, thins out far away and goes with the block it stands on. */
final class MapPlants implements AutoCloseable {
    private static final VertexFormat FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG16_FLOAT)
            .addAttribute("Light", GpuFormat.RGBA16_FLOAT)
            .addAttribute("Root", GpuFormat.RGBA16_FLOAT)
            .build();
    private static final int VERTEX = 32;
    private static final int BLOCK = 16 * 3;
    /** Bungie had half a gigabyte for everything: these are seen this much farther away. */
    private static final float REACH = 2.2f;
    private static RenderPipeline pipeline;

    /** All of one picture: it starts to thin out so far away and is gone there. */
    private record Kind(HaloTextures.Entry picture, float start, float end) {
    }

    private record Part(int kind, int start, int count, float[] box) {
    }

    private record Read(List<Kind> kinds, List<Part> parts, float[] wind, ByteBuffer vertices, ByteBuffer indices) {
    }

    private CompletableFuture<Read> reading;
    private List<Kind> kinds = List.of();
    private List<Part> parts = List.of();
    private float[] wind = {1.0f, 0.0f, 0.0f, 30.0f};
    private GpuBuffer vertices;
    private GpuBuffer indices;
    private final List<Part> seen = new ArrayList<>();
    private GpuBufferSlice blocks;
    private int stride;

    MapPlants(String map, java.util.concurrent.Executor reader) {
        reading = CompletableFuture.supplyAsync(() -> {
            try (InputStream in = HaloFiles.open("maps/" + map + ".green")) {
                return in == null ? null : read(in);
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: what grows in {} cannot be read", map, e);
                return null;
            }
        }, reader);
    }

    static void register() {
        BindGroupLayout look = BindGroupLayout.builder().withUniform("HaloMap", UniformType.UNIFORM_BUFFER).withUniform("HaloFrame", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloPlants", UniformType.UNIFORM_BUFFER).withUniform("Gone", UniformType.TEXEL_BUFFER, GpuFormat.R32_SINT)
                .withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER).build();
        pipeline = RenderPipelines.register(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_map_plants"))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_plants"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_plants"))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(look)
                .withVertexBinding(0, FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .withCull(false)
                .build());
    }

    private static Read read(InputStream in) throws IOException {
        ByteBuffer start = ByteBuffer.wrap(in.readNBytes(8)).order(ByteOrder.LITTLE_ENDIAN);
        if (start.remaining() < 8 || start.getInt() != 0x32524748) {
            throw new IOException("not what grows somewhere");
        }
        JsonObject head = JsonParser.parseString(new String(in.readNBytes(start.getInt()), StandardCharsets.UTF_8)).getAsJsonObject();
        List<Kind> kinds = new ArrayList<>();
        for (JsonElement e : head.getAsJsonArray("sets")) {
            JsonObject s = e.getAsJsonObject();
            kinds.add(new Kind(HaloTextures.get(s.get("tex").getAsString()), s.get("start").getAsFloat() * REACH, s.get("end").getAsFloat() * REACH));
        }
        List<Part> parts = new ArrayList<>();
        for (JsonElement e : head.getAsJsonArray("parts")) {
            JsonObject p = e.getAsJsonObject();
            parts.add(new Part(p.get("set").getAsInt(), p.get("start").getAsInt(), p.get("count").getAsInt(), HaloFunction.floats(p.getAsJsonArray("box"))));
        }
        int count = head.get("vertices").getAsInt();
        ByteBuffer vertices = Packed.rows(in, count, VERTEX);
        Packed.floats(vertices, count, VERTEX, 0, 3, Packed.PLACE);
        return new Read(kinds, parts, HaloFunction.floats(head.getAsJsonArray("wind")), vertices, Packed.corners(in, head.get("indices").getAsInt()));
    }

    /** Whether all of it is there, or known to be missing. */
    boolean whole() {
        if (reading != null) {
            if (!reading.isDone()) {
                return false;
            }
            Read r = reading.join();
            reading = null;
            if (r != null) {
                kinds = r.kinds;
                parts = r.parts;
                wind = r.wind;
                vertices = MapLook.buffer(r.vertices, GpuBuffer.USAGE_VERTEX);
                indices = MapLook.buffer(r.indices, GpuBuffer.USAGE_INDEX);
            }
        }
        boolean all = true;
        for (Kind k : kinds) {
            all &= k.picture.failed || k.picture.ready();
        }
        return all;
    }

    /** Finds what is near and in view; {@code ox, oy, oz} lead from the camera to the map's zero. */
    void prepare(FrustumIntersection view, float ox, float oy, float oz) {
        seen.clear();
        whole();
        for (Part p : parts) {
            float[] b = p.box;
            Kind k = kinds.get(p.kind);
            if (k.picture.ready() && MapLook.off(b, ox, oy, oz) < k.end * k.end && view.testAab(b[0] + ox, b[1] + oy, b[2] + oz, b[3] + ox, b[4] + oy, b[5] + oz)) {
                seen.add(p);
            }
        }
        if (seen.isEmpty()) {
            return;
        }
        int least = Math.max(RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment(), 16);
        stride = (BLOCK + least - 1) / least * least;
        ByteBuffer out = MemoryUtil.memCalloc(stride * kinds.size());
        try {
            double seconds = System.nanoTime() / 1.0e9 % 7200.0;
            // Gusts drift along with the wind; what they are made of repeats, so far off that nobody can tell.
            double drift = seconds * wind[2] / wind[3] % 1000.0;
            for (int i = 0; i < kinds.size(); i++) {
                Kind k = kinds.get(i);
                out.position(i * stride);
                out.putFloat(k.start).putFloat(k.end).putFloat(k.picture.gamma() ? 1.0f : 0.0f).putFloat((float) (seconds % 1000.0));
                out.putFloat(wind[0]).putFloat(wind[1]).putFloat((float) drift).putFloat(1.0f / wind[3]);
                out.putFloat(0.10f).putFloat(0.30f).putFloat(0.05f).putFloat(0.0f);
            }
            out.position(0).limit(out.capacity());
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            blocks = encoder.transientMemory().uploadGpu(out, stride, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(out);
        }
    }

    int draw(RenderPass pass, GpuBufferSlice transforms, GpuBufferSlice map, GpuBufferSlice frame, GpuBuffer gone) {
        if (seen.isEmpty()) {
            return 0;
        }
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        pass.setUniform("HaloMap", map);
        pass.setUniform("HaloFrame", frame);
        pass.setUniform("Gone", gone.slice());
        pass.setVertexBuffer(0, vertices.slice());
        pass.setIndexBuffer(indices, IndexType.INT);
        int worn = -1;
        int draws = 0;
        for (int i = 0; i < seen.size(); i++) {
            Part p = seen.get(i);
            if (worn != p.kind) {
                worn = p.kind;
                pass.setUniform("HaloPlants", blocks.slice(worn * stride, BLOCK));
                pass.setUniform("Picture", kinds.get(worn).picture.view(0), HaloTextures.sampler(false, false));
            }
            // What follows on one another in the file goes at once.
            int count = p.count;
            while (i + 1 < seen.size() && seen.get(i + 1).kind == p.kind && seen.get(i + 1).start == p.start + count) {
                count += seen.get(++i).count;
            }
            pass.drawIndexed(count, 1, p.start, 0, 0);
            draws++;
        }
        return draws;
    }

    @Override
    public void close() {
        if (vertices != null) {
            vertices.close();
            indices.close();
            vertices = null;
        }
        if (reading != null) {
            reading.thenAccept(r -> {
                if (r != null) {
                    MemoryUtil.memFree(r.vertices);
                    MemoryUtil.memFree(r.indices);
                }
            });
            reading = null;
        }
        parts = List.of();
        seen.clear();
    }
}
