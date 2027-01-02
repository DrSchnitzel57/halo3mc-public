package dev.halo3mc.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.client.GpuPass;
import dev.halo3mc.client.fx.FxRenderer;
import dev.halo3mc.client.model.HaloTextures;
import java.nio.ByteBuffer;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

/**
 * What lies all around, for whatever shines: Halo's maps come with such pictures, an ordinary world does not, so it is painted anew all the time. The sky
 * is the one overhead, and rays go out from the camera for the land, the trees and the houses, a few each tick.
 */
public final class Round {
    /** Dots a side, folded like a paper dice: up in the middle, down in the corners. */
    static final int SIDE = 128;
    private static final int LEVELS = 6;
    /** Rays around and from straight down to sixty degrees up. */
    private static final int ROUND = 64, HIGH = 32, A_TICK = 4;
    private static final double LOWEST = -Math.PI / 2.0, HIGHEST = Math.PI / 3.0;

    private static GpuTexture picture, scratch, land;
    private static GpuTextureView whole, landView;
    private static GpuTextureView[] steps, scratches;
    private static byte[] seen = new byte[ROUND * HIGH * 4];
    private static boolean fresh = true;
    private static int turn;
    private static long painted = Long.MIN_VALUE;
    private static int pictures;
    private static ClientLevel of;
    private static Vec3 was;

    private Round() {
    }

    /** Looks a little further round. */
    public static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null || !HaloSky.over(mc.level)) {
            of = null;
            return;
        }
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        // Somewhere else all at once, as in a film, it cannot wait until it has looked all the way round.
        boolean all = of != mc.level || was == null || was.distanceToSqr(eye) > 36.0;
        was = eye;
        of = mc.level;
        for (int i = 0; i < (all ? ROUND : A_TICK); i++) {
            turn = (turn + 1) % ROUND;
            double a = (turn + 0.5) / ROUND * Math.PI * 2.0 - Math.PI;
            for (int h = 0; h < HIGH; h++) {
                double up = LOWEST + (h + 0.5) / HIGH * (HIGHEST - LOWEST);
                ray(mc.level, eye, Math.sin(a) * Math.cos(up), Math.sin(up), Math.cos(a) * Math.cos(up), (h * ROUND + turn) * 4);
            }
        }
        fresh = true;
    }

    private static void ray(ClientLevel level, Vec3 eye, double x, double y, double z, int at) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        double far = 1.2, before = 0.0;
        while (far < 110.0) {
            p.set((int) Math.floor(eye.x + x * far), (int) Math.floor(eye.y + y * far), (int) Math.floor(eye.z + z * far));
            BlockState state = level.getBlockState(p);
            if (!state.isAir()) {
                MapColor colour = state.getMapColor(level, p);
                if (colour != MapColor.NONE) {
                    p.set((int) Math.floor(eye.x + x * before), (int) Math.floor(eye.y + y * before), (int) Math.floor(eye.z + z * before));
                    float lit = 0.25f + 0.45f * level.getBrightness(LightLayer.SKY, p) / 15.0f;
                    seen[at] = (byte) (int) ((colour.col >> 16 & 255) * lit);
                    seen[at + 1] = (byte) (int) ((colour.col >> 8 & 255) * lit);
                    seen[at + 2] = (byte) (int) ((colour.col & 255) * lit);
                    seen[at + 3] = (byte) 255;
                    return;
                }
            }
            before = far;
            far = far * 1.09 + 0.25;
        }
        seen[at + 3] = 0;
    }

    /** Paints it again; once the sky's own things are ready, and outside of any pass. */
    static void paint(CommandEncoder encoder) {
        if (of == null || pictures++ % 3 != 0 && painted != Long.MIN_VALUE) {
            return;
        }
        if (picture == null) {
            var device = RenderSystem.getDevice();
            picture = device.createTexture(() -> "halo round", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
                    | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8_UNORM, SIDE, SIDE, 1, LEVELS);
            whole = device.createTextureView(picture);
            steps = new GpuTextureView[LEVELS];
            for (int i = 0; i < LEVELS; i++) {
                steps[i] = device.createTextureView(picture, i, 1);
            }
            // No pass may look at the picture it paints on, not even at another size of it.
            scratch = device.createTexture(() -> "halo round scratch", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC, GpuFormat.RGBA8_UNORM, SIDE, SIDE, 1, LEVELS);
            scratches = new GpuTextureView[LEVELS];
            for (int i = 1; i < LEVELS; i++) {
                scratches[i] = device.createTextureView(scratch, i, 1);
            }
            land = device.createTexture(() -> "halo round land", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, ROUND, HIGH, 1, 1);
            landView = device.createTextureView(land);
        }
        if (fresh) {
            fresh = false;
            ByteBuffer out = MemoryUtil.memAlloc(seen.length);
            try {
                encoder.writeToTexture(land, out.put(seen).flip(), 0, 0, 0, 0, ROUND, HIGH);
            } finally {
                MemoryUtil.memFree(out);
            }
        }
        try (RenderPass pass = encoder.createRenderPass(() -> "halo round", GpuPass.layout(steps[0]), steps[0], Optional.of(new Vector4f(0.0f)))) {
            HaloSky.around(pass, landView);
        }
        for (int i = 1; i < LEVELS; i++) {
            GpuTextureView to = scratches[i], from = steps[i - 1];
            try (RenderPass pass = encoder.createRenderPass(() -> "halo round smaller", GpuPass.layout(to), to, Optional.of(new Vector4f(0.0f)))) {
                GpuPass.use(pass, FxRenderer.half);
                pass.setUniform("Picture", from, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                pass.draw(3, 1, 0, 0);
            }
            encoder.copyTextureToTexture(scratch, picture, i, 0, 0, 0, 0, SIDE >> i, SIDE >> i);
        }
        painted = System.nanoTime();
    }

    /** Whether there is one of just now. */
    public static boolean ready() {
        return of != null && of == Minecraft.getInstance().level && System.nanoTime() - painted < 6_000_000_000L && painted != Long.MIN_VALUE;
    }

    /** For whoever draws something that shines, while it is {@link #ready}. */
    public static void bind(RenderPass pass) {
        pass.setUniform("Round", whole, HaloTextures.sampler(true, true));
    }
}
