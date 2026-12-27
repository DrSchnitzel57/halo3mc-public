package dev.halo3mc.client.hud;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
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
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.model.HaloTextures;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.joml.Vector2f;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryUtil;

/**
 * Where the HUD is drawn: a sheet 720 lines high, bent like the inside of a visor and laid over the picture.
 * How it bends and how each kind of thing on it is coloured follow Bungie's own shaders.
 */
public final class HudCanvas {
    /** How something is coloured, by Halo's names. */
    public enum Kind {
        SIMPLE, METER, TEXT, SHIELD, GRADIENT, CROSSHAIR, RADIAL, MEDAL, WAYPOINT, SENSOR, SOLID, ONE_COLOUR, LETTERS, HIT, PICTURE, ADDED, BLURRED, NOTHING;

        static Kind of(String halo) {
            return switch (halo) {
                case "simple", "really_simple" -> SIMPLE;
                case "meter" -> METER;
                case "text_simple" -> TEXT;
                case "meter_shield" -> SHIELD;
                case "meter_gradient" -> GRADIENT;
                case "crosshair" -> CROSSHAIR;
                case "meter_radial_gradient" -> RADIAL;
                case "medal" -> MEDAL;
                case "navpoints" -> WAYPOINT;
                case "meter_single_color" -> ONE_COLOUR;
                default -> NOTHING;
            };
        }
    }

    /** Everything a quad is coloured with. */
    public static final class Paint {
        public Kind kind = Kind.SIMPLE;
        /** 0xAARRGGBB, Halo's outputs A to E. */
        public final int[] colour = new int[5];
        /** Halo's outputs A to E. */
        public final float[] scalar = new float[5];
        public float alpha = 1.0f;

        public Paint set(Kind kind, float alpha, int colour) {
            this.kind = kind;
            this.alpha = alpha;
            java.util.Arrays.fill(this.colour, colour);
            java.util.Arrays.fill(scalar, 0.0f);
            return this;
        }
    }

    private static final int VERTEX = 68;
    /** No piece of the sheet longer than this is drawn straight. */
    private static final float STRAIGHT = 40.0f;
    private static final VertexFormat FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("ColourA", GpuFormat.RGBA8_UNORM)
            .addAttribute("ColourB", GpuFormat.RGBA8_UNORM)
            .addAttribute("ColourC", GpuFormat.RGBA8_UNORM)
            .addAttribute("ColourD", GpuFormat.RGBA8_UNORM)
            .addAttribute("ColourE", GpuFormat.RGBA8_UNORM)
            .addAttribute("Values", GpuFormat.RGBA32_FLOAT)
            .addAttribute("More", GpuFormat.RGB32_FLOAT)
            .build();

    private static RenderPipeline pipeline;
    private static RenderPipeline flat;
    private static RenderPipeline over;
    private static RenderPipeline copy;
    // Light adds up as light: the sheet is gathered by itself and laid over a copy of the picture.
    private GpuTexture layer;
    private GpuTextureView layerView;
    private GpuTexture behind;
    private GpuTextureView behindView;
    private int width;
    private int height;

    private record Batch(HaloTextures.Entry picture, GpuTextureView sheet, boolean wraps, int first, int[] count) {
    }

    private final List<Batch> batches = new ArrayList<>();
    private ByteBuffer corners;
    private final Vector2f point = new Vector2f();
    /** How wide the sheet is; it is always 720 high. */
    public float wide = HudFile.WIDE;
    private HudFile.Skin skin;

    public static void register() {
        BindGroupLayout layout = BindGroupLayout.builder()
                .withUniform("HudSheet", UniformType.UNIFORM_BUFFER)
                .withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER)
                .build();
        pipeline = sheet("halo_hud", layout, GpuFormat.RGBA16_FLOAT, "");
        flat = sheet("halo_menu", layout, GpuFormat.RGBA8_UNORM, "FLAT");
        over = screen("halo_visor", BindGroupLayout.builder()
                .withUniform("Behind", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Visor", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("HudTint", UniformType.UNIFORM_BUFFER)
                .build());
        copy = screen("halo_copy", BindGroupLayout.builder().withUniform("Behind", UniformType.COMBINED_IMAGE_SAMPLER).build());
    }

    private static RenderPipeline sheet(String name, BindGroupLayout layout, GpuFormat to, String how) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/" + name))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_hud"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_hud"))
                .withBindGroupLayout(layout)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withVertexBinding(0, FORMAT)
                .withColorTargetState(new ColorTargetState(Optional.of(new BlendFunction(BlendFactor.ONE,
                        BlendFactor.ONE_MINUS_SRC_ALPHA, BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_ALPHA)), to,
                        how.isEmpty() ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(Optional.empty())
                .withCull(false);
        return RenderPipelines.register((how.isEmpty() ? builder : builder.withShaderDefine(how)).build());
    }

    private static RenderPipeline screen(String name, BindGroupLayout layout) {
        return RenderPipelines.register(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/" + name))
                .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/" + name))
                .withBindGroupLayout(layout)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(Optional.empty())
                .withCull(false)
                .build());
    }

    /** Starts an empty sheet for a window of this shape. */
    public void begin(HudFile.Skin skin, int width, int height) {
        this.skin = skin;
        wide = HudFile.HIGH * Math.max(0.5f, width / (float) Math.max(1, height));
        batches.clear();
        if (corners != null) {
            corners.clear();
        }
    }

    /** Where a point of the straight sheet comes to lie on the bent one, in the same measure. */
    public Vector2f bend(float x, float y, Vector2f out) {
        float tanX = (float) Math.tan(skin.fov * skin.aspect * 0.5);
        float tanY = (float) Math.tan(skin.fov * 0.5);
        double long1 = Math.sqrt(tanX * tanX + tanY * tanY + 1.0);
        float a = (x / wide * 2.0f - 1.0f) * tanX;
        float b = (1.0f - 2.0f * y / HudFile.HIGH) * tanY;
        double length = Math.sqrt(a * a + b * b + 1.0);
        double edge = (1.0 / long1 + skin.depth) * long1;
        double share = 1.0 / ((1.0 / length + skin.depth) * length);
        return out.set((float) ((a * share * edge / tanX + 1.0) * 0.5 * wide), (float) ((1.0 - b * share * edge / tanY) * 0.5 * HudFile.HIGH));
    }

    /** Turns a place on the finished picture into the one that has to be drawn at for it to come to lie there. */
    public void straighten(Vector2f at) {
        float x = at.x;
        float y = at.y;
        Vector2f there = new Vector2f();
        for (int i = 0; i < 5; i++) {
            bend(at.x, at.y, there);
            at.add(x - there.x, y - there.y);
        }
    }

    // ------------------------------------------------------------------ drawing on it

    /** A rectangle of a picture; {@code to} turns its own corners into places on the sheet. */
    public void quad(HaloTextures.Entry picture, boolean wraps, Matrix3x2fc to, float z, float x0, float y0, float x1, float y1,
                     float u0, float v0, float u1, float v1, Paint paint) {
        if (paint.kind != Kind.NOTHING && paint.alpha > 0.002f && (picture == null || picture.ready())) {
            quad(new Batch(picture, null, wraps, 0, null), to, z, x0, y0, x1, y1, u0, v0, u1, v1, paint);
        }
    }

    /** The same with one of a bitmap's several pictures. */
    public void quad(HaloTextures.Entry picture, int which, Matrix3x2fc to, float x0, float y0, float x1, float y1, float u0, float v0,
                     float u1, float v1, Paint paint) {
        if (which == 0) {
            quad(picture, false, to, 0.0f, x0, y0, x1, y1, u0, v0, u1, v1, paint);
        } else if (paint.alpha > 0.002f && picture.ready()) {
            quad(new Batch(null, picture.view(which), false, 0, null), to, 0.0f, x0, y0, x1, y1, u0, v0, u1, v1, paint);
        }
    }

    private void quad(Batch what, Matrix3x2fc to, float z, float x0, float y0, float x1, float y1, float u0, float v0,
                      float u1, float v1, Paint paint) {
        if (corners == null) {
            corners = MemoryUtil.memAlloc(VERTEX * 4 * 1024).order(ByteOrder.nativeOrder());
        }
        Batch last = batches.isEmpty() ? null : batches.getLast();
        if (last == null || last.picture != what.picture || last.sheet != what.sheet || last.wraps != what.wraps) {
            last = new Batch(what.picture, what.sheet, what.wraps, corners.position() / VERTEX, new int[1]);
            batches.add(last);
        }
        float alongX = (float) Math.hypot(to.m00(), to.m01()) * Math.abs(x1 - x0);
        float alongY = (float) Math.hypot(to.m10(), to.m11()) * Math.abs(y1 - y0);
        int nx = Math.clamp((int) Math.ceil(alongX / STRAIGHT), 1, 48);
        int ny = Math.clamp((int) Math.ceil(alongY / STRAIGHT), 1, 32);
        int bytes = nx * ny * 4 * VERTEX;
        if (corners.remaining() < bytes) {
            ByteBuffer more = MemoryUtil.memAlloc(Math.max(corners.capacity() * 2, corners.position() + bytes)).order(ByteOrder.nativeOrder());
            corners.flip();
            more.put(corners);
            MemoryUtil.memFree(corners);
            corners = more;
        }
        for (int j = 0; j < ny; j++) {
            for (int i = 0; i < nx; i++) {
                corner(to, z, x0, y0, x1, y1, u0, v0, u1, v1, i / (float) nx, j / (float) ny, paint);
                corner(to, z, x0, y0, x1, y1, u0, v0, u1, v1, i / (float) nx, (j + 1) / (float) ny, paint);
                corner(to, z, x0, y0, x1, y1, u0, v0, u1, v1, (i + 1) / (float) nx, (j + 1) / (float) ny, paint);
                corner(to, z, x0, y0, x1, y1, u0, v0, u1, v1, (i + 1) / (float) nx, j / (float) ny, paint);
            }
        }
        last.count[0] += nx * ny * 4;
    }

    private void corner(Matrix3x2fc to, float z, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1,
                        float s, float t, Paint p) {
        to.transformPosition(x0 + (x1 - x0) * s, y0 + (y1 - y0) * t, point);
        corners.putFloat(point.x).putFloat(point.y).putFloat(z);
        corners.putFloat(u0 + (u1 - u0) * s).putFloat(v0 + (v1 - v0) * t);
        for (int c : p.colour) {
            corners.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
        }
        corners.putFloat(p.scalar[0]).putFloat(p.scalar[1]).putFloat(p.scalar[2]).putFloat(p.scalar[3]);
        corners.putFloat(p.scalar[4]).putFloat(p.alpha).putFloat(p.kind.ordinal());
    }

    /**
     * Text, a line under the other.
     *
     * @param pinX where it hangs along its length: -1 by its start, 0 by its middle, 1 by its end
     * @param pinY the same from its top to its bottom
     */
    public void text(HudFont font, String text, Matrix3x2fc to, float pinX, float pinY, Paint paint) {
        GpuTextureView sheet = font == null || text.isEmpty() || paint.alpha <= 0.002f ? null : HudFont.sheet();
        if (sheet == null) {
            return;
        }
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            line(font, sheet, lines[i], to, pinX, -font.height() * 0.5f * (1.0f + pinY) * lines.length + font.up + i * font.height(), paint);
        }
    }

    private void line(HudFont font, GpuTextureView sheet, String line, Matrix3x2fc to, float pinX, float y, Paint paint) {
        Kind before = paint.kind;
        paint.kind = Kind.LETTERS;
        Batch letters = new Batch(null, sheet, false, 0, null);
        float x = -font.width(line) * 0.5f * (1.0f + pinX);
        char previous = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            HudFont.Glyph g = font.glyph(c);
            if (g == null) {
                continue;
            }
            x += font.pair(previous, c);
            previous = c;
            if (g.wide() > 0.0f) {
                quad(letters, to, 0.0f, x + g.x(), y + g.y(), x + g.x() + g.wide(), y + g.y() + g.high(), g.u0(), g.v0(), g.u1(),
                        g.v1(), paint);
            }
            x += g.step();
        }
        paint.kind = before;
    }

    /** Text without a widget of its own. */
    public void text(HudFont font, String line, float x, float y, float scale, float pinX, float pinY, int rgb, float alpha) {
        text(font, line, new Matrix3x2f().translation(x, y).scale(scale), pinX, pinY, new Paint().set(Kind.LETTERS, alpha, rgb));
    }

    // ------------------------------------------------------------------ the picture

    private void resize(RenderTarget main) {
        if (layer != null && width == main.width && height == main.height) {
            return;
        }
        if (layer != null) {
            layerView.close();
            layer.close();
            behindView.close();
            behind.close();
        }
        width = main.width;
        height = main.height;
        var device = RenderSystem.getDevice();
        layer = device.createTexture(() -> "halo visor", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
                | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA16_FLOAT, width, height, 1, 1);
        layerView = device.createTextureView(layer);
        behind = device.createTexture(() -> "halo behind visor", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, width, height, 1, 1);
        behindView = device.createTextureView(behind);
    }

    /**
     * Lays the sheet over the finished picture.
     *
     * @param tint a colour over all of the picture, 0xAARRGGBB
     */
    public void end(int tint) {
        if (batches.isEmpty() && tint >>> 24 == 0) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        resize(main);
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorTexture(layer, new Vector4f(0.0f));
        if (!batches.isEmpty()) {
            sheet(encoder, main.width, main.height, layerView, pipeline);
        }
        ByteBuffer block = MemoryUtil.memAlloc(16).order(ByteOrder.nativeOrder());
        GpuBufferSlice slice;
        try {
            block.putFloat((tint >> 16 & 255) / 255.0f).putFloat((tint >> 8 & 255) / 255.0f).putFloat((tint & 255) / 255.0f)
                    .putFloat((tint >>> 24) / 255.0f).flip();
            slice = encoder.transientMemory().uploadGpu(block, 256, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(block);
        }
        var exact = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (RenderPass pass = encoder.createRenderPass(() -> "halo behind visor", behindView, Optional.<Vector4fc>empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(copy));
            pass.setUniform("Behind", main.getColorTextureView(), exact);
            pass.draw(3, 1, 0, 0);
        }
        try (RenderPass pass = encoder.createRenderPass(() -> "halo visor", main.getColorTextureView(), Optional.<Vector4fc>empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(over));
            pass.setUniform("Behind", behindView, exact);
            pass.setUniform("Visor", layerView, exact);
            pass.setUniform("HudTint", slice);
            pass.draw(3, 1, 0, 0);
        }
        batches.clear();
        if (corners != null) {
            corners.clear();
        }
    }

    /** A flat sheet, not bent into any visor, for menus. */
    public void beginFlat(int width, int height) {
        begin(FLAT, width, height);
    }

    private static final HudFile.Skin FLAT = HudFile.Skin.flat();

    /** Draws everything straight onto a picture, mixing colours as menus do. */
    public void endFlat(RenderTarget target) {
        if (!batches.isEmpty()) {
            sheet(RenderSystem.getDevice().createCommandEncoder(), target.width, target.height, target.getColorTextureView(), flat);
        }
        batches.clear();
        if (corners != null) {
            corners.clear();
        }
    }

    /** A rectangle of the picture behind it, softened: {@code blurred} covers the whole window. */
    public void blur(GpuTextureView blurred, float x0, float y0, float x1, float y1, int width, int height, Paint paint) {
        if (paint.alpha > 0.002f) {
            paint.kind = Kind.BLURRED;
            paint.scalar[0] = width;
            paint.scalar[1] = height;
            quad(new Batch(null, blurred, false, 0, null), new Matrix3x2f(), 0.0f, x0, y0, x1, y1, 0.0f, 0.0f, 1.0f, 1.0f, paint);
        }
    }

    private void sheet(CommandEncoder encoder, int width, int height, GpuTextureView onto, RenderPipeline pipeline) {
        GpuBufferSlice all = encoder.transientMemory().uploadGpu(corners.flip(), 16, GpuBuffer.USAGE_VERTEX);
        ByteBuffer block = MemoryUtil.memAlloc(48).order(ByteOrder.nativeOrder());
        GpuBufferSlice sheet;
        try {
            float tanX = (float) Math.tan(skin.fov * skin.aspect * 0.5);
            float tanY = (float) Math.tan(skin.fov * 0.5);
            float far = (float) Math.sqrt(tanX * tanX + tanY * tanY + 1.0);
            block.putFloat(wide).putFloat(HudFile.HIGH).putFloat(skin.depth).putFloat(0.0001f);
            block.putFloat(tanX).putFloat(tanY).putFloat((1.0f / far + skin.depth) * far / tanX).putFloat((1.0f / far + skin.depth) * far / tanY);
            block.putFloat(width).putFloat(height).putFloat(0.0f).putFloat(0.0f).flip();
            sheet = encoder.transientMemory().uploadGpu(block, 256, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(block);
        }
        int most = 0;
        for (Batch b : batches) {
            most = Math.max(most, b.count[0] / 4 * 6);
        }
        var quads = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer indices = quads.getBuffer(most);
        HaloTextures.Entry white = HaloTextures.white();
        RenderPassDescriptor target = RenderPassDescriptor.builder(() -> "halo hud")
                .withColorAttachment(onto, Optional.<Vector4fc>empty()).build();
        try (RenderPass pass = encoder.createRenderPass(target)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            pass.setUniform("HudSheet", sheet);
            pass.setIndexBuffer(indices, quads.type());
            for (Batch b : batches) {
                GpuTextureView view = b.sheet != null ? b.sheet : (b.picture == null ? white : b.picture).view(0);
                pass.setUniform("Picture", view, HaloTextures.sampler(!b.wraps, !b.wraps));
                pass.setVertexBuffer(0, all.slice((long) b.first * VERTEX, (long) b.count[0] * VERTEX));
                pass.drawIndexed(b.count[0] / 4 * 6, 1, 0, 0, 0);
            }
        }
    }
}
