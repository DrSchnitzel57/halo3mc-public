package dev.halo3mc.client.fx;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

/** Everything the effects draw this frame, in the order it was gathered. */
final class FxFrame {
    /** Texels of four floats a particle takes, see {@code halo_effect.vsh}. */
    static final int RECORD = 5;
    /** Floats a corner of a ribbon or a mark takes, see {@code halo_strip.vsh}. */
    static final int CORNER = 16;

    /** One draw: particles, or ribbons and marks when {@code look} is null. */
    static final class Batch {
        FxTags.Material material;
        FxTags.Look look;
        /** First record and how many, or first corner and how many. */
        int first;
        int count;
        /** Where its pieces lie, once several have been taken together. */
        final List<int[]> parts = new ArrayList<>(1);
        /** Which of a solid particle's shapes; -1 for flat ones. */
        int shape = -1;
        /** How far off it is sorted at; the farthest is drawn first. */
        float depth;
        int layer;
        boolean hand;
        /** Drawn whatever stands in front of it. */
        boolean through;
        float nearRange;
        float nearCutoff;
        float scrollU;
        float scrollV;
        int order;
    }

    final List<Batch> batches = new ArrayList<>();
    double cameraX;
    double cameraY;
    double cameraZ;
    final Vector3f right = new Vector3f();
    final Vector3f up = new Vector3f();
    final Vector3f forward = new Vector3f();
    float time;
    private ByteBuffer records = MemoryUtil.memAlloc(1 << 18).order(ByteOrder.nativeOrder());
    private ByteBuffer corners = MemoryUtil.memAlloc(1 << 17).order(ByteOrder.nativeOrder());

    void begin(double x, double y, double z, Matrix3f viewToWorld, float time) {
        cameraX = x;
        cameraY = y;
        cameraZ = z;
        viewToWorld.getColumn(0, right);
        viewToWorld.getColumn(1, up);
        viewToWorld.getColumn(2, forward).negate();
        this.time = time;
        batches.clear();
        records.clear();
        corners.clear();
    }

    int records() {
        return records.position() / (RECORD * 16);
    }

    int corners() {
        return corners.position() / (CORNER * 4);
    }

    Batch add(FxTags.Material material, float depth, boolean hand) {
        Batch b = new Batch();
        b.material = material;
        b.depth = depth;
        b.layer = material.layer;
        b.hand = hand;
        b.order = batches.size();
        batches.add(b);
        return b;
    }

    void record(float x, float y, float z, float size, float ax, float ay, float az, float aspect, float r, float g, float b,
                float alpha, float rotation, float palette, float black, float frame, float bx, float by, float bz, float bits) {
        if (records.remaining() < RECORD * 16) {
            records = larger(records);
        }
        records.putFloat(x).putFloat(y).putFloat(z).putFloat(size);
        records.putFloat(ax).putFloat(ay).putFloat(az).putFloat(aspect);
        records.putFloat(r).putFloat(g).putFloat(b).putFloat(alpha);
        records.putFloat(rotation).putFloat(palette).putFloat(black).putFloat(frame);
        records.putFloat(bx).putFloat(by).putFloat(bz).putFloat(bits);
    }

    void corner(float x, float y, float z, float u, float v, float r, float g, float b, float alpha, float black, float palette,
                float nx, float ny, float nz, float block, float sky) {
        if (corners.remaining() < CORNER * 4) {
            corners = larger(corners);
        }
        corners.putFloat(x).putFloat(y).putFloat(z).putFloat(u).putFloat(v);
        corners.putFloat(r).putFloat(g).putFloat(b).putFloat(alpha);
        corners.putFloat(black).putFloat(palette);
        corners.putFloat(nx).putFloat(ny).putFloat(nz).putFloat(block).putFloat(sky);
    }

    private static ByteBuffer larger(ByteBuffer old) {
        int at = old.position();
        ByteBuffer grown = MemoryUtil.memRealloc(old, old.capacity() * 2).order(ByteOrder.nativeOrder());
        grown.clear().position(at);
        return grown;
    }

    ByteBuffer recordBytes() {
        return records.duplicate().order(ByteOrder.nativeOrder()).flip();
    }

    ByteBuffer cornerBytes() {
        return corners.duplicate().order(ByteOrder.nativeOrder()).flip();
    }

    float distance(double x, double y, double z) {
        double dx = x - cameraX;
        double dy = y - cameraY;
        double dz = z - cameraZ;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** How far in front of the camera a point is, along the way it looks. */
    float ahead(double x, double y, double z) {
        return (float) ((x - cameraX) * forward.x + (y - cameraY) * forward.y + (z - cameraZ) * forward.z);
    }
}
