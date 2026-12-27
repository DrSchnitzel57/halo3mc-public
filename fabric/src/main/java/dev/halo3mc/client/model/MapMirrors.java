package dev.halo3mc.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import org.lwjgl.system.MemoryUtil;

/** The pictures Bungie took all around at some places of a level: what metal and glass mirror there. {@code halo_mirror.glsl} reads them. */
public final class MapMirrors implements AutoCloseable {
    private static final int MOST = 64;
    private static final int BLOCK = 16 * (3 + MOST);
    private static final int ROWS = 256;
    /** For wherever no such pictures are. */
    private static MapMirrors none;
    /** Those of the map the camera is in. */
    private static MapMirrors here;

    private record Read(ByteBuffer block, int width, int height, int levels, ByteBuffer sheets, ByteBuffer nearest) {
        void free() {
            MemoryUtil.memFree(block);
            MemoryUtil.memFree(sheets);
            MemoryUtil.memFree(nearest);
        }
    }

    private CompletableFuture<Read> reading;
    private Read arriving;
    private int level;
    private int row;
    private int at;
    private GpuTexture sheet;
    private GpuTextureView view;
    private GpuBuffer block;
    private GpuBuffer nearest;

    private MapMirrors() {
    }

    MapMirrors(String map, java.util.concurrent.Executor reader) {
        reading = CompletableFuture.supplyAsync(() -> {
            try (InputStream in = HaloFiles.open("maps/" + map + ".mirror")) {
                return in == null ? null : read(in);
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: what is mirrored in {} cannot be read", map, e);
                return null;
            }
        }, reader);
    }

    private static Read read(InputStream in) throws IOException {
        ByteBuffer start = ByteBuffer.wrap(in.readNBytes(8)).order(ByteOrder.LITTLE_ENDIAN);
        if (start.remaining() < 8 || start.getInt() != 0x32494D48) {
            throw new IOException("not what is mirrored somewhere");
        }
        JsonObject head = JsonParser.parseString(new String(in.readNBytes(start.getInt()), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray places = head.getAsJsonArray("places");
        int tile = head.get("tile").getAsInt();
        int across = head.get("across").getAsInt();
        int rows = head.get("rows").getAsInt();
        int levels = head.get("levels").getAsInt();
        float[] low = HaloFunction.floats(head.getAsJsonArray("low"));
        float[] cells = HaloFunction.floats(head.getAsJsonArray("cells"));
        ByteBuffer block = MemoryUtil.memCalloc(BLOCK);
        block.putFloat(across).putFloat(rows).putFloat(head.get("rim").getAsFloat() / tile).putFloat(levels - 1.0f);
        block.putFloat(low[0]).putFloat(low[1]).putFloat(low[2]).putFloat(head.get("cell").getAsFloat());
        block.putFloat(cells[0]).putFloat(cells[1]).putFloat(cells[2]).putFloat(head.get("tall").getAsFloat());
        for (int i = 0; i < Math.min(places.size(), MOST); i++) {
            float[] p = HaloFunction.floats(places.get(i).getAsJsonArray());
            block.putFloat(p[0]).putFloat(p[1]).putFloat(p[2]).putFloat(0.0f);
        }
        block.clear();
        int width = across * tile;
        int height = rows * tile;
        int size = 0;
        for (int i = 0; i < levels; i++) {
            size += (width >> i) * (height >> i);
        }
        ByteBuffer sheets = Packed.rows(in, size, 4);
        return new Read(block, width, height, levels, sheets, Packed.rows(in, (int) (cells[0] * cells[1] * cells[2]), 4));
    }

    /** Hands it to the graphics card, a part a picture; true once all of it is there. */
    boolean whole() {
        if (reading != null) {
            if (!reading.isDone()) {
                return false;
            }
            arriving = reading.join();
            reading = null;
            if (arriving != null) {
                Read r = arriving;
                sheet = RenderSystem.getDevice().createTexture(() -> "halo mirrors", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                        GpuFormat.RG11B10_FLOAT, r.width, r.height, 1, r.levels);
                view = RenderSystem.getDevice().createTextureView(sheet);
            }
        }
        if (arriving == null) {
            return true;
        }
        Read r = arriving;
        int wide = r.width >> level;
        int rows = Math.min(ROWS, (r.height >> level) - row);
        int bytes = wide * rows * 4;
        RenderSystem.getDevice().createCommandEncoder().writeToTexture(sheet, r.sheets.slice(at, bytes), level, 0, 0, row, wide, rows);
        at += bytes;
        row += rows;
        if (row >= r.height >> level) {
            row = 0;
            level++;
        }
        if (level < r.levels) {
            return false;
        }
        block = MapLook.buffer(r.block, GpuBuffer.USAGE_UNIFORM);
        nearest = MapLook.buffer(r.nearest, GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER);
        MemoryUtil.memFree(r.sheets);
        arriving = null;
        return true;
    }

    /** These are what is mirrored from now on. */
    static void show(MapMirrors now) {
        here = now;
    }

    static BindGroupLayout.Builder layout(BindGroupLayout.Builder to) {
        return to.withUniform("HaloMirrors", UniformType.UNIFORM_BUFFER).withUniform("Mirrors", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Nearest", UniformType.TEXEL_BUFFER, GpuFormat.R32_SINT);
    }

    /** Before any drawing: what is bound where there are none has to be there. */
    static void ensure() {
        if (none == null) {
            none = new MapMirrors();
            none.sheet = RenderSystem.getDevice().createTexture(() -> "halo no mirrors", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RG11B10_FLOAT, 1, 1, 1, 1);
            none.view = RenderSystem.getDevice().createTextureView(none.sheet);
            none.block = MapLook.buffer(MemoryUtil.memCalloc(BLOCK), GpuBuffer.USAGE_UNIFORM);
            none.nearest = MapLook.buffer(MemoryUtil.memCalloc(64), GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER);
        }
    }

    /** What a thing that stands in the map the camera is in mirrors, or one that stands elsewhere. */
    static void bind(RenderPass pass, boolean own) {
        bind(pass, own ? here : null);
    }

    static void bind(RenderPass pass, MapMirrors which) {
        MapMirrors m = which != null && which.block != null ? which : none;
        pass.setUniform("HaloMirrors", m.block.slice());
        pass.setUniform("Mirrors", m.view, HaloTextures.sampler(true, true));
        pass.setUniform("Nearest", m.nearest.slice());
    }

    @Override
    public void close() {
        if (here == this) {
            here = null;
        }
        if (sheet != null) {
            view.close();
            sheet.close();
            sheet = null;
        }
        if (block != null) {
            block.close();
            nearest.close();
            block = null;
        }
        if (arriving != null) {
            arriving.free();
            arriving = null;
        }
        if (reading != null) {
            reading.thenAccept(r -> {
                if (r != null) {
                    r.free();
                }
            });
            reading = null;
        }
    }
}
