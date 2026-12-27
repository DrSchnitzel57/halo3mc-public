package dev.halo3mc.motion;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The part of a render model both sides of the game need: its bones, and the named markers on them.
 * Read from the head of an {@code .hkm} file.
 */
public class HaloBones {
    public record Node(String name, int parent, Vector3f translation, Quaternionf rotation) { }

    public record Marker(String name, int node, Vector3f translation, Quaternionf rotation, int region, int permutation) {
        /** Where the marker sits on its bone. */
        public Matrix4f onBone() {
            return new Matrix4f().translationRotate(translation.x, translation.y, translation.z, rotation);
        }
    }

    private static final int MAGIC = 0x314D4B48;
    private static final Map<String, Optional<HaloBones>> LOADED = new ConcurrentHashMap<>();

    public final String path;
    public final Node[] nodes;
    public final Marker[] markers;
    /** How far the lowest of its meshes reaches below its origin; negative when it does. */
    public final float lowest;
    /** Every node in model space, in the pose the model was built in. */
    public final Matrix4f[] bind;
    /** Inverse bind transform of every node. */
    public final Matrix4f[] inverseBind;

    protected HaloBones(String path, JsonObject json) {
        this.path = path;
        JsonArray list = json.getAsJsonArray("nodes");
        nodes = new Node[list.size()];
        for (int i = 0; i < nodes.length; i++) {
            JsonObject n = list.get(i).getAsJsonObject();
            nodes[i] = new Node(n.get("name").getAsString(), n.get("parent").getAsInt(), vector(n), rotation(n));
        }
        bind = new Matrix4f[nodes.length];
        inverseBind = new Matrix4f[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            bind[i] = new Matrix4f().translation(nodes[i].translation()).rotate(nodes[i].rotation());
            if (nodes[i].parent() >= 0) {
                bind[i] = new Matrix4f(bind[nodes[i].parent()]).mul(bind[i]);
            }
            inverseBind[i] = new Matrix4f(bind[i]).invertAffine();
        }
        float low = 0.0f;
        if (json.has("meshes")) {
            for (var mesh : json.getAsJsonArray("meshes")) {
                if (mesh.getAsJsonObject().has("box")) {
                    low = Math.min(low, mesh.getAsJsonObject().getAsJsonArray("box").get(1).getAsFloat());
                }
            }
        }
        lowest = low;
        list = json.getAsJsonArray("markers");
        markers = new Marker[list.size()];
        for (int i = 0; i < markers.length; i++) {
            JsonObject m = list.get(i).getAsJsonObject();
            markers[i] = new Marker(m.get("name").getAsString(), Math.min(m.get("node").getAsInt(), nodes.length - 1),
                    vector(m), rotation(m), m.has("region") ? m.get("region").getAsInt() : -1,
                    m.has("perm") ? m.get("perm").getAsInt() : -1);
        }
    }

    private static Vector3f vector(JsonObject o) {
        JsonArray t = o.getAsJsonArray("t");
        return new Vector3f(t.get(0).getAsFloat(), t.get(1).getAsFloat(), t.get(2).getAsFloat());
    }

    private static Quaternionf rotation(JsonObject o) {
        JsonArray r = o.getAsJsonArray("r");
        return new Quaternionf(r.get(0).getAsFloat(), r.get(1).getAsFloat(), r.get(2).getAsFloat(),
                r.get(3).getAsFloat()).normalize();
    }

    /** The description at the start of an {@code .hkm} file. */
    protected static JsonObject head(String path, byte[] file) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 16 || in.getInt() != MAGIC) {
            throw new IOException(path + " is not a Halo model");
        }
        int text = in.getInt();
        if (text < 0 || 16L + text > file.length) {
            throw new IOException(path + " is cut short");
        }
        return JsonParser.parseString(new String(file, 16, text, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    /** A model's bones by kit path, or null when the player's files do not have it. */
    public static HaloBones get(String path) {
        return LOADED.computeIfAbsent(path, p -> {
            try {
                byte[] file = HaloFiles.read("models/" + p + ".hkm");
                return file == null ? Optional.empty() : Optional.of(new HaloBones(p, head(p, file)));
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: bones of {} cannot be read: {}", p, e.toString());
                return Optional.empty();
            }
        }).orElse(null);
    }

    public static void clear() {
        LOADED.clear();
    }

    /** A node's number, or -1. */
    public int node(String name) {
        for (int i = 0; i < nodes.length; i++) {
            if (nodes[i].name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    /** The first marker of this name, or null. */
    public Marker marker(String name) {
        for (Marker m : markers) {
            if (m.name().equals(name)) {
                return m;
            }
        }
        return null;
    }
}
