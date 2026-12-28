package dev.halo3mc.client.model;

import com.google.gson.JsonArray;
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
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.arena.MapGround;
import dev.halo3mc.arena.Terrain;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.joml.FrustumIntersection;
import org.lwjgl.system.MemoryUtil;

/**
 * One of Halo's levels as it looks, or a piece of one: its ground and walls in their own materials, in the light that was
 * baked for them. {@link MapView} draws them.
 */
public final class MapLook implements AutoCloseable {
    private static final VertexFormat FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGBA16_SNORM)
            .addAttribute("Tangent", GpuFormat.RGBA16_SNORM)
            .addAttribute("Map", GpuFormat.RG16_UNORM)
            .build();
    private static final int VERTEX = 40;
    private static final String[] SAMPLERS = {"BaseMap", "DetailMap", "DetailMap2", "MaskMap", "BumpMap", "BumpDetailMap", "IllumMap", "IllumMapA",
            "IllumMapB", "OcclusionMap"};

    /**
     * Something of one material that is drawn at once.
     *
     * @param of the part of a level whose blocks stand for it once they are there, or -1
     */
    private record Part(MapMaterials.Worn worn, int index, int material, boolean early, RenderPipeline pipeline,
                        int start, int count, boolean mapped, boolean clear, boolean mark, int of, float[] box) {
    }

    /** @param again whether how far off it is has been drawn before */
    private record Key(boolean ground, boolean mapped, HaloMaterial.Blend blend, boolean premultiplied, boolean again) {
    }

    private static final VertexFormat WATER = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Whole", GpuFormat.RG32_FLOAT)
            .addAttribute("Local", GpuFormat.RG32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGBA16_SNORM)
            .addAttribute("Tangent", GpuFormat.RGBA16_SNORM)
            .addAttribute("Map", GpuFormat.RG16_UNORM)
            .build();
    private static final int WATER_VERTEX = 56;
    private static RenderPipeline waterPipeline;

    private static final Map<Key, RenderPipeline> PIPELINES = new java.util.HashMap<>();
    /** Only how far off it is: with nothing gone, and with some of it gone. */
    private static RenderPipeline depth, depthCut;

    /** What two of a level's looks share. */
    private static final ExecutorService READERS = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "halo3mc map");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    /** So much more goes to the graphics card this picture. */
    static long budget;

    public final String name;
    /** What has the light maps and the mirrors for it, or null when it has its own. */
    private final MapLook under;
    /** Null again once all of it has been handed over. */
    private CompletableFuture<Read> reading;
    private boolean failed;
    private final MapPlants plants;
    private final MapMirrors mirrors;
    private List<Part> parts = List.of();
    private List<Part> waters = List.of();
    private List<MapMaterials.Worn> worn = List.of();
    /** The blocks each thing of Bungie's hangs on, most of it first. */
    private int[][] fixtures = new int[0][];
    /** The box of blocks those are counted in, low corner and size; null for the whole map's. */
    private int[] box;
    private GpuBuffer waterVertices;
    private GpuBuffer waterIndices;
    private GpuBuffer vertices;
    private GpuBuffer indices;
    private GpuBuffer lights;
    private GpuBuffer gone;
    private GpuTexture probes;
    private GpuTextureView probesView;
    private int probeSize;
    private final Deque<Load> loads = new ArrayDeque<>();
    public int lastDraws;

    /** What is on its way to the graphics card, a bit a picture. */
    private static final class Load {
        final ByteBuffer from;
        final GpuBuffer to;
        /** So many bytes in each row of a texture, 0 for a buffer. */
        final int row;
        int done;

        Load(ByteBuffer from, GpuBuffer to, int row) {
            this.from = from;
            this.to = to;
            this.row = row;
        }
    }

    /** What is unpacked beside the game. */
    private record Read(int[] box, int[][] fixtures, List<Part> parts, List<MapMaterials.Worn> worn, ByteBuffer vertices, ByteBuffer indices, ByteBuffer lit,
                        ByteBuffer probes, int size, List<Part> waters, ByteBuffer waterVertices, ByteBuffer waterIndices) {
        void free() {
            for (ByteBuffer b : new ByteBuffer[] {vertices, indices, lit, probes, waterVertices, waterIndices}) {
                MemoryUtil.memFree(b);
            }
        }
    }

    /** @param under what has its light maps and mirrors, or null when it has its own */
    MapLook(String name, MapLook under, MapMaterials materials) {
        this.name = name;
        this.under = under;
        plants = new MapPlants(name, READERS);
        mirrors = under == null ? new MapMirrors(name, READERS) : null;
        reading = CompletableFuture.supplyAsync(() -> {
            try {
                return read(name, materials);
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: how {} looks cannot be read", name, e);
                return null;
            }
        }, READERS);
    }

    public static void register() {
        BindGroupLayout.Builder plain = MapMirrors.layout(common()).withUniform("HaloMaterial", UniformType.UNIFORM_BUFFER);
        for (String s : SAMPLERS) {
            plain.withUniform(s, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        BindGroupLayout.Builder soil = common().withUniform("HaloGround", UniformType.UNIFORM_BUFFER);
        for (String s : GroundMaterial.SAMPLERS) {
            soil.withUniform(s, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        registerWater();
        MapPlants.register();
        depth = depth("depth", BindGroupLayout.builder().withUniform("HaloMap", UniformType.UNIFORM_BUFFER).build(), false);
        depthCut = depth("depth_cut", BindGroupLayout.builder().withUniform("HaloMap", UniformType.UNIFORM_BUFFER)
                .withUniform("Gone", UniformType.TEXEL_BUFFER, GpuFormat.R32_SINT).build(), true);
        DepthStencilState over = new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 0.5f, 4.0f);
        for (boolean mapped : new boolean[] {false, true}) {
            BindGroupLayout.Builder light = BindGroupLayout.builder();
            BindGroupLayout lit = mapped ? light.withUniform("Probes", UniformType.COMBINED_IMAGE_SAMPLER).build()
                    : light.withUniform("Lights", UniformType.TEXEL_BUFFER, GpuFormat.RGBA16_FLOAT).build();
            String of = mapped ? "_mapped" : "_lit";
            PIPELINES.put(new Key(true, mapped, HaloMaterial.Blend.OPAQUE, false, true), pipeline("ground" + of, "halo_ground", soil.build(), lit, mapped, null, AGAIN));
            BindGroupLayout walls = plain.build();
            PIPELINES.put(new Key(false, mapped, HaloMaterial.Blend.OPAQUE, false, true), pipeline("wall" + of, "halo_model", walls, lit, mapped, null, AGAIN));
            PIPELINES.put(new Key(false, mapped, HaloMaterial.Blend.OPAQUE, false, false), pipeline("wall_holed" + of, "halo_model", walls, lit, mapped, null, null));
            PIPELINES.put(new Key(false, mapped, HaloMaterial.Blend.CLEAR, false, false), pipeline("wall_clear" + of, "halo_model", walls, lit, mapped,
                    BlendFunction.TRANSLUCENT, over));
            PIPELINES.put(new Key(false, mapped, HaloMaterial.Blend.CLEAR, true, false), pipeline("wall_premultiplied" + of, "halo_model", walls, lit, mapped,
                    BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA, over));
            PIPELINES.put(new Key(false, mapped, HaloMaterial.Blend.ADD, false, false), pipeline("wall_add" + of, "halo_model", walls, lit, mapped,
                    new BlendFunction(BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_COLOR, BlendFactor.ZERO, BlendFactor.ONE), over));
            PIPELINES.put(new Key(false, mapped, HaloMaterial.Blend.MULTIPLY, false, false), pipeline("wall_multiply" + of, "halo_model", walls, lit, mapped,
                    new BlendFunction(BlendFactor.DST_COLOR, BlendFactor.ZERO, BlendFactor.ZERO, BlendFactor.ONE), over));
        }
    }

    private static void registerWater() {
        BindGroupLayout.Builder look = BindGroupLayout.builder().withUniform("HaloMap", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloWater", UniformType.UNIFORM_BUFFER).withUniform("Probes", UniformType.COMBINED_IMAGE_SAMPLER);
        for (String s : WaterMaterial.SAMPLERS) {
            look.withUniform(s, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        waterPipeline = RenderPipelines.register(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_map_water"))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_water"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_water"))
                .withShaderDefine("HALO_WHOLE")
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(look.build())
                .withVertexBinding(0, WATER)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withCull(false)
                .build());
    }

    private static BindGroupLayout.Builder common() {
        return BindGroupLayout.builder().withUniform("HaloMap", UniformType.UNIFORM_BUFFER).withUniform("HaloFrame", UniformType.UNIFORM_BUFFER)
                .withUniform("Gone", UniformType.TEXEL_BUFFER, GpuFormat.R32_SINT);
    }

    /** What was drawn by {@link #depth} already. */
    private static final DepthStencilState AGAIN = new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false);

    private static RenderPipeline depth(String name, BindGroupLayout look, boolean cut) {
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_map_" + name))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_map"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_depth"))
                .withShaderDefine("HALO_DEPTH")
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(look)
                .withVertexBinding(0, FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(java.util.Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_NONE))
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .withCull(true);
        if (cut) {
            b.withShaderDefine("HALO_CUT");
        }
        return RenderPipelines.register(b.build());
    }

    private static RenderPipeline pipeline(String name, String shader, BindGroupLayout look, BindGroupLayout light, boolean mapped, BlendFunction blend,
                                           DepthStencilState depth) {
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_map_" + name))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_map"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/" + shader))
                .withShaderDefine("HALO_MAP")
                .withShaderDefine("HALO_PROBE")
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(look)
                .withBindGroupLayout(light)
                .withVertexBinding(0, FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(blend == null ? ColorTargetState.DEFAULT : new ColorTargetState(blend))
                .withDepthStencilState(depth == null ? DepthStencilState.DEFAULT : depth)
                .withCull(true);
        if (!mapped) {
            b.withShaderDefine("HALO_LIT");
        }
        if (depth == AGAIN) {
            b.withShaderDefine("HALO_EARLY");
        }
        return RenderPipelines.register(b.build());
    }

    // ------------------------------------------------------------------ reading

    private static Read read(String name, MapMaterials materials) throws IOException {
        try (InputStream in = HaloFiles.open("maps/" + name + ".look")) {
            if (in == null) {
                throw new IOException("there is none");
            }
            return read(in, materials);
        }
    }

    private static Read read(InputStream in, MapMaterials materials) throws IOException {
        ByteBuffer start = ByteBuffer.wrap(in.readNBytes(8)).order(ByteOrder.LITTLE_ENDIAN);
        if (start.remaining() < 8 || start.getInt() != 0x32504D48) {
            throw new IOException("not a map");
        }
        JsonObject head = JsonParser.parseString(new String(in.readNBytes(start.getInt()), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray looks = head.getAsJsonArray("materials");
        MapMaterials.Worn[] worn = new MapMaterials.Worn[looks.size()];
        for (int i = 0; i < worn.length; i++) {
            worn[i] = looks.get(i).isJsonNull() ? null : materials.of(looks.get(i).getAsJsonObject());
        }
        List<Part> parts = parts(head.getAsJsonArray("parts"), worn, false);
        int vertices = head.get("vertices").getAsInt();
        int indices = head.get("indices").getAsInt();
        int lit = head.get("lit").getAsInt();
        int size = head.getAsJsonArray("map").get(0).getAsInt();
        float[] ranges = HaloFunction.floats(head.getAsJsonArray("ranges"));
        int[][] fixtures = head.has("fixtures") ? head.getAsJsonArray("fixtures").asList().stream().map(e -> whole(e.getAsJsonArray())).toArray(int[][]::new) : new int[0][];
        int[] box = null;
        if (head.has("low")) {
            int[] low = whole(head.getAsJsonArray("low")), wide = whole(head.getAsJsonArray("size"));
            box = new int[] {low[0], low[1], low[2], wide[0], wide[1], wide[2]};
        }
        JsonObject wet = head.getAsJsonObject("water");
        List<Part> waters = parts(wet.getAsJsonArray("parts"), worn, true);
        // These go straight to where the graphics card can take them from: they are too large to lie in the heap as well.
        ByteBuffer ownVertices = Packed.rows(in, vertices, VERTEX);
        Packed.floats(ownVertices, vertices, VERTEX, 0, 3, Packed.PLACE);
        Packed.floats(ownVertices, vertices, VERTEX, 12, 2, Packed.PICTURE);
        ByteBuffer ownIndices = Packed.corners(in, indices), lights = Packed.rows(in, lit, 32);
        ByteBuffer probes = probes(Packed.bytes(in, size * size * 10 / 16, 16), 0, size, ranges);
        parts.removeAll(floor(parts, waters));
        boolean dry = waters.isEmpty();
        return new Read(box, fixtures, parts, java.util.Arrays.stream(worn).filter(java.util.Objects::nonNull).distinct().toList(), ownVertices, ownIndices, lights,
                probes, size, waters, dry ? null : Packed.rows(in, wet.get("vertices").getAsInt(), WATER_VERTEX),
                dry ? null : Packed.corners(in, wet.get("indices").getAsInt()));
    }

    private static int[] whole(JsonArray a) {
        int[] out = new int[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsInt();
        }
        return out;
    }

    /**
     * The floor of the open sea where Bungie's water has ended: it is as black as it is deep, and lies bare. The sky has
     * water of its own for there.
     */
    private static List<Part> floor(List<Part> parts, List<Part> waters) {
        Map<Integer, Float> wide = new java.util.HashMap<>();
        for (Part w : waters) {
            wide.merge(Math.round(w.box[4]), (w.box[3] - w.box[0]) * (w.box[5] - w.box[2]), Float::sum);
        }
        var sea = wide.entrySet().stream().max(Map.Entry.comparingByValue()).orElse(null);
        if (sea == null || sea.getValue() < 100000.0f) {
            return List.of();
        }
        float[] in = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (Part w : waters) {
            in[0] = Math.min(in[0], w.box[0]);
            in[1] = Math.min(in[1], w.box[2]);
            in[2] = Math.max(in[2], w.box[3]);
            in[3] = Math.max(in[3], w.box[5]);
        }
        return parts.stream().filter(p -> p.box[4] < sea.getKey() - 0.5f
                && (p.box[0] < in[0] - 2.0f || p.box[3] > in[2] + 2.0f || p.box[2] < in[1] - 2.0f || p.box[5] > in[3] + 2.0f)).toList();
    }

    private static List<Part> parts(JsonArray all, MapMaterials.Worn[] worn, boolean water) {
        List<Part> out = new ArrayList<>();
        for (JsonElement e : all) {
            JsonObject p = e.getAsJsonObject();
            MapMaterials.Worn w = worn[p.get("material").getAsInt()];
            if (w != null) {
                boolean mapped = water || p.has("map");
                boolean clear = water || p.has("clear");
                boolean mark = p.has("mark");
                boolean soil = w.soil != null;
                boolean premultiplied = w.blend() == HaloMaterial.Blend.CLEAR
                        && (w.thing.flags() & HaloMaterial.FLAG_PREMULTIPLIED) != 0;
                boolean early = w.water == null && (soil || !mark && w.blend() == HaloMaterial.Blend.OPAQUE
                        && (w.thing.flags() & HaloMaterial.FLAG_ALPHA_TEST) == 0);
                RenderPipeline pipeline = PIPELINES.get(new Key(soil, mapped, w.blend(), premultiplied, early && (!clear || mark)));
                out.add(new Part(w, out.size(), p.get("material").getAsInt(), early, pipeline,
                        p.get("start").getAsInt(), p.get("count").getAsInt(), mapped, clear, mark,
                        p.has("part") ? p.get("part").getAsInt() : -1, HaloFunction.floats(p.getAsJsonArray("box"))));
            }
        }
        return out;
    }

    /** Halo's ten packed pictures as four of plain numbers, laid out as quarters of one. */
    private static ByteBuffer probes(byte[] file, int at, int size, float[] ranges) {
        int page = size * size;
        ByteBuffer out = MemoryUtil.memAlloc(page * 4 * 8).order(ByteOrder.nativeOrder());
        // For the constant, the three linear and the brightest light: red, green, blue of each spot.
        float[][] terms = new float[5][];
        IntStream.range(0, 5).forEach(t -> {
            byte[] a = HaloTextureFile.unpack(file, at + page * (t * 2), size, size);
            byte[] b = HaloTextureFile.unpack(file, at + page * (t * 2 + 1), size, size);
            float[] v = new float[page * 3];
            for (int i = 0; i < page; i++) {
                float l = (a[i * 4 + 3] & 255) / 255.0f * ((b[i * 4 + 3] & 255) / 255.0f) * ranges[t];
                for (int c = 0; c < 3; c++) {
                    v[i * 3 + c] = (((a[i * 4 + c] & 255) + (b[i * 4 + c] & 255)) / 255.0f * 2.0f - 2.0f) * l;
                }
            }
            terms[t] = v;
        });
        IntStream.range(0, size).forEach(y -> {
            for (int x = 0; x < size; x++) {
                int i = (y * size + x) * 3;
                put(out, size, x, y, 0, terms[0][i], terms[0][i + 1], terms[0][i + 2], terms[4][i]);
                for (int c = 0; c < 3; c++) {
                    put(out, size, x, y, c + 1, terms[1][i + c], terms[2][i + c], terms[3][i + c], c < 2 ? terms[4][i + c + 1] : 0.0f);
                }
            }
        });
        return out;
    }

    private static void put(ByteBuffer out, int size, int x, int y, int quarter, float r, float g, float b, float a) {
        int at = ((y + (quarter >> 1) * size) * size * 2 + x + (quarter & 1) * size) * 8;
        out.putShort(at, Float.floatToFloat16(r)).putShort(at + 2, Float.floatToFloat16(g)).putShort(at + 4, Float.floatToFloat16(b))
                .putShort(at + 6, Float.floatToFloat16(a));
    }

    /** Brings it to the graphics card, a bit a picture; true once all of it is there. */
    boolean ready() {
        if (failed) {
            return false;
        }
        if (vertices == null) {
            if (!reading.isDone()) {
                return false;
            }
            Read r = reading.join();
            reading = null;
            if (r == null) {
                failed = true;
                return false;
            }
            parts = new ArrayList<>(r.parts);
            // Preserve pipeline grouping. Keep the depth pass in index order for merging adjacent runs.
            depthOrder = parts.stream().filter(Part::early)
                    .sorted(Comparator.comparingInt(Part::start)).toList();
            parts.sort(Comparator.comparing(Part::clear).thenComparing(p -> p.worn.soil != null)
                    .thenComparing(Part::mapped).thenComparing(p -> p.worn.blend())
                    .thenComparing(Part::early)
                    .thenComparingInt(Part::material).thenComparingInt(Part::start));
            worn = r.worn;
            fixtures = r.fixtures;
            box = r.box;
            waters = r.waters;
            vertices = load(r.vertices, GpuBuffer.USAGE_VERTEX);
            indices = load(r.indices, GpuBuffer.USAGE_INDEX);
            lights = load(r.lit, GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER);
            if (!waters.isEmpty()) {
                waterVertices = load(r.waterVertices, GpuBuffer.USAGE_VERTEX);
                waterIndices = load(r.waterIndices, GpuBuffer.USAGE_INDEX);
            }
            gone = buffer(MemoryUtil.memCalloc(64), GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER);
            if (under == null) {
                probeSize = Math.max(r.size * 2, 1);
                probes = RenderSystem.getDevice().createTexture(() -> "halo light of " + name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                        GpuFormat.RGBA16_FLOAT, probeSize, probeSize, 1, 1);
                probesView = RenderSystem.getDevice().createTextureView(probes);
            }
            if (under == null && r.size > 0) {
                loads.add(new Load(r.probes, null, probeSize * 8));
            } else {
                MemoryUtil.memFree(r.probes);
            }
        }
        while (!loads.isEmpty() && budget > 0) {
            Load l = loads.peek();
            int left = l.from.capacity() - l.done;
            int some = (int) Math.min(left, Math.max(budget, 1 << 16));
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            if (l.row > 0) {
                int rows = Math.max(1, some / l.row);
                some = rows * l.row;
                encoder.writeToTexture(probes, l.from.slice(l.done, some), 0, 0, 0, l.done / l.row, probeSize, rows);
            } else {
                encoder.writeToBuffer(l.to.slice(l.done, some), l.from.slice(l.done, some));
            }
            budget -= some;
            l.done += some;
            if (l.done >= l.from.capacity()) {
                MemoryUtil.memFree(l.from);
                loads.remove();
            }
        }
        return loads.isEmpty();
    }

    /** What will hold it, to be filled little by little. */
    private GpuBuffer load(ByteBuffer from, int usage) {
        GpuBuffer to = RenderSystem.getDevice().createBuffer(() -> "halo map", usage | GpuBuffer.USAGE_COPY_DST, (long) from.capacity());
        loads.add(new Load(from, to, 0));
        return to;
    }

    public boolean failed() {
        return failed;
    }

    private boolean whole;

    /** Whether every picture of it is there as well, or known to be missing. */
    boolean whole() {
        if (whole || !ready()) {
            return whole || failed;
        }
        boolean all = plants.whole() & (mirrors == null || mirrors.whole());
        for (MapMaterials.Worn w : worn) {
            all &= w.whole();
        }
        whole = all;
        return whole;
    }

    /** Hands it over and lets go of it. */
    static GpuBuffer buffer(ByteBuffer direct, int usage) {
        try {
            return RenderSystem.getDevice().createBuffer(() -> "halo map", usage | GpuBuffer.USAGE_COPY_DST, direct);
        } finally {
            MemoryUtil.memFree(direct);
        }
    }

    // ------------------------------------------------------------------ drawing

    private final GpuTextureView[] bound = new GpuTextureView[GroundMaterial.SAMPLERS.length];
    private final GpuSampler[] boundSamplers = new GpuSampler[GroundMaterial.SAMPLERS.length];

    private final List<Part> solid = new ArrayList<>();
    /** Signs, cracks and stains: they lie on what is solid. */
    private final List<Part> marks = new ArrayList<>();
    /** For {@link #depth}. */
    private List<Part> depthOrder = List.of();
    private final java.util.BitSet visibleDepth = new java.util.BitSet();
    private final List<Part> through = new ArrayList<>();
    private final List<Part> wet = new ArrayList<>();
    private GpuBufferSlice mapSlice;

    private static boolean seen(Part p, FrustumIntersection view, float ox, float oy, float oz) {
        float[] b = p.box;
        return view.testAab(b[0] + ox, b[1] + oy, b[2] + oz, b[3] + ox, b[4] + oy, b[5] + oz);
    }

    /**
     * Finds what of it is in view.
     *
     * @param there for each part of a level whether its blocks are there, so that it need not be drawn from here
     */
    void gather(FrustumIntersection view, float ox, float oy, float oz, java.util.function.IntPredicate there, MapMaterials materials) {
        solid.clear();
        marks.clear();
        through.clear();
        wet.clear();
        mapSlice = null;
        lastDraws = 0;
        if (!ready() || under != null && !under.ready()) {
            return;
        }
        for (Part p : parts) {
            if ((p.of < 0 || !there.test(p.of)) && seen(p, view, ox, oy, oz)) {
                (p.mark ? marks : p.clear || p.worn.blend() != HaloMaterial.Blend.OPAQUE ? through : solid).add(p);
                materials.ask(p.worn);
            }
        }
        for (Part p : waters) {
            if (seen(p, view, ox, oy, oz)) {
                wet.add(p);
                materials.ask(p.worn);
            }
        }
        plants.prepare(view, ox, oy, oz);
        // Far ones first.
        through.sort(Comparator.comparingDouble(p -> -off(p.box, ox, oy, oz)));
        solid.addAll(marks);
        if (mirrors != null) {
            mirrors.whole();
        }
    }

    MapMirrors mirrors() {
        return under == null ? mirrors : under.mirrors;
    }

    /** Whether anything of it is drawn this picture. */
    boolean seen() {
        return mapSlice != null;
    }

    /**
     * Hands over what is this picture's.
     *
     * @param block the numbers of {@code halo_probe.glsl}, but for the ones that say what is gone
     * @param ground what is left of it, or null when all of it is
     */
    void hand(ByteBuffer block, Terrain ground, CommandEncoder encoder, int stride) {
        if (!loads.isEmpty() || vertices == null || under != null && under.probesView == null) {
            return;
        }
        mask(ground);
        for (int i = 16; i < 48; i += 4) {
            block.putFloat(i, 0.0f);
        }
        if (cut != null) {
            int row = (cut[3] + 31) / 32;
            block.putFloat(16, cut[0]).putFloat(20, cut[1]).putFloat(24, cut[2]).putFloat(28, 1.0f);
            block.putFloat(32, row).putFloat(36, cut[5]).putFloat(40, cut[4]).putFloat(44, row * cut[5] * cut[4]);
        }
        mapSlice = encoder.transientMemory().uploadGpu(block, stride, GpuBuffer.USAGE_UNIFORM);
    }

    /** The box some of whose blocks are gone, or null when all of it is there. */
    private int[] cut;
    private int cutAt = -1;
    private int waited;
    private Terrain cutOf;

    /** Tells the graphics card which blocks are gone, when that has changed. */
    private void mask(Terrain ground) {
        if (ground == cutOf && (ground == null || ground.changes() == cutAt)) {
            return;
        }
        if (ground != null && ground == cutOf && box != null && !ground.changed(cutAt, box)) {
            cutAt = ground.changes(); // that was somewhere else
            return;
        }
        // While stone upon stone breaks once a few pictures is enough.
        if (ground != null && ground == cutOf && cut != null && ground.touched().size() > 2000 && ++waited < 6) {
            return;
        }
        waited = 0;
        cutOf = ground;
        cutAt = ground == null ? -1 : ground.changes();
        cut = null;
        if (ground == null || ground.touched().isEmpty()) {
            return;
        }
        MapGround map = ground.map;
        int[] in = box != null ? box : new int[] {map.lowX, map.lowY, map.lowZ, map.sizeX, map.sizeY, map.sizeZ};
        // Only as much as holds everything that is gone: a whole level would be a hundred megabytes for every stone.
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = -1, y1 = -1, z1 = -1;
        for (var it = ground.touched().iterator(); it.hasNext(); ) {
            long at = it.nextLong();
            int x = BlockPos.getX(at) - in[0], y = BlockPos.getY(at) - in[1], z = BlockPos.getZ(at) - in[2];
            if (x >= 0 && y >= 0 && z >= 0 && x < in[3] && y < in[4] && z < in[5]) {
                x0 = Math.min(x0, x);
                y0 = Math.min(y0, y);
                z0 = Math.min(z0, z);
                x1 = Math.max(x1, x);
                y1 = Math.max(y1, y);
                z1 = Math.max(z1, z);
            }
        }
        if (x1 < 0) {
            return;
        }
        cut = new int[] {in[0] + x0, in[1] + y0, in[2] + z0, x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1};
        int row = (cut[3] + 31) / 32;
        int words = row * cut[5] * cut[4];
        byte[] bits = new byte[(words + (fixtures.length + 31) / 32) * 4];
        for (var it = ground.touched().iterator(); it.hasNext(); ) {
            long at = it.nextLong();
            int x = BlockPos.getX(at) - cut[0], y = BlockPos.getY(at) - cut[1], z = BlockPos.getZ(at) - cut[2];
            if (x >= 0 && y >= 0 && z >= 0 && x < cut[3] && y < cut[4] && z < cut[5]) {
                bits[(y * cut[5] + z) * row * 4 + (x >> 3)] |= (byte) (1 << (x & 7));
            }
        }
        // A thing falls with most of what holds it.
        for (int f = 0; f < fixtures.length; f++) {
            int lost = 0;
            for (int on : fixtures[f]) {
                int x = on % in[3] - x0, z = on / in[3] % in[5] - z0, y = on / in[3] / in[5] - y0;
                if (x >= 0 && y >= 0 && z >= 0 && x < cut[3] && y < cut[4] && z < cut[5]) {
                    lost += bits[(y * cut[5] + z) * row * 4 + (x >> 3)] >> (x & 7) & 1;
                }
            }
            if (lost > 0 && lost * 2 >= fixtures[f].length) {
                bits[words * 4 + (f >> 3)] |= (byte) (1 << (f & 7));
            }
        }
        if (gone.size() < bits.length) {
            gone.close();
            gone = buffer(MemoryUtil.memAlloc(bits.length).put(bits).flip(), GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER);
        } else {
            ByteBuffer direct = MemoryUtil.memAlloc(bits.length);
            direct.put(bits).flip();
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(gone.slice(), direct);
            MemoryUtil.memFree(direct);
        }
    }

    /** Draws how far off what is solid of it is, so that how it looks is worked out once for every spot of the picture. */
    void depth(RenderPass pass, MapMaterials materials, GpuBufferSlice transforms) {
        if (mapSlice == null || solid.isEmpty()) {
            return;
        }
        pass.setPipeline(RenderSystem.getCompiledPipeline(cut == null ? depth : depthCut));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        pass.setUniform("HaloMap", mapSlice);
        if (cut != null) {
            pass.setUniform("Gone", gone.slice());
        }
        pass.setVertexBuffer(0, vertices.slice());
        pass.setIndexBuffer(indices, IndexType.INT);
        visibleDepth.clear();
        for (Part p : solid) {
            visibleDepth.set(p.index);
        }
        for (Part p : depthOrder) {
            if (visibleDepth.get(p.index) && materials.block(p.worn) != null) {
                Runs.add(pass, p.start, p.count);
            }
        }
        lastDraws += Runs.draw(pass);
    }

    /** What grows on it. */
    void green(RenderPass pass, GpuBufferSlice transforms, GpuBufferSlice frame) {
        if (mapSlice != null) {
            lastDraws += plants.draw(pass, transforms, mapSlice, frame, gone);
        }
    }

    /** Draws what is solid of it, or what is seen through. */
    void draw(RenderPass pass, boolean clear, MapMaterials materials, GpuBufferSlice transforms, GpuBufferSlice frame) {
        if (mapSlice == null) {
            return;
        }
        List<Part> all = clear ? through : solid;
        if (clear && !wet.isEmpty()) {
            water(pass, materials, transforms);
        }
        if (all.isEmpty()) {
            return;
        }
        RenderPipeline current = null;
        MapMaterials.Worn worn = null;
        pass.setIndexBuffer(indices, IndexType.INT);
        for (Part p : all) {
            GpuBufferSlice told = materials.block(p.worn);
            if (told == null || p.worn.water != null) {
                continue;
            }
            boolean soil = p.worn.soil != null;
            RenderPipeline pipeline = p.pipeline;
            if (pipeline != current || worn != p.worn) {
                lastDraws += Runs.draw(pass);
            }
            if (pipeline != current) {
                current = pipeline;
                pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", transforms);
                pass.setUniform("HaloMap", mapSlice);
                pass.setUniform("HaloFrame", frame);
                pass.setUniform("Gone", gone.slice());
                if (!soil) {
                    MapMirrors.bind(pass, mirrors());
                }
                if (p.mapped) {
                    pass.setUniform("Probes", under == null ? probesView : under.probesView, HaloTextures.sampler(true, true));
                } else {
                    pass.setUniform("Lights", lights.slice());
                }
                pass.setVertexBuffer(0, vertices.slice());
                java.util.Arrays.fill(bound, null);
                worn = null;
            }
            if (worn != p.worn) {
                worn = p.worn;
                pass.setUniform(soil ? "HaloGround" : "HaloMaterial", told);
                String[] names = soil ? GroundMaterial.SAMPLERS : SAMPLERS;
                for (int s = 0; s < worn.slots.length; s++) {
                    GpuTextureView v = worn.pictures[s].view(worn.frames[s]);
                    GpuSampler how = worn.slots[s] == null ? HaloTextures.sampler(false, false) : HaloTextures.sampler(worn.slots[s].clampX(), worn.slots[s].clampY());
                    if (bound[s] != v || boundSamplers[s] != how) {
                        pass.setUniform(names[s], v, how);
                        bound[s] = v;
                        boundSamplers[s] = how;
                    }
                }
            }
            Runs.add(pass, p.start, p.count);
        }
        lastDraws += Runs.draw(pass);
    }

    private void water(RenderPass pass, MapMaterials materials, GpuBufferSlice transforms) {
        MapMaterials.Worn worn = null;
        for (Part p : wet) {
            GpuBufferSlice told = materials.block(p.worn);
            if (told == null || p.worn.water == null) {
                continue;
            }
            if (worn == null) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(waterPipeline));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", transforms);
                pass.setUniform("HaloMap", mapSlice);
                pass.setUniform("Probes", probesView, HaloTextures.sampler(true, true));
                pass.setVertexBuffer(0, waterVertices.slice());
                pass.setIndexBuffer(waterIndices, IndexType.INT);
            }
            if (worn != p.worn) {
                worn = p.worn;
                pass.setUniform("HaloWater", told);
                for (int s = 0; s < worn.slots.length; s++) {
                    boolean sheet = s == 0 || s >= 5 && s <= 6;
                    pass.setUniform(WaterMaterial.SAMPLERS[s], worn.pictures[s].view(0),
                            HaloTextures.sampler(sheet || worn.slots[s] != null && worn.slots[s].clampX(), sheet || worn.slots[s] != null && worn.slots[s].clampY()));
                }
            }
            pass.drawIndexed(p.count, 1, p.start, 0, 0);
            lastDraws++;
        }
    }

    /** How far away a box is, squared. */
    static double off(float[] b, float x, float y, float z) {
        double dx = Math.max(0.0, Math.max(b[0] + x, -(b[3] + x)));
        double dy = Math.max(0.0, Math.max(b[1] + y, -(b[4] + y)));
        double dz = Math.max(0.0, Math.max(b[2] + z, -(b[5] + z)));
        return dx * dx + dy * dy + dz * dz;
    }

    @Override
    public void close() {
        plants.close();
        if (mirrors != null) {
            mirrors.close();
        }
        for (GpuBuffer b : new GpuBuffer[] {vertices, indices, lights, gone, waterVertices, waterIndices}) {
            if (b != null) {
                b.close();
            }
        }
        vertices = null;
        if (probes != null) {
            probesView.close();
            probes.close();
            probesView = null;
        }
        loads.forEach(l -> MemoryUtil.memFree(l.from));
        loads.clear();
        if (reading != null) {
            reading.thenAccept(r -> {
                if (r != null) {
                    r.free();
                }
            });
            reading = null;
        }
        mapSlice = null;
        failed = true;
    }
}
