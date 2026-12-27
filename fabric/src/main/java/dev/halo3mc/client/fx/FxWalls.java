package dev.halo3mc.client.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.client.model.HaloLighting;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.LevelChunk;
import org.lwjgl.system.MemoryUtil;

/**
 * How far the light of every lamp gets before a block stands in its way: looked up in a few hundred directions about it, unfolded
 * onto a square. Without it a lamp in a room would shine on the hill behind the house as well.
 */
final class FxWalls {
    /** Directions along one side of such a square. */
    private static final int SIDE = 24;
    /** So long one look about a lamp counts, and so long a picture may take over new ones, in nanoseconds. */
    private static final long FRESH = 400_000_000L, MOST = 1_200_000L;
    /** What is nearer than that to a lamp carries it. */
    private static final double OWN = 0.7;

    private record Seen(byte[] far, long at) {
    }

    private static final Map<Long, Seen> KNOWN = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Seen> e) {
            return size() > 96;
        }
    };
    private static final float[] WAYS = ways();
    private static final net.minecraft.core.Direction[] OUT = {net.minecraft.core.Direction.UP, net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.WEST,
            net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.DOWN};
    private static GpuTexture texture;
    private static GpuTextureView view;
    private static final byte[] OPEN = new byte[SIDE * SIDE];

    static {
        Arrays.fill(OPEN, (byte) 255);
    }

    private FxWalls() {
    }

    private static float[] ways() {
        float[] out = new float[SIDE * SIDE * 3];
        for (int i = 0; i < SIDE * SIDE; i++) {
            float u = (i % SIDE + 0.5f) / SIDE * 2.0f - 1.0f, v = (i / SIDE + 0.5f) / SIDE * 2.0f - 1.0f, y = 1.0f - Math.abs(u) - Math.abs(v);
            float x = y >= 0.0f ? u : (1.0f - Math.abs(v)) * (u < 0.0f ? -1.0f : 1.0f), z = y >= 0.0f ? v : (1.0f - Math.abs(u)) * (v < 0.0f ? -1.0f : 1.0f);
            float all = (float) Math.sqrt(x * x + y * y + z * z);
            out[i * 3] = x / all;
            out[i * 3 + 1] = y / all;
            out[i * 3 + 2] = z / all;
        }
        return out;
    }

    /** One picture with a square for each of the lamps this frame has, in their order. */
    static GpuTextureView picture(CommandEncoder encoder, ClientLevel level, List<FxLights.Light> lamps) {
        if (texture == null) {
            texture = RenderSystem.getDevice().createTexture(() -> "halo walls", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8_UNORM, SIDE * HaloLighting.LAMPS, SIDE, 1, 1);
            view = RenderSystem.getDevice().createTextureView(texture);
        }
        if (lamps.isEmpty()) {
            return view;
        }
        long now = System.nanoTime(), until = now + MOST;
        ByteBuffer all = MemoryUtil.memAlloc(SIDE * SIDE * lamps.size() * 4);
        try {
            for (int i = 0; i < lamps.size(); i++) {
                byte[] far = look(level, lamps.get(i), now, until);
                for (int k = 0; k < far.length; k++) {
                    int at = ((k / SIDE) * SIDE * lamps.size() + i * SIDE + k % SIDE) * 4;
                    all.put(at, far[k]).put(at + 1, far[k]).put(at + 2, far[k]).put(at + 3, (byte) 255);
                }
            }
            encoder.writeToTexture(texture, all, 0, 0, 0, 0, SIDE * lamps.size(), SIDE);
        } finally {
            MemoryUtil.memFree(all);
        }
        return view;
    }

    private static byte[] look(ClientLevel level, FxLights.Light l, long now, long until) {
        long key = BlockPos.asLong(Mth.floor(l.x() * 3.0), Mth.floor(l.y() * 3.0), Mth.floor(l.z() * 3.0)) * 31L + Math.round(l.reach() * 4.0f);
        Seen seen = KNOWN.get(key);
        if (seen != null && now - seen.at < FRESH || System.nanoTime() > until) {
            return seen == null ? OPEN : seen.far;
        }
        byte[] far = new byte[SIDE * SIDE];
        LevelChunk[] last = new LevelChunk[1];
        BlockPos in = BlockPos.containing(l.x(), l.y(), l.z());
        if (level.getBlockState(in).isSolidRender()) {
            // What went off right on a wall may lie a hair behind its face.
            for (net.minecraft.core.Direction d : OUT) {
                if (!level.getBlockState(in.relative(d)).isSolidRender()) {
                    l = new FxLights.Light(l.x() + d.getStepX() * 0.6, l.y() + d.getStepY() * 0.6, l.z() + d.getStepZ() * 0.6, l.reach(), l.soft(), l.r(), l.g(), l.b(), l.way(), l.fov(), l.gel());
                    break;
                }
            }
        }
        for (int i = 0; i < far.length; i++) {
            far[i] = (byte) Math.round(Math.clamp(reach(level, last, l, WAYS[i * 3], WAYS[i * 3 + 1], WAYS[i * 3 + 2]) / l.reach(), 0.0, 1.0) * 255.0);
        }
        KNOWN.put(key, new Seen(far, now));
        return far;
    }

    /** Steps from block to block. */
    private static double reach(ClientLevel level, LevelChunk[] last, FxLights.Light l, float dx, float dy, float dz) {
        int x = Mth.floor(l.x()), y = Mth.floor(l.y()), z = Mth.floor(l.z());
        int sx = dx < 0.0f ? -1 : 1, sy = dy < 0.0f ? -1 : 1, sz = dz < 0.0f ? -1 : 1;
        double ex = Math.abs(1.0 / dx), ey = Math.abs(1.0 / dy), ez = Math.abs(1.0 / dz);
        double tx = (sx > 0 ? x + 1 - l.x() : l.x() - x) * ex, ty = (sy > 0 ? y + 1 - l.y() : l.y() - y) * ey, tz = (sz > 0 ? z + 1 - l.z() : l.z() - z) * ez;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 64; i++) {
            double t;
            if (tx < ty && tx < tz) {
                t = tx;
                x += sx;
                tx += ex;
            } else if (ty < tz) {
                t = ty;
                y += sy;
                ty += ey;
            } else {
                t = tz;
                z += sz;
                tz += ez;
            }
            if (t >= l.reach()) {
                return l.reach();
            }
            if (t < OWN) {
                continue;
            }
            LevelChunk c = last[0];
            if (c == null || c.getPos().x() != x >> 4 || c.getPos().z() != z >> 4) {
                last[0] = c = level.getChunk(x >> 4, z >> 4);
            }
            if (c.getBlockState(at.set(x, y, z)).isSolidRender()) {
                return t;
            }
        }
        return l.reach();
    }
}
