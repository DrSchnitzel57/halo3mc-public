package dev.halo3mc.client.render3d;

import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModel;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One Halo model as the animation code sees it: its bones, markers, size and shape.
 *
 * <p>The model itself (every armour piece, its materials, its buffers on the graphics card) is a
 * {@link HaloModel} from the kit library; this adds the rig maths on top and names it by one of the
 * game's ids. A weapon has two: the one in the world and the finer one in the player's own hands.
 */
public final class Halo3Mesh {
    public record Bone(String name, int parent, Vector3f translation, Quaternionf rotation) { }

    /** A named attachment point: position and rotation relative to its bone. */
    public record Marker(String name, int bone, Vector3f translation, Quaternionf rotation) { }

    /**
     * Every vertex the untouched object shows, in bind-pose model space.
     *
     * @param points three floats per vertex
     * @param bones  the bone that moves each vertex most
     * @param pull   how much of each vertex that bone moves, 0..1
     */
    public record Shape(float[] points, int[] bones, float[] pull) {
        public int count() {
            return bones.length;
        }
    }

    private final Identifier source;
    private final String id;
    private final boolean firstPerson;
    private final boolean elite;
    private final HaloLook look;
    private final Bone[] bones;
    private final Marker[] markers;
    private final float[] bounds;
    /** Parents before children. */
    private final int[] order;
    private final Matrix4f[] worldMatrices;
    private final Matrix4f[] inverseBind;
    private final Matrix4f scratch = new Matrix4f();
    private final Vector3f muzzle;
    private Shape shape;

    private Halo3Mesh(Identifier source, String id, boolean firstPerson, boolean elite, HaloLook look) {
        this.source = source;
        this.id = id;
        this.firstPerson = firstPerson;
        this.elite = elite;
        this.look = look;
        HaloModel model = look.model;
        bones = new Bone[model.nodes.length];
        for (int i = 0; i < bones.length; i++) {
            HaloModel.Node n = model.nodes[i];
            bones[i] = new Bone(n.name(), n.parent(), n.translation(), n.rotation());
        }
        markers = java.util.Arrays.stream(model.markers).filter(look::has)
                .map(m -> new Marker(m.name(), Math.max(0, m.node()), m.translation(), m.rotation()))
                .toArray(Marker[]::new);
        inverseBind = model.inverseBind;
        order = evaluateOrder(bones);
        worldMatrices = new Matrix4f[bones.length];
        for (int i = 0; i < bones.length; i++) {
            worldMatrices[i] = new Matrix4f();
        }
        bounds = look.bounds();
        Marker flash = marker("muzzle_flash");
        if (flash != null) {
            muzzle = new Matrix4f(inverseBind[flash.bone()]).invertAffine()
                    .transformPosition(new Vector3f(flash.translation()));
        } else {
            muzzle = front(shape());
        }
    }

    private static int[] evaluateOrder(Bone[] bones) {
        int[] result = new int[bones.length];
        boolean[] done = new boolean[bones.length];
        int cursor = 0;
        while (cursor < bones.length) {
            int before = cursor;
            for (int i = 0; i < bones.length; i++) {
                int parent = bones[i].parent();
                if (!done[i] && (parent < 0 || parent >= bones.length || done[parent])) {
                    result[cursor++] = i;
                    done[i] = true;
                }
            }
            if (cursor == before) {
                throw new IllegalArgumentException("bones hang off each other in a circle");
            }
        }
        return result;
    }

    /** Middle of the front-most cluster of vertices: where shots leave a gun without a marker. */
    private static Vector3f front(Shape shape) {
        float[] p = shape.points();
        float front = Float.POSITIVE_INFINITY;
        for (int k = 2; k < p.length; k += 3) {
            front = Math.min(front, p[k]);
        }
        float x = 0.0f;
        float y = 0.0f;
        int count = 0;
        for (int k = 0; k < p.length; k += 3) {
            if (p[k + 2] < front + 0.02f) {
                x += p[k];
                y += p[k + 1];
                count++;
            }
        }
        return count == 0 ? new Vector3f() : new Vector3f(x / count, y / count, front);
    }

    // ------------------------------------------------------------------ lookup

    private static final Map<Identifier, Halo3Mesh> CACHE = new HashMap<>();
    private static final Map<String, Halo3Mesh> IN_HAND = new HashMap<>();

    /** The model of an id ({@code halo3mc:model3d/<id>}); null when the pack lacks it. */
    public static Halo3Mesh get(Identifier location) {
        Halo3Mesh cached = CACHE.get(location);
        if (cached != null || CACHE.containsKey(location)) {
            return cached;
        }
        String path = location.getPath();
        String id = path.substring(path.lastIndexOf('/') + 1);
        HaloLook look = HaloLook.of(id);
        cached = look == null ? null : new Halo3Mesh(location, id, false, false, look);
        CACHE.put(location, cached);
        return cached;
    }

    /** Anything the files know by a name of their own, such as somebody out of a film; null when they lack it. */
    public static Halo3Mesh named(String id) {
        Halo3Mesh cached = IN_HAND.get(id);
        if (cached != null || IN_HAND.containsKey(id)) {
            return cached;
        }
        HaloLook look = HaloLook.of(id);
        cached = look == null ? null : new Halo3Mesh(Identifier.fromNamespaceAndPath("halo3mc", "model3d/named"), id, false, false, look);
        IN_HAND.put(id, cached);
        return cached;
    }

    /** A weapon as its holder sees it, made for the given arms; the world model when it has no other. */
    public static Halo3Mesh inHand(Identifier location, boolean elite) {
        String key = location + (elite ? "#elite" : "#spartan");
        Halo3Mesh cached = IN_HAND.get(key);
        if (cached != null || IN_HAND.containsKey(key)) {
            return cached;
        }
        String path = location.getPath();
        String id = path.substring(path.lastIndexOf('/') + 1);
        HaloLook look = HaloLook.firstPerson(id, elite);
        cached = look == null ? get(location) : new Halo3Mesh(location, id, true, elite, look);
        IN_HAND.put(key, cached);
        return cached;
    }

    /** Resource reload: drop everything. */
    public static void clearCache() {
        CACHE.clear();
        IN_HAND.clear();
    }

    // ------------------------------------------------------------------ what it is

    public Identifier source() {
        return source;
    }

    /** The game's id for the object. */
    public String id() {
        return id;
    }

    /** The look of the untouched object. */
    public HaloLook look() {
        return look;
    }

    /** The look of one particular object: its own shade of paint, and pieces broken off. */
    HaloLook look(int seed, String stateKey, Map<String, String> states) {
        if (firstPerson || elite) {
            String team = states == null ? null : states.get(dev.halo3mc.entity.HaloMobEntity.PAINT);
            return team == null ? look : look.painted(Integer.parseInt(team));
        }
        return HaloLook.of(id, seed, stateKey, states);
    }

    public Bone[] bones() {
        return bones;
    }

    /** Bones in this rig; the length every set of bone matrices must have. */
    public int boneCount() {
        return bones.length;
    }

    /** The bone's number, or -1. */
    public int bone(String name) {
        for (int i = 0; i < bones.length; i++) {
            if (bones[i].name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    public Marker[] markers() {
        return markers;
    }

    public Marker marker(String name) {
        for (Marker marker : markers) {
            if (marker.name().equals(name)) {
                return marker;
            }
        }
        return null;
    }

    /** Bind-pose box: low x, y, z then high x, y, z. */
    public float[] bounds() {
        return bounds;
    }

    public Vector3f muzzle() {
        return muzzle;
    }

    /** Front-to-back length in blocks. */
    public float length() {
        return bounds[5] - bounds[2];
    }

    public Shape shape() {
        if (shape == null) {
            HaloModel model = look.model;
            int total = 0;
            for (int mesh : look.meshes) {
                total += model.meshes[mesh].vertexCount();
            }
            float[] points = new float[total * 3];
            int[] owner = new int[total];
            float[] pull = new float[total];
            ByteBuffer data = model.vertexData();
            int v = 0;
            for (int mesh : look.meshes) {
                HaloModel.Mesh m = model.meshes[mesh];
                for (int i = 0; i < m.vertexCount(); i++, v++) {
                    int at = (m.firstVertex() + i) * HaloModel.VERTEX_BYTES;
                    points[v * 3] = data.getFloat(at);
                    points[v * 3 + 1] = data.getFloat(at + 4);
                    points[v * 3 + 2] = data.getFloat(at + 8);
                    int best = 0;
                    for (int slot = 1; slot < 4; slot++) {
                        if ((data.get(at + 40 + slot) & 0xFF) > (data.get(at + 40 + best) & 0xFF)) {
                            best = slot;
                        }
                    }
                    owner[v] = data.get(at + 36 + best) & 0xFF;
                    pull[v] = (data.get(at + 40 + best) & 0xFF) / 255.0f;
                }
            }
            shape = new Shape(points, owner, pull);
        }
        return shape;
    }

    // ------------------------------------------------------------------ rig maths

    /** Bind transform of one bone relative to its parent. */
    public Matrix4f localMatrix(int index) {
        return new Matrix4f().translation(bones[index].translation()).rotate(bones[index].rotation());
    }

    /**
     * Where every bone is, with extra local movement per bone name applied after its bind transform.
     *
     * @return a shared array, valid until the next call
     */
    public Matrix4f[] composeSkeleton(Matrix4f root, Map<String, Matrix4f> additions) {
        for (int index : order) {
            Bone bone = bones[index];
            scratch.translation(bone.translation()).rotate(bone.rotation());
            Matrix4f extra = additions == null ? null : additions.get(bone.name());
            if (extra != null) {
                scratch.mul(extra);
            }
            int parent = bone.parent();
            Matrix4f world = worldMatrices[index];
            if (parent >= 0 && parent < bones.length) {
                world.set(worldMatrices[parent]).mul(scratch);
            } else if (root != null) {
                world.set(root).mul(scratch);
            } else {
                world.set(scratch);
            }
        }
        return worldMatrices;
    }

    @Override
    public String toString() {
        return "Halo3Mesh[" + source + ", bones=" + bones.length + ", markers=" + markers.length + "]";
    }
}
