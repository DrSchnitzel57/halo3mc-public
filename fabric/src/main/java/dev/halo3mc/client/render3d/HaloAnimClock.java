package dev.halo3mc.client.render3d;

import dev.halo3mc.client.Pictures;
import net.minecraft.client.Minecraft;

/**
 * The clock Halo's animations run on, bodies and first person alike: seconds of play as this game's own pictures count them.
 *
 * <p>It stands still while the game is paused, and it is the same for every pass of one picture (the outline and the shadow draw
 * somebody again), so that moving on to it twice changes nothing. It is not the world's own count of ticks: the server corrects
 * that every second, a tick forwards or back, and every body and every gun would twitch along with it.</p>
 */
public final class HaloAnimClock {

    private HaloAnimClock() {}

    /** @return the time of the picture that is being drawn, or {@link Double#NEGATIVE_INFINITY} without a world, which nothing will ever move on to */
    public static double frameSeconds(Minecraft mc) {
        return mc == null || mc.level == null ? Double.NEGATIVE_INFINITY : Pictures.clock();
    }
}
