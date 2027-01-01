package dev.halo3mc.client.sky;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.GpuPass;
import dev.halo3mc.client.model.HaloTextures;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

/**
 * The sky over the overworld, seen from the inside of a Halo. It takes the place of Minecraft's sky, sun, moon,
 * stars and clouds; the sun, the moon and the stars keep Minecraft's own hours.
 */
public final class HaloSky {
    /** Off when the player likes Minecraft's own sky better. */
    public static volatile boolean enabled = true;

    /** Which way the ring runs and how far it leans from straight overhead, so that the sun is not always behind it. */
    /** How far round the whole sky is turned, for somebody who looks at it out of a level that lies another way. */
    private static float round;
    private static final float RUNS = (float) Math.toRadians(62.0), LEANS = (float) Math.toRadians(15.0);
    /** Half its width against its radius, about twice what Halo's rings measure: Minecraft shows it on small screens. */
    private static final float HALF_WIDTH = 0.060f;
    private static final String[] SAMPLERS = {"Land", "Peaks", "Wall", "Lights", "Cloud", "Puffs", "Wisps", "Bank", "Stars", "Nebula", "Planet"};
    private static final String[] PICTURES = {"land", "peaks", "wall", "lights", "cloud", "puffs", "wisps", "bank", "stars", "nebula", "giant"};
    private static final int BYTES = 16 * 13;

    private static RenderPipeline pipeline;
    private static RenderPipeline pipelineColorOnly;
    private static RenderPipeline pipelineRingOverlay;
    private static RenderPipeline pipelineSpace;
    private static RenderPipeline pipelineRound;
    private static GpuBuffer box;
    private static GpuTexture airTexture;
    private static GpuTextureView airView;
    private static Map<String, String> pictures;
    private static Air AIR = new Air();
    private static boolean fresh = true;
    private static float mean = 0.4f;
    private static float exposed = Float.NaN;
    private static Vector3f SUN = new Vector3f(0.0f, 1.0f, 0.0f);
    private static float[] DARK = new float[3];
    private static long worked = Long.MIN_VALUE;

    private HaloSky() {
    }

    public static void register() {
        BindGroupLayout.Builder layout = BindGroupLayout.builder().withUniform("HaloSky", UniformType.UNIFORM_BUFFER)
                .withUniform("Air", UniformType.COMBINED_IMAGE_SAMPLER);
        for (String sampler : SAMPLERS) {
            layout.withUniform(sampler, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        Identifier shader = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_sky");
        RenderPipeline.Builder base = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_sky"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(layout.build())
                .withVertexBinding(0, VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withCull(false);
        pipeline = dev.halo3mc.client.GpuPass.build(base);
        pipelineColorOnly = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_sky_color"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(layout.build())
                .withVertexBinding(0, VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(Optional.empty())
                .withCull(false));
        pipelineRound = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_sky_round"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withShaderDefine("HALO_ROUND")
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(layout.build())
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("Around", UniformType.COMBINED_IMAGE_SAMPLER).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_COLOR))
                .withDepthStencilState(Optional.empty())
                .withCull(false));
        pipelineSpace = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_space"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withShaderDefine("HALO_SPACE")
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(layout.build())
                .withVertexBinding(0, VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withCull(false));
        pipelineRingOverlay = dev.halo3mc.client.GpuPass.build(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_sky_ring"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withShaderDefine("HALO_RING_OVERLAY")
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(layout.build())
                .withVertexBinding(0, VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withCull(false));
    }

    // ------------------------------------------------------------------ light

    /** How far the eye opens for a sky of this brightness: wide at dusk, but never so wide that night becomes day. */
    static float exposure(float mean) {
        return 0.78f / (float) Math.pow(mean + 0.012f, 0.62);
    }

    /** From an amount of light to what a screen shows. */
    static float shown(float light) {
        return (float) Math.pow(1.0 - Math.exp(-Math.max(light, 0.0f)), 1.0 / 2.2);
    }

    /** Whether its pictures have come. */
    public static boolean there() {
        return shown != null;
    }

    /** Whether this level has a sky of Halo's over it. */
    public static boolean over(ClientLevel level) {
        return enabled && level != null && level.dimensionType().skybox() == DimensionType.Skybox.OVERWORLD
                && dev.halo3mc.arena.Arenas.mapOf(level) == null && pictures() != null;
    }

    private static Map<String, String> pictures() {
        if (pictures == null) {
            pictures = Map.of();
            try {
                byte[] file = HaloFiles.read("sky.json");
                if (file != null) {
                    Map<String, String> out = new LinkedHashMap<>();
                    JsonObject o = JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("pictures");
                    for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                        out.put(e.getKey(), e.getValue().getAsString());
                    }
                    pictures = out;
                }
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read Halo's sky", e);
            }
        }
        return pictures.isEmpty() ? null : pictures;
    }

    /** The files changed. */
    public static void forget() {
        pictures = null;
    }

    private static float partial() {
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    /** Works out this picture's light, once however many ask for it. */
    private static void work(ClientLevel level) {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        float partial = partial();
        long key = level.getGameTime() * 1000L + (long) (partial * 999.0f);
        if (key == worked) {
            return;
        }
        worked = key;
        float angle = (float) Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, partial));
        SUN.set((float) -Math.sin(angle), (float) Math.cos(angle), 0.38f).normalize().rotateY(round);
        if (AIR.follow(SUN.y, 12)) {
            fresh = true;
            float[] c = new float[3];
            float sum = 0.0f;
            int n = 0;
            for (double up = 0.05; up < 1.0; up += 0.1) {
                for (double turn = 0.0; turn < 3.2; turn += 0.35) {
                    AIR.look(up, turn, c);
                    sum += c[0] * 0.2126f + c[1] * 0.7152f + c[2] * 0.0722f;
                    n++;
                }
            }
            mean = sum / n;
        }
        // What is left without a sun: the ring's own light, scattered.
        float night = night();
        DARK[0] = 0.0007f * night;
        DARK[1] = 0.0014f * night;
        DARK[2] = 0.0034f * night;
        float want = exposure(mean);
        exposed = Float.isNaN(exposed) || Math.abs(want - exposed) > want * 0.5f ? want : exposed + (want - exposed) * 0.08f;
    }

    /** 0 by day, 1 at night. */
    private static float night() {
        float x = Math.clamp((0.04f - SUN.y) / 0.24f, 0.0f, 1.0f);
        return x * x * (3.0f - 2.0f * x);
    }

    /** How far below level the land ends, along the ring and the other way, as angles; and when they were last worked out. */
    private static float lowerAhead, lowerBehind;
    private static long lowered = Long.MIN_VALUE;

    /**
     * Looks how far down the edge of the land is from up here, for the foot of the ring to stand on it.
     * Only the land either foot comes down to counts, and it moves there slowly: chunks come and go.
     */
    private static void lower(ClientLevel level) {
        long now = System.nanoTime();
        float step = lowered == Long.MIN_VALUE || now < lowered ? 1.0f : 1.0f - (float) Math.exp((lowered - now) * 1.0e-9);
        lowered = now;
        var eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
        int far = Minecraft.getInstance().options.getEffectiveRenderDistance() * 16;
        for (int end = 0; end < 2; end++) {
            float sum = 0.0f;
            for (int i = -2; i <= 2; i++) {
                double turn = RUNS + round + Math.PI * end + i * 0.16;
                double land = level.getSeaLevel();
                // The outermost chunks may not be there yet: then it is the next one in that counts.
                for (double at = far; at >= far * 0.6; at -= 16.0) {
                    int x = (int) Math.floor(eye.x + Math.sin(turn) * at);
                    int z = (int) Math.floor(eye.z + Math.cos(turn) * at);
                    if (level.hasChunk(x >> 4, z >> 4)) {
                        land = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                        break;
                    }
                }
                sum += (float) Math.atan2(eye.y - land, far);
            }
            // Any lower and the sky would hang over the land like a bowl.
            float want = Math.clamp(sum / 5.0f, 0.0f, 0.10f);
            want += (dev.halo3mc.client.vista.Vista.dip(eye.y) - want) * dev.halo3mc.client.vista.Vista.shown();
            if (end == 0) {
                lowerAhead += (want - lowerAhead) * step;
            } else {
                lowerBehind += (want - lowerBehind) * step;
            }
        }
    }

    /** Turns the rain and thunder of the hour into grey. */
    private static float rain(ClientLevel level) {
        return Math.clamp(level.getRainLevel(partial()) * (0.86f + 0.14f * level.getThunderLevel(partial())), 0.0f, 1.0f);
    }

    /**
     * What far land fades into, as shown: the air just over the horizon where the camera looks.
     *
     * @return false when Minecraft's own is to stay
     */
    public static boolean haze(ClientLevel level, Vector3f out) {
        if (!over(level)) {
            return false;
        }
        hazed(level, out);
        return true;
    }

    private static void hazed(ClientLevel level, Vector3f out) {
        work(level);
        Vector3f look = new Vector3f(0.0f, 0.0f, -1.0f).rotate(Minecraft.getInstance().gameRenderer.mainCamera().rotation());
        double turn = Math.atan2(look.x, look.z) - Math.atan2(SUN.x, SUN.z);
        float[] c = new float[3];
        float[] sum = new float[3];
        // A little to each side as well, so that it does not change colour at every glance.
        for (int i = -2; i <= 2; i++) {
            double t = Math.abs(Math.IEEEremainder(turn + i * 0.35, Math.PI * 2.0));
            AIR.look(0.035, t, c);
            for (int j = 0; j < 3; j++) {
                sum[j] += c[j] / 5.0f;
            }
        }
        float rain = rain(level);
        float grey = (sum[0] * 0.2126f + sum[1] * 0.7152f + sum[2] * 0.0722f) * 0.62f + (DARK[0] + DARK[1] + DARK[2]) * 0.4f;
        float[] lid = {grey * 0.92f, grey * 0.98f, grey * 1.06f};
        for (int j = 0; j < 3; j++) {
            float light = sum[j] + DARK[j] * 2.2f;
            out.setComponent(j, shown((light + (lid[j] - light) * rain * 0.92f) * exposed));
        }
    }

    /** The colours of the sky overhead and over the land, as shown, for what stands under it; false when they are Minecraft's own. */
    public static boolean colours(ClientLevel level, Vector3f overhead, Vector3f haze) {
        if (!haze(level, haze)) {
            return false;
        }
        float[] c = new float[3];
        AIR.look(0.8, 1.6, c);
        for (int j = 0; j < 3; j++) {
            overhead.setComponent(j, shown((c[j] + DARK[j]) * exposed));
        }
        return true;
    }

    /** The light of the sun down here, or of what lights the night, for whoever wants to match it. */
    static void sunlight(float[] out) {
        Air.sunlight(0.4, SUN.y, out);
        for (int c = 0; c < 3; c++) {
            out[c] *= Air.SUN;
        }
    }

    // ------------------------------------------------------------------ drawing

    private static void vector(ByteBuffer out, float x, float y, float z, float w) {
        out.putFloat(x).putFloat(y).putFloat(z).putFloat(w);
    }

    private static final ByteBuffer BLOCK_STAGING = org.lwjgl.BufferUtils.createByteBuffer(BYTES);

    private static ByteBuffer block(ClientLevel level) {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        var probe = camera.attributeProbe();
        float partial = partial();
        float moon = (float) Math.toRadians(probe.getValue(EnvironmentAttributes.MOON_ANGLE, partial));
        float star = (float) Math.toRadians(probe.getValue(EnvironmentAttributes.STAR_ANGLE, partial));
        float rain = rain(level);
        float seconds = (float) (level.getGameTime() % 1728000L) / 20.0f + partial / 20.0f;
        ByteBuffer out = BLOCK_STAGING.clear();
        float rises = Math.clamp((SUN.y + 0.03f) / 0.05f, 0.0f, 1.0f);
        vector(out, SUN.x, SUN.y, SUN.z, rises);
        Vector3f giant = new Vector3f((float) -Math.sin(moon), (float) Math.cos(moon), 0.38f).normalize().rotateY(round);
        vector(out, giant.x, giant.y, giant.z, probe.getValue(EnvironmentAttributes.MOON_PHASE, partial).index() * (float) Math.PI / 4.0f);
        Vector3f along = new Vector3f((float) Math.sin(RUNS + round), 0.0f, (float) Math.cos(RUNS + round));
        Vector3f across = new Vector3f(along.z, 0.0f, -along.x);
        Vector3f up = new Vector3f(0.0f, (float) Math.cos(LEANS), 0.0f).add(across.mul((float) Math.sin(LEANS)));
        vector(out, up.x, up.y, up.z, HALF_WIDTH);
        vector(out, along.x, along.y, along.z, 0.0f);
        // Skies are never quite the same two days running.
        double slow = seconds / 300.0;
        float cover = 0.42f + 0.16f * (float) (Math.sin(slow * 1.7) * 0.6 + Math.sin(slow * 0.61 + 2.0) * 0.4);
        cover = cover + (1.18f - cover) * rain;
        vector(out, cover, rain, flash(level), seconds);
        vector(out, (float) (camera.position().x % 5200000.0), (float) camera.position().y, (float) (camera.position().z % 5200000.0), exposed);
        float[] light = new float[3];
        sunlight(light);
        float night = night();
        // By night the far side of the ring lights the clouds.
        float left = (1.0f - 0.85f * rain);
        vector(out, light[0] * left + 0.012f * night, light[1] * left + 0.019f * night, light[2] * left + 0.032f * night, night);
        Vector3f haze = new Vector3f();
        hazed(level, haze);
        vector(out, haze.x, haze.y, haze.z, 0.045f);
        vector(out, DARK[0], DARK[1], DARK[2], night * (1.0f - rain));
        Matrix3f stars = new Matrix3f().rotateZ(-star).rotateX(-0.36f).rotateY(-round);
        vector(out, stars.m00, stars.m10, stars.m20, lowerAhead);
        vector(out, stars.m01, stars.m11, stars.m21, lowerBehind);
        vector(out, stars.m02, stars.m12, stars.m22, 0.0f);
        // By day the eye is closed to it; it still has to be seen.
        vector(out, 0.0f, 0.0f, 0.0f, 0.95f + (0.10f - 0.95f) * night);
        return out.flip();
    }

    private static float flash(ClientLevel level) {
        return ((dev.halo3mc.mixin.SkyFlashAccessor) level).halo3mc$skyFlash() > 0 ? 0.8f : 0.0f;
    }

    private static GpuBuffer box() {
        if (box == null) {
            float[][] faces = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            ByteBuffer all = MemoryUtil.memAlloc(36 * 12).order(ByteOrder.nativeOrder());
            for (float[] f : faces) {
                Vector3f n = new Vector3f(f[0], f[1], f[2]);
                Vector3f a = new Vector3f(f[1], f[2], f[0]);
                Vector3f b = new Vector3f(f[2], f[0], f[1]);
                for (int[] c : new int[][] {{-1, -1}, {1, -1}, {1, 1}, {-1, -1}, {1, 1}, {-1, 1}}) {
                    all.putFloat(n.x + a.x * c[0] + b.x * c[1]).putFloat(n.y + a.y * c[0] + b.y * c[1]).putFloat(n.z + a.z * c[0] + b.z * c[1]);
                }
            }
            box = RenderSystem.getDevice().createBuffer(() -> "halo sky", GpuBuffer.USAGE_VERTEX, all.flip());
            MemoryUtil.memFree(all);
        }
        return box;
    }

    private static void colours(CommandEncoder encoder) {
        if (airTexture == null) {
            airTexture = RenderSystem.getDevice().createTexture(() -> "halo air", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA16_FLOAT, Air.WIDE, Air.HIGH, 1, 1);
            airView = RenderSystem.getDevice().createTextureView(airTexture);
            fresh = true;
        }
        if (!fresh) {
            return;
        }
        fresh = false;
        float[] from = AIR.colours();
        ByteBuffer halves = MemoryUtil.memAlloc(Air.WIDE * Air.HIGH * 8).order(ByteOrder.nativeOrder());
        try {
            for (int i = 0; i < Air.WIDE * Air.HIGH; i++) {
                halves.putShort(Float.floatToFloat16(from[i * 3])).putShort(Float.floatToFloat16(from[i * 3 + 1]))
                        .putShort(Float.floatToFloat16(from[i * 3 + 2])).putShort(Float.floatToFloat16(1.0f));
            }
            encoder.writeToTexture(airTexture, halves.flip(), 0, 0, 0, 0, Air.WIDE, Air.HIGH);
        } finally {
            MemoryUtil.memFree(halves);
        }
    }

    private static GpuBufferSlice uniforms, transforms;
    private static HaloTextures.Entry[] shown;

    /**
     * Has everything ready for {@link #draw}.
     *
     * @return false when it could not, and Minecraft's own is wanted
     */
    public static boolean ready() {
        ClientLevel level = Minecraft.getInstance().level;
        if (!over(level) || !outside(0.0f)) {
            return false;
        }
        dev.halo3mc.client.vista.Vista.paint();
        Round.paint(RenderSystem.getDevice().createCommandEncoder());
        return true;
    }

    /** The same for somebody who looks out of a level that has no such sky itself. */
    public static boolean outside(float turned) {
        round = turned;
        ClientLevel level = Minecraft.getInstance().level;
        if (!enabled || level == null || pictures() == null || pipeline == null || !uploaded()) {
            return false;
        }
        work(level);
        lower(level);
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        colours(encoder);
        uniforms = encoder.transientMemory().uploadGpu(block(level), 256, GpuBuffer.USAGE_UNIFORM);
        transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy(), new Vector4f(1.0f));
        return true;
    }

    /** Whether all its pictures are there. */
    public static boolean uploaded() {
        if (pictures() == null) {
            return false;
        }
        HaloTextures.upload();
        HaloTextures.Entry[] all = new HaloTextures.Entry[PICTURES.length];
        for (int i = 0; i < all.length; i++) {
            all[i] = HaloTextures.get(pictures().get(PICTURES[i]));
            if (!all[i].ready()) {
                return false;
            }
        }
        shown = all;
        return true;
    }

    /**
     * The ring from outside and the sun, in front of whatever sky there is, for a scene that plays out there. All ways are the world's.
     *
     * @param sun towards it
     * @param middle from the camera to the middle of the ring, in the ring's own blocks
     * @param through the way through the ring
     * @param radius of its outside, in its own blocks; @param half its width, halved
     * @param turned how far it has turned
     * @param open how far the eye is open
     * @param alone whether the rooms of the map are not to be seen, for a camera far outside of them
     */
    public record Space(Vector3f sun, Vector3f middle, Vector3f through, float radius, float half, float turned, float open, boolean alone) {
    }

    /** Has everything ready for {@link #space}. @return false when it could not */
    public static boolean ready(Space space) {
        if (pipelineSpace == null || !uploaded()) {
            return false;
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        colours(encoder);
        ByteBuffer out = BLOCK_STAGING.clear();
        Vector3f sun = new Vector3f(space.sun).normalize(), through = new Vector3f(space.through).normalize();
        Vector3f across = new Vector3f(0.0f, 1.0f, 0.0f).sub(new Vector3f(through).mul(through.y));
        across = across.lengthSquared() < 1.0e-3f ? new Vector3f(1.0f, 0.0f, 0.0f) : across.normalize();
        vector(out, sun.x, sun.y, sun.z, 1.0f);
        vector(out, 0.0f, 1.0f, 0.0f, -100.0f);
        vector(out, space.middle.x, space.middle.y, space.middle.z, space.radius);
        vector(out, through.x, through.y, through.z, space.turned);
        vector(out, 0.0f, 0.0f, 0.0f, (float) (System.nanoTime() / 1_000_000L % 1_000_000L) / 1000.0f);
        vector(out, 0.0f, 0.0f, 0.0f, space.open);
        vector(out, 0.0f, 0.0f, 0.0f, 1.0f);
        vector(out, 0.0f, 0.0f, 0.0f, 0.045f);
        vector(out, 0.0f, 0.0f, 0.0f, 0.0f);
        vector(out, 1.0f, 0.0f, 0.0f, 0.0f);
        vector(out, 0.0f, 1.0f, 0.0f, 0.0f);
        vector(out, 0.0f, 0.0f, 1.0f, 0.0f);
        vector(out, across.x, across.y, across.z, space.half);
        uniforms = encoder.transientMemory().uploadGpu(out.flip(), 256, GpuBuffer.USAGE_UNIFORM);
        transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy(), new Vector4f(1.0f));
        return true;
    }

    /** Draws it wherever nothing stands before it. */
    public static void space(RenderPass pass) {
        drawWith(pass, pipelineSpace);
    }

    /** Draws it wherever nothing stands before it (or into Minecraft 26.4's color-only sky target for improved fog). */
    public static void draw(RenderPass pass) {
        drawWith(pass, pass.activeSubpass().depthStencilAttachment() >= 0 ? pipeline : pipelineColorOnly);
        dev.halo3mc.client.vista.Vista.lay(pass);
    }

    /**
     * Composites only Halo's ring and gas giant onto an Iris-shaded sky at depth 0, so shader clouds,
     * sunlight, and horizon haze remain intact while mountains and trees naturally occlude the ring.
     */
    public static void drawRingOverlay(com.mojang.blaze3d.pipeline.RenderTarget target) {
        if (!ready() || pipelineRingOverlay == null) {
            return;
        }
        GpuTextureView colorView = target.getColorTextureView();
        GpuTextureView depthView = target.getDepthTextureView();
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "halo ring over shaders", GpuPass.layout(colorView, depthView),
                colorView, Optional.empty(), depthView, java.util.OptionalDouble.empty())) {
            drawWith(pass, pipelineRingOverlay);
        }
    }

    /** All of it at once, with the land on all sides in front, for {@link Round}. */
    static void around(RenderPass pass, GpuTextureView land) {
        dress(pass, pipelineRound);
        pass.setUniform("Around", land, HaloTextures.sampler(false, true));
        pass.draw(3, 1, 0, 0);
    }

    private static void drawWith(RenderPass pass, RenderPipeline active) {
        dress(pass, active);
        pass.setVertexBuffer(0, box().slice());
        pass.draw(36, 1, 0, 0);
    }

    private static void dress(RenderPass pass, RenderPipeline active) {
        GpuPass.use(pass, active);
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        pass.setUniform("HaloSky", uniforms);
        pass.setUniform("Air", airView, HaloTextures.sampler(true, true));
        for (int i = 0; i < shown.length; i++) {
            boolean clampY = PICTURES[i].equals("bank") || PICTURES[i].equals("giant");
            pass.setUniform(SAMPLERS[i], shown[i].view(0), HaloTextures.sampler(PICTURES[i].equals("giant"), clampY));
        }
    }
}
