package dev.halo3mc.client.sound;

import dev.halo3mc.Halo3Mod;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/**
 * All the strands of a sound that goes on, as one: each goes from take to take at random for as long as it is wanted,
 * at its own height and loudness, and they are unpacked and added up just ahead of being heard.
 */
final class Blend implements AudioStream {
    private static final int RATE = 48000;

    /** One strand; {@code gain} is what every sample of it is multiplied by. */
    static final class Strand {
        private final CompletableFuture<Noise> of;
        private final float gain;
        private Noise.Flow flow;
        private float louder = 1.0f;
        private float[][] some = new float[2][0];
        private int have;
        private double at;
        private double step = -1.0;
        private float[] before = new float[2];
        private boolean over;

        Strand(CompletableFuture<Noise> of, float gain) {
            this.of = of;
            this.gain = gain;
        }

        private boolean more() {
            Noise n = of.join();
            if (n == null) {
                return false;
            }
            for (int guard = 0; guard < 4; guard++) {
                if (flow != null) {
                    have = flow.next();
                    if (have > 0) {
                        some = flow.out;
                        return true;
                    }
                }
                Noise.Take take = n.take(0.0f);
                if (take == null) {
                    return false;
                }
                if (step < 0.0) {
                    step = Math.pow(2.0, (n.someBend() + n.bent(1.0f)) / 1200.0) * take.rate() / RATE;
                }
                louder = (float) Math.pow(10.0, n.loud(take, 1.0f) / 20.0);
                try {
                    flow = n.new Flow(take);
                } catch (IOException e) {
                    Halo3Mod.LOGGER.warn("Halo 3: {} cannot go on: {}", n.path, e.toString());
                    return false;
                }
            }
            return false;
        }

        /** Adds this many samples to what is there. */
        void add(float[] left, float[] right, int count) {
            for (int i = 0; i < count && !over; i++) {
                while (at >= have) {
                    int had = have;
                    if (had > 0) {
                        before[0] = some[0][had - 1];
                        before[1] = some[some.length - 1][had - 1];
                    }
                    at -= had;
                    if (!more()) {
                        over = true;
                        return;
                    }
                }
                int n = (int) at;
                float t = (float) (at - n);
                float[] l = some[0];
                float[] r = some[some.length - 1];
                float l0 = n == 0 ? before[0] : l[n - 1];
                float r0 = n == 0 ? before[1] : r[n - 1];
                left[i] += (l0 + (l[n] - l0) * t) * gain * louder;
                right[i] += (r0 + (r[n] - r0) * t) * gain * louder;
                at += step;
            }
        }
    }

    private final List<Strand> strands;
    private boolean over;
    private float[] left = new float[0];
    private float[] right = new float[0];
    /** Whoever asks copies what is in it at once, so there need be only one. */
    private ByteBuffer out;

    Blend(List<Strand> strands) {
        this.strands = strands;
    }

    @Override
    public AudioFormat getFormat() {
        return new AudioFormat(RATE, 16, 2, true, false);
    }

    @Override
    public ByteBuffer read(int size) {
        int count = size / 4;
        if (out == null || out.capacity() < count * 4) {
            out = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder());
            left = new float[count];
            right = new float[count];
        }
        out.clear();
        if (over || strands.stream().allMatch(s -> s.over)) {
            out.flip();
            return out;
        }
        java.util.Arrays.fill(left, 0, count, 0.0f);
        java.util.Arrays.fill(right, 0, count, 0.0f);
        for (Strand s : strands) {
            s.add(left, right, count);
        }
        for (int i = 0; i < count; i++) {
            out.putShort(Tune.sample(left[i])).putShort(Tune.sample(right[i]));
        }
        out.flip();
        return out;
    }

    @Override
    public void close() {
        over = true;
    }
}
