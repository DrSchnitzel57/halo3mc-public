package dev.halo3mc.client.model;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.map.Maps;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryUtil;

/**
 * Halo textures on the graphics card, one copy each however many materials use them.
 *
 * <p>Unpacking runs on two background threads and finished textures go up a few megabytes a frame, so
 * a new creature walking into view never stops the game. Until its textures arrive a surface shows a
 * plain stand-in.
 */
public final class HaloTextures {
    private static final long BYTES_PER_PICTURE = 6L << 20;
    /** While nothing else goes on, as in the menu or behind a loading screen. */
    private static final long AT_REST = 48L << 20;
    /** How much of the graphics card's memory all of them may take before the oldest go. */
    private static final long MOST = Long.getLong("halo3mc.textures", 3072L) << 20;
    private static final int USAGE = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;

    /** A texture that may still be on its way. */
    public static final class Entry {
        GpuTextureView[] views;
        private GpuTexture[] textures;
        boolean gamma;
        boolean signed;
        boolean failed;
        private HaloMaterial.Slot slot;
        private long bytes;
        /** The last picture it was on. */
        private long seen;
        private boolean gone;

        public boolean ready() {
            if (gone) {
                gone = false;
                int now = generation;
                LOADER.execute(() -> load(this, slot, now));
            }
            return views != null;
        }

        private void close() {
            for (GpuTextureView view : views) {
                view.close();
            }
            for (GpuTexture texture : textures) {
                texture.close();
            }
            views = null;
            textures = null;
            held -= bytes;
            bytes = 0;
            gone = slot != null;
        }

        /** Whether its colours are stored for the eye rather than as amounts of light. */
        public boolean gamma() {
            return gamma;
        }

        /** Whether a half in it stands for nothing. */
        public boolean signed() {
            return signed;
        }

        public GpuTextureView view(int frame) {
            seen = picture;
            if (views == null) {
                ready();
                return nothing().views[0];
            }
            return views[Math.clamp(frame, 0, views.length - 1)];
        }
    }

    private record Arrival(Entry entry, String path, HaloTextureFile file, int generation) { }

    private static final Map<String, Entry> ENTRIES = new HashMap<>();
    private static final ConcurrentLinkedQueue<Arrival> ARRIVALS = new ConcurrentLinkedQueue<>();
    private static final ExecutorService LOADER = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Halo textures");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final GpuSampler[] SAMPLERS = new GpuSampler[4];
    private static Entry white;
    private static Entry black;
    private static Entry grey;
    private static Entry flat;
    private static Entry dark, neutral;
    private static Entry nothing;
    private static int generation;
    private static long picture = -1;
    private static long left;
    private static long held;
    private static Sending sending;

    private HaloTextures() {
    }

    /** A plain picture by kit path. */
    public static Entry get(String path) {
        return get(new HaloMaterial.Slot(path, false, false, false));
    }

    static Entry get(HaloMaterial.Slot slot) {
        String key = slot.normal() ? slot.path() + "#n" : slot.path();
        Entry entry = ENTRIES.get(key);
        if (entry == null) {
            entry = new Entry();
            entry.slot = slot;
            ENTRIES.put(key, entry);
            Entry waiting = entry;
            int now = generation;
            LOADER.execute(() -> load(waiting, slot, now));
        }
        return entry;
    }

    private static void load(Entry entry, HaloMaterial.Slot slot, int now) {
        try {
            byte[] file = HaloFiles.read("textures/" + slot.path() + ".h3tx");
            if (file == null) {
                throw new IOException("not in the resource packs");
            }
            ARRIVALS.add(new Arrival(entry, slot.path(), HaloTextureFile.parse(file, slot.normal()), now));
        } catch (IOException | RuntimeException e) {
            entry.failed = true;
            Halo3Mod.LOGGER.warn("Halo 3: texture {} cannot be shown: {}", slot.path(), e.toString());
        }
    }

    /**
     * Puts finished textures on the card, a little with each picture so that none of them comes late. Call outside any render
     * pass; it does not matter how often.
     */
    public static void upload() {
        // Nothing can be made while a picture is being drawn, and any of these can be asked for then.
        nothing();
        standIn(HaloMaterial.BASE);
        MapMirrors.ensure();
        if (picture != Pictures.number()) {
            picture = Pictures.number();
            left = Minecraft.getInstance().level == null || Maps.entering() && !Maps.there() ? AT_REST : BYTES_PER_PICTURE;
            if (picture % 256 == 0) {
                thin();
            }
        }
        while (left > 0) {
            if (sending == null) {
                Arrival arrival = ARRIVALS.poll();
                if (arrival == null) {
                    return;
                }
                if (arrival.generation() != generation) {
                    continue;
                }
                sending = new Sending(arrival);
            }
            long from = System.nanoTime();
            String name = sending.what.path();
            if (sending.go()) {
                sending = null;
            }
            dev.halo3mc.client.FrameLog.note("texture " + name, System.nanoTime() - from);
        }
    }

    /** One on its way up, some rows at a time. */
    private static final class Sending {
        private final Arrival what;
        private final List<GpuTexture> textures = new ArrayList<>();
        private int image, layer, mip, row;
        private long bytes;

        Sending(Arrival what) {
            this.what = what;
        }

        /** Sends some more; true once all of it is there. */
        boolean go() {
            HaloTextureFile file = what.file();
            GpuDevice device = RenderSystem.getDevice();
            CommandEncoder encoder = device.createCommandEncoder();
            while (image < file.images.length) {
                HaloTextureFile.Image from = file.images[image];
                int layers = file.cube ? 6 : 1;
                if (textures.size() == image) {
                    HaloTextureFile.Level[] first = from.layers()[0];
                    textures.add(device.createTexture(() -> "halo " + what.path(), USAGE | (file.cube ? GpuTexture.USAGE_CUBEMAP_COMPATIBLE : 0),
                            file.normal ? GpuFormat.RG8_SNORM : GpuFormat.RGBA8_UNORM, first[0].width(), first[0].height(), layers, first.length));
                }
                HaloTextureFile.Level[] levels = from.layers()[layer];
                HaloTextureFile.Level level = levels[mip];
                int line = level.pixels().length / level.height();
                int rows = Math.min(level.height() - row, Math.max(1, (int) (Math.max(left, 1L << 16) / line)));
                ByteBuffer direct = MemoryUtil.memAlloc(rows * line);
                try {
                    direct.put(level.pixels(), row * line, rows * line).flip();
                    encoder.writeToTexture(textures.get(image), direct, mip, layer, 0, row, level.width(), rows);
                } finally {
                    MemoryUtil.memFree(direct);
                }
                left -= (long) rows * line;
                bytes += (long) rows * line;
                row += rows;
                if (row >= level.height()) {
                    row = 0;
                    if (++mip >= levels.length) {
                        mip = 0;
                        if (++layer >= layers) {
                            layer = 0;
                            image++;
                        }
                    }
                }
                if (left <= 0 && image < file.images.length) {
                    return false;
                }
            }
            Entry entry = what.entry();
            GpuTextureView[] views = new GpuTextureView[textures.size()];
            for (int i = 0; i < views.length; i++) {
                views[i] = device.createTextureView(textures.get(i));
            }
            entry.textures = textures.toArray(GpuTexture[]::new);
            entry.gamma = file.gamma && !file.normal;
            entry.signed = file.signed;
            entry.bytes = bytes;
            entry.seen = picture;
            entry.views = views;
            held += bytes;
            return true;
        }

        void drop() {
            textures.forEach(GpuTexture::close);
        }
    }

    /** Lets go of what has not been on any picture for longest when all of them together take too much room. */
    private static void thin() {
        if (held <= MOST) {
            return;
        }
        List<Entry> old = new ArrayList<>();
        for (Entry e : ENTRIES.values()) {
            if (e.views != null && e.slot != null && picture - e.seen > 1200) { // what was painted here cannot be read again
                old.add(e);
            }
        }
        old.sort(java.util.Comparator.comparingLong(e -> e.seen));
        for (Entry e : old) {
            if (held <= MOST * 3 / 4) {
                return;
            }
            e.close();
        }
    }

    /** A picture made here, one 0xAARRGGBB a dot, in lines from the top. */
    public static Entry painted(String name, int wide, int high, int[] dots) {
        GpuDevice device = RenderSystem.getDevice();
        GpuTexture texture = device.createTexture(() -> "halo " + name, USAGE, GpuFormat.RGBA8_UNORM, wide, high, 1, 1);
        ByteBuffer direct = MemoryUtil.memAlloc(dots.length * 4);
        try {
            for (int c : dots) {
                direct.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
            }
            direct.flip();
            device.createCommandEncoder().writeToTexture(texture, direct, 0, 0, 0, 0, wide, high);
        } finally {
            MemoryUtil.memFree(direct);
        }
        Entry entry = new Entry();
        entry.textures = new GpuTexture[]{texture};
        entry.views = new GpuTextureView[]{device.createTextureView(texture)};
        entry.gamma = true;
        return entry;
    }

    /** The same under a name, for a material that asks for it like for any other. */
    public static void make(String path, int wide, int high, int[] dots) {
        if (!ENTRIES.containsKey(path)) {
            ENTRIES.put(path, painted(path, wide, high, dots));
        }
    }

    /** Gives back a picture that was made here. */
    public static void forget(Entry painted) {
        if (painted != null && painted.views != null) {
            painted.close();
        }
    }

    private static Entry plain(String name, int r, int g, int b, int a, boolean normal) {
        byte[] pixel = normal ? new byte[]{0, 0} : new byte[]{(byte) r, (byte) g, (byte) b, (byte) a};
        GpuDevice device = RenderSystem.getDevice();
        GpuTexture texture = device.createTexture(() -> "halo " + name, USAGE,
                normal ? GpuFormat.RG8_SNORM : GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
        ByteBuffer direct = MemoryUtil.memAlloc(4);
        try {
            direct.put(pixel).flip();
            device.createCommandEncoder().writeToTexture(texture, direct, 0, 0, 0, 0, 1, 1);
        } finally {
            MemoryUtil.memFree(direct);
        }
        Entry entry = new Entry();
        entry.textures = new GpuTexture[]{texture};
        entry.views = new GpuTextureView[]{device.createTextureView(texture)};
        entry.gamma = !normal;
        return entry;
    }

    /** What shows nothing at all, however it is mixed in. */
    private static Entry nothing() {
        if (nothing == null) {
            nothing = plain("nothing", 0, 0, 0, 0, false);
        }
        return nothing;
    }

    /** The stand-in for an empty or unfinished slot. */
    static Entry standIn(int slot) {
        if (white == null) {
            white = plain("white", 255, 255, 255, 255, false);
            black = plain("black", 0, 0, 0, 255, false);
            grey = plain("grey", 127, 127, 127, 255, false);
            flat = plain("flat", 0, 0, 0, 0, true);
            dark = plain("dark", 48, 50, 54, 24, false);
            neutral = plain("neutral", 56, 56, 56, 255, false); // a detail that changes nothing
        }
        return switch (slot) {
            case HaloMaterial.BUMP, HaloMaterial.BUMP_DETAIL -> flat;
            case HaloMaterial.DETAIL, HaloMaterial.DETAIL2, HaloMaterial.ILLUM_A -> grey;
            case HaloMaterial.MASK -> black;
            default -> white;
        };
    }

    public static Entry white() {
        return standIn(HaloMaterial.BASE);
    }

    /** Use neutral data for missing images, preserving the role of each material layer. */
    static Entry missing(int slot, HaloMaterial.Blend blend) {
        standIn(slot);
        if (slot == HaloMaterial.BASE && blend == HaloMaterial.Blend.OPAQUE) {
            return grey;
        }
        return loading(slot, blend);
    }

    /** What to show while a texture that does exist is still loading: nothing, where something else shows through. */
    static Entry loading(int slot, HaloMaterial.Blend how) {
        standIn(slot);
        if (slot == HaloMaterial.BASE && how != HaloMaterial.Blend.OPAQUE) {
            return how == HaloMaterial.Blend.CLEAR ? nothing() : how == HaloMaterial.Blend.ADD ? black : white;
        }
        return switch (slot) {
            case HaloMaterial.BASE -> dark;
            case HaloMaterial.DETAIL, HaloMaterial.DETAIL2 -> neutral;
            case HaloMaterial.ILLUM -> nothing(); // some glow only where it is not see-through
            case HaloMaterial.ILLUM_A, HaloMaterial.ILLUM_B -> black;
            default -> standIn(slot);
        };
    }

    public static GpuSampler sampler(boolean clampX, boolean clampY) {
        int key = (clampX ? 1 : 0) | (clampY ? 2 : 0);
        GpuSampler sampler = SAMPLERS[key];
        if (sampler == null) {
            GpuDevice device = RenderSystem.getDevice();
            int anisotropy = Math.min(8, Math.max(1, device.getDeviceInfo().limits().maxAnisotropy()));
            sampler = device.createSampler(clampX ? AddressMode.CLAMP_TO_EDGE : AddressMode.REPEAT,
                    clampY ? AddressMode.CLAMP_TO_EDGE : AddressMode.REPEAT, FilterMode.LINEAR, FilterMode.LINEAR,
                    anisotropy, OptionalDouble.empty());
            SAMPLERS[key] = sampler;
        }
        return sampler;
    }

    /** Drop every texture; they load again when something needs them. */
    static void clear() {
        generation++;
        ARRIVALS.clear();
        if (sending != null) {
            sending.drop();
            sending = null;
        }
        for (Entry entry : ENTRIES.values()) {
            if (entry.views != null) {
                entry.close();
            }
            entry.gone = false;
        }
        ENTRIES.clear();
    }
}
