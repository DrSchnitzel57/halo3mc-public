package dev.halo3mc.client.input;

import org.lwjgl.sdl.SDLGamepad;

/** What the buttons of a controller do, and which one does it as long as nobody has chosen another. */
public enum Act {
    FIRE("Fire, or break blocks", Act.RIGHT_TRIGGER),
    SECOND("Zoom, second gun, or place blocks", Act.LEFT_TRIGGER),
    JUMP("Jump, or brake", SDLGamepad.SDL_GAMEPAD_BUTTON_SOUTH),
    CROUCH("Crouch", SDLGamepad.SDL_GAMEPAD_BUTTON_EAST),
    USE("Get in, pick up, or reload", SDLGamepad.SDL_GAMEPAD_BUTTON_WEST),
    SWAP("Other gun or item", SDLGamepad.SDL_GAMEPAD_BUTTON_NORTH),
    MELEE("Melee, or next item", SDLGamepad.SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER),
    GRENADE("Grenade, or item before", SDLGamepad.SDL_GAMEPAD_BUTTON_LEFT_SHOULDER),
    SPRINT("Sprint, or boost", SDLGamepad.SDL_GAMEPAD_BUTTON_LEFT_STICK),
    SCOPE("Scope", SDLGamepad.SDL_GAMEPAD_BUTTON_RIGHT_STICK),
    HOOK("Grappling hook", SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_UP),
    KIND("Other kind of grenade", SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_RIGHT),
    LIGHT("Flashlight", SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_LEFT),
    MINE("Hold to mine with a gun in hand", SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_DOWN),
    BAG("Inventory", SDLGamepad.SDL_GAMEPAD_BUTTON_BACK),
    PAUSE("Pause", SDLGamepad.SDL_GAMEPAD_BUTTON_START);

    /** The triggers are no buttons to SDL; they come after all of those. */
    public static final int LEFT_TRIGGER = SDLGamepad.SDL_GAMEPAD_BUTTON_COUNT, RIGHT_TRIGGER = LEFT_TRIGGER + 1, BUTTONS = LEFT_TRIGGER + 2;
    /** Belongs to the system. */
    public static final int GUIDE = SDLGamepad.SDL_GAMEPAD_BUTTON_GUIDE;

    public final String title;
    public final int usual;

    Act(String title, int usual) {
        this.title = title;
        this.usual = usual;
    }
}
