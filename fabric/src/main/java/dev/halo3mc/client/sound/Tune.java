package dev.halo3mc.client.sound;

import dev.halo3mc.Halo3Mod;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/**
 * One strand of a piece of Halo's music as it plays: its beginning, then its middle for as long as it is wanted, every
 * time round another take of it, and heavier ones when the fight is. It is unpacked just ahead of being heard.
 */
final class Tune implements AudioStream {
    private static final int RATE = 48000;
    private final CompletableFuture<Noise> in;
    private final CompletableFuture<Noise> loop;
    private final CompletableFuture<Noise> other;
    private final float gain;
    /** Whether the heavier takes are wanted. */
    volatile boolean heavy;
    /** Whether it is to end when the take it is in does. */
    volatile boolean last;
    private Noise.Flow flow;
    private boolean begun;
    private boolean over;
    private float[][] rest;
    private int read;
    private int have;
    /** Whoever asks copies what is in it at once, so there need be only one. */
    private ByteBuffer room;

    /** @param gain what every sample is multiplied by */
    Tune(CompletableFuture<Noise> in, CompletableFuture<Noise> loop, CompletableFuture<Noise> other, float gain) {
        this.in = in;
        this.loop = loop;
        this.other = other;
        this.gain = gain;
    }

    @Override
    public AudioFormat getFormat() {
        return new AudioFormat(RATE, 16, 2, true, false);
    }

    private Noise.Flow following() throws IOException {
        Noise from = null;
        if (!begun) {
            begun = true;
            from = in.join();
        }
        if (from == null) {
            if (last) {
                return null;
            }
            from = heavy && other.join() != null ? other.join() : loop.join();
        }
        Noise.Take take = from == null ? null : from.take(0.0f);
        return take == null ? null : from.new Flow(take);
    }

    /** Finds the next samples. @return how many, 0 at the end */
    private int some() {
        for (int guard = 0; guard < 4 && !over; guard++) {
            if (flow != null) {
                int found = flow.next();
                if (found > 0) {
                    rest = flow.out;
                    return found;
                }
            }
            try {
                flow = following();
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: music cannot go on: {}", e.toString());
                flow = null;
            }
            over = flow == null;
        }
        return 0;
    }

    @Override
    public ByteBuffer read(int size) {
        if (room == null || room.capacity() < size / 4 * 4) {
            room = ByteBuffer.allocateDirect(size / 4 * 4).order(ByteOrder.nativeOrder());
        }
        ByteBuffer out = room.clear().limit(size / 4 * 4);
        while (out.remaining() >= 4) {
            if (read >= have) {
                have = some();
                read = 0;
                if (have == 0) {
                    break;
                }
            }
            float[] left = rest[0];
            float[] right = rest[rest.length - 1];
            int count = Math.min(out.remaining() / 4, have - read);
            for (int i = 0; i < count; i++, read++) {
                out.putShort(sample(left[read] * gain)).putShort(sample(right[read] * gain));
            }
        }
        out.flip();
        return out;
    }

    static short sample(float x) {
        return (short) Math.round(bent(x) * 32767.0f);
    }

    /** What is loud enough to clip bends instead. */
    static float bent(float x) {
        float past = Math.abs(x) - 0.8f;
        return past <= 0.0f ? x : Math.copySign(0.8f + 0.2f * past / (past + 0.2f), x);
    }

    @Override
    public void close() {
        over = true;
        flow = null;
        rest = null;
    }
}
