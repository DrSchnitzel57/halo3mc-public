package dev.halo3mc.client.fx;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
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
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.GpuPass;
import dev.halo3mc.client.fx.FxTags.Blend;
import dev.halo3mc.client.fx.FxTags.Look;
import dev.halo3mc.client.fx.FxTags.Material;
import dev.halo3mc.client.map.Maps;
import dev.halo3mc.client.model.Camo;
import dev.halo3mc.client.model.HaloLighting;
import dev.halo3mc.client.model.HaloTextures;
import dev.halo3mc.client.model.Shadows;
import dev.halo3mc.client.model.Shimmer;
import dev.halo3mc.client.model.TexelBuffers;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryUtil;

/**
 * Draws what the effects gathered: once over the finished world, and once more over the gun in the
 * player's hands. What shines brighter than white is kept aside and spread as a glow at the end.
 */
public final class FxRenderer {
    public static final FxRenderer INSTANCE = new FxRenderer();
    private static final int BLOCK = 9 * 16;
    private static final String[] MAPS = {"BaseMap", "AlphaMap", "PaletteMap"};

    private static final VertexFormat CORNER = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Colour", GpuFormat.RGBA32_FLOAT)
            .addAttribute("Extra", GpuFormat.RG32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGB32_FLOAT)
            .addAttribute("Light", GpuFormat.RG32_FLOAT)
            .build();
    private static final VertexFormat SHAPE = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Normal", GpuFormat.RGB32_FLOAT)
            .build();

    private enum Kind { FLAT, SOLID, STRIP, THROUGH, THIN, BENDING, BENDING_SOLID, BENDING_STRIP }

    private static final Map<Kind, Map<Blend, RenderPipeline>> PIPELINES = new EnumMap<>(Kind.class);
    private static RenderPipeline spread;
    private static RenderPipeline gather;
    private static RenderPipeline shine;
    private static RenderPipeline thinDepth;
    private static RenderPipeline thinOver;
    private static RenderPipeline cast;
    static RenderPipeline dayMask, day;
    /** Makes a picture half as wide. */
    public static RenderPipeline half;
    private static RenderPipeline bend;

    /** A solid particle's shapes on the graphics card. */
    private record Mesh(GpuBuffer vertices, GpuBuffer indices, int[] firstVertex, int[] firstIndex, int[] indexCount) { }

    private final Map<Look, Mesh> meshes = new IdentityHashMap<>();
    private final TexelBuffers records = new TexelBuffers();
    private GpuTexture depth;
    private GpuTextureView depthView;
    private final GpuTexture[] glow = new GpuTexture[5];
    private final GpuTextureView[] glowViews = new GpuTextureView[5];
    private int width;
    private int height;
    private boolean glowing;
    /** The coarser picture smoke and fire go into when they take the graphics card too long: half as wide and high. */
    private GpuTexture thin, thinGlow, thinDeep;
    private GpuTextureView thinView, thinGlowView, thinDeepView;
    /** How far the picture is moved where, half as wide and high. */
    private GpuTexture bends;
    private GpuTextureView bendsView;
    private boolean coarse;
    private int calm;
    /** For looking at the two side by side: true or false decides, null leaves it to the time it takes. */
    public static Boolean always;
    public int lastDraws;
    public int lastParticles;

    private FxRenderer() {
    }

    // ------------------------------------------------------------------ pipelines

    public static void register() {
        BindGroupLayout layout = BindGroupLayout.builder()
                .withUniform("HaloFrame", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloEffect", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloScene", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
                .withUniform("BaseMap", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("AlphaMap", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("PaletteMap", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .build();
        for (Kind kind : Kind.values()) {
            Map<Blend, RenderPipeline> row = new EnumMap<>(Blend.class);
            for (Blend blend : Blend.values()) {
                if (kind == Kind.THIN ? smoke(blend) : kind.ordinal() < Kind.THROUGH.ordinal() || blend == Blend.ADD) {
                    row.put(blend, pipeline(layout, kind, blend));
                }
            }
            PIPELINES.put(kind, row);
        }
        BindGroupLayout picture = BindGroupLayout.builder()
                .withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("HaloSpread", UniformType.UNIFORM_BUFFER).build();
        spread = screen(picture, "spread", "halo_spread", Optional.empty());
        gather = screen(picture, "gather", "halo_spread", Optional.of(new BlendFunction(BlendFactor.ONE, BlendFactor.ONE)));
        shine = screen(picture, "shine", "halo_shine", Optional.of(new BlendFunction(BlendFactor.ONE,
                BlendFactor.ONE_MINUS_SRC_COLOR, BlendFactor.ZERO, BlendFactor.ONE)));
        BindGroupLayout scene = BindGroupLayout.builder().withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER).build();
        thinDepth = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(id("pipeline/halo_thin_depth"))
                .withVertexShader(Identifier.withDefaultNamespace("core/screentriangle"))
                .withFragmentShader(id("core/halo_thin_depth"))
                .withBindGroupLayout(scene)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(0, new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL))
                .withColorTargetState(1, new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL))
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true))
                .withCull(false));
        BindGroupLayout over = BindGroupLayout.builder()
                .withUniform("Thin", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("ThinGlow", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("ThinDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER).build();
        Optional<BlendFunction> laid = Optional.of(new BlendFunction(BlendFactor.ONE, BlendFactor.SRC_ALPHA, BlendFactor.ZERO, BlendFactor.ONE));
        thinOver = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(id("pipeline/halo_thin"))
                .withVertexShader(Identifier.withDefaultNamespace("core/screentriangle"))
                .withFragmentShader(id("core/halo_thin"))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(over)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(0, new ColorTargetState(laid, ColorTargetState.WRITE_COLOR))
                .withColorTargetState(1, new ColorTargetState(laid, ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(Optional.empty())
                .withCull(false));
        BindGroupLayout lit = BindGroupLayout.builder().withUniform("HaloFrame", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloShadow", UniformType.UNIFORM_BUFFER).withUniform("ShadowNear", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("ShadowWide", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Gel", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Walls", UniformType.COMBINED_IMAGE_SAMPLER).build();
        cast = over("cast", lit);
        dayMask = over("day_mask", BindGroupLayout.builder().withUniform("HaloFrame", UniformType.UNIFORM_BUFFER).withUniform("HaloDay", UniformType.UNIFORM_BUFFER)
                .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Field", UniformType.COMBINED_IMAGE_SAMPLER).build());
        day = over("day", BindGroupLayout.builder().withUniform("HaloFrame", UniformType.UNIFORM_BUFFER).withUniform("HaloDay", UniformType.UNIFORM_BUFFER)
                .withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Mask", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("FarDepth", UniformType.COMBINED_IMAGE_SAMPLER).build());
        half = screen(BindGroupLayout.builder().withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER).build(), "half", "halo_half", Optional.empty());
        bend = screen(BindGroupLayout.builder().withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Bends", UniformType.COMBINED_IMAGE_SAMPLER).build(), "bend", "halo_bend", Optional.empty());
        FxPicture.register();
        // The first explosion must not wait for any of these.
        GpuFormat colour = GpuFormat.RGBA8_UNORM, glows = GpuFormat.RGBA16_FLOAT, deep = GpuFormat.D32_FLOAT;
        PIPELINES.forEach((kind, row) -> row.values().forEach(p -> {
            if (kind == Kind.THIN) {
                GpuPass.expect(p, glows, glows, deep);
            } else if (kind.ordinal() <= Kind.THROUGH.ordinal()) {
                GpuPass.expect(p, colour, glows, deep);
            } else {
                GpuPass.expect(p, glows);
            }
        }));
        GpuPass.expect(thinDepth, glows, glows, deep);
        GpuPass.expect(thinOver, colour, glows);
        GpuPass.expect(bend, colour);
        GpuPass.expect(cast, colour);
        GpuPass.expect(day, colour);
        GpuPass.expect(dayMask, colour);
    }

    /** Something that goes over the whole picture and has to know how the world is seen. */
    private static RenderPipeline over(String name, BindGroupLayout layout) {
        return dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(id("pipeline/halo_" + name))
                .withVertexShader(Identifier.withDefaultNamespace("core/screentriangle"))
                .withFragmentShader(id("core/halo_" + name))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(layout)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(Optional.empty())
                .withCull(false));
    }

    public static GpuBufferSlice block(CommandEncoder encoder, int bytes, java.util.function.Consumer<ByteBuffer> writer) {
        ByteBuffer block = MemoryUtil.memAlloc(bytes).order(ByteOrder.nativeOrder());
        try {
            writer.accept(block);
            return encoder.transientMemory().uploadGpu(block.flip(), 256, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(block);
        }
    }

    /** Lays the shadows of Halo's things over the world, and lets the lamps of effects shine on what Minecraft has drawn. */
    private void cast(CommandEncoder encoder, RenderTarget target) {
        GpuTextureView still = FxPicture.INSTANCE.still(target);
        GpuBufferSlice light = block(encoder, HaloLighting.BYTES, HaloLighting::write);
        GpuBufferSlice shadows = block(encoder, Shadows.BYTES, Shadows.INSTANCE::write);
        if (Shadows.INSTANCE.any()) {
            Shadows.INSTANCE.draw(encoder, shadows);
        }
        var mc = Minecraft.getInstance();
        GpuTextureView walls = FxWalls.picture(encoder, mc.level, HaloLighting.lamps(mc.gameRenderer.mainCamera().position()));
        GpuTextureView colorView = target.getColorTextureView();
        try (RenderPass pass = encoder.createRenderPass(() -> "halo lamps", GpuPass.layout(colorView), colorView, Optional.<Vector4fc>empty())) {
            GpuPass.use(pass, cast);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("HaloFrame", light);
            pass.setUniform("HaloShadow", shadows);
            pass.setUniform("ShadowNear", Shadows.INSTANCE.picture(0), Shadows.sampler());
            pass.setUniform("ShadowWide", Shadows.INSTANCE.picture(1), Shadows.sampler());
            pass.setUniform("Picture", still, exact());
            pass.setUniform("SceneDepth", depthView, exact());
            pass.setUniform("Walls", walls, exact());
            pass.setUniform("Gel", HaloTextures.get("objects/characters/masterchief/bitmaps/flashlight_gel").view(0), HaloTextures.sampler(true, true));
            pass.draw(3, 1, 0, 0);
        }
    }

    /** Whether any lamp is on that somebody could see shine. */
    private static boolean lamps() {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        org.joml.Vector3f ahead = new org.joml.Vector3f(0.0f, 0.0f, -1.0f).rotate(camera.rotation());
        for (FxLights.Light l : FxLights.INSTANCE.lights) {
            double x = l.x() - camera.position().x, y = l.y() - camera.position().y, z = l.z() - camera.position().z;
            if (x * x + y * y + z * z < 160.0 * 160.0 && x * ahead.x + y * ahead.y + z * ahead.z > -l.reach()) {
                return true;
            }
        }
        return false;
    }

    /** What can be drawn in a coarser picture and laid over the full one as a whole. */
    private static boolean smoke(Blend blend) {
        return blend == Blend.ADD || blend == Blend.ADD_ALPHA || blend == Blend.ALPHA || blend == Blend.PREMULTIPLIED;
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, name);
    }

    static RenderPipeline screen(BindGroupLayout layout, String name, String shader, Optional<BlendFunction> blend) {
        return dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(id("pipeline/halo_" + name))
                .withVertexShader(Identifier.withDefaultNamespace("core/screentriangle"))
                .withFragmentShader(id("core/" + shader))
                .withBindGroupLayout(layout)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(blend, ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(Optional.empty())
                .withCull(false));
    }

    private static BlendFunction function(Blend blend) {
        BlendFactor from = switch (blend) {
            case ADD, MAXIMUM, PREMULTIPLIED -> BlendFactor.ONE;
            case ADD_ALPHA, ALPHA -> BlendFactor.SRC_ALPHA;
            case INVERSE_ALPHA -> BlendFactor.ONE_MINUS_SRC_ALPHA;
            case MULTIPLY, MULTIPLY_TWICE, MULTIPLY_ADD -> BlendFactor.DST_COLOR;
            case OPAQUE -> BlendFactor.ONE;
        };
        BlendFactor to = switch (blend) {
            case ADD, ADD_ALPHA, MULTIPLY_ADD, MAXIMUM -> BlendFactor.ONE;
            case ALPHA, PREMULTIPLIED -> BlendFactor.ONE_MINUS_SRC_ALPHA;
            case INVERSE_ALPHA -> BlendFactor.SRC_ALPHA;
            case MULTIPLY_TWICE -> BlendFactor.SRC_COLOR;
            case MULTIPLY, OPAQUE -> BlendFactor.ZERO;
        };
        // The picture's own alpha stays as it was.
        return new BlendFunction(from, to, BlendFactor.ZERO, BlendFactor.ONE);
    }

    private static RenderPipeline pipeline(BindGroupLayout layout, Kind kind, Blend blend) {
        Optional<BlendFunction> mix = blend == Blend.OPAQUE ? Optional.empty() : Optional.of(function(blend));
        boolean thin = kind == Kind.THIN;
        boolean bends = kind.ordinal() > Kind.THIN.ordinal();
        kind = kind == Kind.BENDING_SOLID ? Kind.SOLID : kind == Kind.BENDING_STRIP ? Kind.STRIP : kind == Kind.BENDING ? Kind.FLAT : kind;
        if (thin) {
            // Here the alpha keeps how much of what is behind still shows.
            mix = Optional.of(new BlendFunction(mix.get().color(), new BlendFunction(BlendFactor.ZERO, blend == Blend.ADD || blend == Blend.ADD_ALPHA
                    ? BlendFactor.ONE : BlendFactor.ONE_MINUS_SRC_ALPHA).color()));
        }
        String name = (bends ? "halo_bending_" : "halo_effect_") + kind.name().toLowerCase(java.util.Locale.ROOT) + "_"
                + blend.name().toLowerCase(java.util.Locale.ROOT);
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(id("pipeline/" + name))
                .withVertexShader(id(kind == Kind.STRIP || kind == Kind.THROUGH ? "core/halo_strip" : "core/halo_effect"))
                .withFragmentShader(id("core/halo_effect"))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
                .withBindGroupLayout(layout)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(0, new ColorTargetState(mix, thin ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_COLOR))
                .withCull(false);
        if (!bends) {
            builder.withColorTargetState(1, new ColorTargetState(mix, thin ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_COLOR));
        }
        boolean writes = blend == Blend.OPAQUE;
        if (bends) {
            builder.withShaderDefine("BENDS").withDepthStencilState(Optional.empty());
        } else {
            builder.withDepthStencilState(kind == Kind.THROUGH
                ? new DepthStencilState(CompareOp.ALWAYS_PASS, false, 0.0f, 0.0f)
                : new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, writes, 0.0f, kind == Kind.STRIP ? 2.0f : 0.0f));
        }
        if (kind == Kind.THROUGH) {
            builder.withShaderDefine("THROUGH");
        }
        if (thin) {
            builder.withShaderDefine("THIN");
        } else if (kind == Kind.SOLID) {
            builder.withShaderDefine("SOLID").withVertexBinding(0, SHAPE);
        } else if (kind != Kind.FLAT) {
            builder.withVertexBinding(0, CORNER);
        }
        return dev.halo3mc.client.GpuPass.build(builder);
    }

    // ------------------------------------------------------------------ frame

    /** Draws over the finished world. Call after its main pass. */
    public void world() {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        resize(main);
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorTexture(glow[0], new Vector4f());
        glowing = false;
        lastDraws = 0;
        lastParticles = 0;
        Shimmer.INSTANCE.ready();
        FxFrame frame = FxWorld.INSTANCE.frame;
        boolean misty = Maps.misty();
        boolean lamps = lamps() || Shadows.INSTANCE.any();
        boolean hidden = Camo.INSTANCE.any(false);
        boolean day = Daylight.shines();
        if (frame.batches.isEmpty() && !misty && !lamps && !hidden && !day && !Shimmer.INSTANCE.any(false)) {
            return;
        }
        encoder.copyTextureToTexture(main.getDepthTexture(), depth, 0, 0, 0, 0, 0, width, height);
        if (day) {
            Daylight.draw(encoder, main, depthView);
        }
        if (lamps) {
            cast(encoder, main);
        }
        if (hidden) {
            Camo.INSTANCE.draw(encoder, false, () -> FxPicture.INSTANCE.still(main), plainly(main.getColorTextureView(), main.getDepthTextureView()));
            encoder.copyTextureToTexture(main.getDepthTexture(), depth, 0, 0, 0, 0, 0, width, height);
        }
        shimmer(encoder, false, main.getColorTextureView(), main.getDepthTextureView());
        if (misty) {
            Maps.mist(main, depthView);
        }
        draw(encoder, frame, false, main.getColorTextureView(), main.getDepthTextureView());
    }

    /** Draws over a scene that has no world, with the way it is seen still set up, and lets it shine. */
    void stage(RenderTarget target) {
        resize(target);
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorTexture(glow[0], new Vector4f());
        glowing = false;
        FxFrame frame = FxWorld.INSTANCE.frame;
        if (!frame.batches.isEmpty()) {
            encoder.copyTextureToTexture(target.getDepthTexture(), depth, 0, 0, 0, 0, 0, width, height);
            draw(encoder, frame, false, target.getColorTextureView(), target.getDepthTextureView());
            spread(target);
        }
    }

    /** Draws over the player's own hands, with their view of things still set up. */
    public void hand(GpuTextureView handDepth) {
        FxFrame frame = FxWorld.INSTANCE.frame;
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        Camo.INSTANCE.draw(encoder, true, () -> FxPicture.INSTANCE.still(main), plainly(main.getColorTextureView(), handDepth));
        if (depth == null) {
            return;
        }
        shimmer(encoder, true, main.getColorTextureView(), handDepth);
        if (frame.batches.isEmpty()) {
            return;
        }
        draw(encoder, frame, true, main.getColorTextureView(), handDepth);
    }

    /** What is drawn over just now. */
    private RenderTarget below;

    private void resize(RenderTarget main) {
        below = main;
        if (depth != null && width == main.width && height == main.height) {
            return;
        }
        close();
        width = main.width;
        height = main.height;
        var device = RenderSystem.getDevice();
        depth = device.createTexture(() -> "halo depth", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                main.getDepthTexture().getFormat(), width, height, 1, 1);
        depthView = device.createTextureView(depth);
        for (int i = 0; i < glow.length; i++) {
            int level = i;
            glow[i] = device.createTexture(() -> "halo glow " + level, GpuTexture.USAGE_RENDER_ATTACHMENT
                            | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA16_FLOAT,
                    Math.max(1, width >> i), Math.max(1, height >> i), 1, 1);
            glowViews[i] = device.createTextureView(glow[i]);
        }
    }

    public void close() {
        if (depth == null) {
            return;
        }
        depthView.close();
        depth.close();
        depth = null;
        if (thin != null) {
            thinView.close();
            thinGlowView.close();
            thinDeepView.close();
            thin.close();
            thinGlow.close();
            thinDeep.close();
            thin = null;
        }
        if (bends != null) {
            bendsView.close();
            bends.close();
            bends = null;
        }
        for (int i = 0; i < glow.length; i++) {
            glowViews[i].close();
            glow[i].close();
        }
    }

    /** Frees the shapes of solid particles, as when the resource packs change. */
    public void clear() {
        for (Mesh mesh : meshes.values()) {
            mesh.vertices().close();
            mesh.indices().close();
        }
        meshes.clear();
    }

    private static int align(int size, int to) {
        return (size + to - 1) / to * to;
    }

    private void draw(CommandEncoder encoder, FxFrame frame, boolean hand, GpuTextureView colour, GpuTextureView depthTarget) {
        List<FxFrame.Batch> batches = together(frame, hand);
        if (batches.isEmpty()) {
            return;
        }
        batches.sort(Comparator.comparingInt((FxFrame.Batch b) -> b.layer)
                .thenComparing((a, b) -> a.layer == 0 ? Integer.compare(a.order, b.order) : Float.compare(b.depth, a.depth)));
        batches = closer(batches);

        // Records first, then each look's pictures.
        ByteBuffer own = inOrder(batches, frame.recordBytes(), FxFrame.RECORD * 16, true);
        Map<Look, Integer> pictures = new IdentityHashMap<>();
        int texels = own.remaining() / 16;
        int more = 0;
        for (FxFrame.Batch b : batches) {
            if (b.look != null && !pictures.containsKey(b.look)) {
                pictures.put(b.look, texels + more);
                more += b.look.frames.length / 4;
            }
        }
        ByteBuffer scene = MemoryUtil.memAlloc(Math.max(16, own.remaining() + more * 16)).order(ByteOrder.nativeOrder());
        int stride = align(BLOCK, Math.max(16, RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment()));
        ByteBuffer blocks = MemoryUtil.memAlloc(stride * batches.size()).order(ByteOrder.nativeOrder());
        ByteBuffer light = MemoryUtil.memAlloc(HaloLighting.BYTES).order(ByteOrder.nativeOrder());
        GpuBuffer sceneBuffer;
        GpuBufferSlice blockSlice;
        GpuBufferSlice lightSlice;
        GpuBufferSlice corners = null;
        try {
            scene.put(own);
            for (var e : pictures.entrySet()) {
                int at = e.getValue() * 16;
                for (float f : e.getKey().frames) {
                    scene.putFloat(at, f);
                    at += 4;
                }
            }
            scene.position(0).limit(Math.max(16, texels * 16 + more * 16));
            sceneBuffer = records.take(scene.remaining());
            encoder.writeToBuffer(sceneBuffer.slice(0, scene.remaining()), scene);
            for (int i = 0; i < batches.size(); i++) {
                blocks.position(i * stride);
                write(blocks, batches.get(i), pictures, frame, hand);
            }
            blocks.position(0).limit(stride * batches.size());
            blockSlice = encoder.transientMemory().uploadGpu(blocks, stride, GpuBuffer.USAGE_UNIFORM);
            HaloLighting.write(light);
            light.flip();
            lightSlice = encoder.transientMemory().uploadGpu(light, stride, GpuBuffer.USAGE_UNIFORM);
            ByteBuffer strip = inOrder(batches, frame.cornerBytes(), FxFrame.CORNER * 4, false);
            if (strip.hasRemaining()) {
                corners = encoder.transientMemory().uploadGpu(strip, 16, GpuBuffer.USAGE_VERTEX);
            }
        } finally {
            MemoryUtil.memFree(scene);
            MemoryUtil.memFree(blocks);
            MemoryUtil.memFree(light);
        }
        int most = 0;
        for (FxFrame.Batch b : batches) {
            if (b.shape >= 0) {
                mesh(b.look);
            } else {
                most = Math.max(most, b.look != null ? b.count * 6 : b.count / 4 * 6);
            }
        }
        var quads = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer quadIndices = quads.getBuffer(Math.max(most, 6));
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy());
        Paint paint = new Paint(batches, blockSlice, stride, sceneBuffer, lightSlice, transforms, corners, quadIndices, quads.type());
        boolean soft = !hand && coarse() && batches.stream().anyMatch(FxRenderer::thin);
        if (!soft) {
            try (RenderPass pass = encoder.createRenderPass(onto(colour, depthTarget))) {
                paint(pass, paint, b -> !b.material.distorts, false);
            }
        } else {
            // What lies on the ground and what is solid first, then smoke and fire as one, then what is sharp.
            try (RenderPass pass = encoder.createRenderPass(onto(colour, depthTarget))) {
                paint(pass, paint, b -> before(b), false);
            }
            if (batches.stream().anyMatch(b -> before(b) && b.material.blend == Blend.OPAQUE)) {
                encoder.copyTextureToTexture(below.getDepthTexture(), depth, 0, 0, 0, 0, 0, width, height);
            }
            thinned();
            RenderPassDescriptor.Builder into = RenderPassDescriptor.builder(() -> "halo smoke", GpuPass.layout(thinView, thinGlowView, thinDeepView));
            into.withAttachment(thinView, new Vector4f(0.0f, 0.0f, 0.0f, 1.0f));
            into.withAttachment(thinGlowView, new Vector4f(0.0f, 0.0f, 0.0f, 1.0f));
            into.withAttachment(thinDeepView, 0.0f);
            try (RenderPass pass = encoder.createRenderPass(into.build())) {
                GpuPass.use(pass, thinDepth);
                pass.setUniform("SceneDepth", depthView, exact());
                pass.draw(3, 1, 0, 0);
                paint(pass, paint, FxRenderer::thin, true);
            }
            RenderPassDescriptor.Builder over = RenderPassDescriptor.builder(() -> "halo smoke over", GpuPass.layout(colour, glowViews[0]));
            over.withAttachment(colour);
            over.withAttachment(glowViews[0]);
            try (RenderPass pass = encoder.createRenderPass(over.build())) {
                GpuPass.use(pass, thinOver);
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("Thin", thinView, exact());
                pass.setUniform("ThinGlow", thinGlowView, exact());
                pass.setUniform("ThinDepth", thinDeepView, exact());
                pass.setUniform("SceneDepth", depthView, exact());
                pass.draw(3, 1, 0, 0);
            }
            try (RenderPass pass = encoder.createRenderPass(onto(colour, depthTarget))) {
                paint(pass, paint, b -> !b.material.distorts && !before(b) && !thin(b), false);
            }
        }
        if (batches.stream().anyMatch(b -> b.material.distorts)) {
            bend(encoder, paint, colour);
        }
        glowing = true;
    }

    /** Moves the picture about where hot air and the like lie over it. */
    private void bend(CommandEncoder encoder, Paint paint, GpuTextureView colour) {
        if (bends == null) {
            var device = RenderSystem.getDevice();
            bends = device.createTexture(() -> "halo bends", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA16_FLOAT, (width + 1) / 2, (height + 1) / 2, 1, 1);
            bendsView = device.createTextureView(bends);
        }
        try (RenderPass pass = encoder.createRenderPass(() -> "halo bends", GpuPass.layout(bendsView), bendsView, Optional.of(new Vector4f(0.0f)))) {
            paint(pass, paint, b -> b.material.distorts, false);
        }
        GpuTextureView still = FxPicture.INSTANCE.still(below);
        try (RenderPass pass = encoder.createRenderPass(() -> "halo bent", GpuPass.layout(colour), colour, Optional.<Vector4fc>empty())) {
            GpuPass.use(pass, bend);
            pass.setUniform("Picture", still, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("Bends", bendsView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.draw(3, 1, 0, 0);
        }
    }

    public static com.mojang.renderpearl.api.textures.GpuSampler exact() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
    }

    private static RenderPassDescriptor plainly(GpuTextureView colour, GpuTextureView depthTarget) {
        RenderPassDescriptor.Builder b = RenderPassDescriptor.builder(() -> "halo camouflage", GpuPass.layout(colour, depthTarget));
        b.withAttachment(colour);
        b.withAttachment(depthTarget);
        return b.build();
    }

    private void shimmer(CommandEncoder encoder, boolean hand, GpuTextureView colour, GpuTextureView depthTarget) {
        if (Shimmer.INSTANCE.any(hand)) {
            Shimmer.INSTANCE.draw(encoder, hand, onto(colour, depthTarget));
            glowing = true;
        }
    }

    private RenderPassDescriptor onto(GpuTextureView colour, GpuTextureView depthTarget) {
        RenderPassDescriptor.Builder b = RenderPassDescriptor.builder(() -> "halo effects", GpuPass.layout(colour, glowViews[0], depthTarget));
        b.withAttachment(colour);
        b.withAttachment(glowViews[0]);
        b.withAttachment(depthTarget);
        return b.build();
    }

    private static boolean before(FxFrame.Batch b) {
        return !b.material.distorts && (b.layer == 0 || b.material.blend == Blend.OPAQUE);
    }

    private static boolean thin(FxFrame.Batch b) {
        return !b.material.distorts && !before(b) && b.look != null && b.shape < 0 && !b.through && smoke(b.material.blend);
    }

    /** Whether smoke goes into the coarser picture now: when it takes the graphics card long, until it takes next to nothing. */
    private boolean coarse() {
        if (always != null) {
            return always;
        }
        double took = dev.halo3mc.client.FrameLog.card(dev.halo3mc.client.FrameLog.Part.EFFECTS);
        if (took < 0.0) {
            coarse = (long) width * height > 4_000_000L; // no clock to go by
        } else if (took > 2.5) {
            coarse = true;
            calm = 0;
        } else if (coarse && (calm = took < 0.6 ? calm + 1 : 0) > 120) {
            coarse = false;
        }
        return coarse;
    }

    private void thinned() {
        if (thin != null) {
            return;
        }
        var device = RenderSystem.getDevice();
        int w = (width + 1) / 2, h = (height + 1) / 2;
        int use = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING;
        thin = device.createTexture(() -> "halo smoke", use, GpuFormat.RGBA16_FLOAT, w, h, 1, 1);
        thinGlow = device.createTexture(() -> "halo smoke glow", use, GpuFormat.RGBA16_FLOAT, w, h, 1, 1);
        thinDeep = device.createTexture(() -> "halo smoke depth", use, depth.getFormat(), w, h, 1, 1);
        thinView = device.createTextureView(thin);
        thinGlowView = device.createTextureView(thinGlow);
        thinDeepView = device.createTextureView(thinDeep);
    }

    /** Everything that is ready for drawing. */
    private record Paint(List<FxFrame.Batch> batches, GpuBufferSlice blocks, int stride, GpuBuffer scene, GpuBufferSlice light,
                         GpuBufferSlice transforms, GpuBufferSlice corners, GpuBuffer quads, IndexType quadType) {
    }

    private void paint(RenderPass pass, Paint paint, java.util.function.Predicate<FxFrame.Batch> which, boolean thin) {
        GpuTextureView lightmap = Minecraft.getInstance().gameRenderer.lightmap();
        var smooth = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        HaloTextures.Entry white = HaloTextures.white();
        RenderPipeline current = null;
        for (int i = 0; i < paint.batches.size(); i++) {
            FxFrame.Batch b = paint.batches.get(i);
            if (!which.test(b)) {
                continue;
            }
            Kind kind = b.through ? Kind.THROUGH : b.look == null ? Kind.STRIP : b.shape >= 0 ? Kind.SOLID : Kind.FLAT;
            RenderPipeline pipeline = PIPELINES.get(thin ? Kind.THIN : kind).get(b.material.blend);
            if (b.material.distorts) {
                pipeline = PIPELINES.get(kind == Kind.SOLID ? Kind.BENDING_SOLID : kind == Kind.FLAT ? Kind.BENDING : Kind.BENDING_STRIP).get(Blend.ADD);
            }
            if (pipeline == null) {
                pipeline = PIPELINES.get(kind).get(Blend.ADD);
            }
            if (pipeline != current) {
                current = pipeline;
                GpuPass.use(pass, pipeline);
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", paint.transforms);
                pass.setUniform("Sampler2", lightmap, smooth);
                pass.setUniform("HaloFrame", paint.light);
                pass.setUniform("HaloScene", paint.scene.slice());
                pass.setUniform("SceneDepth", depthView, exact());
            }
            pass.setUniform("HaloEffect", paint.blocks.slice(i * paint.stride, BLOCK));
            for (int m = 0; m < MAPS.length; m++) {
                HaloTextures.Entry map = b.material.maps[m] == null ? white : b.material.maps[m];
                pass.setUniform(MAPS[m], map.view(0), HaloTextures.sampler(b.material.clamps[m * 2] || m == 2,
                        b.material.clamps[m * 2 + 1] || m == 2));
            }
            switch (kind) {
                case FLAT -> {
                    pass.setIndexBuffer(paint.quads, paint.quadType);
                    pass.drawIndexed(b.count * 6, 1, 0, 0, 0);
                    lastParticles += b.count;
                }
                case SOLID -> {
                    Mesh mesh = meshes.get(b.look);
                    pass.setVertexBuffer(0, mesh.vertices().slice());
                    pass.setIndexBuffer(mesh.indices(), IndexType.INT);
                    pass.drawIndexed(mesh.indexCount()[b.shape], b.count, mesh.firstIndex()[b.shape], mesh.firstVertex()[b.shape], 0);
                    lastParticles += b.count;
                }
                default -> {
                    pass.setVertexBuffer(0, paint.corners.slice((long) b.first * FxFrame.CORNER * 4, (long) b.count * FxFrame.CORNER * 4));
                    pass.setIndexBuffer(paint.quads, paint.quadType);
                    pass.drawIndexed(b.count / 4 * 6, 1, 0, 0, 0);
                }
            }
            lastDraws++;
        }
    }

    /** What can go out in one draw: the same thing in the same way, about as far off. */
    private record Alike(Object what, int shape, int layer, int far, boolean through, float nearRange, float nearCutoff, float scrollU,
                         float scrollV) {
    }

    /** Everything to be drawn, with what is alike taken together; a battle has hundreds of the same few things. */
    private static List<FxFrame.Batch> together(FxFrame frame, boolean hand) {
        Map<Alike, FxFrame.Batch> all = new java.util.LinkedHashMap<>();
        for (FxFrame.Batch b : frame.batches) {
            if (b.hand != hand) {
                continue;
            }
            // Marks on the ground of one kind go together; kinds keep the order they first came in.
            int far = b.layer == 0 || b.material.blend == Blend.OPAQUE ? 0
                    : (int) Math.floor(Math.log(Math.max(0.25, b.depth)) * 4.0);
            FxFrame.Batch first = all.putIfAbsent(new Alike(b.look == null ? b.material : b.look, b.shape, b.layer, far, b.through,
                    b.nearRange, b.nearCutoff, b.scrollU, b.scrollV), b);
            if (first == null) {
                b.parts.add(new int[] {b.first, b.count});
            } else {
                first.depth = (first.depth * first.count + b.depth * b.count) / (first.count + b.count);
                first.count += b.count;
                first.parts.add(new int[] {b.first, b.count});
            }
        }
        return new ArrayList<>(all.values());
    }

    /** Light adds up in any order, so what only shines may move past other such things to join its own kind. */
    private static List<FxFrame.Batch> closer(List<FxFrame.Batch> sorted) {
        List<FxFrame.Batch> out = new ArrayList<>(sorted.size());
        for (FxFrame.Batch b : sorted) {
            FxFrame.Batch into = null;
            for (int i = out.size() - 1; i >= 0 && into == null; i--) {
                FxFrame.Batch before = out.get(i);
                if (before.layer != b.layer) {
                    break;
                }
                if ((b.look == null ? before.material == b.material && before.look == null : before.look == b.look) && before.shape == b.shape
                        && before.through == b.through && before.nearRange == b.nearRange && before.nearCutoff == b.nearCutoff
                        && before.scrollU == b.scrollU && before.scrollV == b.scrollV) {
                    into = before;
                } else if (!shines(b) || !shines(before)) {
                    break;
                }
            }
            if (into == null) {
                out.add(b);
            } else {
                into.count += b.count;
                into.parts.addAll(b.parts);
            }
        }
        return out;
    }

    private static boolean shines(FxFrame.Batch b) {
        return b.material.blend == Blend.ADD || b.material.blend == Blend.ADD_ALPHA;
    }

    private ByteBuffer arranged = MemoryUtil.memAlloc(1 << 18).order(ByteOrder.nativeOrder());

    /** Records or corners in the order they are drawn, so that each draw finds its own in one piece. */
    private ByteBuffer inOrder(List<FxFrame.Batch> batches, ByteBuffer from, int each, boolean records) {
        if (arranged.capacity() < from.remaining()) {
            MemoryUtil.memFree(arranged);
            arranged = MemoryUtil.memAlloc(from.remaining() * 2).order(ByteOrder.nativeOrder());
        }
        arranged.clear();
        for (FxFrame.Batch b : batches) {
            if (b.look != null != records) {
                continue;
            }
            b.first = arranged.position() / each;
            for (int[] part : b.parts) {
                arranged.put(from.duplicate().position(part[0] * each).limit((part[0] + part[1]) * each));
            }
        }
        return arranged.flip();
    }

    private static void write(ByteBuffer out, FxFrame.Batch b, Map<Look, Integer> pictures, FxFrame frame, boolean hand) {
        Material m = b.material;
        Look look = b.look;
        int flags = (m.blackPoint ? 1 : 0) | (m.fogged ? 2 : 0) | (m.frameBlend ? 4 : 0)
                | (m.fadeDepth > 0.0f && !hand && look != null ? 8 : 0) | (hand ? 16 : 0)
                | (look != null && (look.looks & Look.EDGE_FADE) != 0 ? 32 : 0) | (m.tint != null ? 64 : 0)
                | (b.shape >= 0 ? 128 : 0) | (m.maps[0] != null && m.maps[0].signed() ? 256 : 0);
        int gamma = 0;
        for (int i = 0; i < m.maps.length; i++) {
            if (m.maps[i] != null && m.maps[i].gamma()) {
                gamma |= 1 << i;
            }
        }
        out.putInt(look == null ? 0 : b.first * FxFrame.RECORD).putInt(look == null ? 0 : look.faces).putInt(m.albedo).putInt(flags);
        out.putInt(look == null ? 0 : pictures.get(look)).putInt(look == null ? 1 : look.frames.length / 4)
                .putInt(m.blend.ordinal()).putInt(gamma);
        float[] quad = look == null ? new float[4] : look.quad;
        out.putFloat(quad[0]).putFloat(quad[1]).putFloat(quad[2]).putFloat(quad[3]);
        out.putFloat(b.nearRange).putFloat(b.nearCutoff).putFloat(look == null ? 0.0f : look.edgeRange)
                .putFloat(look == null ? 0.0f : look.edgeCutoff);
        out.putFloat(look == null ? 0.0f : look.curve).putFloat(m.fadeDepth).putFloat(b.scrollU * frame.time)
                .putFloat(b.scrollV * frame.time);
        out.putFloat(m.firstScale).putFloat(m.lastScale).putFloat(m.distortion).putFloat(m.glows ? 1.0f : 0.0f);
        out.putFloat(m.own == null ? 0.0f : m.own.x).putFloat(m.own == null ? 0.0f : m.own.y)
                .putFloat(m.own == null ? 0.0f : m.own.z).putFloat(m.painted ? 3.0f : m.lit);
        out.putFloat(m.place[0]).putFloat(m.place[1]).putFloat(m.place[2]).putFloat(m.place[3]);
        out.putFloat(m.tint == null ? 1.0f : m.tint.x).putFloat(m.tint == null ? 1.0f : m.tint.y)
                .putFloat(m.tint == null ? 1.0f : m.tint.z).putFloat(m.tintAmount);
    }

    private Mesh mesh(Look look) {
        return meshes.computeIfAbsent(look, l -> {
            int points = 0;
            int corners = 0;
            int n = l.shapes.length;
            int[] firstVertex = new int[n];
            int[] firstIndex = new int[n];
            int[] indexCount = new int[n];
            for (int i = 0; i < n; i++) {
                firstVertex[i] = points;
                firstIndex[i] = corners;
                indexCount[i] = l.shapes[i].corners().length;
                points += l.shapes[i].points().length / 3;
                corners += indexCount[i];
            }
            ByteBuffer v = MemoryUtil.memAlloc(Math.max(32, points * 32)).order(ByteOrder.nativeOrder());
            ByteBuffer x = MemoryUtil.memAlloc(Math.max(4, corners * 4)).order(ByteOrder.nativeOrder());
            try {
                for (FxTags.Shape s : l.shapes) {
                    for (int i = 0; i < s.points().length / 3; i++) {
                        v.putFloat(s.points()[i * 3]).putFloat(s.points()[i * 3 + 1]).putFloat(s.points()[i * 3 + 2]);
                        v.putFloat(s.uvs()[i * 2]).putFloat(s.uvs()[i * 2 + 1]);
                        v.putFloat(s.normals()[i * 3]).putFloat(s.normals()[i * 3 + 1]).putFloat(s.normals()[i * 3 + 2]);
                    }
                    for (int corner : s.corners()) {
                        x.putInt(corner);
                    }
                }
                v.position(0).limit(Math.max(32, points * 32));
                x.position(0).limit(Math.max(4, corners * 4));
                var device = RenderSystem.getDevice();
                long from = System.nanoTime();
                Mesh made = new Mesh(device.createBuffer(() -> "halo shapes", GpuBuffer.USAGE_VERTEX, v),
                        device.createBuffer(() -> "halo shape corners", GpuBuffer.USAGE_INDEX, x), firstVertex, firstIndex, indexCount);
                dev.halo3mc.client.FrameLog.note("shapes", System.nanoTime() - from);
                return made;
            } finally {
                MemoryUtil.memFree(v);
                MemoryUtil.memFree(x);
            }
        });
    }

    // ------------------------------------------------------------------ glow

    /** Spreads what shines, lays it over the picture and gives the whole its last touch. Call once everything is drawn. */
    public void finish() {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        spread(main);
        ScreenLook look = FxWorld.INSTANCE.screen;
        FxPicture.Bloom bloom = Daylight.bloom();
        if ((!look.nothing() || bloom != FxPicture.Bloom.NONE) && Minecraft.getInstance().level != null) {
            FxPicture.INSTANCE.develop(main, look, bloom);
        }
    }

    private void spread(RenderTarget over) {
        if (glowing) {
            glowing = false;
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            blur(encoder, glowViews, i -> Math.max(1, width >> i), i -> Math.max(1, height >> i));
            screen(encoder, shine, glowViews[1], over.getColorTextureView(), width >> 1, height >> 1, 1.0f);
        }
    }

    /** Softens a picture by going down to smaller copies of it and back up. The result is the sum of them all, in the second. */
    static void blur(CommandEncoder encoder, GpuTextureView[] views, java.util.function.IntUnaryOperator wide, java.util.function.IntUnaryOperator high) {
        for (int i = 1; i < views.length; i++) {
            screen(encoder, spread, views[i - 1], views[i], wide.applyAsInt(i - 1), high.applyAsInt(i - 1), 0.0f);
        }
        for (int i = views.length - 2; i >= 1; i--) {
            screen(encoder, gather, views[i + 1], views[i], wide.applyAsInt(i + 1), high.applyAsInt(i + 1), 1.0f);
        }
    }

    private static void screen(CommandEncoder encoder, RenderPipeline pipeline, GpuTextureView from, GpuTextureView to, int w, int h,
                        float up) {
        ByteBuffer block = MemoryUtil.memAlloc(16).order(ByteOrder.nativeOrder());
        GpuBufferSlice slice;
        try {
            block.putFloat(1.0f / Math.max(w, 1)).putFloat(1.0f / Math.max(h, 1)).putFloat(up).putFloat(0.0f).flip();
            slice = encoder.transientMemory().uploadGpu(block, 256, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(block);
        }
        try (RenderPass pass = encoder.createRenderPass(() -> "halo glow", GpuPass.layout(to), to, Optional.<Vector4fc>empty())) {
            GpuPass.use(pass, pipeline);
            pass.setUniform("Picture", from, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("HaloSpread", slice);
            pass.draw(3, 1, 0, 0);
        }
    }
}
