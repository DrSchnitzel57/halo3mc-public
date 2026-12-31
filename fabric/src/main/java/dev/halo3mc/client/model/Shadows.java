package dev.halo3mc.client.model;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.GpuPass;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

/**
 * The shadows Halo's things throw. They are drawn once more as the sun sees them into two pictures, a sharp one of what
 * is near and a wide one of the rest. Those keep how much of a spot is covered, how far down the light that is and how far
 * its shadow reaches, so that they can be softened like any picture; {@code halo_cast.fsh} lays them over the world.
 */
public final class Shadows {
    public static final Shadows INSTANCE = new Shadows();
    private static final int SIDE = 1536;
    private static final int LEVELS = 6;
    /** Half the width of either picture in blocks, and how far ahead of the eye its middle is. */
    private static final float[] HALF = {20.0f, 112.0f};
    private static final float[] AHEAD = {13.0f, 80.0f};
    /** The light never comes in flatter than this, or shadows would never end. */
    private static final float STEEPEST = 0.6f;
    public static final int BYTES = 6 * 16;

    private static RenderPipeline outline;
    private static RenderPipeline soften;

    /** One mesh's solid parts, worn by some things in a row. */
    private record Draw(HaloModel model, HaloModel.Mesh mesh, int from, int count, int first, int things) { }

    private record Thrower(HaloModelFeature.Submit of, int bones) { }

    private final Vector3f right = new Vector3f(), up = new Vector3f();
    /** Which way the light goes, and when that was last looked at: two on a couch may stand in different light. */
    private static final class Light {
        private final Vector3f away = new Vector3f(0.0f, -1.0f, 0.0f);
        private long before;
    }

    private final java.util.Map<Integer, Light> lights = new java.util.HashMap<>();
    private Vector3f away = new Vector3f(0.0f, -1.0f, 0.0f);
    private final float[][] middle = new float[2][2];
    private final List<HaloModelFeature.Submit> unseen = new ArrayList<>();
    private final List<Thrower> throwers = new ArrayList<>();
    private final List<List<Draw>> draws = List.of(new ArrayList<>(), new ArrayList<>());
    private final GpuTexture[] pictures = new GpuTexture[2];
    private final GpuTextureView[] whole = new GpuTextureView[2];
    private final GpuTextureView[][] levels = new GpuTextureView[2][LEVELS];
    private GpuTexture scratch;
    private final GpuTextureView[] scratchLevels = new GpuTextureView[LEVELS];
    private GpuTexture depth;
    private GpuTextureView depthView;
    private GpuBuffer scene;
    private int based;
    private final boolean[] blank = new boolean[2];
    private boolean open;
    private boolean lone;
    private float dark;

    private Shadows() {
    }

    static void register(VertexFormat corner) {
        BindGroupLayout layout = BindGroupLayout.builder()
                .withUniform("HaloShadow", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloThrower", UniformType.UNIFORM_BUFFER)
                .withUniform("HaloScene", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT).build();
        outline = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(id("pipeline/halo_shadow"))
                .withVertexShader(id("core/halo_shadow"))
                .withFragmentShader(id("core/halo_shadow"))
                .withBindGroupLayout(layout)
                .withVertexBinding(0, corner)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL))
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
                .withCull(false));
        soften = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(id("pipeline/halo_soften"))
                .withVertexShader(Identifier.withDefaultNamespace("core/screentriangle"))
                .withFragmentShader(id("core/halo_soften"))
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL))
                .withDepthStencilState(Optional.empty())
                .withCull(false));
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, name);
    }

    // ------------------------------------------------------------------ gathering

    /** Before the world's things are gathered: where the light comes from now. */
    public void begin() {
        unseen.clear();
        throwers.clear();
        draws.forEach(List::clear);
        Minecraft mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.mainCamera();
        open = mc.level != null && camera.isInitialized();
        if (!open) {
            return;
        }
        Vector3f to = new Vector3f();
        float strength = HaloModelFeature.brightest(to);
        if (strength < 0.0f) {
            strength = HaloLighting.sun(to);
            dark = 0.7f * strength + 0.04f;
        } else {
            dark = 0.95f;
        }
        to.normalize();
        if (to.y < STEEPEST) {
            float flat = (float) Math.sqrt((1.0f - STEEPEST * STEEPEST) / Math.max(1e-4f, to.x * to.x + to.z * to.z));
            to.set(to.x * flat, STEEPEST, to.z * flat);
        }
        Light his = lights.computeIfAbsent(dev.halo3mc.client.couch.Seats.turn(), k -> new Light());
        away = his.away;
        long now = System.nanoTime();
        float along = 1.0f - (float) Math.exp(-Math.min((now - his.before) / 1e9f, 1.0f) * 2.0f);
        his.before = now;
        // Where the brightest light comes from changes from spot to spot in Halo's maps.
        away.lerp(to.negate(), away.dot(to) > 0.99999f ? 1.0f : along).normalize();
        right.set(0.0f, 0.0f, 1.0f).cross(away).normalize();
        up.set(away).cross(right).normalize();
        Vec3 eye = camera.position();
        Vector3f look = new Vector3f(0.0f, 0.0f, -1.0f).rotate(camera.rotation());
        look.y *= 0.3f;
        for (int i = 0; i < 2; i++) {
            float x = look.dot(right) * AHEAD[i], y = look.dot(up) * AHEAD[i];
            // In steps of whole dots of a softened picture, or the edges would swim as one walks.
            double step = HALF[i] * 2.0 / SIDE * 8.0;
            double ex = eye.x * right.x + eye.y * right.y + eye.z * right.z, ey = eye.x * up.x + eye.y * up.y + eye.z * up.z;
            middle[i][0] = (float) (Math.round((ex + x) / step) * step - ex);
            middle[i][1] = (float) (Math.round((ey + y) / step) * step - ey);
        }
    }

    /** Whether what is drawn now is only wanted for its shadow, like the player's own body. */
    public boolean lone() {
        return lone;
    }

    /** Lets something throw its shadow without being seen itself. */
    public void alone(Runnable body) {
        if (!open) {
            return;
        }
        lone = true;
        try {
            body.run();
        } finally {
            lone = false;
        }
    }

    void unseen(HaloModelFeature.Submit submit) {
        unseen.add(submit);
    }

    boolean open() {
        return open;
    }

    List<HaloModelFeature.Submit> unseen() {
        return unseen;
    }

    /** @param bones where its bones begin in the frame's scene */
    void add(HaloModelFeature.Submit submit, int bones) {
        throwers.add(new Thrower(submit, bones));
    }

    /**
     * What the shader has to know of every thrower: its bones, how far its shadow reaches and how dark it is.
     *
     * @return four numbers each; {@link #based} says where they were put
     */
    float[] records() {
        ClientLevel level = Minecraft.getInstance().level;
        Vec3 eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
        record Batch(HaloModel model, List<Integer> meshes) { }
        java.util.Map<Batch, List<float[]>> crowds = new java.util.LinkedHashMap<>();
        for (Thrower t : throwers) {
            HaloModelFeature.Submit s = t.of();
            float[] p = s.palette();
            float size = s.look().radius * (float) Math.sqrt(p[0] * p[0] + p[4] * p[4] + p[8] * p[8]);
            float x = p[3], y = p[7], z = p[11];
            float across = x * right.x + y * right.y + z * right.z, along = x * up.x + y * up.y + z * up.z;
            boolean[] in = new boolean[2];
            for (int i = 0; i < 2; i++) {
                in[i] = Math.abs(across - middle[i][0]) < HALF[i] + size && Math.abs(along - middle[i][1]) < HALF[i] + size;
            }
            if (!in[0] && !in[1] || s.fade() < 0.3f) {
                continue;
            }
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(Math.floor(eye.x + x), Math.floor(eye.y + y + 0.05), Math.floor(eye.z + z));
            double over = eye.y + y - level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ());
            float share = HaloModelFeature.brightest(x, y, z);
            if (over < -1.5) {
                // Under a roof: down to the floor it is over.
                over = 0.0;
                while (over < 8.0 && level.getBlockState(at).getCollisionShape(level, at).isEmpty()) {
                    at.move(0, -1, 0);
                    over++;
                }
                over = Math.max(0.0, over - 1.0);
                share = share < 0.0f ? 0.75f : share;
            } else {
                share = share < 0.0f ? 0.35f + 0.65f * s.skyLight() / 240.0f : share;
            }
            float reach = (float) (Math.min(2.0f * size, 60.0f) + Math.max(over, 0.0)) / -away.y + 0.75f;
            crowds.computeIfAbsent(new Batch(s.look().model, s.look().meshList), k -> new ArrayList<>())
                    .add(new float[] {t.bones(), reach, share * dark * s.fade(), 0.0f, in[0] ? 1.0f : 0.0f, in[1] ? 1.0f : 0.0f});
        }
        List<float[]> rows = new ArrayList<>();
        for (var crowd : crowds.entrySet()) {
            for (int i = 0; i < 2; i++) {
                int first = rows.size();
                for (float[] row : crowd.getValue()) {
                    if (row[4 + i] > 0.0f) {
                        rows.add(row);
                    }
                }
                int things = rows.size() - first;
                if (things == 0) {
                    continue;
                }
                for (int number : crowd.getKey().meshes()) {
                    HaloModel.Mesh mesh = crowd.getKey().model().meshes[number];
                    int from = -1, end = -1;
                    for (HaloModel.Part part : mesh.parts()) {
                        if (part.clear()) {
                            continue;
                        }
                        if (part.firstIndex() != end) {
                            if (from >= 0) {
                                draws.get(i).add(new Draw(crowd.getKey().model(), mesh, from, end - from, first, things));
                            }
                            from = part.firstIndex();
                        }
                        end = part.firstIndex() + part.indexCount();
                    }
                    if (from >= 0) {
                        draws.get(i).add(new Draw(crowd.getKey().model(), mesh, from, end - from, first, things));
                    }
                }
            }
        }
        float[] out = new float[rows.size() * 4];
        for (int i = 0; i < rows.size(); i++) {
            System.arraycopy(rows.get(i), 0, out, i * 4, 4);
        }
        open = false;
        return out;
    }

    /** Where in which buffer the records were put. */
    void based(int texel, GpuBuffer scene) {
        this.based = texel;
        this.scene = scene;
    }

    // ------------------------------------------------------------------ drawing

    /** Whether anything throws a shadow this frame. */
    public boolean any() {
        return !draws.get(0).isEmpty() || !draws.get(1).isEmpty();
    }

    /** What {@code halo_shadow.glsl} reads. */
    public void write(ByteBuffer out) {
        out.putFloat(right.x).putFloat(right.y).putFloat(right.z).putFloat(any() ? 1.0f : 0.0f);
        out.putFloat(up.x).putFloat(up.y).putFloat(up.z).putFloat(0.0f);
        out.putFloat(away.x).putFloat(away.y).putFloat(away.z).putFloat(0.0f);
        for (int i = 0; i < 2; i++) {
            out.putFloat(middle[i][0]).putFloat(middle[i][1]).putFloat(1.0f / HALF[i]).putFloat(HALF[i] * 2.0f / SIDE);
        }
        out.putFloat(0.0f).putFloat(0.0f).putFloat(0.0f).putFloat(0.0f);
    }

    public GpuTextureView picture(int which) {
        make();
        return whole[which];
    }

    public static GpuSampler sampler() {
        return RenderSystem.getSamplerCache().getSampler(com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE,
                com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, true);
    }

    private void make() {
        if (depth != null) {
            return;
        }
        var device = RenderSystem.getDevice();
        depth = device.createTexture(() -> "halo shadow depth", GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.D32_FLOAT, SIDE, SIDE, 1, 1);
        depthView = device.createTextureView(depth);
        for (int i = 0; i < 2; i++) {
            int number = i;
            pictures[i] = device.createTexture(() -> "halo shadows " + number, GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
                    | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA16_FLOAT, SIDE, SIDE, 1, LEVELS);
            whole[i] = device.createTextureView(pictures[i]);
            for (int level = 0; level < LEVELS; level++) {
                levels[i][level] = device.createTextureView(pictures[i], level, 1);
            }
        }
        // Vulkan forbids sampling and rendering into different mip levels of the same texture in one pass.
        scratch = device.createTexture(() -> "halo shadow scratch", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC,
                GpuFormat.RGBA16_FLOAT, SIDE, SIDE, 1, LEVELS);
        for (int level = 1; level < LEVELS; level++) {
            scratchLevels[level] = device.createTextureView(scratch, level, 1);
        }
    }

    /** Draws both pictures. */
    public void draw(CommandEncoder encoder, GpuBufferSlice frame) {
        make();
        int align = Math.max(16, RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment());
        for (int i = 0; i < 2; i++) {
            List<Draw> all = draws.get(i);
            if (all.isEmpty() && blank[i]) {
                continue;
            }
            blank[i] = all.isEmpty();
            GpuBufferSlice places = null;
            if (!all.isEmpty()) {
                ByteBuffer block = MemoryUtil.memCalloc(all.size() * align).order(ByteOrder.nativeOrder());
                try {
                    for (int n = 0; n < all.size(); n++) {
                        block.putInt(n * align, based + all.get(n).first()).putInt(n * align + 4, i);
                    }
                    places = encoder.transientMemory().uploadGpu(block, align, GpuBuffer.USAGE_UNIFORM);
                } finally {
                    MemoryUtil.memFree(block);
                }
            }
            try (RenderPass pass = encoder.createRenderPass(() -> "halo shadows", GpuPass.layout(levels[i][0], depthView), levels[i][0], Optional.of(new Vector4f(0.0f)), depthView, OptionalDouble.of(0.0))) {
                if (places != null) {
                    GpuPass.use(pass, outline);
                    pass.setUniform("HaloShadow", frame);
                    pass.setUniform("HaloScene", scene.slice());
                    HaloModel model = null;
                    for (int n = 0; n < all.size(); n++) {
                        Draw d = all.get(n);
                        if (d.model() != model) {
                            model = d.model();
                            pass.setVertexBuffer(0, model.vertices().slice());
                            pass.setIndexBuffer(model.indices(), IndexType.SHORT);
                        }
                        pass.setUniform("HaloThrower", places.slice(n * align, 16));
                        pass.drawIndexed(d.count(), d.things(), d.from(), d.mesh().firstVertex(), 0);
                    }
                }
            }
            for (int level = 1; level < LEVELS; level++) {
                try (RenderPass pass = encoder.createRenderPass(() -> "halo soft shadows", GpuPass.layout(scratchLevels[level]), scratchLevels[level], Optional.empty())) {
                    GpuPass.use(pass, soften);
                    pass.setUniform("Picture", levels[i][level - 1], RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                    pass.draw(3, 1, 0, 0);
                }
                int side = SIDE >> level;
                encoder.copyTextureToTexture(scratch, pictures[i], level, 0, 0, 0, 0, side, side);
            }
        }
    }
}
