package dev.halo3mc.client.vista;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.client.Compat;
import dev.halo3mc.client.GpuPass;
import dev.halo3mc.client.Looks;
import dev.halo3mc.client.fx.Daylight;
import dev.halo3mc.client.fx.FxRenderer;
import dev.halo3mc.client.sky.HaloSky;
import dev.halo3mc.vista.Vistas;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

/**
 * The land beyond the chunks, out to where the air swallows it. {@link Vistas} says how it lies; here it gets its colours and is drawn into a picture of
 * its own, which comes between the sky and everything that is really there. Nearer plots are finer, and what has chunks is left out.
 */
public final class Vista {
    private static final int SORTS = Vistas.SORTS, POINTS = Vistas.POINTS, EDGE = POINTS * 4;
    /** How far it goes, in blocks, and how near a plot has to be, in its own widths, for finer ones to take its place. */
    private static final double FAR = 6100.0, FINER = 1.5;
    /** Bytes of a point. */
    private static final int POINT = 24;
    private static final VertexFormat FORMAT = VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).addAttribute("Ground", GpuFormat.RGBA8_UNORM)
            .addAttribute("Trees", GpuFormat.RGBA8_UNORM).addAttribute("Normal", GpuFormat.RGBA8_SNORM).build();
    /** Chunks a side of what is remembered of those that are there, and ticks one of them has before it counts. */
    private static final int THERE = 129, SETTLES = 2;
    private static final int ASKS = 6;

    private static RenderPipeline land, onLand, onSky;
    private static GpuBuffer indices;
    private static GpuTexture colour, depth, there;
    private static GpuTextureView colourView, depthView, thereView;
    private static ClientLevel level;
    private static Long2ObjectOpenHashMap<Plot> plots = new Long2ObjectOpenHashMap<>();
    private static Long2LongOpenHashMap asked = new Long2LongOpenHashMap();
    /** Whether the world has no such land. */
    private static boolean none;
    private static long tick;
    private static int sea = 63;
    private static int[] since = new int[THERE * THERE];
    private static int middleX = Integer.MIN_VALUE, middleZ;
    private static boolean changed = true;
    /** How much of it is to be seen: it comes up slowly once the rough lie of all of it is known. */
    private static float shown;
    private static boolean whole, painted;
    private static float mistFrom, mistTo = 4096.0f;
    private static List<Drawn> drawn = new ArrayList<>();

    /** A plot on the graphics card. */
    private record Plot(int sort, int x, int z, GpuBuffer points, float low, float high, long[] used) {
    }

    private record Drawn(Plot plot, GpuBufferSlice where) {
    }

    private Vista() {
    }

    public static void register() {
        BindGroupLayout.Builder on = BindGroupLayout.builder().withUniform("HaloVista", UniformType.UNIFORM_BUFFER).withUniform("There", UniformType.COMBINED_IMAGE_SAMPLER);
        land = GpuPass.build(RenderPipeline.builder().withLocation(id("pipeline/halo_vista")).withVertexShader(id("core/halo_vista")).withFragmentShader(id("core/halo_vista"))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS).withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(on.build())
                .withVertexBinding(0, FORMAT).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN, true)).withCull(false));
        GpuPass.expect(land, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
        onLand = laid("halo_vista_on", Optional.of(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)));
        onSky = laid("halo_vista_sky", Optional.empty());
    }

    private static RenderPipeline laid(String name, Optional<DepthStencilState> deep) {
        return GpuPass.build(RenderPipeline.builder().withLocation(id("pipeline/" + name)).withVertexShader(id("core/halo_vista_on")).withFragmentShader(id("core/halo_vista_on"))
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("HaloVista", UniformType.UNIFORM_BUFFER).withUniform("Picture", UniformType.COMBINED_IMAGE_SAMPLER).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(deep).withCull(false));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, path);
    }

    /** Whether there can be any: another mod that draws far land, or a shader pack with an air of its own, goes before it. */
    private static boolean wanted(Minecraft mc) {
        return mc.level != null && mc.player != null && Looks.horizon() && HaloSky.over(mc.level) && HaloSky.there() && mc.level.dimension() == Level.OVERWORLD && !Compat.distantHorizonsLoaded()
                && !Compat.irisShaderPackActive() && Arenas.mapOf(mc.level) == null && ClientPlayNetworking.canSend(Vistas.Ask.TYPE);
    }

    /** How much of it is to be seen just now, 0 to 1. */
    public static float shown() {
        return painted ? shown : 0.0f;
    }

    /** How far down from level the land ends, seen from that height. */
    public static float dip(double high) {
        return (float) Math.atan2(Math.max(0.0, high - sea), FAR);
    }

    // ------------------------------------------------------------------ what there is

    public static void tick(Minecraft mc) {
        if (mc.level != level) {
            level = mc.level;
            plots.values().forEach(p -> p.points.close());
            plots.clear();
            asked.clear();
            none = false;
            shown = 0.0f;
            middleX = Integer.MIN_VALUE;
        }
        if (none || !wanted(mc)) {
            shown = 0.0f;
            return;
        }
        tick++;
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        if (tick % 2 == 0) {
            ask(eye);
        } else {
            chunks(eye);
        }
        shown = Math.clamp(shown + (whole ? 0.02f : -0.02f), 0.0f, 1.0f);
        if (tick % 200 == 0) {
            plots.values().removeIf(p -> {
                if (tick - p.used[0] > 1200) {
                    p.points.close();
                    return true;
                }
                return false;
            });
        }
    }

    private static long key(int sort, int x, int z) {
        return (long) sort << 60 | (x & 0x3FFFFFFFL) << 30 | z & 0x3FFFFFFFL;
    }

    private static double apart(int sort, int x, int z, Vec3 eye) {
        double wide = Vistas.wide(sort);
        double dx = Math.max(Math.max(x * wide - eye.x, eye.x - (x + 1) * wide), 0.0), dz = Math.max(Math.max(z * wide - eye.z, eye.z - (z + 1) * wide), 0.0);
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Everything that is needed from here and not there yet, the roughest first and then the nearest. */
    private static void ask(Vec3 eye) {
        asked.long2LongEntrySet().removeIf(e -> tick - e.getLongValue() > 400);
        int top = SORTS - 1;
        double wide = Vistas.wide(top);
        List<long[]> wants = new ArrayList<>();
        boolean all = true;
        for (int x = Mth.floor((eye.x - FAR) / wide); x <= Mth.floor((eye.x + FAR) / wide); x++) {
            for (int z = Mth.floor((eye.z - FAR) / wide); z <= Mth.floor((eye.z + FAR) / wide); z++) {
                if (apart(top, x, z, eye) < FAR) {
                    want(top, x, z, eye, wants);
                    // Once it is there, what comes up at its far end may come up late.
                    all &= apart(top, x, z, eye) > (whole ? 1800.0 : FAR * 0.75) || plots.containsKey(key(top, x, z));
                }
            }
        }
        whole = all;
        if (asked.size() >= ASKS || wants.isEmpty()) {
            return;
        }
        wants.sort(java.util.Comparator.<long[]>comparingLong(w -> -w[0]).thenComparingLong(w -> w[3]));
        for (long[] w : wants) {
            if (asked.size() >= ASKS) {
                break;
            }
            asked.put(key((int) w[0], (int) w[1], (int) w[2]), tick);
            ClientPlayNetworking.send(new Vistas.Ask((int) w[0], (int) w[1], (int) w[2]));
        }
    }

    private static void want(int sort, int x, int z, Vec3 eye, List<long[]> wants) {
        long key = key(sort, x, z);
        double far = apart(sort, x, z, eye);
        if (!plots.containsKey(key) && !asked.containsKey(key)) {
            wants.add(new long[] {sort, x, z, (long) far});
        }
        if (sort > 0 && far < Vistas.wide(sort) * FINER && !covered(sort, x, z)) {
            for (int i = 0; i < 4; i++) {
                want(sort - 1, x * 2 + (i & 1), z * 2 + (i >> 1), eye, wants);
            }
        }
    }

    /** Whether chunks are there for all of a plot. */
    private static boolean covered(int sort, int x, int z) {
        int wide = Vistas.wide(sort) >> 4;
        if (wide > THERE / 2) {
            return false;
        }
        for (int cx = x * wide; cx < (x + 1) * wide; cx++) {
            for (int cz = z * wide; cz < (z + 1) * wide; cz++) {
                int dx = cx - middleX + THERE / 2, dz = cz - middleZ + THERE / 2;
                if (dx < 0 || dz < 0 || dx >= THERE || dz >= THERE || since[dz * THERE + dx] < SETTLES) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether a chunk is there and has been made into what the graphics card draws, where its ground is. */
    private static boolean drawn(int cx, int cz) {
        if (!level.hasChunk(cx, cz)) {
            return false;
        }
        int x = (cx << 4) + 8, z = (cz << 4) + 8;
        return Minecraft.getInstance().levelRenderer.isSectionCompiledAndVisible(new BlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z), net.minecraft.util.Util.getMillis());
    }

    /** Which chunks are there, and have been long enough to be seen. */
    private static void chunks(Vec3 eye) {
        int cx = Mth.floor(eye.x) >> 4, cz = Mth.floor(eye.z) >> 4;
        if (cx != middleX || cz != middleZ) {
            int[] moved = new int[since.length];
            int ox = cx - middleX, oz = cz - middleZ;
            for (int z = 0; middleX != Integer.MIN_VALUE && z < THERE; z++) {
                for (int x = 0; x < THERE; x++) {
                    int fx = x + ox, fz = z + oz;
                    moved[z * THERE + x] = fx >= 0 && fz >= 0 && fx < THERE && fz < THERE ? since[fz * THERE + fx] : 0;
                }
            }
            since = moved;
            middleX = cx;
            middleZ = cz;
            changed = true;
        }
        int far = Math.min(THERE / 2, Minecraft.getInstance().options.getEffectiveRenderDistance() + 2);
        for (int z = THERE / 2 - far; z <= THERE / 2 + far; z++) {
            for (int x = THERE / 2 - far; x <= THERE / 2 + far; x++) {
                int at = z * THERE + x, before = since[at];
                boolean is = drawn(cx + x - THERE / 2, cz + z - THERE / 2);
                since[at] = is ? Math.min(before + 1, SETTLES) : 0;
                changed |= before >= SETTLES != since[at] >= SETTLES;
            }
        }
    }

    // ------------------------------------------------------------------ a plot's look

    /** The ground of a kind of land, its trees, and how many of them: colours from 0 to 255. */
    private record Kind(int ground, int trees, int many, int water, boolean icy) {
    }

    private static Kind kind(Holder<Biome> holder, int x, int z) {
        Biome biome = holder.value();
        String name = holder.unwrapKey().map(k -> k.identifier().getPath()).orElse("");
        int grass = shade(biome.getGrassColor(x, z), 0.60f), leaves = shade(biome.getFoliageColor(), 0.42f), water = shade(biome.getWaterColor(), 0.62f);
        int many = name.contains("dark_forest") || name.contains("jungle") || name.contains("mangrove") ? 250 : name.contains("forest") || name.contains("taiga") || name.contains("cherry")
                || name.contains("pale_garden") ? 215 : name.contains("swamp") || name.contains("grove") ? 150 : name.contains("savanna") || name.contains("wooded") ? 70 : name.contains("windswept") ? 40 : name.contains("plains") ? 8 : 0;
        if (name.contains("taiga") || name.contains("grove")) {
            leaves = shade(0x619961, 0.42f);
        } else if (name.contains("birch")) {
            leaves = shade(0x80A755, 0.50f);
        } else if (name.contains("cherry")) {
            leaves = 0xE5A9C8;
        } else if (name.contains("pale_garden")) {
            leaves = 0x7C8078;
        }
        int ground = name.contains("desert") || name.contains("beach") ? 0xDBCFA3 : name.contains("badlands") ? 0xB5652F : name.contains("stony") || name.contains("gravelly") ? 0x828282
                : name.contains("mushroom") ? 0x6F6265 : name.contains("ocean") || name.contains("river") ? 0xC2B68E : grass;
        boolean icy = name.contains("snowy") || name.contains("frozen") || name.contains("ice_") || name.contains("jagged") || name.contains("grove");
        return new Kind(ground, leaves, many, water, icy);
    }

    private static int shade(int colour, float by) {
        return (int) ((colour >> 16 & 255) * by) << 16 | (int) ((colour >> 8 & 255) * by) << 8 | (int) ((colour & 255) * by);
    }

    /** One has come. */
    public static void comes(Vistas.Plot p) {
        ClientLevel now = Minecraft.getInstance().level;
        if (now == null || now != level) {
            return;
        }
        long key = key(p.sort(), p.x(), p.z());
        asked.remove(key);
        if (p.highs().length != POINTS * POINTS || p.kinds().length != POINTS * POINTS) {
            none = true;
            return;
        }
        sea = p.sea();
        int step = Vistas.FINEST << p.sort(), x0 = p.x() * Vistas.wide(p.sort()), z0 = p.z() * Vistas.wide(p.sort());
        var registry = now.registryAccess().lookupOrThrow(Registries.BIOME);
        Kind[] kinds = new Kind[p.biomes().length];
        for (int i = 0; i < kinds.length; i++) {
            Holder<Biome> biome = registry.get(p.biomes()[i] & ~Vistas.WET).map(h -> (Holder<Biome>) h).orElse(null);
            kinds[i] = biome == null ? new Kind(0x6A8A4A, 0x3A5A2A, 0, 0x3050A0, false) : kind(biome, x0, z0);
        }
        ByteBuffer out = MemoryUtil.memAlloc((POINTS * POINTS + EDGE) * POINT);
        float low = Float.MAX_VALUE, high = -Float.MAX_VALUE;
        try {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int i = 0; i < POINTS * POINTS + EDGE; i++) {
                // After the points themselves its rim once more, farther down, so that there is no gap to a rougher neighbour.
                int e = i - POINTS * POINTS, of = e < 0 ? i : rim(e);
                int k = of % POINTS, j = of / POINTS;
                int n = p.kinds()[of] & 255;
                Kind kind = kinds[Math.min(n, kinds.length - 1)];
                boolean wet = (p.biomes()[Math.min(n, kinds.length - 1)] & Vistas.WET) != 0;
                int top = p.highs()[of];
                boolean snow = !wet && (kind.icy || registry.get(p.biomes()[Math.min(n, kinds.length - 1)] & ~Vistas.WET)
                        .map(b -> b.value().coldEnoughToSnow(at.set(x0 + k * step, top, z0 + j * step), p.sea())).orElse(false));
                float y = top + (wet ? -0.1f : kind.many / 255.0f * 6.0f);
                low = Math.min(low, y);
                high = Math.max(high, y);
                out.putFloat(k * step).putFloat(e < 0 ? y : y - step * 1.5f - 10.0f).putFloat(j * step);
                int ground = wet ? kind.water : snow ? 0xF0F4F8 : kind.ground;
                put(out, ground, wet ? 0 : kind.many);
                put(out, snow ? mixed(kind.trees, 0xE8EEF4, 0.35f) : kind.trees, wet ? 255 : 0);
                float dx = rise(p.highs(), k + 1, j) - rise(p.highs(), k - 1, j), dz = rise(p.highs(), k, j + 1) - rise(p.highs(), k, j - 1);
                float wx = (k == 0 || k == POINTS - 1 ? 1 : 2) * step, wz = (j == 0 || j == POINTS - 1 ? 1 : 2) * step;
                Vector3f up = new Vector3f(-dx / wx, 1.0f, -dz / wz).normalize();
                out.put((byte) (up.x * 127)).put((byte) (up.y * 127)).put((byte) (up.z * 127)).put((byte) (snow ? 127 : 0));
            }
            Plot old = plots.put(key, new Plot(p.sort(), p.x(), p.z(), RenderSystem.getDevice().createBuffer(() -> "halo vista", GpuBuffer.USAGE_VERTEX, out.flip()), low, high, new long[] {tick}));
            if (old != null) {
                old.points.close();
            }
        } finally {
            MemoryUtil.memFree(out);
        }
    }

    private static float rise(short[] highs, int k, int j) {
        return highs[Math.clamp(j, 0, POINTS - 1) * POINTS + Math.clamp(k, 0, POINTS - 1)];
    }

    private static int mixed(int a, int b, float much) {
        int out = 0;
        for (int s = 0; s < 24; s += 8) {
            out |= (int) ((a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * much) << s;
        }
        return out;
    }

    private static void put(ByteBuffer out, int colour, int last) {
        out.put((byte) (colour >> 16)).put((byte) (colour >> 8)).put((byte) colour).put((byte) last);
    }

    /** The point the rim's are over: its four sides one after the other. */
    private static int rim(int e) {
        int i = e % POINTS;
        return switch (e / POINTS) {
            case 0 -> i;
            case 1 -> (POINTS - 1) * POINTS + i;
            case 2 -> i * POINTS;
            default -> i * POINTS + POINTS - 1;
        };
    }

    private static int count() {
        return Vistas.FIELDS * Vistas.FIELDS * 6 + 4 * Vistas.FIELDS * 6;
    }

    private static GpuBuffer indices() {
        if (indices == null) {
            ByteBuffer out = MemoryUtil.memAlloc(count() * 2);
            for (int j = 0; j < Vistas.FIELDS; j++) {
                for (int i = 0; i < Vistas.FIELDS; i++) {
                    quad(out, j * POINTS + i, j * POINTS + i + 1, (j + 1) * POINTS + i, (j + 1) * POINTS + i + 1);
                }
            }
            for (int e = 0; e < EDGE; e++) {
                if (e % POINTS < POINTS - 1) {
                    quad(out, rim(e), rim(e + 1), POINTS * POINTS + e, POINTS * POINTS + e + 1);
                }
            }
            indices = RenderSystem.getDevice().createBuffer(() -> "halo vista", GpuBuffer.USAGE_INDEX, out.flip());
            MemoryUtil.memFree(out);
        }
        return indices;
    }

    private static void quad(ByteBuffer out, int a, int b, int c, int d) {
        out.putShort((short) a).putShort((short) b).putShort((short) c).putShort((short) c).putShort((short) b).putShort((short) d);
    }

    // ------------------------------------------------------------------ drawing

    /** Minecraft's air has to be as thin as it is over the far land, or the two would not go together. */
    public static void air(FogData fog) {
        mistFrom = fog.environmentalStart;
        mistTo = fog.environmentalEnd;
        if (shown() <= 0.0f || fog.environmentalEnd < 300.0f) {
            return;
        }
        fog.environmentalEnd = mistTo *= 1.0f + 3.2f * shown;
        if (!sampled) {
            // The last chunks do not fade into an air that is not behind them.
            fog.renderDistanceStart += 4096.0f * shown;
            fog.renderDistanceEnd += 4096.0f * shown;
        }
    }

    /** Whether Minecraft lets the last chunks fade into the picture that is behind them, which is then this one. */
    private static boolean sampled;

    public static void sampled(boolean on) {
        sampled = on;
    }

    /** Draws it into its own picture, before anything else of the level is. */
    public static void paint() {
        painted = false;
        Minecraft mc = Minecraft.getInstance();
        if (none || land == null || plots.isEmpty() || !whole && shown <= 0.0f || level != mc.level || !wanted(mc) || middleX == Integer.MIN_VALUE) {
            return;
        }
        var camera = mc.gameRenderer.mainCamera();
        if (camera.getFogType() != FogType.NONE || mc.player.hasEffect(MobEffects.BLINDNESS) || mc.player.hasEffect(MobEffects.DARKNESS)) {
            return;
        }
        painted = true;
        if (shown <= 0.0f) {
            return;
        }
        Vec3 eye = camera.position();
        Vector3f look = new Vector3f(0.0f, 0.0f, -1.0f).rotate(camera.rotation());
        Matrix4f view = RenderSystem.getModelViewMatrixCopy();
        drawn.clear();
        int top = SORTS - 1;
        double wide = Vistas.wide(top);
        for (int x = Mth.floor((eye.x - FAR) / wide); x <= Mth.floor((eye.x + FAR) / wide); x++) {
            for (int z = Mth.floor((eye.z - FAR) / wide); z <= Mth.floor((eye.z + FAR) / wide); z++) {
                if (apart(top, x, z, eye) < FAR) {
                    gather(top, x, z, eye, look, view);
                }
            }
        }
        RenderTarget main = mc.gameRenderer.mainRenderTarget();
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        pictures(main.width, main.height);
        if (changed) {
            mark(encoder);
        }
        block = block(encoder, mc, eye, main.height);
        try (RenderPass pass = encoder.createRenderPass(() -> "halo vista", GpuPass.layout(colourView, depthView), colourView, Optional.of(new Vector4f(0.0f)), depthView, OptionalDouble.of(0.0))) {
            GpuPass.use(pass, land);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("HaloVista", block);
            pass.setUniform("There", thereView, FxRenderer.exact());
            pass.setIndexBuffer(indices(), IndexType.SHORT);
            for (Drawn d : drawn) {
                pass.setUniform("DynamicTransforms", d.where);
                pass.setVertexBuffer(0, d.plot.points.slice());
                pass.drawIndexed(count(), 1, 0, 0, 0);
            }
        }
    }

    private static GpuBufferSlice block;

    private static void gather(int sort, int x, int z, Vec3 eye, Vector3f look, Matrix4f view) {
        Plot plot = plots.get(key(sort, x, z));
        if (plot != null) {
            plot.used[0] = tick;
        }
        if (covered(sort, x, z)) {
            return;
        }
        if (sort > 0 && apart(sort, x, z, eye) < Vistas.wide(sort) * FINER) {
            boolean ready = true;
            for (int i = 0; i < 4 && ready; i++) {
                int fx = x * 2 + (i & 1), fz = z * 2 + (i >> 1);
                ready = plots.containsKey(key(sort - 1, fx, fz)) || covered(sort - 1, fx, fz);
            }
            if (ready) {
                for (int i = 0; i < 4; i++) {
                    gather(sort - 1, x * 2 + (i & 1), z * 2 + (i >> 1), eye, look, view);
                }
                return;
            }
        }
        if (plot == null) {
            return;
        }
        double wide = Vistas.wide(sort), high = (plot.high - plot.low) * 0.5;
        Vector3f to = new Vector3f((float) (x * wide - eye.x), (float) -eye.y, (float) (z * wide - eye.z));
        double mx = to.x + wide * 0.5, my = plot.low + high - eye.y, mz = to.z + wide * 0.5, round = Math.sqrt(wide * wide * 0.5 + high * high);
        if (mx * look.x + my * look.y + mz * look.z < -round) {
            return; // all of it is behind him
        }
        drawn.add(new Drawn(plot, RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(view).translate(to), new Vector4f(to, 1.0f))));
    }

    private static void pictures(int width, int height) {
        if (colour == null || colour.getWidth(0) != width || colour.getHeight(0) != height) {
            if (colour != null) {
                colourView.close();
                colour.close();
                depthView.close();
                depth.close();
            }
            var device = RenderSystem.getDevice();
            colour = device.createTexture(() -> "halo vista", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            colourView = device.createTextureView(colour);
            depth = device.createTexture(() -> "halo vista depth", GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.D32_FLOAT, width, height, 1, 1);
            depthView = device.createTextureView(depth);
        }
        if (there == null) {
            there = RenderSystem.getDevice().createTexture(() -> "halo chunks", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.R8_UNORM, THERE, THERE, 1, 1);
            thereView = RenderSystem.getDevice().createTextureView(there);
            changed = true;
        }
    }

    private static void mark(CommandEncoder encoder) {
        changed = false;
        ByteBuffer out = MemoryUtil.memAlloc(THERE * THERE);
        try {
            for (int s : since) {
                out.put((byte) (s >= SETTLES ? 255 : 0));
            }
            encoder.writeToTexture(there, out.flip(), 0, 0, 0, 0, THERE, THERE);
        } finally {
            MemoryUtil.memFree(out);
        }
    }

    private static GpuBufferSlice block(CommandEncoder encoder, Minecraft mc, Vec3 eye, int high) {
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var probe = mc.gameRenderer.mainCamera().attributeProbe();
        double angle = Math.toRadians(probe.getValue(EnvironmentAttributes.SUN_ANGLE, partial));
        Vector3f sun = new Vector3f((float) -Math.sin(angle), (float) Math.cos(angle), 0.38f).normalize();
        boolean night = sun.y < -0.06f;
        if (night) {
            sun.set(-sun.x, -sun.y, 0.38f).normalize();
        }
        Vector3f haze = new Vector3f(0.7f, 0.8f, 0.95f);
        HaloSky.haze(level, haze);
        Vector3f hour = new Vector3f((Vector3fc) probe.getValue(EnvironmentAttributes.SKY_LIGHT_COLOR, partial)).mul(probe.getValue(EnvironmentAttributes.SKY_LIGHT_FACTOR, partial));
        float force = Looks.daylight() ? Math.max(Daylight.force(level, partial), 0.0f) : 0.0f;
        return FxRenderer.block(encoder, 16 * 6, out -> {
            vector(out, (float) (eye.x - Math.floor(eye.x / 4096.0) * 4096.0), (float) eye.y, (float) (eye.z - Math.floor(eye.z / 4096.0) * 4096.0), 2.0f / high);
            vector(out, haze.x, haze.y, haze.z, shown);
            vector(out, mistFrom, mistTo, sea, night ? 1.0f : 0.0f);
            vector(out, sun.x, sun.y, sun.z, force);
            vector(out, hour.x, hour.y, hour.z, (float) (level.getGameTime() % 24000L) + partial);
            vector(out, (float) (eye.x - (middleX << 4)), (float) (eye.z - (middleZ << 4)), THERE / 2, (float) FAR);
        });
    }

    private static void vector(ByteBuffer out, float x, float y, float z, float w) {
        out.putFloat(x).putFloat(y).putFloat(z).putFloat(w);
    }

    /** Lays it over the sky, where nothing stands before it. */
    public static void lay(RenderPass pass) {
        if (shown() <= 0.0f || block == null) {
            return;
        }
        GpuPass.use(pass, pass.activeSubpass().depthStencilAttachment() >= 0 ? onLand : onSky);
        pass.setUniform("HaloVista", block);
        pass.setUniform("Picture", colourView, FxRenderer.exact());
        pass.draw(3, 1, 0, 0);
    }
}
