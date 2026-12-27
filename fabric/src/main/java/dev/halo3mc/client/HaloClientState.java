package dev.halo3mc.client;

/**
 * Small client-only state shared between input, HUD and the renderers: the zoom cycle and
 * transient action triggers. Kept out of the entity/render-state classes so the HUD and the
 * first-person rig read the same numbers the input handler just set.
 */
public final class HaloClientState {
    private HaloClientState() {
    }

    /**
     * Zoom magnification the player asked for: the cycle's target step. {@link #zoomFactor}
     * eases towards this every frame, because Halo never snaps the FOV.
     */
    public static float targetZoomFactor = 1.0f;
    /** Current zoom magnification the camera actually shows (1.0 = unzoomed, 2.0 = BR scope). */
    public static float zoomFactor = 1.0f;
    /**
     * Scope presentation fade, 0 = nothing, 1 = fully scoped. Eased with the FOV so the mask and
     * the viewmodel cross-fade instead of popping.
     */
    public static float scopeAlpha;
    /** Index into the held weapon's {@link dev.halo3mc.HaloZoom#cycle} list. */
    public static int zoomIndex;
    /** Weapon the cycle belongs to; a switch resets the cycle (Halo never keeps a scope on). */
    public static String zoomWeapon;
    /** True while a real scope is active (as opposed to the console sync-zoom). */
    public static boolean scoped;

    /**
     * Where the scope takes over: Halo lowers the gun before the mask is full, so the viewmodel
     * disappears partway through the fade rather than at the very end.
     */
    public static final float SCOPE_CUTOFF = 0.65f;

    /** Seat index the local player took in the vehicle they are riding (-1 = not riding). */
    public static int seatIndex = -1;
    /** Game time until which the mount (enter) clip plays. */
    public static long mountAnimUntil;
    /** Game time until which the dismount (exit) clip plays. */
    public static long dismountAnimUntil;

    public static boolean isZoomed() {
        return zoomFactor > 1.001f;
    }

    /** A real scope (not the console sync-zoom): Halo hides the viewmodel behind the mask. */
    public static boolean isScoped() {
        return scopeAlpha > SCOPE_CUTOFF;
    }

    /**
     * Advance the zoom and scope fades using wall-clock time, so the FOV pull is smooth at frame
     * rate instead of stepping at the 20 Hz tick. Every per-frame reader calls it: the first call
     * in a frame does the work and the rest see an elapsed time of about zero.
     */
    public static void updateZoomEase() {
        long now = System.nanoTime();
        float dt = lastZoomNanos == 0L ? 0.0f : (now - lastZoomNanos) / 1.0e9f;
        lastZoomNanos = now;
        if (dt <= 0.0f) {
            return;
        }
        if (dt > 0.1f) {
            dt = 0.1f; // a stalled frame must not teleport the FOV
        }
        zoomFactor = dev.halo3mc.HaloZoom.ease(zoomFactor, targetZoomFactor, dt);
        scopeAlpha = dev.halo3mc.HaloZoom.ease(scopeAlpha, scoped ? 1.0f : 0.0f, dt);
    }

    private static long lastZoomNanos;

    /** Request a magnification; the fade in {@link #updateZoomEase()} carries the camera to it. */
    public static void requestZoom(float factor, boolean scope) {
        targetZoomFactor = factor;
        scoped = scope;
    }

    /** Snap the whole zoom state (weapon switch, leaving the world): no fade. */
    public static void resetZoom() {
        targetZoomFactor = 1.0f;
        zoomFactor = 1.0f;
        scopeAlpha = 0.0f;
        zoomIndex = 0;
        zoomWeapon = null;
        scoped = false;
        lastZoomNanos = 0L;
    }

    public static void reset() {
        resetZoom();
        seatIndex = -1;
        mountAnimUntil = 0L;
        dismountAnimUntil = 0L;
    }
}
