package dev.halo3mc.client.model;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.halo3mc.client.FrameLog;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.Terrain;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

/**
 * All that is seen of one of Halo's levels. A map is there as a whole; a level that is played along is there around the
 * player: the places he can see into as Bungie made them, and what is near as the blocks it is made of.
 */
public final class MapView implements AutoCloseable {
    private static final int BLOCK = 16 * 8;
    /**
     * So much goes to the graphics card in a second while nobody plays yet, and at most in one picture; and in every picture
     * while somebody does. That does not grow with how long a picture took: one late picture would make the next one late.
     */
    private static final double BYTES_PER_SECOND = 800.0e6;
    private static final long LEAST = 4L << 20, MOST = 160L << 20;
    /** So many are read at once. */
    private static final int COMING = 2;
    /** Milliseconds a place is kept that cannot be seen any more. */
    private static final long KEPT = 6_000;

    /** One place and the parts of it that are near. */
    private static final class Held {
        final MapThings.Place place;
        final MapLook far;
        final MapLook[] near;
        long wanted;

        Held(MapThings.Place place, MapLook far) {
            this.place = place;
            this.far = far;
            near = new MapLook[place == null ? 0 : place.parts.size()];
        }
    }

    public final String name;
    private final MapMaterials materials = new MapMaterials();
    private final Map<String, Held> held = new HashMap<>();
    private Held here;
    /** How much light the eye lets in. */
    public float level = 2.0f;
    /** Its haze, near and for what hangs over it; null for none. */
    public MapThings.Air air;
    public MapThings.Air dome;
    private GpuBufferSlice block;
    private GpuBufferSlice domeBlock;
    private GpuBufferSlice frame;
    private GpuBufferSlice transforms;
    private record Drawn(MapLook look, double off) {
    }

    private final List<Drawn> now = new ArrayList<>();
    private long last;

    /** One whole map. */
    public MapView(String name) {
        this.name = name;
        here = new Held(null, new MapLook(name, null, materials));
        held.put(name, here);
    }

    /** A level, or a map with all that is known of it. */
    public MapView(String name, MapThings things) {
        this.name = name;
        if (things == null || things.places.getFirst().parts.isEmpty()) {
            here = new Held(null, new MapLook(name, null, materials));
            held.put(name, here);
        }
    }

    /**
     * Has what is near read and lets go of what is not.
     *
     * @param reach blocks that are seen as blocks around the eye
     */
    public void move(MapThings things, MapThings.Place in, Vec3 eye, double reach) {
        if (in == null || in.parts.isEmpty()) {
            return;
        }
        long time = System.currentTimeMillis();
        for (MapThings.Place p : things.around(in)) {
            held.computeIfAbsent(p.name, n -> new Held(p, new MapLook(n, null, materials))).wanted = time;
        }
        here = held.get(in.name);
        here.wanted = time;
        held.values().removeIf(h -> {
            if (time - h.wanted < KEPT) {
                return false;
            }
            for (int i = 0; i < h.near.length; i++) {
                drop(h, i);
            }
            h.far.close();
            return true;
        });
        record Next(Held of, int part, double off) {
        }
        List<Next> next = new ArrayList<>();
        int coming = 0;
        for (Held h : held.values()) {
            for (int i = 0; i < h.near.length; i++) {
                double off = Math.sqrt(h.place.parts.get(i).box().distanceToSqr(eye));
                if (h.near[i] != null) {
                    if (off > reach * 1.3) {
                        drop(h, i);
                    } else if (!h.near[i].failed() && !h.near[i].ready()) {
                        coming++;
                    }
                } else if (off < reach) {
                    next.add(new Next(h, i, off));
                }
            }
        }
        next.sort(Comparator.comparingDouble(n -> n.off + (n.of == here ? 0 : 20)));
        for (Next n : next) {
            if (coming++ >= COMING) {
                break;
            }
            n.of.near[n.part] = new MapLook(n.of.place.parts.get(n.part).name(), n.of.far, materials);
        }
    }

    private static void drop(Held h, int part) {
        if (h.near[part] != null) {
            h.near[part].close();
            h.near[part] = null;
        }
    }

    public boolean failed() {
        return here != null && here.far.failed();
    }

    /** Whether everything around the eye is there with all its pictures. */
    public boolean whole(Vec3 eye) {
        if (here == null || !here.far.whole()) {
            return false;
        }
        for (int i = 0; i < here.near.length; i++) {
            if (here.place.parts.get(i).box().distanceToSqr(eye) < 48 * 48 && (here.near[i] == null || !here.near[i].whole())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds what of it is in view and hands over what drawing that takes.
     *
     * @param eye    where the camera is
     * @param at     where the map's zero lies in the world
     * @param seen   from around the camera to the picture
     * @param ground what is left of it, or null when all of it is
     * @param rest   whether nobody plays yet
     */
    public void prepare(Vec3 eye, Vec3 at, Matrix4f seen, Terrain ground, boolean rest) {
        now.clear();
        block = null;
        long time = System.nanoTime();
        MapLook.budget = rest ? Math.clamp((long) ((time - last) / 1.0e9 * BYTES_PER_SECOND), LEAST, MOST) : LEAST;
        last = time;
        float ox = (float) (at.x - eye.x), oy = (float) (at.y - eye.y), oz = (float) (at.z - eye.z);
        FrustumIntersection view = new FrustumIntersection(seen, false);
        materials.begin();
        for (Held h : held.values()) {
            for (int i = 0; i < h.near.length; i++) {
                if (h.near[i] != null) {
                    h.near[i].gather(view, ox, oy, oz, p -> false, materials);
                    AABB b = h.place.parts.get(i).box();
                    now.add(new Drawn(h.near[i], b.distanceToSqr(eye.subtract(at))));
                }
            }
            h.far.gather(view, ox, oy, oz, p -> p < h.near.length && h.near[p] != null && h.near[p].ready(), materials);
            now.add(new Drawn(h.far, h == here ? 1.0e8 : 1.0e9));
        }
        now.sort(Comparator.comparingDouble(Drawn::off));
        MapMirrors.show(here == null ? null : here.far.mirrors());
        HaloTextures.upload();
        int stride = Math.max(RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment(), 16);
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        materials.upload(encoder, stride);
        ByteBuffer light = MemoryUtil.memAlloc(HaloLighting.BYTES);
        ByteBuffer out = MemoryUtil.memCalloc(BLOCK);
        try {
            HaloLighting.write(light);
            light.flip();
            frame = encoder.transientMemory().uploadGpu(light, stride, GpuBuffer.USAGE_UNIFORM);
            out.putFloat(0, ox).putFloat(4, oy).putFloat(8, oz).putFloat(12, level);
            haze(out, dome);
            domeBlock = encoder.transientMemory().uploadGpu(out, stride, GpuBuffer.USAGE_UNIFORM);
            haze(out, air);
            if (here != null && here.far.ready()) {
                block = encoder.transientMemory().uploadGpu(out, stride, GpuBuffer.USAGE_UNIFORM);
            }
            for (Drawn d : now) {
                d.look.hand(out, ground, encoder, stride);
            }
        } finally {
            MemoryUtil.memFree(light);
            MemoryUtil.memFree(out);
        }
        transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy());
    }

    /** What {@code halo_probe.glsl} wants to know about the map this picture; null before there is any. */
    public GpuBufferSlice block() {
        return block;
    }

    public GpuBufferSlice domeBlock() {
        return domeBlock;
    }

    private static void haze(ByteBuffer block, MapThings.Air a) {
        int at = 48;
        if (a == null) {
            for (int i = 0; i < 20; i++) {
                block.putFloat(at + i * 4, 0.0f);
            }
            return;
        }
        float[][] rows = {{a.sun()[0], a.sun()[1], a.sun()[2], a.from()}, {a.colour()[0], a.colour()[1], a.colour()[2], a.most()},
                {a.thin()[0], a.thin()[1], a.thin()[2], a.thinHeight()}, {a.thick()[0], a.thick()[1], a.thick()[2], a.thickHeight()},
                // How much of what the two swallow comes out again towards the eye.
                {3.0f / (16.0f * (float) Math.PI), 0.2347f, a.forward(), a.sea()}};
        for (float[] row : rows) {
            for (float v : row) {
                block.putFloat(at, v);
                at += 4;
            }
        }
    }

    /** Draws what is solid of it, or what is seen through. */
    public void draw(RenderPass pass, boolean clear) {
        FrameLog.Part part = clear ? FrameLog.Part.CLEAR : FrameLog.Part.GROUND;
        if (!clear) {
            FrameLog.begin(part);
            now.forEach(d -> d.look.depth(pass, materials, transforms));
            FrameLog.end(part);
            FrameLog.begin(FrameLog.Part.GREEN);
            now.forEach(d -> d.look.green(pass, transforms, frame));
            FrameLog.end(FrameLog.Part.GREEN);
        }
        FrameLog.begin(part);
        for (int i = 0; i < now.size(); i++) {
            now.get(clear ? now.size() - 1 - i : i).look.draw(pass, clear, materials, transforms, frame);
        }
        FrameLog.end(part);
    }

    /** In words, for whoever wants to know. */
    public String said() {
        StringBuilder out = new StringBuilder(name).append(here == null || here.place == null ? "" : " in " + here.place.name);
        for (Held h : held.values()) {
            out.append("; ").append(h.place == null ? h.far.name : h.place.name.substring(h.place.name.lastIndexOf('/') + 1)).append(h.far.ready() ? " " : " comes ").append(h.far.lastDraws);
            for (int i = 0; i < h.near.length; i++) {
                if (h.near[i] != null) {
                    out.append(" #").append(i).append(h.near[i].ready() ? ":" : " comes ").append(h.near[i].lastDraws);
                }
            }
        }
        return out.toString();
    }

    @Override
    public void close() {
        for (Held h : held.values()) {
            for (int i = 0; i < h.near.length; i++) {
                drop(h, i);
            }
            h.far.close();
        }
        held.clear();
        now.clear();
        here = null;
    }
}
