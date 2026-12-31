package dev.halo3mc.client;

import net.minecraft.client.Minecraft;

/** The time between one picture and the next, the same for everything that moves with the picture. */
public final class Pictures {
    /** When set, every picture counts for this many seconds, for looking at things closely. */
    public static float fixed = Float.NaN;
    private static long last;
    private static float seconds;
    private static long number;
    private static double clock;

    private Pictures() {
    }

    /** A new picture begins. */
    public static void next() {
        long now = System.nanoTime();
        number++;
        FrameLog.next();
        Minecraft mc = Minecraft.getInstance();
        // A world told to run slower takes everything along.
        float pace = mc.level == null ? 1.0f : Math.min(1.0f, mc.level.tickRateManager().tickrate() / 20.0f);
        seconds = mc.isPaused() ? 0.0f : !Float.isNaN(fixed) ? fixed : Math.clamp((now - last) / 1.0e9f, 0.0f, 0.1f) * pace;
        last = now;
        clock += seconds;
        dev.halo3mc.client.couch.Seats.beat(seconds);
        dev.halo3mc.client.input.Gamepad.frame(mc, seconds);
    }

    /** Seconds of play since the game started; stands still with the game. */
    public static double clock() {
        return clock;
    }

    /** Counts them. */
    public static long number() {
        return number;
    }

    /** Seconds since the picture before; none while the game stands still. */
    public static float seconds() {
        return seconds;
    }
}
