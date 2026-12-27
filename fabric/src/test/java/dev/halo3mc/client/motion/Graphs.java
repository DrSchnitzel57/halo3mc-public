package dev.halo3mc.client.motion;

import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.client.model.HaloModel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;

/** Small animation graphs and models written by hand, in the files' own formats. */
final class Graphs {
    private final List<String> nodes = new ArrayList<>();
    private final List<String> motions = new ArrayList<>();
    private final ByteArrayOutputStream data = new ByteArrayOutputStream();
    private final String modes;
    private final String more;

    /**
     * @param nodes "name,parent" per bone
     * @param modes the mode tree as JSON
     * @param more  further top-level JSON members, or empty
     */
    Graphs(String modes, String more, String... nodes) {
        this.modes = modes;
        this.more = more;
        this.nodes.addAll(List.of(nodes));
    }

    /**
     * Adds a motion that turns some bones, one key a frame.
     *
     * @param kind  0 pose, 1 overlay, 2 replacement
     * @param extra further JSON members of the motion, or empty
     * @param turns per bone: its number, then a turn for every frame
     */
    Graphs motion(String name, int kind, int frames, String extra, Object... turns) {
        int at = data.size();
        int count = turns.length / 2;
        ByteBuffer out = ByteBuffer.allocate(16 + count * (2 + frames * 8)).order(ByteOrder.LITTLE_ENDIAN);
        out.put(new byte[] {0, 0, 0, (byte) count, 0, 0, 0, 0});
        for (int i = 0; i < count; i++) {
            out.put((byte) 1);
        }
        for (int i = 0; i < count; i++) {
            out.put((byte) (int) turns[i * 2]);
        }
        while (out.position() % 4 != 0) {
            out.put((byte) 0);
        }
        for (int i = 0; i < count; i++) {
            for (Quaternionf q : (Quaternionf[]) turns[i * 2 + 1]) {
                for (float v : new float[] {q.x, q.y, q.z, q.w}) {
                    out.putShort((short) Math.round(v * 32767.0f));
                }
            }
        }
        while (out.position() % 4 != 0) {
            out.put((byte) 0);
        }
        data.write(out.array(), 0, out.position());
        motions.add("{\"n\":\"" + name + "\",\"t\":" + kind + ",\"f\":" + frames + ",\"at\":" + at + extra + "}");
        return this;
    }

    HaloMotions read() {
        StringBuilder json = new StringBuilder("{\"nodes\":[");
        for (int i = 0; i < nodes.size(); i++) {
            String[] n = nodes.get(i).split(",");
            json.append(i == 0 ? "" : ",").append("[\"").append(n[0]).append("\",").append(n[1]).append(']');
        }
        json.append("],\"screens\":[[1.0,1.0,1,1,0.5,0.5,1,1]],\"anims\":[").append(String.join(",", motions))
                .append("],\"modes\":").append(modes).append(more).append('}');
        byte[] text = json.toString().getBytes(StandardCharsets.UTF_8);
        ByteBuffer out = ByteBuffer.allocate(16 + text.length + data.size()).order(ByteOrder.LITTLE_ENDIAN);
        out.put("HKA1".getBytes(StandardCharsets.US_ASCII)).putInt(text.length).putInt(data.size()).putInt(0);
        out.put(text).put(data.toByteArray());
        try {
            return HaloMotions.parse("test", out.array());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * A model without surfaces.
     *
     * @param nodes   "name,parent,x,y,z"
     * @param markers "name,node,x,y,z"
     */
    static HaloModel model(String[] nodes, String... markers) {
        StringBuilder json = new StringBuilder("{\"name\":\"test\",\"nodes\":[");
        for (int i = 0; i < nodes.length; i++) {
            json.append(i == 0 ? "" : ",").append(row(nodes[i], "parent"));
        }
        json.append("],\"markers\":[");
        for (int i = 0; i < markers.length; i++) {
            json.append(i == 0 ? "" : ",").append(row(markers[i], "node"));
        }
        json.append("],\"meshes\":[],\"regions\":[],\"materials\":[]}");
        byte[] text = json.toString().getBytes(StandardCharsets.UTF_8);
        ByteBuffer out = ByteBuffer.allocate(16 + text.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put("HKM1".getBytes(StandardCharsets.US_ASCII)).putInt(text.length).putInt(0).putInt(0).put(text);
        try {
            return HaloModel.parse("test", out.array());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String row(String line, String link) {
        String[] n = line.split(",");
        return "{\"name\":\"" + n[0] + "\",\"" + link + "\":" + n[1] + ",\"t\":[" + n[2] + "," + n[3] + "," + n[4]
                + "],\"r\":[0,0,0,1]}";
    }

    static Quaternionf[] about(char axis, float... degrees) {
        Quaternionf[] out = new Quaternionf[degrees.length];
        for (int i = 0; i < out.length; i++) {
            float a = (float) Math.toRadians(degrees[i]);
            out[i] = axis == 'x' ? new Quaternionf().rotationX(a) : axis == 'y' ? new Quaternionf().rotationY(a)
                    : new Quaternionf().rotationZ(a);
        }
        return out;
    }
}
