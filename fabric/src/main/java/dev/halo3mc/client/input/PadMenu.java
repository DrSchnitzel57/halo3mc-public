package dev.halo3mc.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.mixin.PointerAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.lwjgl.sdl.SDLGamepad;
import org.lwjgl.sdl.SDLMouse;

/**
 * A controller on any screen, Minecraft's as well as ours: the left stick moves the pointer, the D-pad goes from one thing to
 * the next, A takes and B goes back. In a chest or a bag, X takes half and Y sends a stack across. All of it reaches the screen
 * as mouse and keys, so there is nothing a screen has to know about.
 */
final class PadMenu {
    /** Nanoseconds until a direction that is held goes on by itself, and from then on. */
    private static final long FIRST = 380_000_000L, THEN = 95_000_000L;
    private static final int[][] WAYS = {{SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_UP, InputConstants.KEY_UP}, {SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_DOWN, InputConstants.KEY_DOWN},
            {SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_LEFT, InputConstants.KEY_LEFT}, {SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_RIGHT, InputConstants.KEY_RIGHT}};

    private static Screen on;
    /** Whether A clicks where the pointer is, or takes what the D-pad went to. */
    private static boolean points;
    private static double x, y;
    /** The mouse button that is held, or -1. */
    private static int held = -1;
    private static int heldBy;
    private static long again;
    private static double turned;
    private static long before;

    private PadMenu() {
    }

    static void frame(Minecraft mc, float[] stick, float[] wheel) {
        long now = System.nanoTime();
        // The game's own time stands still in some menus.
        float dt = Math.clamp((now - before) / 1.0e9f, 0.0f, 0.1f);
        before = now;
        if (mc.gui.screen() != on) {
            on = mc.gui.screen();
            points = on instanceof AbstractContainerScreen;
            // A button that was held when it opened is not meant for it.
            again = Long.MAX_VALUE;
        }
        point(mc, stick, dt);
        for (int[] way : WAYS) {
            if (Gamepad.pressed(way[0])) {
                points = false;
                again = now + FIRST;
                key(mc, way[1], 0, false);
            } else if (Gamepad.down(way[0]) && now >= again) {
                again = now + THEN;
                key(mc, way[1], 0, true);
            }
        }
        if (held >= 0 && !Gamepad.down(heldBy)) {
            letGo(mc);
        }
        if (Gamepad.pressed(SDLGamepad.SDL_GAMEPAD_BUTTON_SOUTH)) {
            if (points) {
                click(mc, SDLGamepad.SDL_GAMEPAD_BUTTON_SOUTH, InputConstants.MOUSE_BUTTON_LEFT, 0);
            } else {
                key(mc, InputConstants.KEY_RETURN, 0, false);
            }
        } else if (Gamepad.pressed(SDLGamepad.SDL_GAMEPAD_BUTTON_EAST) || Gamepad.pressed(SDLGamepad.SDL_GAMEPAD_BUTTON_START)) {
            key(mc, InputConstants.KEY_ESCAPE, 0, false);
        } else if (points && Gamepad.pressed(SDLGamepad.SDL_GAMEPAD_BUTTON_WEST)) {
            click(mc, SDLGamepad.SDL_GAMEPAD_BUTTON_WEST, InputConstants.MOUSE_BUTTON_RIGHT, 0);
        } else if (points && Gamepad.pressed(SDLGamepad.SDL_GAMEPAD_BUTTON_NORTH)) {
            click(mc, SDLGamepad.SDL_GAMEPAD_BUTTON_NORTH, InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_SHIFT);
        } else if (Gamepad.pressed(SDLGamepad.SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER)) {
            key(mc, InputConstants.KEY_TAB, 0, false);
        } else if (Gamepad.pressed(SDLGamepad.SDL_GAMEPAD_BUTTON_LEFT_SHOULDER)) {
            key(mc, InputConstants.KEY_TAB, InputConstants.MOD_SHIFT, false);
        }
        turned = wheel[1] == 0.0f ? 0.0 : turned - wheel[1] * dt * 14.0;
        int whole = (int) turned;
        if (whole != 0) {
            turned -= whole;
            mc.mouseHandler.onScroll(mc.getWindow().handle(), 0.0, whole);
        }
    }

    /** The screen is gone. */
    static void left() {
        if (on != null) {
            letGo(Minecraft.getInstance());
            on = null;
        }
    }

    private static void point(Minecraft mc, float[] stick, float dt) {
        if (stick[0] == 0.0f && stick[1] == 0.0f) {
            return;
        }
        points = true;
        var window = mc.getWindow();
        var mouse = mc.mouseHandler;
        // The mouse may have been moved since; it only knows whole places, though.
        PointerAccessor at = (PointerAccessor) mouse;
        if (Math.abs(at.halo3mc$x() - x) > 1.5 || Math.abs(at.halo3mc$y() - y) > 1.5) {
            x = at.halo3mc$x();
            y = at.halo3mc$y();
        }
        double pace = window.getScreenHeight() * 1.1 * dt, far = Math.hypot(stick[0], stick[1]);
        double toX = Math.clamp(x + stick[0] * far * pace, 0.0, window.getScreenWidth() - 1.0);
        double toY = Math.clamp(y + stick[1] * far * pace, 0.0, window.getScreenHeight() - 1.0);
        if (window.isFocused()) {
            SDLMouse.SDL_WarpMouseInWindow(window.handle(), (float) toX, (float) toY);
        }
        mouse.onMove(window.handle(), toX, toY, toX - x, toY - y);
        x = toX;
        y = toY;
    }

    private static void click(Minecraft mc, int by, int button, int with) {
        letGo(mc);
        held = button;
        heldBy = by;
        boolean was = Gamepad.inUse();
        mc.mouseHandler.onButton(mc.getWindow().handle(), new MouseButtonInfo(button, with), InputConstants.PRESS);
        Gamepad.keep(was);
    }

    private static void letGo(Minecraft mc) {
        if (held >= 0) {
            int button = held;
            held = -1;
            mc.mouseHandler.onButton(mc.getWindow().handle(), new MouseButtonInfo(button, 0), InputConstants.RELEASE);
        }
    }

    private static void key(Minecraft mc, int key, int with, boolean again) {
        boolean was = Gamepad.inUse();
        KeyEvent event = new KeyEvent(key, 0, with, again);
        mc.keyboardHandler.keyPress(mc.getWindow().handle(), InputConstants.PRESS, event);
        mc.keyboardHandler.keyPress(mc.getWindow().handle(), InputConstants.RELEASE, event);
        Gamepad.keep(was);
    }
}
