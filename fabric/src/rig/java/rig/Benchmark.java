package rig;

import java.util.Arrays;
import java.util.Locale;

/** Measure intervals between completed renders, independently of the 20 Hz client tick. */
final class Benchmark {
    private final long duration;
    private long start, previous;
    private long[] samples = new long[4096];
    private int count;

    Benchmark(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) {
            throw new IllegalArgumentException("bench needs a positive duration in seconds");
        }
        duration = (long) (seconds * 1e9);
    }

    boolean finished(long now) {
        if (count == 0 && previous == 0) {
            start = previous = now;
            return false;
        }
        if (count == samples.length) {
            samples = Arrays.copyOf(samples, count * 2);
        }
        samples[count++] = now - previous;
        previous = now;
        if (now - start < duration) {
            return false;
        }
        Arrays.sort(samples, 0, count);
        System.out.println(String.format(Locale.ROOT,
                "[rig] bench %d frames in %.3f s, %.2f FPS, ms p50 %.2f p95 %.2f p99 %.2f worst %.2f",
                count, (now - start) / 1e9, count * 1e9 / (now - start),
                percentile(0.50), percentile(0.95), percentile(0.99), percentile(1.0)));
        return true;
    }

    private double percentile(double fraction) {
        return samples[(int) Math.ceil(count * fraction) - 1] / 1e6;
    }
}
