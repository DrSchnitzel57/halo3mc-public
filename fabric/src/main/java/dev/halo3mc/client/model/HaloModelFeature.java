package dev.halo3mc.client.model;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.client.FrameLog;
import dev.halo3mc.client.GpuPass;
import dev.halo3mc.Halo3Mod;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.FeatureRendererRegistry;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderer;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;

/**
 * Draws Halo models. The processor only moves bones: vertices stay on the graphics card, are skinned
 * there, and every creature wearing the same model in the same view goes out in one draw per material.
 */
public final class HaloModelFeature implements FeatureRenderer<HaloModelFeature.Submit> {
    public static final FeatureRendererType<Submit> TYPE = FeatureRendererType.create("Halo Model");
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_model");
    private static final int RECORD_TEXELS = 9;
    private static final String[] SAMPLERS = {"BaseMap", "DetailMap", "DetailMap2", "MaskMap", "BumpMap",
            "BumpDetailMap", "IllumMap", "IllumMapA", "IllumMapB", "OcclusionMap"};

    static final VertexFormat FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGBA16_SNORM)
            .addAttribute("Tangent", GpuFormat.RGBA16_SNORM)
            .addAttribute("Bones", GpuFormat.RGBA8_UINT)
            .addAttribute("Weights", GpuFormat.RGBA8_UNORM)
            .addAttribute("Transfer", GpuFormat.RGBA8_SNORM)
            .build();

    /** The light Bungie baked for the place somebody is in, and what tells the shader about that place. */
    public interface Light {
        /**
         * @param x    where it is wanted, from the camera
         * @param into the 16 numbers {@code halo_probe.glsl} reads
         */
        void at(float x, float y, float z, float[] into);

        /** Null outside of Halo's maps. */
        GpuBufferSlice map();
    }

    private static final Light NONE = new Light() {
        @Override
        public void at(float x, float y, float z, float[] into) {
        }

        @Override
        public GpuBufferSlice map() {
            return null;
        }
    };
    private static Light light = NONE;
    private final float[] probe = new float[16];

    /** @param now the light of the map the camera is in, or null for Minecraft's own */
    public static void light(Light now) {
        light = now == null ? NONE : now;
    }

    /** Draws without whatever light the map around the player has. */
    public static void unlit(Runnable draw) {
        Light before = light;
        light = NONE;
        try {
            draw.run();
        } finally {
            light = before;
        }
    }

    private static final float[] SPOT = new float[16];

    /**
     * Where the brightest light around the camera comes from in one of Halo's maps.
     *
     * @return below 0 outside of them
     */
    static float brightest(org.joml.Vector3f to) {
        float share = brightest(0.0f, 0.0f, 0.0f);
        if (share >= 0.0f) {
            for (int i = 0; i < 3; i++) {
                to.setComponent(i, SPOT[4 + i] * 0.212656f + SPOT[8 + i] * 0.715158f + SPOT[12 + i] * 0.0721856f);
            }
        }
        return share;
    }

    /** How much of what falls on the ground at a place comes from its brightest light; below 0 outside of Halo's maps. */
    static float brightest(float x, float y, float z) {
        if (light.map() == null) {
            return -1.0f;
        }
        java.util.Arrays.fill(SPOT, 0.0f);
        light.at(x, y, z, SPOT);
        float[] weigh = {0.212656f, 0.715158f, 0.0721856f};
        float all = 0.0f, straight = 0.0f, wayX = 0.0f, wayY = 0.0f, wayZ = 0.0f;
        for (int c = 0; c < 3; c++) {
            all += SPOT[c] * weigh[c];
            straight += Math.max(SPOT[3 + 4 * c], 0.0f) * weigh[c];
            wayX += SPOT[4 + 4 * c] * weigh[c];
            wayY += SPOT[5 + 4 * c] * weigh[c];
            wayZ += SPOT[6 + 4 * c] * weigh[c];
        }
        float up = wayY / Math.max((float) Math.sqrt(wayX * wayX + wayY * wayY + wayZ * wayZ), 1e-6f);
        float rest = Math.max(0.886227f * (all - 0.2820948f * straight) + 1.023328f * (wayY - 0.4886025f * up * straight), 0.0f);
        straight *= Math.max(up, 0.0f);
        return straight / Math.max(straight + rest, 1e-6f);
    }

    private static final Map<RenderPipeline, RenderPipeline> PROBED = new java.util.IdentityHashMap<>();
    /** The same for an ordinary world, where {@link dev.halo3mc.client.sky.Round} says what shines in what. */
    private static final Map<RenderPipeline, RenderPipeline> ROUND = new java.util.IdentityHashMap<>();
    private static RenderPipeline solid;
    private static RenderPipeline clear;
    private static RenderPipeline premultiplied;
    private static RenderPipeline add;
    private static RenderPipeline addToPicture;
    private static RenderPipeline multiply;
    /** Only how far off it is, for what is seen through but not into: it hides its own far side. */
    private static RenderPipeline veil;

    /**
     * One creature, weapon or vehicle this frame.
     *
     * @param palette three rows of four floats a bone: bind-pose model space to where it is drawn
     * @param clear   whether this node draws the see-through parts (they come after everything solid)
     */
    public record Submit(HaloLook look, float[] palette, int bones, int blockLight, int skyLight, float fade,
                         HaloInputs inputs, boolean clear) implements SubmitNode {
        @Override
        public FeatureRendererType<? extends SubmitNode> featureType() {
            return TYPE;
        }
    }

    private record Draw(RenderPipeline pipeline, HaloModel model, HaloModel.Mesh mesh, HaloModel.Part part,
                        HaloMaterial material, HaloTextures.Entry[] textures, int[] frames, int block, int count) { }

    private record Batch(HaloModel model, List<Integer> meshes, float variant, boolean clear) { }

    private final List<List<Draw>> groups = new ArrayList<>();
    private final TexelBuffers sceneBuffers = new TexelBuffers();
    private ByteBuffer scene = MemoryUtil.memAlloc(1 << 20);
    private ByteBuffer blocks = MemoryUtil.memAlloc(1 << 18);
    private final float[] scratch = new float[HaloMaterial.VECTORS * 4];
    private GpuBuffer sceneBuffer;
    private GpuBufferSlice blockSlice;
    private GpuBufferSlice frameSlice;
    private GpuBufferSlice transforms;
    private int stride;

    /** Draws and creatures of the last finished pass, for the frame report. */
    public static int lastDraws;
    public static int lastModels;

    /** World feature instance deferred past Iris's G-buffer pass so Halo models composite onto the shaded frame. */
    private static HaloModelFeature deferredWorld;
    private static GpuTextureView deferredLightmap;

    public static void register() {
        RenderPipeline.Snippet shared = RenderPipeline.builder()
                .withVertexShader(SHADER)
                .withFragmentShader(SHADER)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
                .withBindGroupLayout(layout())
                .withVertexBinding(0, FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .withCull(true)
                .buildSnippet();
        DepthStencilState over = new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 0.5f, 4.0f);
        solid = pipeline(shared, "halo_model", null, null);
        clear = pipeline(shared, "halo_model_clear", BlendFunction.TRANSLUCENT, over);
        premultiplied = pipeline(shared, "halo_model_premultiplied", BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA, over);
        // Adding light on a picture that is already gamma encoded: the "screen" blend lands within a shade
        // of adding it before encoding, and bright skies do not blow out behind glass.
        add = pipeline(shared, "halo_model_add", new BlendFunction(BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_COLOR,
                BlendFactor.ZERO, BlendFactor.ONE), over);
        // A picture for a screen is laid over that screen later, so light has to cover what it shines on.
        addToPicture = pipeline(RenderPipeline.builder(shared).withShaderDefine("HALO_PICTURE").buildSnippet(), "halo_model_add_picture",
                new BlendFunction(BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_COLOR, BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_ALPHA), over);
        multiply = pipeline(shared, "halo_model_multiply", new BlendFunction(BlendFactor.DST_COLOR, BlendFactor.ZERO,
                BlendFactor.ZERO, BlendFactor.ONE), over);
        veil = pipeline(RenderPipeline.builder(shared).withColorTargetState(new ColorTargetState(java.util.Optional.empty(), ColorTargetState.WRITE_NONE)).buildSnippet(),
                "halo_model_veil", null, null);
        FeatureRendererRegistry.register(TYPE, HaloModelFeature::new);
        Shadows.register(FORMAT);
        Camo.register();
        Shimmer.register();
    }

    private static BindGroupLayout layout() {
        BindGroupLayout.Builder layout = BindGroupLayout.builder()
                .withUniform("HaloMaterial", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloFrame", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloScene", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT);
        for (String sampler : SAMPLERS) {
            layout.withUniform(sampler, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        return layout.build();
    }

    private static RenderPipeline.Builder own(RenderPipeline.Snippet shared, String name, BlendFunction blend, DepthStencilState depth) {
        RenderPipeline.Builder builder = RenderPipeline.builder(shared)
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/" + name));
        if (blend != null) {
            builder.withColorTargetState(new ColorTargetState(blend));
        }
        if (depth != null) {
            builder.withDepthStencilState(depth);
        }
        return builder;
    }

    private static RenderPipeline pipeline(RenderPipeline.Snippet shared, String name, BlendFunction blend,
                                           DepthStencilState depth) {
        RenderPipeline.Builder builder = own(shared, name, blend, depth);
        RenderPipeline plain = dev.halo3mc.client.GpuPass.build(builder);
        ROUND.put(plain, dev.halo3mc.client.GpuPass.build(own(shared, name + "_round", blend, depth).withShaderDefine("HALO_ROUND")
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("Round", UniformType.COMBINED_IMAGE_SAMPLER).build())));
        PROBED.put(plain, dev.halo3mc.client.GpuPass.build(builder.withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/" + name + "_probed"))
                .withShaderDefine("HALO_PROBE").withShaderDefine("HALO_OWN")
                .withBindGroupLayout(MapMirrors.layout(BindGroupLayout.builder().withUniform("HaloMap", UniformType.UNIFORM_BUFFER)).build())));
        return plain;
    }

    private static RenderPipeline pipelineFor(HaloMaterial material) {
        return switch (material.blend) {
            case OPAQUE -> solid;
            case CLEAR -> (material.flags() & HaloMaterial.FLAG_PREMULTIPLIED) != 0 ? premultiplied : clear;
            case ADD -> dev.halo3mc.client.item.Showcase.on() ? addToPicture : add;
            case MULTIPLY -> multiply;
        };
    }

    // ------------------------------------------------------------------ preparing

    @Override
    public void beginPrepare(FeatureFrameContext context) {
        if (deferredWorld == this) {
            deferredWorld = null;
            deferredLightmap = null;
        }
        scene.clear();
        blocks.clear();
        groups.clear();
        HaloTextures.upload();
        stride = align(HaloMaterial.BLOCK_BYTES, Math.max(16,
                RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment()));
        lastDraws = 0;
        lastModels = 0;
    }

    private static int align(int size, int to) {
        return (size + to - 1) / to * to;
    }

    @Override
    public void prepareGroup(FeatureFrameContext context, List<Submit> submits, boolean translucent) {
        List<Draw> draws = new ArrayList<>();
        groups.add(draws);
        if (submits.isEmpty()) {
            return;
        }
        Map<Batch, List<Submit>> batches = new java.util.LinkedHashMap<>();
        for (Submit s : submits) {
            batches.computeIfAbsent(new Batch(s.look().model, s.look().meshList, s.look().variant, s.clear()),
                    k -> new ArrayList<>()).add(s);
        }
        double seconds = System.nanoTime() / 1e9 % 86400.0;
        for (var batch : batches.entrySet()) {
            Batch key = batch.getKey();
            List<Submit> crowd = batch.getValue();
            lastModels += crowd.size();
            int[] bases = new int[crowd.size()];
            for (int i = 0; i < bases.length; i++) {
                bases[i] = palette(crowd.get(i));
                if (throwing() && !key.clear() && !key.model().path.endsWith("/tower/tower")) { // that is so tall that it would darken whatever is on it
                    Shadows.INSTANCE.add(crowd.get(i), bases[i]);
                }
            }
            int first = texel();
            for (int i = 0; i < bases.length; i++) {
                record(crowd.get(i), bases[i]);
            }
            boolean individual = crowd.stream().anyMatch(s -> !s.inputs().isEmpty());
            for (int number : key.meshes()) {
                HaloModel.Mesh mesh = key.model().meshes[number];
                for (HaloModel.Part part : mesh.parts()) {
                    if (part.clear() != key.clear()) {
                        continue;
                    }
                    HaloMaterial material = key.model().materials[part.material()];
                    // A camera-centred fog card cuts through walls when drawn over the level.
                    if (volumetricMist && material.name.equals("fog_plane")) {
                        continue;
                    }
                    if (material.hologram) {
                        Draw skin = draw(key.model(), mesh, part, material, crowd.getFirst(), first, bases.length, seconds);
                        draws.add(new Draw(veil, skin.model, skin.mesh, skin.part, skin.material, skin.textures, skin.frames, skin.block, skin.count));
                        draws.add(skin);
                    } else if (individual && material.personal) {
                        for (int i = 0; i < bases.length; i++) {
                            draws.add(draw(key.model(), mesh, part, material, crowd.get(i), first + i * RECORD_TEXELS, 1,
                                    seconds));
                        }
                    } else {
                        draws.add(draw(key.model(), mesh, part, material, crowd.getFirst(), first, bases.length,
                                seconds));
                    }
                }
            }
        }
        // What is solid goes by what it is made of; what is seen through as Bungie laid it over each other.
        draws.sort(Comparator.comparingInt((Draw d) -> d.material().blend == HaloMaterial.Blend.OPAQUE ? 0 : d.pipeline() == veil ? 1 : 2)
                .thenComparingInt(d -> d.material().blend == HaloMaterial.Blend.OPAQUE ? System.identityHashCode(d.pipeline()) : 0)
                .thenComparingInt(d -> d.material().blend == HaloMaterial.Blend.OPAQUE ? System.identityHashCode(d.model()) : 0)
                .thenComparingInt(d -> d.material().blend == HaloMaterial.Blend.OPAQUE ? d.part().material() : 0));
        lastDraws += draws.size();
    }

    /** Whether this is the world, whose things throw shadows. */
    private boolean throwing() {
        return seenFrom == null && Shadows.INSTANCE.open();
    }

    private int texel() {
        return scene.position() / 16;
    }

    private int palette(Submit s) {
        int at = texel();
        int floats = s.bones() * 12;
        scene = room(scene, floats * 4 + RECORD_TEXELS * 16);
        scene.asFloatBuffer().put(s.palette(), 0, floats);
        scene.position(scene.position() + floats * 4);
        return at;
    }

    private void record(Submit s, int palette) {
        scene = room(scene, RECORD_TEXELS * 16);
        float[] paint = s.look().paint;
        scene.putFloat(palette).putFloat(s.inputs().mood != null && s.skyLight() > 0.0f ? -1.0f : s.blockLight()).putFloat(s.skyLight()).putFloat(s.fade());
        scene.putFloat(paint[0]).putFloat(paint[1]).putFloat(paint[2]).putFloat(0.0f);
        scene.putFloat(paint[3]).putFloat(paint[4]).putFloat(paint[5]).putFloat(0.0f);
        scene.putFloat(paint[6]).putFloat(paint[7]).putFloat(paint[8]).putFloat(s.look().stripes);
        scene.putFloat(paint[9]).putFloat(paint[10]).putFloat(paint[11]).putFloat(s.look().tinted);
        float[] p = s.palette();
        if (even > 0.0f) {
            java.util.Arrays.fill(probe, 0.0f);
            java.util.Arrays.fill(probe, 0, 3, even * (float) Math.PI / 0.886227f);
        } else {
            light.at(p[3], p[7], p[11], probe);
        }
        if (s.inputs().mood != null) {
            s.inputs().mood.over(probe);
        }
        for (float v : probe) {
            scene.putFloat(v);
        }
    }

    private static ByteBuffer room(ByteBuffer buffer, int bytes) {
        if (buffer.remaining() >= bytes) {
            return buffer;
        }
        int size = Math.max(buffer.capacity() * 2, buffer.position() + bytes);
        int position = buffer.position();
        ByteBuffer larger = MemoryUtil.memRealloc(buffer, size);
        larger.clear().position(position);
        return larger;
    }

    private Draw draw(HaloModel model, HaloModel.Mesh mesh, HaloModel.Part part, HaloMaterial material, Submit sample,
                      int firstRecord, int count, double seconds) {
        HaloTextures.Entry[] textures = new HaloTextures.Entry[HaloMaterial.SLOTS];
        int gamma = 0;
        for (int slot = 0; slot < textures.length; slot++) {
            HaloMaterial.Slot wanted = material.slots[slot];
            HaloTextures.Entry entry;
            if (wanted == null) {
                entry = HaloTextures.standIn(slot);
            } else {
                entry = HaloTextures.get(wanted);
                if (!entry.ready()) {
                    entry = entry.failed ? HaloTextures.missing(material.holds(slot), material.blend) : HaloTextures.loading(material.holds(slot), material.blend);
                }
            }
            textures[slot] = entry;
            if (entry.gamma) {
                gamma |= 1 << slot;
            }
        }
        blocks = room(blocks, stride);
        int block = blocks.position();
        int[] frames = new int[HaloMaterial.SLOTS];
        HaloInputs inputs = sample.inputs();
        inputs.variant = sample.look().variant;
        material.write(blocks, firstRecord, 0, gamma, sample.look().object, inputs, seconds, frames, scratch);
        blocks.position(block + stride);
        return new Draw(pipelineFor(material), model, mesh, part, material, textures, frames, block, count);
    }

    @Override
    public void finishPrepare(FeatureFrameContext context) {
        if (groups.stream().allMatch(List::isEmpty) && (!throwing() || Shadows.INSTANCE.unseen().isEmpty())) {
            return;
        }
        int shadows = -1;
        if (throwing()) {
            for (Submit s : Shadows.INSTANCE.unseen()) {
                Shadows.INSTANCE.add(s, palette(s));
            }
            float[] records = Shadows.INSTANCE.records();
            shadows = texel();
            scene = room(scene, records.length * 4);
            scene.asFloatBuffer().put(records);
            scene.position(scene.position() + records.length * 4);
        }
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        scene.flip();
        sceneBuffer = sceneBuffers.take(scene.remaining());
        if (shadows >= 0) {
            Shadows.INSTANCE.based(shadows, sceneBuffer);
        }
        encoder.writeToBuffer(sceneBuffer.slice(0, scene.remaining()), scene);
        blocks.flip();
        blockSlice = blocks.hasRemaining() ? encoder.transientMemory().uploadGpu(blocks, stride, GpuBuffer.USAGE_UNIFORM) : null;
        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
            ByteBuffer frame = stack.malloc(HaloLighting.BYTES);
            HaloLighting.write(frame);
            frame.flip();
            frameSlice = encoder.transientMemory().uploadGpu(frame, stride, GpuBuffer.USAGE_UNIFORM);
        }
        transforms = RenderSystem.getDynamicUniforms().writeTransform(seenFrom != null ? seenFrom : RenderSystem.getModelViewMatrixCopy());
    }

    // ------------------------------------------------------------------ outside a level

    /** The camera of a scene that is no level; null for the level's own. */
    private org.joml.Matrix4f seenFrom;
    private GpuBufferSlice through;
    /** For such a scene: the air it stands in, as {@link Light#map} has it; null for none. */
    public GpuBufferSlice around;
    /** How much light falls on everything evenly from all around, as it does on skies: 1 shows pictures as they were painted. */
    public float even;
    public boolean volumetricMist;

    /**
     * Draws models by themselves, such as the scene behind the main menu.
     *
     * @param target what to draw on; its depth is used and changed
     * @param view   from the models' space to in front of the camera
     */
    public void paint(com.mojang.blaze3d.pipeline.RenderTarget target, List<Submit> all, org.joml.Matrix4f view) {
        ready(all, view);
        GpuTextureView colorView = target.getColorTextureView();
        GpuTextureView depthView = target.getDepthTextureView();
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "halo stage",
                GpuPass.layout(colorView, depthView), colorView, java.util.Optional.empty(), depthView, java.util.OptionalDouble.empty())) {
            show(pass, null);
        }
    }

    /** The same in two steps: first all that goes to the graphics card, */
    public void ready(List<Submit> all, org.joml.Matrix4f view) {
        seenFrom = view;
        beginPrepare(null);
        prepareGroup(null, all.stream().filter(s -> !s.clear()).toList(), false);
        List<Submit> clear = all.stream().filter(Submit::clear).toList();
        for (Submit s : clear) {
            prepareGroup(null, List.of(s), true); // one after the other, the way they were handed over
        }
        finishPrepare(null);
    }

    /** then the drawing, with a lens of its own or, for null, the one in use. */
    public void show(RenderPass pass, GpuBufferSlice lens) {
        through = lens;
        if (transforms != null) {
            for (int i = 0; i < groups.size(); i++) {
                draw(pass, i, HaloTextures.white().view(0));
            }
        }
        finishExecute(null);
        through = null;
        seenFrom = null;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void executeGroup(FeatureFrameContext context, OitStage stage, RenderPass pass, int group,
                             List<Submit> submits, boolean translucent) {
        if (stage == null) {
            if (dev.halo3mc.client.Compat.irisOverridingPass()) {
                if (!dev.halo3mc.client.Compat.irisRenderingShadowPass() && !groups.get(group).isEmpty()) {
                    deferredWorld = this;
                    deferredLightmap = context.lightmap();
                }
                return;
            }
            FrameLog.begin(FrameLog.Part.MODELS);
            draw(pass, group, context.lightmap());
            FrameLog.count(FrameLog.Part.MODELS, groups.get(group).size());
            FrameLog.end(FrameLog.Part.MODELS);
        }
    }

    /**
     * Composites deferred Halo world models onto {@code target} after Iris finishes its final shader pass,
     * preserving full Halo 3 PBR shading and pixel-exact reverse-Z depth testing against the shaded world.
     */
    public static void flushDeferredWorld(com.mojang.blaze3d.pipeline.RenderTarget target) {
        HaloModelFeature self = deferredWorld;
        GpuTextureView lightmap = deferredLightmap;
        deferredWorld = null;
        deferredLightmap = null;
        if (self == null) {
            return;
        }
        try {
            if (self.transforms != null && !self.groups.isEmpty() && self.groups.stream().anyMatch(g -> !g.isEmpty())) {
                FrameLog.begin(FrameLog.Part.MODELS);
                GpuTextureView colorView = target.getColorTextureView();
                GpuTextureView depthView = target.getDepthTextureView();
                int drawn = 0;
                try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                        () -> "halo models over shaders", GpuPass.layout(colorView, depthView),
                        colorView, java.util.Optional.empty(), depthView, java.util.OptionalDouble.empty())) {
                    for (int i = 0; i < self.groups.size(); i++) {
                        self.draw(pass, i, lightmap);
                        drawn += self.groups.get(i).size();
                    }
                }
                FrameLog.count(FrameLog.Part.MODELS, drawn);
                FrameLog.end(FrameLog.Part.MODELS);
            }
        } finally {
            self.finishExecute(null);
        }
    }

    private void draw(RenderPass pass, int group, GpuTextureView lightmap) {
        List<Draw> draws = groups.get(group);
        if (draws.isEmpty()) {
            return;
        }
        RenderPipeline pipeline = null;
        HaloModel model = null;
        GpuTextureView[] bound = new GpuTextureView[HaloMaterial.SLOTS];
        GpuSampler[] boundSamplers = new GpuSampler[HaloMaterial.SLOTS];
        for (Draw d : draws) {
            if (d.pipeline() != pipeline) {
                pipeline = d.pipeline();
                GpuBufferSlice map = seenFrom == null ? light.map() : around;
                boolean round = map == null && dev.halo3mc.client.sky.Round.ready();
                GpuPass.use(pass, map != null ? PROBED.get(pipeline) : round ? ROUND.get(pipeline) : pipeline);
                RenderSystem.bindDefaultUniforms(pass);
                if (round) {
                    dev.halo3mc.client.sky.Round.bind(pass);
                }
                if (through != null) {
                    pass.setUniform("Projection", through);
                }
                if (map != null) {
                    pass.setUniform("HaloMap", map);
                    MapMirrors.bind(pass, seenFrom == null);
                }
                pass.setUniform("DynamicTransforms", transforms);
                pass.setUniform("Sampler2", lightmap,
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                pass.setUniform("HaloFrame", frameSlice);
                pass.setUniform("HaloScene", sceneBuffer.slice());
                java.util.Arrays.fill(bound, null);
                model = null;
            }
            if (d.model() != model) {
                model = d.model();
                pass.setVertexBuffer(0, model.vertices().slice());
                pass.setIndexBuffer(model.indices(), IndexType.SHORT);
            }
            for (int slot = 0; slot < bound.length; slot++) {
                HaloTextures.Entry entry = d.textures()[slot];
                HaloMaterial.Slot wanted = d.material().slots[slot];
                GpuTextureView view = entry.view(d.frames()[slot]);
                GpuSampler sampler = wanted == null ? HaloTextures.sampler(false, false)
                        : HaloTextures.sampler(wanted.clampX(), wanted.clampY());
                if (bound[slot] != view || boundSamplers[slot] != sampler) {
                    pass.setUniform(SAMPLERS[slot], view, sampler);
                    bound[slot] = view;
                    boundSamplers[slot] = sampler;
                }
            }
            pass.setUniform("HaloMaterial", blockSlice.slice(d.block(), HaloMaterial.BLOCK_BYTES));
            pass.drawIndexed(d.part().indexCount(), d.count(), d.part().firstIndex(), d.mesh().firstVertex(), 0);
        }
    }

    @Override
    public void finishExecute(FeatureFrameContext context) {
        if (deferredWorld == this) {
            return;
        }
        groups.clear();
        transforms = null;
        frameSlice = null;
        blockSlice = null;
        sceneBuffer = null;
    }

    @Override
    public void close() {
        if (scene != null) {
            MemoryUtil.memFree(scene);
            MemoryUtil.memFree(blocks);
            scene = null;
            blocks = null;
        }
        sceneBuffers.close();
    }
}
