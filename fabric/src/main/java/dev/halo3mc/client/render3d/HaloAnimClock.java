package dev.halo3mc.client.render3d;

import net.minecraft.client.Minecraft;

/**
 * The clock Halo animation runs on: absolute <em>game</em> time, never wall-clock time.
 *
 * <p>A renderer used to advance its animation graph with a {@code System.currentTimeMillis()}
 * delta inside {@code render}. That is wrong in four ways the plan calls out, and each one is
 * visible in game rather than only in a test:</p>
 * <ul>
 *   <li><b>Multiple render passes.</b> An entity is rendered more than once per frame (the
 *       outline/glow pass draws it again, and a first-person viewmodel can be submitted from more
 *       than one pass). A wall-clock delta advances the graph on every pass, so a glowing unit
 *       animates at double speed.</li>
 *   <li><b>Pause.</b> The client keeps rendering the world behind the pause screen. Wall-clock
 *       time kept playing the clip while the world stood still.</li>
 *   <li><b>Cull.</b> A unit that was off screen for three seconds got no delta at all during
 *       that time and then a single clamped one, so it fell permanently behind the world it was
 *       standing in.</li>
 *   <li><b>Server timing.</b> The first-person recoil, muzzle flash and reload windows are read
 *       off game ticks. Two clocks means the kick can land a frame before or after the shot.</li>
 * </ul>
 *
 * <p>Game time fixes all four: it stops when the world stops, it is the same value for every pass
 * of one frame (so advancing to it is idempotent), it jumps the whole cull gap in one step, and it
 * is the same timeline the shot was accepted on.</p>
 */
public final class HaloAnimClock {

    private HaloAnimClock() {}

    /**
     * Absolute game time in seconds for the frame being rendered, including its partial tick and
     * honouring the pause screen ({@code DeltaTracker.getGameTimeDeltaPartialTick} returns the
     * frozen partial once the game is paused).
     *
     * @return the frame's time, or {@link Double#NEGATIVE_INFINITY} when there is no level, which
     *         no animation player will ever advance to
     */
    public static double frameSeconds(Minecraft mc) {
        if (mc == null || mc.level == null) {
            return Double.NEGATIVE_INFINITY;
        }
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(mc.isPaused());
        return (mc.level.getGameTime() + partial) / 20.0;
    }
}
