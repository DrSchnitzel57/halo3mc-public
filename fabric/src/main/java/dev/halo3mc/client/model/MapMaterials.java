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

/** What the looks of a level are made of. The graphics card is told of each once a picture, however many of them wear it. */
final class MapMaterials {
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
                    pictures[s] = picture(slots[s], soil != null ? like(s) : s, soil != null ? HaloMaterial.Blend.OPAQUE : thing.blend);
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
        ByteBuffer out = MemoryUtil.memAlloc(each * Math.max(now.size(), 1));
        double seconds = System.nanoTime() / 1.0e9 % 86400.0;
        try {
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
                w.block = next++ * each;
                out.position(w.block);
                if (w.soil != null) {
                    w.soil.write(out, gamma);
                } else if (w.water != null) {
                    w.water.write(out, gamma, seconds);
                } else {
                    w.thing.write(out, 0, 0, gamma, null, HaloInputs.REST, seconds, w.frames, scratch);
                }
            }
            out.position(0).limit(each * Math.max(next, 1));
            blocks = encoder.transientMemory().uploadGpu(out, stride, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(out);
        }
    }

    /** What is told of it this picture, or null when it cannot be drawn yet. */
    GpuBufferSlice block(Worn w) {
        return w.asked != picture || w.block < 0 ? null : blocks.slice(w.block, w.bytes());
    }

    private static int like(int slot) {
        return slot == 0 ? HaloMaterial.BASE : switch ((slot - 1) % 4) {
            case 0 -> HaloMaterial.BASE;
            case 1 -> HaloMaterial.DETAIL;
            default -> HaloMaterial.BUMP;
        };
    }

    private static HaloTextures.Entry picture(HaloMaterial.Slot wanted, int like, HaloMaterial.Blend how) {
        if (wanted == null) {
            return HaloTextures.standIn(like);
        }
        HaloTextures.Entry e = HaloTextures.get(wanted);
        return e.ready() ? e : e.failed ? HaloTextures.standIn(like) : HaloTextures.loading(like, how);
    }
}
