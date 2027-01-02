package dev.halo3mc.client.fx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.client.GpuPass;
import dev.halo3mc.client.Looks;
import dev.halo3mc.client.model.HaloLighting;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryUtil;

/**
 * Halo's sun on the land of an ordinary world: long soft shadows of hills, trees and whatever is built, warm light where it shines and the blue
 * of the sky where it does not. The land is known as a field of columns around the camera, which follows him a few chunks a picture; no block is
 * drawn a second time for it.
 */
public final class Daylight {
    /** How wide the field is, in blocks; a power of two, since it is used round and round. */
    private static final int WIDE = 256, CHUNKS = WIDE / 16, REACH = 112;
    /** Chunks read anew in one picture at most, and pictures after which one is looked at again anyway. */
    private static final int A_PICTURE = 3, STALE = 600;
    /** How thick something may be before it counts as reaching down to the ground. */
    private static final int THICK = 7;
    private static final float NOTHING = -2000.0f;

    private static GpuTexture field, light;
    private static GpuTextureView fieldView, lightView;
    private static ClientLevel level;
    /** Which chunk is in each place of the field, and in which picture it was read. */
    private static long[] whose = new long[CHUNKS * CHUNKS];
    private static int[] read = new int[CHUNKS * CHUNKS];
    private static int pictures;

    private Daylight() {
    }

    /** Whether he is where there is a day at all, and wants it to be Halo's. A shader pack brings a sun of its own. */
    public static boolean shines() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && Looks.daylight() && !dev.halo3mc.client.Compat.irisShaderPackActive() && mc.level.dimension() == Level.OVERWORLD && Arenas.mapOf(mc.level) == null
                && (mc.player == null || !mc.player.isEyeInFluid(net.minecraft.tags.FluidTags.WATER));
    }

    /** A block has become another. */
    public static void changed(ClientLevel in, BlockPos pos) {
        int at = slot(pos.getX() >> 4, pos.getZ() >> 4);
        if (in == level && whose[at] == key(pos.getX() >> 4, pos.getZ() >> 4)) {
            read[at] = Integer.MIN_VALUE;
        }
    }

    private static int slot(int cx, int cz) {
        return Math.floorMod(cz, CHUNKS) * CHUNKS + Math.floorMod(cx, CHUNKS);
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    // ------------------------------------------------------------------ the land

    private static void follow(CommandEncoder encoder, ClientLevel now, Vec3 eye) {
        if (field == null) {
            var device = RenderSystem.getDevice();
            field = device.createTexture(() -> "halo land", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA16_FLOAT, WIDE, WIDE, 1, 1);
            fieldView = device.createTextureView(field);
            level = null;
        }
        if (now != level) {
            level = now;
            Arrays.fill(whose, Long.MIN_VALUE);
            Arrays.fill(read, Integer.MIN_VALUE);
        }
        pictures++;
        int cx = (int) Math.floor(eye.x) >> 4, cz = (int) Math.floor(eye.z) >> 4;
        boolean fresh = whose[slot(cx, cz)] != key(cx, cz);
        int left = fresh ? CHUNKS * CHUNKS : A_PICTURE; // the first time all of it at once, behind the loading screen
        for (int ring = 0; ring < CHUNKS / 2 && left > 0; ring++) {
            for (int dx = -ring; dx <= ring && left > 0; dx++) {
                for (int dz = -ring; dz <= ring && left > 0; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    int at = slot(cx + dx, cz + dz);
                    long key = key(cx + dx, cz + dz);
                    if (whose[at] == key && read[at] != Integer.MIN_VALUE && pictures - read[at] < STALE + at * 3) {
                        continue;
                    }
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx + dx, cz + dz);
                    if (chunk == null && whose[at] == key) {
                        continue;
                    }
                    scan(encoder, chunk, cx + dx, cz + dz);
                    whose[at] = key;
                    read[at] = chunk == null ? Integer.MIN_VALUE : pictures;
                    left--;
                }
            }
        }
    }

    private static boolean shades(BlockState state) {
        return !state.isAir() && (state.canOcclude() || state.getBlock() instanceof LeavesBlock);
    }

    private static void scan(CommandEncoder encoder, LevelChunk chunk, int cx, int cz) {
        ByteBuffer out = MemoryUtil.memAlloc(16 * 16 * 8);
        try {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    float top = NOTHING, low = NOTHING, ground = NOTHING, sky = 1.0f;
                    if (chunk != null) {
                        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), least = chunk.getMinY();
                        p.set((cx << 4) + x, y, (cz << 4) + z);
                        while (y > least && !shades(chunk.getBlockState(p.setY(y)))) {
                            y--; // water and glass let the sun through
                        }
                        var shape = chunk.getBlockState(p).getCollisionShape(chunk, p);
                        top = y + (shape.isEmpty() ? 1.0f : (float) Math.min(1.0, shape.max(Direction.Axis.Y)));
                        int down = y;
                        while (down > least && y - down < THICK && shades(chunk.getBlockState(p.setY(down - 1)))) {
                            down--;
                        }
                        ground = top;
                        if (y - down < THICK && down > least) {
                            low = down;
                            int floor = down - 1;
                            while (floor > least && !shades(chunk.getBlockState(p.setY(floor)))) {
                                floor--;
                            }
                            ground = floor + 1.0f;
                            sky = level.getBrightness(LightLayer.SKY, p.setY(floor + 1)) / 15.0f;
                        }
                    }
                    out.putShort(Float.floatToFloat16(top)).putShort(Float.floatToFloat16(low)).putShort(Float.floatToFloat16(ground)).putShort(Float.floatToFloat16(sky));
                }
            }
            encoder.writeToTexture(field, out.flip(), 0, 0, Math.floorMod(cx, CHUNKS) * 16, Math.floorMod(cz, CHUNKS) * 16, 16, 16);
        } finally {
            MemoryUtil.memFree(out);
        }
    }

    // ------------------------------------------------------------------ the light

    /** How much of it there is: less in rain, nothing while the sun and the moon take turns, and by moonlight never all. */
    public static float force(ClientLevel in, float partial) {
        float height = HaloLighting.height();
        return (1.0f - 0.85f * in.getRainLevel(partial)) * (height > 0.0f ? Math.min(1.0f, height * 2.5f) : Math.min(0.7f, -height * 1.4f));
    }

    static void draw(CommandEncoder encoder, RenderTarget main, GpuTextureView depth) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        follow(encoder, mc.level, eye);
        int wide = Math.max(1, (main.width + 1) / 2), high = Math.max(1, (main.height + 1) / 2);
        if (light == null || light.getWidth(0) != wide || light.getHeight(0) != high) {
            close();
            var device = RenderSystem.getDevice();
            light = device.createTexture(() -> "halo daylight", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, wide, high, 1, 1);
            lightView = device.createTextureView(light);
        }
        GpuBufferSlice frame = FxRenderer.block(encoder, HaloLighting.BYTES, HaloLighting::write);
        float[] sun = new float[1];
        var far = dev.halo3mc.client.Compat.farLand(mc.level, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        GpuBufferSlice here = FxRenderer.block(encoder, 64, out -> {
            out.putFloat((float) (eye.x - Math.floor(eye.x / WIDE) * WIDE)).putFloat((float) eye.y).putFloat((float) (eye.z - Math.floor(eye.z / WIDE) * WIDE)).putFloat(WIDE);
            float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            sun[0] = force(mc.level, partial);
            out.putFloat(sun[0]).putFloat(REACH).putFloat(0.045f).putFloat(mc.gameRenderer.mainCamera().attributeProbe().getValue(EnvironmentAttributes.CLOUD_HEIGHT, partial));
            if (far != null) {
                out.putFloat(far.near()).putFloat(far.from()).putFloat(Math.max(far.to(), far.from() + 1.0f)).putFloat(1.0f);
            } else {
                out.putFloat(0.0f).putFloat(0.0f).putFloat(0.0f).putFloat(0.0f);
            }
            var above = mc.gameRenderer.mainCamera().attributeProbe().getValue(EnvironmentAttributes.SKY_COLOR, partial);
            out.putFloat(above.x()).putFloat(above.y()).putFloat(above.z()).putFloat((mc.level.getGameTime() % 72000L + partial) / 20.0f);
        });
        // While the sun and the moon take turns there is nothing to shade, but water still shows what is above it.
        if (sun[0] >= 0.02f) try (RenderPass pass = encoder.createRenderPass(() -> "halo sun", GpuPass.layout(lightView), lightView, Optional.<Vector4fc>empty())) {
            GpuPass.use(pass, FxRenderer.dayMask);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("HaloFrame", frame);
            pass.setUniform("HaloDay", here);
            pass.setUniform("SceneDepth", depth, FxRenderer.exact());
            pass.setUniform("Field", fieldView, FxRenderer.exact());
            pass.draw(3, 1, 0, 0);
        }
        GpuTextureView still = FxPicture.INSTANCE.still(main), colour = main.getColorTextureView();
        try (RenderPass pass = encoder.createRenderPass(() -> "halo day", GpuPass.layout(colour), colour, Optional.<Vector4fc>empty())) {
            GpuPass.use(pass, FxRenderer.day);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("HaloFrame", frame);
            pass.setUniform("HaloDay", here);
            pass.setUniform("Picture", still, FxRenderer.exact());
            pass.setUniform("SceneDepth", depth, FxRenderer.exact());
            pass.setUniform("Mask", lightView, FxRenderer.exact());
            pass.setUniform("FarDepth", far == null ? depth : far.depth(), FxRenderer.exact());
            pass.draw(3, 1, 0, 0);
        }
    }

    /** What is very bright shines a little into what is around it, as it does on every map of Halo's. */
    static FxPicture.Bloom bloom() {
        return shines() ? new FxPicture.Bloom(0.72f, 0.02f, 0.55f) : FxPicture.Bloom.NONE;
    }

    static void close() {
        if (light != null) {
            lightView.close();
            light.close();
            light = null;
        }
    }
}
