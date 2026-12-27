package dev.halo3mc.support;

import net.minecraft.util.RandomSource;

/**
 * Test-only random source whose {@code nextInt(bound)} answers a FIXED value, so a weighted
 * roll table can be swept exhaustively (every band, not by luck). Everything else delegates
 * to a seeded inner source.
 */
public final class FixedRollRandom implements RandomSource {
    private final int fixed;
    private final RandomSource inner;

    public FixedRollRandom(int fixed) {
        this.fixed = fixed;
        this.inner = RandomSource.create(20261211L);
    }

    @Override
    public int nextInt(int bound) {
        return bound == 100 ? Math.floorMod(fixed, bound) : inner.nextInt(bound);
    }

    @Override
    public RandomSource fork() {
        return new FixedRollRandom(fixed);
    }

    @Override
    public net.minecraft.world.level.levelgen.PositionalRandomFactory forkPositional() {
        return inner.forkPositional();
    }

    @Override
    public void setSeed(long seed) {
        inner.setSeed(seed);
    }

    @Override
    public int nextInt() {
        return inner.nextInt();
    }

    @Override
    public long nextLong() {
        return inner.nextLong();
    }

    @Override
    public boolean nextBoolean() {
        return inner.nextBoolean();
    }

    @Override
    public float nextFloat() {
        return inner.nextFloat();
    }

    @Override
    public double nextDouble() {
        return inner.nextDouble();
    }

    @Override
    public double nextGaussian() {
        return inner.nextGaussian();
    }
}
