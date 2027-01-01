package dev.halo3mc.client.input;

import dev.halo3mc.Halo3Mod;
import java.nio.IntBuffer;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLGamepad;
import org.lwjgl.sdl.SDLInit;
import org.lwjgl.sdl.SDLJoystick;
import org.lwjgl.sdl.SDLStdinc;

/**
 * Every controller that is connected, by cable or not, before the game starts or in the middle of it. The one that was touched last is played with: some
 * keyboards, mice and programs say they are a controller as well, and are never touched.
 */
final class Pads {
    /** {@code -Dhalo3mc.gamepad=1} takes the second one and no other. */
    private static final int ONLY = Integer.getInteger("halo3mc.gamepad", -1);
    /** Nanoseconds between two looks for a new one. */
    private static final long LOOK_AGAIN = 2_000_000_000L;
    private static final float TOUCH = 0.5f * 32767.0f;
    /** What is open, by the number that SDL gave it. */
    private static final Map<Integer, Long> OPEN = new LinkedHashMap<>();
    /** Those nobody knew, whose sticks may rest anywhere. */
    private static final Set<Long> GUESSED = new HashSet<>();
    private static final Set<Integer> TOLD = new HashSet<>();
    private static boolean ready, failed;
    private static long lookedAt = -LOOK_AGAIN;

    private Pads() {
    }

    /** @return the one to play with, given the one until now, or 0 when there is none */
    static long now(long pad) {
        if (!OPEN.isEmpty()) {
            SDLGamepad.SDL_UpdateGamepads();
            OPEN.values().removeIf(p -> {
                if (SDLGamepad.SDL_GamepadConnected(p)) {
                    return false;
                }
                SDLGamepad.SDL_CloseGamepad(p);
                GUESSED.remove(p);
                return true;
            });
        }
        long time = System.nanoTime();
        if (time - lookedAt >= LOOK_AGAIN) {
            lookedAt = time;
            look();
        }
        boolean there = pad != 0L && OPEN.containsValue(pad);
        if (ONLY >= 0) {
            return OPEN.values().stream().skip(ONLY).findFirst().orElse(0L);
        }
        if (there && touched(pad)) {
            return pad;
        }
        for (long p : OPEN.values()) {
            if (p != pad && touched(p)) {
                return p;
            }
        }
        return there ? pad : OPEN.values().stream().filter(p -> !GUESSED.contains(p)).findFirst().orElse(0L);
    }

    private static boolean touched(long pad) {
        for (int i = 0; i < SDLGamepad.SDL_GAMEPAD_BUTTON_COUNT; i++) {
            if (SDLGamepad.SDL_GetGamepadButton(pad, i)) {
                return true;
            }
        }
        for (int i = 0; i < SDLGamepad.SDL_GAMEPAD_AXIS_COUNT && !GUESSED.contains(pad); i++) {
            if (Math.abs(SDLGamepad.SDL_GetGamepadAxis(pad, i)) > TOUCH) {
                return true;
            }
        }
        return false;
    }

    private static void look() {
        ready = ready || SDLInit.SDL_InitSubSystem(SDLInit.SDL_INIT_GAMEPAD);
        IntBuffer all = ready ? SDLJoystick.SDL_GetJoysticks() : null;
        if (all == null) {
            if (!failed) {
                failed = true;
                Halo3Mod.LOGGER.warn("Controllers cannot be looked for: {}", SDLError.SDL_GetError());
            }
            return;
        }
        try {
            Set<Integer> there = new HashSet<>();
            for (int i = all.position(); i < all.limit(); i++) {
                there.add(all.get(i));
                open(all.get(i));
            }
            TOLD.retainAll(there);
        } finally {
            SDLStdinc.SDL_free(all);
        }
    }

    private static void open(int id) {
        if (OPEN.containsKey(id)) {
            return;
        }
        boolean known = SDLGamepad.SDL_IsGamepad(id), guessed = !known && !TOLD.contains(id) && guess(id);
        long pad = known || guessed ? SDLGamepad.SDL_OpenGamepad(id) : 0L;
        if (pad != 0L) {
            OPEN.put(id, pad);
            if (guessed) {
                GUESSED.add(pad);
            }
        }
        if (TOLD.add(id)) {
            String name = SDLJoystick.SDL_GetJoystickNameForID(id);
            Halo3Mod.LOGGER.info("Controller {}: {} ({}:{}), {}", id, name, hex(SDLJoystick.SDL_GetJoystickVendorForID(id)), hex(SDLJoystick.SDL_GetJoystickProductForID(id)),
                    pad == 0L ? known ? "cannot be opened: " + SDLError.SDL_GetError() : "not one to play with" : guessed ? "ready, though its buttons are a guess" : "ready");
            if (pad != 0L && !guessed) {
                Minecraft mc = Minecraft.getInstance();
                SystemToast.add(mc.gui.toastManager(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION, Component.literal("Controller connected"), Component.literal(name == null ? "Ready to play" : name));
            }
        }
    }

    private static String hex(short number) {
        return String.format("%04x", number & 0xffff);
    }

    /** One that SDL has no list of buttons for gets the usual one, and {@link PadRules its page} can set that right. */
    private static boolean guess(int id) {
        int type = SDLJoystick.SDL_GetJoystickTypeForID(id);
        if (type != SDLJoystick.SDL_JOYSTICK_TYPE_UNKNOWN && type != SDLJoystick.SDL_JOYSTICK_TYPE_GAMEPAD) {
            return false; // wheels, guitars and such
        }
        long stick = SDLJoystick.SDL_OpenJoystick(id);
        if (stick == 0L) {
            return false;
        }
        try {
            String list = usual(SDLJoystick.SDL_GetNumJoystickAxes(stick), SDLJoystick.SDL_GetNumJoystickButtons(stick), SDLJoystick.SDL_GetNumJoystickHats(stick));
            return list != null && SDLGamepad.SDL_SetGamepadMapping(id, "0,Controller," + list) && SDLGamepad.SDL_IsGamepad(id);
        } finally {
            SDLJoystick.SDL_CloseJoystick(stick);
        }
    }

    /** @return the buttons of one with so many of everything, in SDL's words; null when it cannot be a controller */
    static String usual(int axes, int buttons, int hats) {
        if (axes < 4 || buttons < 8) {
            return null;
        }
        // Those that go without a cable mostly count as Android does, with two buttons that nobody has; the others as the Xbox's do.
        boolean air = buttons >= 15;
        String list = air ? "a:b0,b:b1,x:b3,y:b4,leftshoulder:b6,rightshoulder:b7,back:b10,start:b11,guide:b12,leftstick:b13,rightstick:b14,"
                : "a:b0,b:b1,x:b2,y:b3,leftshoulder:b4,rightshoulder:b5,back:b6,start:b7," + (buttons >= 10 ? "leftstick:b8,rightstick:b9," : "");
        list += "leftx:a0,lefty:a1,";
        list += axes < 6 ? "rightx:a2,righty:a3," + (air ? "lefttrigger:b8,righttrigger:b9," : "") : air ? "rightx:a2,righty:a3,lefttrigger:a5,righttrigger:a4,"
                : "rightx:a3,righty:a4,lefttrigger:a2,righttrigger:a5,";
        return list + (hats > 0 ? "dpup:h0.1,dpdown:h0.4,dpleft:h0.8,dpright:h0.2," : "");
    }
}
