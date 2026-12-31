package dev.halo3mc.client.model;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.util.ArrayList;
import java.util.List;

/** Texel buffers must be bound whole, so each pass takes its own and hands it back a few passes later. */
public final class TexelBuffers {
    private static final int REST = 12;
    private final List<GpuBuffer> buffers = new ArrayList<>();
    private final List<Integer> used = new ArrayList<>();
    private int pass;

    public GpuBuffer take(int bytes) {
        pass++;
        for (int i = 0; i < buffers.size(); i++) {
            if (pass - used.get(i) >= REST && buffers.get(i).size() >= bytes) {
                used.set(i, pass);
                return buffers.get(i);
            }
        }
        int size = Math.max(1 << 16, Integer.highestOneBit(bytes) << 1);
        for (int i = 0; i < buffers.size(); i++) {
            if (pass - used.get(i) >= REST) {
                buffers.get(i).close();
                buffers.set(i, create(size));
                used.set(i, pass);
                return buffers.get(i);
            }
        }
        GpuBuffer buffer = create(size);
        buffers.add(buffer);
        used.add(pass);
        return buffer;
    }

    private static GpuBuffer create(int size) {
        long from = System.nanoTime();
        GpuBuffer made = RenderSystem.getDevice().createBuffer(() -> "halo scene",
                GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, size);
        dev.halo3mc.client.FrameLog.note("room for " + size, System.nanoTime() - from);
        return made;
    }

    public void close() {
        buffers.forEach(GpuBuffer::close);
        buffers.clear();
        used.clear();
    }
}
