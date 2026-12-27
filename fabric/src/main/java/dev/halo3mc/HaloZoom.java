package dev.halo3mc;

/**
 * Halo 3 zoom/scoping math, free of Minecraft classes so it is unit-testable.
 *
 * <p>Halo stores two numbers per weapon: {@code zoom_levels} (how many scope steps the weapon
 * has) and {@code zoom_range} (the magnification of each step). The Assault Rifle has none and
 * uses the console "sync zoom" — a subtle focus pull; the Battle Rifle has one 2x step; the
 * Sniper Rifle and Beam Rifle have two (4x/9x and 3.5x/9.5x). Pressing zoom walks the cycle
 * {@code 1x -> step1 -> [step2] -> 1x}, exactly like the MCC PC binding.</p>
 */
public final class HaloZoom {
    /** Halo's console sync-zoom for unscooped weapons (subtle focus, never a real scope). */
    public static final float SMART_ZOOM = 1.6f;
    /** Never narrower than this: below it the render pipeline and mouse aiming break down. */
    public static final float MIN_FOV = 6.0f;
    /**
     * How long Halo's scope pull takes to reach the requested magnification. Halo does not snap
     * the FOV: the zoom eases in over roughly a tenth of a second, which is short enough to feel
     * instant and long enough that a 9x sniper does not strobe.
     */
    public static final float EASE_SECONDS = 0.11f;

    private HaloZoom() {
    }

    /**
     * One frame of Halo's zoom ease: an exponential approach with a fixed time constant, so it is
     * strictly monotonic (it can never overshoot the target, which would make the FOV bounce) and
     * lands within {@link #EASE_SECONDS} of a full step. Snaps to the target once it is close so
     * the state settles instead of asymptotically creeping.
     *
     * @param dt seconds elapsed since the previous call, clamped by the caller
     */
    public static float ease(float current, float target, float dt) {
        if (dt <= 0.0f) {
            return current;
        }
        float gap = target - current;
        if (Math.abs(gap) <= 1.0e-4f) {
            return target;
        }
        float k = 1.0f - (float) Math.exp(-3.0f * dt / EASE_SECONDS);
        float next = current + gap * k;
        return Math.abs(target - next) <= 1.0e-3f ? target : next;
    }

    /**
     * The zoom-factor cycle for a weapon, always starting at 1x.
     *
     * @param zoomLevels Halo {@code zoom_levels}
     * @param zoomMin    Halo {@code zoom_range[0]} (0 when the tag stored nothing)
     * @param zoomMax    Halo {@code zoom_range[1]}
     */
    public static float[] cycle(int zoomLevels, float zoomMin, float zoomMax) {
        if (zoomLevels <= 0) {
            return new float[]{1.0f, SMART_ZOOM};
        }
        float first = zoomMin > 1.0f ? zoomMin : (zoomLevels >= 2 ? 4.0f : 2.0f);
        float second = zoomMax > first ? zoomMax : (zoomLevels >= 2 ? 9.0f : first);
        if (zoomLevels == 1) {
            return new float[]{1.0f, first};
        }
        return new float[]{1.0f, first, second};
    }

    /** Index of the next step in the cycle (wraps back to unzoomed 1x). */
    public static int nextIndex(float[] cycle, int index) {
        if (cycle == null || cycle.length == 0) {
            return 0;
        }
        return ((index % cycle.length) + cycle.length + 1) % cycle.length;
    }

    /** The factor at one cycle index (1.0 when the index is out of range). */
    public static float factorAt(float[] cycle, int index) {
        if (cycle == null || index < 0 || index >= cycle.length) {
            return 1.0f;
        }
        return Math.max(1.0f, cycle[index]);
    }

    /**
     * Field of view for a zoom factor. Halo scopes divide the view by the magnification, so a
     * 4x sniper is a quarter of the angle, floored at {@link #MIN_FOV} so the projection never
     * degenerates.
     */
    public static float fovFor(float baseFov, float factor) {
        if (factor <= 1.0f) {
            return baseFov;
        }
        return Math.max(MIN_FOV, baseFov / factor);
    }

    /**
     * Mouse-turn multiplier while scoped: divided by the same magnification so the aim
     * sensitivity in degrees-per-pixel stays constant on screen (Halo's scoped look).
     */
    public static float sensitivityScale(float factor) {
        if (factor <= 1.0f) {
            return 1.0f;
        }
        return 1.0f / factor;
    }
}
