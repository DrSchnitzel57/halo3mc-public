package dev.halo3mc.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.halo3mc.motion.HaloBones;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.system.MemoryUtil;

/**
 * A Bungie render model: every armour piece and damage state, all bones and markers, its materials,
 * and one vertex and index buffer on the graphics card. Written by {@code converter/h3ek/models.py}.
 */
public final class HaloModel extends HaloBones {
    public static final int VERTEX_BYTES = 48;

    /** A run of triangles with one material. {@code clear} parts are drawn after everything solid. */
    public record Part(int material, int firstIndex, int indexCount, boolean clear) { }

    /** @param box model-space corners low x,y,z then high x,y,z */
    public record Mesh(int firstVertex, int vertexCount, Part[] parts, float[] box) { }

    public record Permutation(String name, int mesh) { }

    public record Region(String name, List<Permutation> permutations) {
        int mesh(String permutation) {
            for (Permutation p : permutations) {
                if (p.name().equals(permutation)) {
                    return p.mesh();
                }
            }
            return -1;
        }
    }

    public final Region[] regions;
    public Mesh[] meshes;
    public HaloMaterial[] materials;
    private ByteBuffer vertexData;
    private ByteBuffer indexData;
    private GpuBuffer vertices;
    private GpuBuffer indices;

    private HaloModel(String path, JsonObject json, ByteBuffer vertexData, ByteBuffer indexData) {
        super(path, json);
        this.vertexData = vertexData;
        this.indexData = indexData;
        JsonArray list = json.getAsJsonArray("regions");
        regions = new Region[list.size()];
        for (int i = 0; i < regions.length; i++) {
            JsonObject r = list.get(i).getAsJsonObject();
            List<Permutation> permutations = new ArrayList<>();
            for (JsonElement p : r.getAsJsonArray("perms")) {
                permutations.add(new Permutation(p.getAsJsonObject().get("name").getAsString(),
                        p.getAsJsonObject().get("mesh").getAsInt()));
            }
            regions[i] = new Region(r.get("name").getAsString(), permutations);
        }
        list = json.getAsJsonArray("materials");
        materials = new HaloMaterial[list.size()];
        for (int i = 0; i < materials.length; i++) {
            materials[i] = list.get(i).isJsonNull() || unseen(list.get(i).getAsJsonObject()) ? null : new HaloMaterial(list.get(i).getAsJsonObject());
        }
        list = json.getAsJsonArray("meshes");
        meshes = new Mesh[list.size()];
        for (int i = 0; i < meshes.length; i++) {
            JsonObject m = list.get(i).getAsJsonObject();
            JsonArray parts = m.getAsJsonArray("parts");
            List<Part> kept = new ArrayList<>();
            for (JsonElement e : parts) {
                JsonObject p = e.getAsJsonObject();
                int material = p.get("material").getAsInt();
                if (material < 0 || material >= materials.length || materials[material] == null) {
                    continue;
                }
                kept.add(new Part(material, p.get("start").getAsInt(), p.get("count").getAsInt(), materials[material].hologram ||
                        materials[material].blend != HaloMaterial.Blend.OPAQUE));
            }
            meshes[i] = new Mesh(m.get("vertex").getAsInt(), m.get("vertices").getAsInt(), kept.toArray(Part[]::new),
                    m.has("box") ? HaloFunction.floats(m.getAsJsonArray("box")) : new float[6]);
        }
        if (path.equals(Suit.WHOM) && region(Suit.PIECE) != null) {
            dressed(region(Suit.PIECE).permutations().getFirst().mesh(), json);
        }
    }

    /** Puts a suit on one of its pieces: another shape, and the same skin without what was painted under it. */
    private void dressed(int piece, JsonObject json) {
        Mesh m = meshes[piece];
        vertexData = Suit.over(vertexData(), indexData(), m);
        int cloth = materials.length;
        JsonObject skin = json.getAsJsonArray("materials").get(m.parts()[0].material()).getAsJsonObject().deepCopy();
        skin.addProperty("suit", true);
        materials = java.util.Arrays.copyOf(materials, cloth + 1);
        materials[cloth] = new HaloMaterial(skin);
        for (int i = 0; i < m.parts().length; i++) {
            m.parts()[i] = new Part(cloth, m.parts()[i].firstIndex(), m.parts()[i].indexCount(), true);
        }
    }

    /**
     * One thing made of one stuff and without a file of its own, such as a block in somebody's hand.
     *
     * @param vertexData as in the files
     */
    static HaloModel of(String name, HaloMaterial material, ByteBuffer vertexData, ByteBuffer indexData) {
        return strung(name, material, 1, vertexData, indexData);
    }

    /** The same with so many bones that hang on nothing: whoever draws it says where each is. */
    public static HaloModel strung(String name, HaloMaterial material, int bones, ByteBuffer vertexData, ByteBuffer indexData) {
        StringBuilder nodes = new StringBuilder();
        for (int i = 0; i < bones; i++) {
            nodes.append(i == 0 ? "" : ",").append("{\"name\":\"n").append(i).append("\",\"parent\":-1,\"t\":[0,0,0],\"r\":[0,0,0,1]}");
        }
        String json = "{\"nodes\":[" + nodes + "],\"markers\":[],\"regions\":[{\"name\":\"all\",\"perms\":[{\"name\":\"all\",\"mesh\":0}]}],"
                + "\"materials\":[null],\"meshes\":[]}";
        HaloModel m = new HaloModel(name, com.google.gson.JsonParser.parseString(json).getAsJsonObject(), vertexData, indexData);
        m.materials[0] = material;
        int count = indexData.remaining() / 2;
        m.meshes = new Mesh[] {new Mesh(0, vertexData.remaining() / VERTEX_BYTES, new Part[] {new Part(0, 0, count, material.blend != HaloMaterial.Blend.OPAQUE)},
                new float[] {0.0f, 0.0f, 0.0f, 1.0f, 1.0f, 1.0f})};
        return m;
    }

    /** One corner as the files have it. */
    public static void corner(ByteBuffer to, org.joml.Vector3f at, float u, float v, org.joml.Vector3f normal, org.joml.Vector3f tangent, boolean right, int bone) {
        to.putFloat(at.x).putFloat(at.y).putFloat(at.z).putFloat(u).putFloat(v);
        to.putShort(unit(normal.x)).putShort(unit(normal.y)).putShort(unit(normal.z)).putShort((short) 0);
        to.putShort(unit(tangent.x)).putShort(unit(tangent.y)).putShort(unit(tangent.z)).putShort((short) (right ? 32767 : -32767));
        to.put((byte) bone).put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 255).put((byte) 0).put((byte) 0).put((byte) 0);
        to.put((byte) Math.round(normal.x * 127)).put((byte) Math.round(normal.y * 127)).put((byte) Math.round(normal.z * 127)).put((byte) 127);
    }

    private static short unit(float f) {
        return (short) Math.round(f * 32767.0f);
    }

    /** Reads an {@code .hkm} file; no graphics card needed. */
    public static HaloModel parse(String path, byte[] file) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 16 || in.getInt() != 0x314D4B48) {
            throw new IOException(path + " is not a Halo model");
        }
        int text = in.getInt();
        int vertexCount = in.getInt();
        int indexCount = in.getInt();
        int at = 16 + text;
        if (at + (long) vertexCount * VERTEX_BYTES + indexCount * 2L != file.length) {
            throw new IOException(path + " is cut short");
        }
        JsonObject json = head(path, file);
        ByteBuffer vertexData = ByteBuffer.wrap(file, at, vertexCount * VERTEX_BYTES).slice().order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer indexData = ByteBuffer.wrap(file, at + vertexCount * VERTEX_BYTES, indexCount * 2).slice()
                .order(ByteOrder.LITTLE_ENDIAN);
        return new HaloModel(path, json, vertexData, indexData);
    }

    /** The kit marks surfaces that are never meant to be seen with an "invalid" shader; nobody here has an emblem to wear either. */
    private static boolean unseen(JsonObject material) {
        JsonObject opt = material.getAsJsonObject("opt");
        return material.get("shader").getAsString().equals("shaders/invalid")
                || opt != null && opt.has("albedo") && opt.get("albedo").getAsString().equals("emblem_change_color");
    }

    /** Vertices as written in the file (see {@code models.py}), for code that needs the shape itself. */
    public ByteBuffer vertexData() {
        return vertexData.duplicate().order(ByteOrder.LITTLE_ENDIAN);
    }

    public ByteBuffer indexData() {
        return indexData.duplicate().order(ByteOrder.LITTLE_ENDIAN);
    }

    public Region region(String name) {
        for (Region r : regions) {
            if (r.name().equals(name)) {
                return r;
            }
        }
        return null;
    }

    /** Mesh numbers for a choice of permutations; regions mapped to null stay empty. */
    int[] meshes(Map<String, String> pieces) {
        List<Integer> out = new ArrayList<>();
        for (Region region : regions) {
            String piece = pieces.containsKey(region.name()) ? pieces.get(region.name())
                    : region.permutations().isEmpty() ? null : region.permutations().getFirst().name();
            int mesh = piece == null ? -1 : region.mesh(piece);
            if (mesh >= 0 && mesh < meshes.length && meshes[mesh].parts().length > 0) {
                out.add(mesh);
            }
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The untouched pieces of a model no object describes (first-person arms). */
    Map<String, String> firstPieces() {
        Map<String, String> out = new HashMap<>();
        for (Region r : regions) {
            out.put(r.name(), r.permutations().isEmpty() ? null : r.permutations().getFirst().name());
        }
        return out;
    }

    // ------------------------------------------------------------------ graphics card

    GpuBuffer vertices() {
        if (vertices == null) {
            vertices = upload("halo vertices " + path, GpuBuffer.USAGE_VERTEX, vertexData());
        }
        return vertices;
    }

    GpuBuffer indices() {
        if (indices == null) {
            indices = upload("halo indices " + path, GpuBuffer.USAGE_INDEX, indexData());
        }
        return indices;
    }

    private static GpuBuffer upload(String label, int usage, ByteBuffer data) {
        ByteBuffer direct = MemoryUtil.memAlloc(data.remaining());
        long from = System.nanoTime();
        try {
            direct.put(data).flip();
            return RenderSystem.getDevice().createBuffer(() -> label, usage, direct);
        } finally {
            MemoryUtil.memFree(direct);
            dev.halo3mc.client.FrameLog.note(label, System.nanoTime() - from);
        }
    }

    /** Takes it off the graphics card. */
    public void release() {
        if (vertices != null) {
            vertices.close();
            vertices = null;
        }
        if (indices != null) {
            indices.close();
            indices = null;
        }
    }
}
