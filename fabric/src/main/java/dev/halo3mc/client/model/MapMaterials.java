package dev.halo3mc.client.model;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.lwjgl.system.MemoryUtil;

/** What the looks of a level are made of. Static uniforms are shared for the life of the map. */
final class MapMaterials implements AutoCloseable {
    /** The slot of a water's picture of all that is around it. */
    private static final int CUBE = 5;

    /** One of them: something of Bungie's shaders, soil or water. */
    static final class Worn {
        final HaloMaterial thing;
        final GroundMaterial soil;
        final WaterMaterial water;
        final HaloMaterial.Slot[] slots;
        final HaloTextures.Entry[] pictures;
        final int[] frames;
        /** The picture it was asked for last, and where it is told of then; below zero while it cannot be drawn. */
        private long asked = -1;
        private int block = -1;
        private GpuBufferSlice fixed;
        private int gamma;

        private Worn(JsonObject o) {
            String group = o.get("group").getAsString();
            soil = group.equals("rmtr") ? new GroundMaterial(o) : null;
            water = soil == null && group.startsWith("rmw") ? new WaterMaterial(o) : null;
            thing = soil == null && water == null ? new HaloMaterial(o) : null;
            slots = soil != null ? soil.slots : water != null ? water.slots : thing.slots;
            pictures = new HaloTextures.Entry[slots.length];
            frames = new int[slots.length];
        }

        HaloMaterial.Blend blend() {
            return thing == null ? HaloMaterial.Blend.OPAQUE : thing.blend;
        }

        int bytes() {
            return soil != null ? GroundMaterial.BYTES : water != null ? WaterMaterial.BYTES : HaloMaterial.BLOCK_BYTES;
        }

        /** Whether every picture of it is there, or known to be missing. */
        boolean whole() {
            boolean all = true;
            for (HaloMaterial.Slot s : slots) {
                if (s != null) {
                    HaloTextures.Entry e = HaloTextures.get(s);
                    all &= e.failed || e.ready();
                }
            }
            return all;
        }

        private boolean gather() {
            boolean all = true;
            for (int s = 0; s < slots.length; s++) {
                if (water != null) {
                    pictures[s] = slots[s] == null ? s == CUBE ? null : HaloTextures.standIn(HaloMaterial.MASK) : HaloTextures.get(slots[s]);
                    all &= pictures[s] != null && pictures[s].ready();
                } else {
                    pictures[s] = picture(slots[s], soil != null ? soil.like(s) : s, soil != null ? HaloMaterial.Blend.OPAQUE : thing.blend);
                }
            }
            return all;
        }
    }

    private final Map<String, Worn> all = new ConcurrentHashMap<>();
    private final List<Worn> now = new ArrayList<>();
    private final float[] scratch = new float[HaloMaterial.VECTORS * 4];
    private long picture;
    private GpuBufferSlice blocks;
    private ByteBuffer staging;
    private static final int PAGE = 256;
    private final List<GpuBuffer> pages = new ArrayList<>();
    private int used;

    /** The same for everything that is made of the same. */
    Worn of(JsonObject o) {
        return all.computeIfAbsent(o.toString(), k -> new Worn(o));
    }

    void begin() {
        picture++;
        now.clear();
    }

    /** Has it told of this picture. */
    void ask(Worn w) {
        if (w.asked != picture) {
            w.asked = picture;
            now.add(w);
        }
    }

    void upload(CommandEncoder encoder, int stride) {
        int each = (Math.max(WaterMaterial.BYTES, Math.max(HaloMaterial.BLOCK_BYTES, GroundMaterial.BYTES)) + stride - 1) / stride * stride;
        int capacity = each * Math.max(now.size(), 1);
        if (staging == null || staging.capacity() < capacity) {
            ByteBuffer grown = MemoryUtil.memAlloc(Math.max(capacity, staging == null ? 0 : staging.capacity() * 2));
            MemoryUtil.memFree(staging);
            staging = grown;
        }
        ByteBuffer out = staging.clear();
        double seconds = System.nanoTime() / 1.0e9 % 86400.0;
        int next = 0;
        for (Worn w : now) {
            if (!w.gather()) {
                w.block = -1;
                continue;
            }
            int gamma = 0;
            for (int s = 0; s < w.pictures.length; s++) {
                gamma |= w.pictures[s].gamma ? 1 << s : 0;
            }
            // Placeholder textures may change the gamma mask as streaming finishes.
            if (w.fixed != null && w.gamma == gamma) {
                continue;
            }
            out.position(next);
            if (w.soil != null) {
                w.soil.write(out, gamma);
            } else if (w.water != null) {
                w.water.write(out, gamma, seconds);
            } else {
                w.thing.write(out, 0, 0, gamma, null, HaloInputs.REST, seconds, w.frames, scratch);
            }
            if (w.water != null || w.thing != null && w.thing.moves()) {
                w.block = next;
                next += each;
                continue;
            }
            if (w.fixed == null) {
                if (used % PAGE == 0) {
                    pages.add(RenderSystem.getDevice().createBuffer(() -> "halo static map materials",
                            GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, (long) each * PAGE));
                }
                w.fixed = pages.getLast().slice((used++ % PAGE) * each, w.bytes());
            }
            encoder.writeToBuffer(w.fixed, out.slice(next, w.bytes()));
            w.gamma = gamma;
        }
        blocks = next == 0 ? null : encoder.transientMemory().uploadGpu(out.position(0).limit(next), stride, GpuBuffer.USAGE_UNIFORM);
    }

    GpuBufferSlice block(Worn w) {
        if (w.asked != picture) return null;
        if (w.fixed != null) return w.fixed;
        return w.block < 0 ? null : blocks.slice(w.block, w.bytes());
    }

    @Override
    public void close() {
        pages.forEach(GpuBuffer::close);
        pages.clear();
        all.clear();
        now.clear();
        MemoryUtil.memFree(staging);
        staging = null;
        used = 0;
    }

    private static HaloTextures.Entry picture(HaloMaterial.Slot wanted, int like, HaloMaterial.Blend how) {
        if (wanted == null) {
            return HaloTextures.standIn(like);
        }
        HaloTextures.Entry e = HaloTextures.get(wanted);
        return e.ready() ? e : e.failed ? HaloTextures.missing(like, how) : HaloTextures.loading(like, how);
    }
}
