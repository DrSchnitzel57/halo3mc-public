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
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.arena.HaloBlock;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

/** The materials of Halo's building blocks and what draws them. */
public final class BlockMaterials {
    private static final VertexFormat FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGBA8_SNORM)
            .addAttribute("Tangent", GpuFormat.RGBA8_SNORM)
            .addAttribute("Light", GpuFormat.RGBA8_UNORM)
            .build();
    /** So many whole numbers make a corner. */
    private static final int CORNER = 8;
    private static final String[] SAMPLERS = {"BaseMap", "DetailMap", "DetailMap2", "MaskMap", "BumpMap", "BumpDetailMap", "IllumMap", "IllumMapA",
            "IllumMapB", "OcclusionMap"};
    private static RenderPipeline pipeline;
    private static HaloMaterial[] materials;
    private static int[] spreads;

    private BlockMaterials() {
    }

    public static void register() {
        BindGroupLayout.Builder look = BindGroupLayout.builder().withUniform("HaloBlocks", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloFrame", UniformType.UNIFORM_BUFFER).withUniform("HaloMaterial", UniformType.UNIFORM_BUFFER);
        for (String s : SAMPLERS) {
            look.withUniform(s, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        pipeline = RenderPipelines.register(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_block"))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_block"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_model"))
                .withShaderDefine("HALO_BLOCK")
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
                .withBindGroupLayout(look.build())
                .withVertexBinding(0, FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .withCull(true)
                .build());
    }

    /** Reads what the converter wrote about them; blocks without a material are not drawn. */
    private static void read() {
        if (materials != null) {
            return;
        }
        materials = new HaloMaterial[HaloBlock.ALL.size()];
        spreads = new int[materials.length];
        java.util.Arrays.fill(spreads, 4);
        try {
            byte[] file = HaloFiles.read("maps/blocks.json");
            if (file == null) {
                return;
            }
            for (JsonElement e : JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonArray()) {
                JsonObject row = e.getAsJsonObject();
                for (HaloBlock b : HaloBlock.ALL) {
                    if (b.name.equals(row.get("name").getAsString())) {
                        materials[b.number] = new HaloMaterial(row.getAsJsonObject("material"));
                        spreads[b.number] = row.get("spread").getAsInt();
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: how blocks look cannot be read", e);
        }
    }

    public static void forget() {
        materials = null;
    }

    /** Over how many blocks its picture reaches. */
    public static int spread(HaloBlock block) {
        read();
        return spreads[block.number];
    }

    /** A single block, by itself, for a hand or a chest; null when the files do not say how it looks. */
    public static HaloLook look(HaloBlock block, dev.halo3mc.arena.Form form) {
        read();
        if (materials[block.number] == null) {
            return null;
        }
        int corners = 0, runs = 0;
        for (var f : form.faces) {
            corners += f.corners.length / 3;
            runs += f.corners.length / 3 - 2;
        }
        ByteBuffer v = ByteBuffer.allocate(corners * HaloModel.VERTEX_BYTES).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        ByteBuffer t = ByteBuffer.allocate(runs * 6).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        float[] corner = new float[11];
        int first = 0;
        for (var f : form.faces) {
            int n = f.corners.length / 3;
            for (int i = 0; i < n; i++) {
                corner(f, i, 0, 0, 0, 0, 0, 0, spreads[block.number], corner);
                for (int k = 0; k < 5; k++) {
                    v.putFloat(corner[k]);
                }
                for (int k = 5; k < 8; k++) {
                    v.putShort((short) Math.round(corner[k] * 32767.0f));
                }
                v.putShort((short) 0);
                for (int k = 8; k < 11; k++) {
                    v.putShort((short) Math.round(corner[k] * 32767.0f));
                }
                v.putShort((short) -32767);
                v.putInt(0).put((byte) 255).put((byte) 0).put((byte) 0).put((byte) 0);
                for (int k = 5; k < 8; k++) {
                    v.put((byte) Math.round(corner[k] * 127.0f));
                }
                v.put((byte) 127);
            }
            for (int i = 2; i < n; i++) {
                t.putShort((short) first).putShort((short) (first + i - 1)).putShort((short) (first + i));
            }
            first += n;
        }
        return HaloLook.of(HaloModel.of(block.name + "/" + form.number, materials[block.number], v.flip(), t.flip()));
    }

    /**
     * Where one corner of a block's face is, which part of the picture lies there, and which way it runs.
     *
     * @param x  the block within its section, @param ox the section in the world
     * @param to place, texture place, normal, tangent
     */
    public static void corner(dev.halo3mc.arena.Form.Face f, int i, int x, int y, int z, int ox, int oy, int oz, int spread, float[] to) {
        float ax = Math.abs(f.nx), ay = Math.abs(f.ny), az = Math.abs(f.nz);
        int most = ay >= ax && ay >= az ? 1 : ax >= az ? 0 : 2;
        // The picture runs along the world, never mirrored, and upright on walls.
        float ux = most == 1 || most == 2 ? most == 2 && f.nz < 0 ? -1 : 1 : 0;
        float uz = most == 0 ? f.nx > 0 ? -1 : 1 : 0;
        float vy = most == 1 ? 0 : -1;
        float vz = most == 1 ? f.ny > 0 ? 1 : -1 : 0;
        float dot = ux * f.nx + uz * f.nz;
        float tx = ux - f.nx * dot, ty = -f.ny * dot, tz = uz - f.nz * dot;
        float l = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
        float px = x + f.corners[i * 3], py = y + f.corners[i * 3 + 1], pz = z + f.corners[i * 3 + 2];
        float wx = Math.floorMod(ox, spread) + px, wy = Math.floorMod(oy, spread) + py, wz = Math.floorMod(oz, spread) + pz;
        to[0] = px;
        to[1] = py;
        to[2] = pz;
        to[3] = (ux * wx + uz * wz) / spread;
        to[4] = (vy * wy + vz * wz) / spread;
        to[5] = f.nx;
        to[6] = f.ny;
        to[7] = f.nz;
        to[8] = tx / l;
        to[9] = ty / l;
        to[10] = tz / l;
    }

    // ------------------------------------------------------------------ what is drawn

    /** Faces being put together, sorted by what they are made of. */
    public static final class Corners {
        private final IntArrayList[] corners = new IntArrayList[HaloBlock.ALL.size()];
        private final IntArrayList[] runs = new IntArrayList[corners.length];
        private IntArrayList to;

        /** The next corners are of one face of this many. */
        public void face(HaloBlock block, int count) {
            int n = block.number;
            if (corners[n] == null) {
                corners[n] = new IntArrayList();
                runs[n] = new IntArrayList();
            }
            to = corners[n];
            int first = to.size() / CORNER;
            for (int i = 2; i < count; i++) {
                runs[n].add(first);
                runs[n].add(first + i - 1);
                runs[n].add(first + i);
            }
        }

        /** @param c place, texture place, normal, tangent; @param light lamps, sky, openness and whether the block's edges show, a byte each */
        public void corner(float[] c, int light) {
            for (int i = 0; i < 5; i++) {
                to.add(Float.floatToRawIntBits(c[i]));
            }
            to.add(packed(c[5], c[6], c[7], 0));
            to.add(packed(c[8], c[9], c[10], -127));
            to.add(light);
        }

        private static int packed(float x, float y, float z, int w) {
            return Math.round(x * 127) & 255 | (Math.round(y * 127) & 255) << 8 | (Math.round(z * 127) & 255) << 16 | (w & 255) << 24;
        }

        public boolean isEmpty() {
            for (IntArrayList l : runs) {
                if (l != null) {
                    return false;
                }
            }
            return true;
        }
    }

    private record Run(int block, int start, int count) {
    }

    /** The faces of one section on the graphics card. */
    public static final class Section implements AutoCloseable {
        private final int x;
        private final int y;
        private final int z;
        private final GpuBuffer vertices;
        private final GpuBuffer indices;
        private final List<Run> runs = new ArrayList<>();
        private int origin;

        public Section(int x, int y, int z, Corners made) {
            this.x = x;
            this.y = y;
            this.z = z;
            int corners = 0, count = 0;
            for (int i = 0; i < made.corners.length; i++) {
                corners += made.corners[i] == null ? 0 : made.corners[i].size();
                count += made.runs[i] == null ? 0 : made.runs[i].size();
            }
            ByteBuffer v = MemoryUtil.memAlloc(corners * 4), t = MemoryUtil.memAlloc(count * 4);
            try {
                int first = 0, start = 0;
                for (int i = 0; i < made.corners.length; i++) {
                    if (made.corners[i] == null) {
                        continue;
                    }
                    IntArrayList c = made.corners[i], r = made.runs[i];
                    for (int k = 0; k < c.size(); k++) {
                        v.putInt(c.getInt(k));
                    }
                    for (int k = 0; k < r.size(); k++) {
                        t.putInt(r.getInt(k) + first);
                    }
                    runs.add(new Run(i, start, r.size()));
                    first += c.size() / CORNER;
                    start += r.size();
                }
                vertices = RenderSystem.getDevice().createBuffer(() -> "halo blocks", GpuBuffer.USAGE_VERTEX, v.flip());
                indices = RenderSystem.getDevice().createBuffer(() -> "halo blocks", GpuBuffer.USAGE_INDEX, t.flip());
            } finally {
                MemoryUtil.memFree(v);
                MemoryUtil.memFree(t);
            }
        }

        @Override
        public void close() {
            vertices.close();
            indices.close();
        }
    }

    /** Draws the blocks of a level. */
    public static final class Drawer {
        private final List<Section> shown = new ArrayList<>();
        private final HaloTextures.Entry[][] pictures = new HaloTextures.Entry[HaloBlock.ALL.size()][];
        private final int[][] frames = new int[pictures.length][];
        private final int[] blockOf = new int[pictures.length];
        private final float[] scratch = new float[HaloMaterial.VECTORS * 4];
        private GpuBufferSlice blockSlice;
        private GpuBufferSlice frameSlice;
        private ByteBuffer uniforms = org.lwjgl.BufferUtils.createByteBuffer(0);
        private ByteBuffer positions = org.lwjgl.BufferUtils.createByteBuffer(0);
        private GpuBufferSlice origins;
        private GpuBufferSlice transforms;
        public int lastDraws;

        /** Once a picture, outside of any drawing. */
        public void prepare(Iterable<Section> all, Vec3 eye, Matrix4f seen, double far) {
            shown.clear();
            read();
            FrustumIntersection view = new FrustumIntersection(seen, false);
            for (Section s : all) {
                float ox = (float) (s.x - eye.x), oy = (float) (s.y - eye.y), oz = (float) (s.z - eye.z);
                double dx = Math.max(0, Math.max(ox, -ox - 16)), dz = Math.max(0, Math.max(oz, -oz - 16));
                if (dx * dx + dz * dz < far * far && view.testAab(ox, oy, oz, ox + 16, oy + 16, oz + 16)) {
                    shown.add(s);
                }
            }
            if (shown.isEmpty()) {
                return;
            }
            // Near ones first: what they hide need not be worked out.
            shown.sort(java.util.Comparator.comparingDouble(s -> eye.distanceToSqr(s.x + 8, s.y + 8, s.z + 8)));
            HaloTextures.upload();
            int stride = Math.max(RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment(), 16);
            int each = (HaloMaterial.BLOCK_BYTES + stride - 1) / stride * stride;
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            java.util.Arrays.fill(blockOf, -1);
            if (uniforms.capacity() < each * blockOf.length) {
                uniforms = org.lwjgl.BufferUtils.createByteBuffer(each * blockOf.length);
            }
            if (positions.capacity() < stride * shown.size()) {
                positions = org.lwjgl.BufferUtils.createByteBuffer(stride * (shown.size() + 32));
            }
            ByteBuffer blocks = uniforms.clear();
            ByteBuffer places = positions.clear().limit(stride * shown.size());
            double seconds = System.nanoTime() / 1.0e9 % 86400.0;
            try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                ByteBuffer frame = stack.malloc(HaloLighting.BYTES);
                int next = 0;
                for (int i = 0; i < shown.size(); i++) {
                    Section s = shown.get(i);
                    s.origin = i * stride;
                    places.putFloat(s.origin, (float) (s.x - eye.x)).putFloat(s.origin + 4, (float) (s.y - eye.y))
                            .putFloat(s.origin + 8, (float) (s.z - eye.z));
                    for (Run r : s.runs) {
                        HaloMaterial m = materials[r.block];
                        if (m == null || blockOf[r.block] >= 0) {
                            continue;
                        }
                        blockOf[r.block] = next * each;
                        blocks.position(next++ * each);
                        if (pictures[r.block] == null || pictures[r.block].length != m.slots.length) {
                            pictures[r.block] = new HaloTextures.Entry[m.slots.length];
                            frames[r.block] = new int[m.slots.length];
                        }
                        int gamma = 0;
                        for (int k = 0; k < m.slots.length; k++) {
                            HaloTextures.Entry e = m.slots[k] == null ? HaloTextures.standIn(k) : HaloTextures.get(m.slots[k]);
                            e = e.ready() ? e : e.failed ? HaloTextures.missing(m.holds(k), m.blend) : HaloTextures.loading(m.holds(k), m.blend);
                            pictures[r.block][k] = e;
                            gamma |= e.gamma ? 1 << k : 0;
                        }
                        m.write(blocks, 0, 0, gamma, null, HaloInputs.REST, seconds, frames[r.block], scratch);
                    }
                }
                blocks.position(0).limit(each * Math.max(next, 1));
                blockSlice = encoder.transientMemory().uploadGpu(blocks, stride, GpuBuffer.USAGE_UNIFORM);
                HaloLighting.write(frame);
                frameSlice = encoder.transientMemory().uploadGpu(frame.flip(), stride, GpuBuffer.USAGE_UNIFORM);
                origins = encoder.transientMemory().uploadGpu(places, stride, GpuBuffer.USAGE_UNIFORM);
            }
            transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy());
        }

        public void draw(RenderPass pass, GpuTextureView lightmap) {
            lastDraws = 0;
            if (shown.isEmpty()) {
                return;
            }
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.setUniform("Sampler2", lightmap, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("HaloFrame", frameSlice);
            int worn = -1;
            for (Section s : shown) {
                pass.setUniform("HaloBlocks", origins.slice(s.origin, 16));
                pass.setVertexBuffer(0, s.vertices.slice());
                pass.setIndexBuffer(s.indices, IndexType.INT);
                for (Run r : s.runs) {
                    if (blockOf[r.block] < 0) {
                        continue;
                    }
                    if (worn != r.block) {
                        worn = r.block;
                        pass.setUniform("HaloMaterial", blockSlice.slice(blockOf[worn], HaloMaterial.BLOCK_BYTES));
                        HaloMaterial.Slot[] slots = materials[worn].slots;
                        for (int k = 0; k < slots.length; k++) {
                            GpuSampler how = slots[k] == null ? HaloTextures.sampler(false, false) : HaloTextures.sampler(slots[k].clampX(), slots[k].clampY());
                            pass.setUniform(SAMPLERS[k], pictures[worn][k].view(frames[worn][k]), how);
                        }
                    }
                    pass.drawIndexed(r.count, 1, r.start, 0, 0);
                    lastDraws++;
                }
            }
        }
    }
}
