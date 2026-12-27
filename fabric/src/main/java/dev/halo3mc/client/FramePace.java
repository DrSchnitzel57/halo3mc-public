package dev.halo3mc.client;

import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;

/**
 * Who sets the pace of the pictures. A limit next to the pace of the screen itself never fits it quite: the two drift
 * apart, and every couple of seconds a picture is left out. Where the screen sets the pace, nothing else does.
 */
public final class FramePace {
    /** Minecraft's number for no limit. */
    public static final int NONE = 260;
    /** A limit from this much of the screen's pace on is the screen's pace: 60 on one of 59.94 or 60. What the player set is never gone beyond. */
    private static final float NEAR = 0.995f;

    private static float screen;
    private static long asked;
    private static double owed;

    private FramePace() {
    }

    /**
     * @param given  what Minecraft would limit to
     * @param wished what the player set
     * @param title  whether there is no world yet: Minecraft holds that at 60, but there is a whole scene behind our menu
     * @param synced whether pictures wait for the screen
     * @param screen pictures a second of the screen, 0 when nobody knows
     */
    public static int limit(int given, int wished, boolean title, boolean synced, float screen) {
        int limit = title ? Math.min(wished, Math.max(60, Math.round(screen))) : given;
        return synced && screen > 0.0f && limit >= screen * NEAR ? NONE : limit;
    }

    public static int limit(int given, int wished, boolean title) {
        return limit(given, wished, title, Minecraft.getInstance().options.enableVsync().get(), screen());
    }

    /** Pictures a second of the screen the game is on, 0 when it does not say. */
    public static float screen() {
        long now = System.nanoTime();
        // It changes when the window moves to another screen, or the player picks another way to show it.
        if (asked == 0L || now - asked > 5_000_000_000L) {
            asked = now;
            Window window = Minecraft.getInstance().getWindow();
            VideoMode mode = window == null ? null : window.getActiveVideoMode();
            screen = mode == null ? 0.0f : mode.getRefreshRate();
        }
        return screen;
    }

    /**
     * The time from one picture to the next as whoever watches the screen sees it. The game begins its pictures a little
     * early or late; the screen shows them evenly, and a flight has to be drawn for when it is shown.
     */
    public static float even(float seconds) {
        return Minecraft.getInstance().options.enableVsync().get() ? even(seconds, screen()) : seconds;
    }

    static float even(float seconds, float screen) {
        if (screen <= 0.0f || seconds <= 0.0f || seconds > 0.09f) {
            owed = 0.0;
            return seconds;
        }
        double steps = Math.max(1.0, Math.rint(seconds * screen));
        // What it is off by is made good unseen, so that the flight keeps to the clock.
        owed += seconds - steps / screen;
        if (Math.abs(owed) > 1.5 / screen) {
            steps = Math.max(0.0, steps + Math.signum(owed));
            owed -= Math.signum(owed) / screen;
        }
        double more = owed * 0.02;
        owed -= more;
        return (float) (steps / screen + more);
    }
}
