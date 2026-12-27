package dev.halo3mc.client.sound;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.audio.SoundBuffer;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sound.sampled.AudioFormat;
import net.minecraft.resources.Identifier;

/** Everything of Halo's that has been heard or soon will be, read and decoded beside the game. */
public final class Noises {
    /** One strand of a sound that goes on. */
    record Track(String in, String loop, String out, String otherLoop, String otherOut, float gain, float fadeIn, float fadeOut,
                 boolean rear) {
    }

    /** Something heard now and then while it goes on, so many blocks away: anywhere around, or where its angles say. */
    record Detail(String sound, float low, float high, float gain, float near, float far, float[] yaw, float[] tilt) {
    }

    record Loop(List<Track> tracks, List<Detail> details) {
    }

    /** What the sound engine is to play. */
    private record Piece(CompletableFuture<SoundBuffer> buffer) {
    }

    private static final String FOLDER = "halo/";
    private static final ExecutorService READER = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "halo sounds");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final Map<String, CompletableFuture<Noise>> READ = new ConcurrentHashMap<>();
    private static final Map<String, CompletableFuture<Loop>> LOOPS = new ConcurrentHashMap<>();
    private static final Map<String, Identifier> NAMES = new ConcurrentHashMap<>();
    private static final Map<Identifier, Piece> PIECES = new ConcurrentHashMap<>();
    private static final AtomicInteger COUNT = new AtomicInteger();
    private static volatile Map<String, Noise.Kind> kinds;

    private Noises() {
    }

    /** Before the path of a sound: as it comes over the radio. */
    public static final String RADIO = "radio:";
    /** And as a machine of the Forerunners says it. */
    public static final String MACHINE = "machine:";

    private static Map<String, Noise.Kind> kinds() throws IOException {
        Map<String, Noise.Kind> k = kinds;
        if (k == null) {
            k = Noise.kinds();
            kinds = k;
        }
        return k;
    }

    /** A sound by kit path; it completes with null when there is none. */
    static CompletableFuture<Noise> noise(String path) {
        return READ.computeIfAbsent(path, p -> CompletableFuture.supplyAsync(() -> {
            try {
                return Noise.read(p, kinds());
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: sound {} cannot be read: {}", p, e.toString());
                return null;
            }
        }, READER));
    }

    static CompletableFuture<Loop> loop(String path) {
        return LOOPS.computeIfAbsent(path, p -> CompletableFuture.supplyAsync(() -> {
            try {
                byte[] file = HaloFiles.read("sounds/" + p + ".loop.json");
                return file == null ? null : parse(JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: sound {} cannot be read: {}", p, e.toString());
                return null;
            }
        }, READER));
    }

    private static Loop parse(JsonObject o) {
        List<Track> tracks = new ArrayList<>();
        List<Detail> details = new ArrayList<>();
        if (o.has("tracks")) {
            for (JsonElement e : o.getAsJsonArray("tracks")) {
                JsonObject t = e.getAsJsonObject();
                tracks.add(new Track(text(t, "in"), text(t, "loop"), text(t, "out"), text(t, "alt_loop"), text(t, "alt_out"), number(t, "gain"), number(t, "fade_in"),
                        number(t, "fade_out"), t.has("rear")));
            }
        }
        if (o.has("details")) {
            for (JsonElement e : o.getAsJsonArray("details")) {
                JsonObject d = e.getAsJsonObject();
                float low = d.has("every") ? d.getAsJsonArray("every").get(0).getAsFloat() : 1.0f;
                float high = d.has("every") ? d.getAsJsonArray("every").get(1).getAsFloat() : 1.0f;
                details.add(new Detail(text(d, "sound"), low, high, number(d, "gain"), two(d, "away")[0], two(d, "away")[1], two(d, "yaw"), two(d, "tilt")));
            }
        }
        return new Loop(tracks, details);
    }

    private static float[] two(JsonObject o, String name) {
        return o.has(name) ? new float[] {o.getAsJsonArray(name).get(0).getAsFloat(), o.getAsJsonArray(name).get(1).getAsFloat()} : new float[2];
    }

    private static String text(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsString() : "";
    }

    private static float number(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsFloat() : 0.0f;
    }

    /** Gets a sound ready ahead of time. */
    public static void prepare(String path) {
        noise(path).thenAccept(n -> {
            if (n != null && n.takes().size() <= 8) {
                for (Noise.Take t : n.takes()) {
                    if (t.samples() < 48000 * 3) {
                        take(n, t, false);
                    }
                }
            }
        });
    }

    // ------------------------------------------------------------------ what the sound engine plays

    /** Name under which one take is played; {@code around} for one that comes from a place rather than from the player's own hands. */
    static Identifier take(Noise n, Noise.Take t, boolean around) {
        boolean mono = around && t.channels() > 1;
        return NAMES.computeIfAbsent(n.path + "@" + t.at() + (mono ? "m" : ""), k -> name(n.path,
                () -> buffer(new float[][][] {n.samples(t)}, 0, t.rate(), mono)));
    }

    /** Name of a beginning followed by a middle that goes round and round. */
    static Identifier round(Noise in, Noise loop, boolean around) {
        List<Noise.Take> takes = new ArrayList<>(loop.takes());
        Collections.shuffle(takes);
        Noise.Take first = in == null ? null : in.take(0.0f);
        String key = loop.path + "@" + (first == null ? "" : first.at()) + (around ? "am" : "a");
        return NAMES.computeIfAbsent(key, k -> name(loop.path, () -> {
            List<float[][]> parts = new ArrayList<>();
            if (first != null) {
                parts.add(in.samples(first));
            }
            for (Noise.Take t : takes) {
                parts.add(loop.samples(t));
            }
            return buffer(parts.toArray(float[][][]::new), first == null ? 0 : 1, takes.getFirst().rate(), around);
        }));
    }

    private interface Maker {
        SoundBuffer make() throws IOException;
    }

    private static Identifier name(String path, Maker maker) {
        Identifier id = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, FOLDER + COUNT.incrementAndGet());
        PIECES.put(id, new Piece(CompletableFuture.supplyAsync(() -> {
            try {
                return maker.make();
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: sound {} cannot be played: {}", path, e.toString());
                throw new java.util.concurrent.CompletionException(e);
            }
        }, READER)));
        return id;
    }

    /** @param round the part from which it goes round, or beyond the last for one that ends */
    private static SoundBuffer buffer(float[][][] parts, int round, int rate, boolean mono) {
        int channels = mono ? 1 : java.util.Arrays.stream(parts).mapToInt(p -> p.length).max().orElse(1);
        int samples = 0;
        int from = 0;
        for (int i = 0; i < parts.length; i++) {
            from = i == round ? samples : from;
            samples += parts[i][0].length;
        }
        ByteBuffer out = ByteBuffer.allocateDirect(samples * channels * 2).order(ByteOrder.nativeOrder());
        for (float[][] part : parts) {
            for (int i = 0; i < part[0].length; i++) {
                if (mono) {
                    float sum = 0.0f;
                    for (float[] c : part) {
                        sum += c[i];
                    }
                    put(out, part.length == 1 ? sum : sum * 0.6f);
                } else {
                    for (int c = 0; c < channels; c++) {
                        put(out, part[Math.min(c, part.length - 1)][i]);
                    }
                }
            }
        }
        out.flip();
        SoundBuffer buffer = new SoundBuffer(out, new AudioFormat(rate, 16, channels, true, false));
        if (parts.length > 1 && buffer instanceof Rounds r) {
            r.halo3mc$round(from, samples);
        }
        return buffer;
    }

    private static void put(ByteBuffer out, float v) {
        out.putShort((short) Math.clamp(Math.round(v * 32767.0f), -32768, 32767));
    }

    /** A buffer that starts over somewhere in the middle. */
    public interface Rounds {
        void halo3mc$round(int from, int to);
    }

    /** The buffer the sound engine asks for by file name, or null when it is not one of these. */
    public static CompletableFuture<SoundBuffer> buffer(Identifier file) {
        String path = file.getPath();
        if (!file.getNamespace().equals(Halo3Mod.MOD_ID) || !path.startsWith("sounds/" + FOLDER)) {
            return null;
        }
        Piece piece = PIECES.get(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, path.substring(7, path.length() - 4)));
        return piece == null ? CompletableFuture.failedFuture(new IOException("no such sound")) : piece.buffer;
    }

    private static final Map<Identifier, net.minecraft.client.sounds.AudioStream> TUNES = new ConcurrentHashMap<>();

    /** Name under which a piece of music is played from here on. */
    static Identifier tune(net.minecraft.client.sounds.AudioStream tune) {
        Identifier id = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, FOLDER + "tune" + COUNT.incrementAndGet());
        TUNES.put(id, tune);
        return id;
    }

    /** The music the sound engine asks for by file name, or null when it is not one of these. */
    public static CompletableFuture<net.minecraft.client.sounds.AudioStream> stream(Identifier file) {
        String path = file.getPath();
        if (!file.getNamespace().equals(Halo3Mod.MOD_ID) || !path.startsWith("sounds/" + FOLDER)) {
            return null;
        }
        net.minecraft.client.sounds.AudioStream tune = TUNES.remove(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, path.substring(7, path.length() - 4)));
        return tune == null ? CompletableFuture.failedFuture(new IOException("no such music")) : CompletableFuture.completedFuture(tune);
    }

    /** The sound engine starts over and all its buffers are gone. */
    public static void clear() {
        NAMES.clear();
        PIECES.clear();
        TUNES.clear();
        READ.clear();
        LOOPS.clear();
        kinds = null;
        Score.clear();
        Air.clear();
        Echo.clear();
    }
}
