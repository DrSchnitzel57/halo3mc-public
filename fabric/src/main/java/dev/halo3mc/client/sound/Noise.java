package dev.halo3mc.client.sound;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jcraft.jogg.Packet;
import com.jcraft.jorbis.Block;
import com.jcraft.jorbis.Comment;
import com.jcraft.jorbis.DspState;
import com.jcraft.jorbis.Info;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** One of Halo's sounds: every take of it, and how loud, how high and how far it is heard. */
final class Noise {
    /**
     * What sounds of a kind have in common. Distances are in blocks, loudness in decibels.
     *
     * @param echo  what of it goes into the room around the player
     * @param under what is left of it with water over his ears
     */
    record Kind(String name, float near, float far, float gain, float quiet, int perTag, int perObject, int priority,
                float doppler, boolean flat, float echo, float under) {
        static final Kind PLAIN = new Kind("", 6.0f, 45.0f, -12.0f, -12.0f, 6, 4, 3, 1.0f, false, -6.0f, -21.0f);
    }

    /** One take. */
    record Take(int at, int size, int samples, int channels, int rate, float gain, float skip) {
    }

    private record Group(int pitch, int low, int high, List<Take> takes) {
    }

    final String path;
    final Kind kind;
    private final byte[] file;
    private final int start;
    private final float gain;
    private final float vary;
    private final int pitchLow;
    private final int pitchHigh;
    private final float skip;
    private final float[] far;
    private final float[] scaleGain;
    private final float[] scalePitch;
    private final float[] scaleSkip;
    private final List<Group> groups = new ArrayList<>();
    private Take last;

    /**
     * What is heard from four sides. Files made before January 2027 say it was one channel, for the bank hides the four in a note of its own; what
     * is in them is right.
     */
    private static final java.util.Set<String> FOUR = four();

    private static java.util.Set<String> four() {
        try (java.io.InputStream in = Noise.class.getResourceAsStream("/halo3mc/quad.txt")) {
            return java.util.Set.copyOf(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    Noise(String path, byte[] file, Map<String, Kind> kinds) throws IOException {
        this.path = path;
        this.file = file;
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 8 || in.getInt() != 0x31534B48) {
            throw new IOException("not a sound");
        }
        int length = in.getInt();
        start = 8 + length;
        JsonObject o = JsonParser.parseString(new String(file, 8, length, StandardCharsets.UTF_8)).getAsJsonObject();
        kind = kinds.getOrDefault(o.has("class") ? o.get("class").getAsString() : "", Kind.PLAIN);
        gain = number(o, "gain");
        vary = number(o, "vary");
        pitchLow = (int) pair(o, "pitch")[0];
        pitchHigh = (int) pair(o, "pitch")[1];
        skip = number(o, "skip");
        far = floats(o, "far", 4);
        scaleGain = pair(o, "scale_gain");
        scalePitch = pair(o, "scale_pitch");
        scaleSkip = pair(o, "scale_skip");
        boolean four = FOUR.contains(path.substring(path.indexOf(':') + 1).replace(' ', '_').replace('&', '_'));
        for (JsonElement e : o.getAsJsonArray("groups")) {
            JsonObject g = e.getAsJsonObject();
            List<Take> takes = new ArrayList<>();
            for (JsonElement s : g.getAsJsonArray("sounds")) {
                JsonObject t = s.getAsJsonObject();
                takes.add(new Take(t.get("at").getAsInt(), (int) number(t, "size"), (int) number(t, "samples"), four ? 4 : (int) number(t, "ch"),
                        (int) number(t, "rate"), number(t, "gain"), number(t, "skip")));
            }
            groups.add(new Group((int) number(g, "pitch"), (int) pair(g, "bend")[0], (int) pair(g, "bend")[1], takes));
        }
    }

    private static float number(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsFloat() : 0.0f;
    }

    private static float[] floats(JsonObject o, String name, int count) {
        float[] out = new float[count];
        if (o.has(name)) {
            JsonArray a = o.getAsJsonArray(name);
            for (int i = 0; i < count && i < a.size(); i++) {
                out[i] = a.get(i).getAsFloat();
            }
        }
        return out;
    }

    private static float[] pair(JsonObject o, String name) {
        return floats(o, name, 2);
    }

    /** Null when there is no such sound. */
    static Noise read(String path, Map<String, Kind> kinds) throws IOException {
        byte[] file = HaloFiles.read("sounds/" + path.substring(path.indexOf(':') + 1) + ".hks");
        return file == null ? null : new Noise(path, file, kinds);
    }

    static Map<String, Kind> kinds() throws IOException {
        Map<String, Kind> out = new HashMap<>();
        byte[] file = HaloFiles.read("sounds/classes.json");
        if (file != null) {
            JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject().entrySet().forEach(e -> {
                JsonObject k = e.getValue().getAsJsonObject();
                out.put(e.getKey(), new Kind(e.getKey(), number(k, "near"), number(k, "far"), number(k, "gain"), number(k, "quiet"),
                        (int) number(k, "per_tag"), (int) number(k, "per_object"), (int) number(k, "priority"), number(k, "doppler"),
                        k.has("flat") && k.get("flat").getAsBoolean(), number(k, "echo"), number(k, "under")));
            });
        }
        return out;
    }

    /** How long its longest take is. */
    float seconds() {
        float most = 0.0f;
        for (Group g : groups) {
            for (Take t : g.takes()) {
                most = Math.max(most, t.rate() <= 0 ? 0.0f : (float) t.samples() / t.rate());
            }
        }
        return most;
    }

    // ------------------------------------------------------------------ choosing

    /** A take for a sound bent by so many cents, never the same twice in a row when there are others; null for silence. */
    Take take(float cents) {
        Group best = groups.isEmpty() ? null : groups.getFirst();
        for (Group g : groups) {
            if (g.low < g.high && cents >= g.low && cents <= g.high) {
                best = g;
                break;
            }
        }
        if (best == null || best.takes.isEmpty()) {
            return null;
        }
        ThreadLocalRandom dice = ThreadLocalRandom.current();
        for (int turn = 0; turn < 6; turn++) {
            Take t = best.takes.get(dice.nextInt(best.takes.size()));
            if ((t != last || best.takes.size() == 1) && (t.skip <= 0.0f || dice.nextFloat() >= t.skip)) {
                last = t;
                return t;
            }
        }
        last = best.takes.getFirst();
        return last;
    }

    List<Take> takes() {
        return groups.stream().flatMap(g -> g.takes.stream()).toList();
    }

    boolean silent(float scale) {
        float s = skip + between(scaleSkip, scale);
        return s > 0.0f && ThreadLocalRandom.current().nextFloat() < s;
    }

    private static float between(float[] pair, float share) {
        return pair[0] + (pair[1] - pair[0]) * Math.clamp(share, 0.0f, 1.0f);
    }

    /** Decibels before distance. */
    float loud(Take t, float scale) {
        return kind.quiet + (kind.gain - kind.quiet) * Math.clamp(scale, 0.0f, 1.0f) + gain + (t == null ? 0.0f : t.gain)
                + between(scaleGain, scale);
    }

    float varied() {
        return vary <= 0.0f ? 0.0f : -ThreadLocalRandom.current().nextFloat() * vary;
    }

    /** Cents it is bent by. */
    float bent(float scale) {
        return between(scalePitch, scale);
    }

    float someBend() {
        return pitchHigh <= pitchLow ? pitchLow : pitchLow + ThreadLocalRandom.current().nextFloat() * (pitchHigh - pitchLow);
    }

    float reach() {
        return far[3] > 0.0f ? far[3] : kind.far;
    }

    /** What is left of something so many blocks off that is whole up to {@code near} and gone at {@code end}, 0 to 1. */
    static float carried(double blocks, float near, float end) {
        if (blocks <= near) {
            return 1.0f;
        }
        if (blocks >= end) {
            return 0.0f;
        }
        float left = 1.0f - (float) ((blocks - near) / (end - near));
        // Loudness falls with distance as it does in the open, and reaches nothing at the end of its range.
        return left * left * (0.35f + 0.65f * (float) Math.min(1.0, near * 2.0 / blocks));
    }

    /** What is left of it so many blocks off, 0 to 1. */
    float carried(double blocks) {
        if (blocks < far[0]) {
            return 0.0f;
        }
        float in = far[1] > far[0] && blocks < far[1] ? (float) ((blocks - far[0]) / (far[1] - far[0])) : 1.0f;
        return in * carried(blocks, far[2] > 0.0f ? far[2] : kind.near, reach());
    }

    // ------------------------------------------------------------------ decoding

    private static final ThreadLocal<Info[]> SETUPS = ThreadLocal.withInitial(() -> new Info[7]);

    private static Packet packet(byte[] data, int at, int size, boolean first) {
        Packet p = new Packet();
        p.packet_base = data;
        p.packet = at;
        p.bytes = size;
        p.b_o_s = first ? 1 : 0;
        return p;
    }

    private static Info setup(int channels, int rate) throws IOException {
        Info known = SETUPS.get()[channels];
        if (known != null) {
            return known;
        }
        // More than two are packed like one, each for itself.
        byte[] codes = HaloFiles.read("sounds/setup" + (channels > 2 ? 1 : channels) + ".bin");
        if (codes == null) {
            throw new IOException("no set-up for " + channels + " channels");
        }
        ByteBuffer id = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        id.put((byte) 1).put("vorbis".getBytes(StandardCharsets.US_ASCII)).putInt(0).put((byte) channels).putInt(rate)
                .putInt(0).putInt(0).putInt(0).put((byte) 0xB8).put((byte) 1);
        ByteBuffer words = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
        words.put((byte) 3).put("vorbis".getBytes(StandardCharsets.US_ASCII)).putInt(0).putInt(0).put((byte) 1);
        Info info = new Info();
        info.init();
        Comment comment = new Comment();
        comment.init();
        if (info.synthesis_headerin(comment, packet(id.array(), 0, 30, true)) < 0
                || info.synthesis_headerin(comment, packet(words.array(), 0, 16, false)) < 0
                || info.synthesis_headerin(comment, packet(codes, 0, codes.length, false)) < 0) {
            throw new IOException("the set-up cannot be read");
        }
        SETUPS.get()[channels] = info;
        return info;
    }

    /** A take coming out bit by bit. */
    final class Flow {
        private final int channels;
        private final int samples;
        private final DspState state = new DspState();
        private final Block block;
        private final float[][][] ready = new float[1][][];
        private final int[] index;
        private int at;
        private final int end;
        private int done;
        /** What {@link #next} found, a row a channel and never more than left and right; the same rows each time, for there is no end to these. */
        final float[][] out;

        Flow(Take t) throws IOException {
            channels = t.channels;
            samples = t.samples;
            state.synthesis_init(setup(t.channels, t.rate));
            block = new Block(state);
            index = new int[channels];
            at = start + t.at;
            end = at + t.size;
            out = new float[Math.min(channels, 2)][1024];
        }

        /** Puts the next few samples into {@link #out}. @return how many, 0 after the last */
        int next() {
            while (done < samples) {
                int count = state.synthesis_pcmout(ready, index);
                if (count > 0) {
                    int take = Math.min(count, samples - done);
                    for (int c = 0; c < out.length; c++) {
                        out[c] = out[c].length < take ? new float[take] : out[c];
                        int from = c == 1 && channels == 6 ? 2 : c;
                        System.arraycopy(ready[0][from], index[from], out[c], 0, take);
                    }
                    if (channels == 4) {
                        add(ready[0][2], index[2], out[0], take);
                        add(ready[0][3], index[3], out[1], take);
                    } else if (channels == 6) {
                        // Left, middle, right, and the two behind; the last is only for a speaker under the floor.
                        for (int c = 0; c < 2; c++) {
                            add(ready[0][1], index[1], out[c], take);
                            add(ready[0][3 + c], index[3 + c], out[c], take);
                        }
                    }
                    done += take;
                    state.synthesis_read(count);
                    return take;
                }
                if (at + 2 > end) {
                    return 0;
                }
                int size = file[at] & 0xFF | (file[at + 1] & 0xFF) << 8;
                at += 2;
                if (block.synthesis(packet(file, at, size, false)) == 0) {
                    state.synthesis_blockin(block);
                }
                at += size;
            }
            return 0;
        }
    }

    private static void add(float[] from, int at, float[] to, int count) {
        for (int i = 0; i < count; i++) {
            to[i] += from[at + i] * 0.707f;
        }
    }

    /** One take as samples, a row a channel; left and right of one that is all around. */
    float[][] samples(Take t) throws IOException {
        Flow flow = new Flow(t);
        float[][] out = new float[flow.out.length][t.samples];
        int done = 0;
        for (int n = flow.next(); n > 0; n = flow.next()) {
            for (int c = 0; c < out.length; c++) {
                System.arraycopy(flow.out[c], 0, out[c], done, n);
            }
            done += n;
        }
        if (t.channels > 2) {
            // Front and back together can be too loud for two loudspeakers.
            for (float[] one : out) {
                for (int i = 0; i < one.length; i++) {
                    one[i] = Tune.bent(one[i]);
                }
            }
        }
        if (path.startsWith(Noises.RADIO)) {
            for (float[] one : out) {
                radio(one, t.rate);
            }
        } else if (path.startsWith(Noises.MACHINE)) {
            for (float[] one : out) {
                machine(one, t.rate);
            }
        }
        return out;
    }

    /** A voice out of a small bright shell: itself, itself a moment later, and a ring to it. */
    private static void machine(float[] voice, int rate) {
        float[] own = voice.clone();
        int near = Math.max(1, rate * 7 / 1000), far = Math.max(1, rate * 19 / 1000);
        for (int i = 0; i < voice.length; i++) {
            double t = i / (double) rate, sway = 1.0 + 0.35 * Math.sin(2.0 * Math.PI * 0.8 * t);
            float a = i >= near * 2 ? own[i - (int) (near * sway)] : 0.0f, b = i >= far ? own[i - far] : 0.0f;
            double ring = own[i] * Math.sin(2.0 * Math.PI * 62.0 * t);
            voice[i] = (float) Math.tanh(own[i] * 0.72 + a * 0.38 + b * 0.2 + ring * 0.22);
        }
    }

    /**
     * What Halo's radio leaves of a voice, by its own numbers ({@code radio_default}): nothing much above 1200 Hz, nothing
     * around 150, and too loud for the little speaker; with a hiss for as long as somebody holds the button.
     */
    private static void radio(float[] voice, int rate) {
        double w = 2.0 * Math.PI * 1200.0 / rate, k = Math.cos(w), alpha = Math.sin(w) / (2.0 * 1.41);
        double a0 = 1.0 + alpha, b0 = (1.0 - k) / 2.0 / a0, b1 = (1.0 - k) / a0, a1 = -2.0 * k / a0, a2 = (1.0 - alpha) / a0;
        double keep = Math.exp(-2.0 * Math.PI * 300.0 / rate);
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0, low = 0, lower = 0, hiss = 0;
        java.util.Random dice = new java.util.Random(voice.length);
        for (int i = 0; i < voice.length; i++) {
            double x = voice[i];
            double y = b0 * x + b1 * x1 + b0 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
            low = y + (low - y) * keep;
            double high = y - low;
            lower = high + (lower - high) * keep;
            hiss += (dice.nextDouble() * 2.0 - 1.0 - hiss) * 0.35;
            // A touch of the whole voice stays, or its consonants would be gone.
            voice[i] = (float) (Math.tanh((high - lower) * 4.5 + (x - y) * 0.9) * 0.62 + hiss * 0.02);
        }
    }
}
