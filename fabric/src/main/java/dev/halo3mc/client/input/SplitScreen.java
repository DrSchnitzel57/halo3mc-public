package dev.halo3mc.client.input;

import java.util.Locale;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_Rect;
import org.lwjgl.system.MemoryStack;

/**
 * Multi-process CouchCraft split-screen window tiling coordinator (SDL3).
 *
 * <p>Activated by {@code -Dhalo3mc.split=top|bottom|left|right}. Automatically disables
 * {@code pauseOnLostFocus} so both Minecraft clients render at full speed simultaneously, and
 * positions each SDL window cleanly onto its half of the primary display.</p>
 */
public final class SplitScreen {
    private static final String MODE = System.getProperty("halo3mc.split", "").trim().toLowerCase(Locale.ROOT);

    private SplitScreen() {
    }

    public static boolean active() {
        return !MODE.isEmpty();
    }

    public static void init() {
        if (!active()) {
            return;
        }
        ClientLifecycleEvents.CLIENT_STARTED.register(SplitScreen::applyLayout);
    }

    private static void applyLayout(Minecraft mc) {
        mc.options.pauseOnLostFocus = false;
        long handle = mc.getWindow().handle();
        int display = SDLVideo.SDL_GetPrimaryDisplay();
        if (handle == 0L || display == 0) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            SDL_Rect bounds = SDL_Rect.malloc(stack);
            if (!SDLVideo.SDL_GetDisplayUsableBounds(display, bounds)) {
                return;
            }
            int x = bounds.x(), y = bounds.y(), w = bounds.w(), h = bounds.h();
            String tag = "Halo 3 MC";
            switch (MODE) {
                case "top", "p1" -> {
                    h = h / 2;
                    tag = "Halo 3 MC — Player 1 (Master Chief)";
                }
                case "bottom", "p2" -> {
                    y = y + h / 2;
                    h = h - h / 2;
                    tag = "Halo 3 MC — Player 2 (Arbiter)";
                }
                case "left" -> {
                    w = w / 2;
                    tag = "Halo 3 MC — Player 1 (Master Chief)";
                }
                case "right" -> {
                    x = x + w / 2;
                    w = w - w / 2;
                    tag = "Halo 3 MC — Player 2 (Arbiter)";
                }
                default -> {
                    return;
                }
            }
            SDLVideo.SDL_SetWindowTitle(handle, tag);
            SDLVideo.SDL_SetWindowPosition(handle, x, y);
            SDLVideo.SDL_SetWindowSize(handle, Math.max(640, w), Math.max(360, h));
        }
    }
}
