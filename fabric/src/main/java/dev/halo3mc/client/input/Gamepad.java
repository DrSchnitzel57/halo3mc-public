package dev.halo3mc.client.input;

import dev.halo3mc.client.Halo3Client;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.HaloVehicleCameraController;
import dev.halo3mc.client.arms.Aim;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.client.story.CutsceneScreen;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mixin.KeyClicksAccessor;
import java.nio.IntBuffer;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec2;
import org.lwjgl.sdl.SDLGamepad;
import org.lwjgl.sdl.SDLInit;
import org.lwjgl.sdl.SDLStdinc;

/**
 * Playing with a controller. It is read once a picture, and works the player's own keys: whatever a key does, on foot, in a
 * vehicle or in Minecraft's own work, its button does too. {@link PadMenu} has what it does while a screen is open.
 *
 * <p>{@code -Dhalo3mc.gamepad=1} takes the second one that is connected, and so on.</p>
 */
public final class Gamepad {
    private static final float INNER_DEADZONE = 0.14f;
    private static final float OUTER_DEADZONE = 0.95f;
    private static final float RESPONSE_CURVE = 2.1f;
    private static final float LOOK_SPEED_X = 210.0f;
    private static final float LOOK_SPEED_Y = 145.0f;
    private static final float TRIGGER = 0.35f;
    /** Nanoseconds between two looks for a new controller. */
    private static final long LOOK_AGAIN = 2_000_000_000L;

    private static final int PINNED = Integer.getInteger("halo3mc.gamepad", 0);
    private static final PadSettings MINE = PadSettings.MINE;
    private static boolean ready;
    private static long pad;
    private static long lookedAt = -LOOK_AGAIN;
    private static boolean[] now = new boolean[Act.BUTTONS], before = new boolean[Act.BUTTONS];
    /** What is held already as he takes it up again is not meant for the game. */
    private static boolean stale;
    /** The keys it holds down just now; those the keyboard holds are not its to let go. */
    private static Map<Act, KeyMapping> held = new EnumMap<>(Act.class);
    /** Where the left stick points, as Minecraft has it: left, then forward. Null while it rests. */
    private static Vec2 move;
    private static boolean running;
    private static boolean last;

    private Gamepad() {
    }

    public static void init() {
        MINE.load();
    }

    // ------------------------------------------------------------------ what others ask

    /** Whether the player had it in his hands last, rather than the mouse or the keyboard. */
    public static boolean inUse() {
        return last && pad != 0L;
    }

    public static boolean connected() {
        return pad != 0L;
    }

    /** The player touched the mouse or a key. */
    public static void putDown() {
        last = false;
    }

    /** What it does in a menu comes back as mouse and keys, which is not the player's doing. */
    static void keep(boolean inUse) {
        last = inUse;
    }

    /** Which way and how far he wants to go; null when his keys say that. */
    public static Vec2 move() {
        return move;
    }

    /** True while a button is held that skips a cutscene. */
    public static boolean cutsceneSkipHeld() {
        return pad != 0L && (now[SDLGamepad.SDL_GAMEPAD_BUTTON_SOUTH] || now[SDLGamepad.SDL_GAMEPAD_BUTTON_EAST] || now[SDLGamepad.SDL_GAMEPAD_BUTTON_START]);
    }

    /** Lets it tremble, from 0 to 1: the slow heavy side and the quick light one. */
    public static void rumble(float heavy, float light, float seconds) {
        if (inUse() && MINE.rumble && seconds > 0.0f) {
            SDLGamepad.SDL_RumbleGamepad(pad, (short) (int) (Math.clamp(heavy, 0.0f, 1.0f) * 65535.0f),
                    (short) (int) (Math.clamp(light, 0.0f, 1.0f) * 65535.0f), Math.clamp((int) (seconds * 1000.0f), 20, 1500));
        }
    }

    /** What is written on the button for one of the player's keys, or null when it has none. */
    public static String label(KeyMapping key) {
        var o = Minecraft.getInstance().options;
        Act act = key == o.keyInventory || key == Halo3Client.RELOAD_KEY ? Act.USE : null;
        for (Act a : Act.values()) {
            act = act == null && key(a) == key ? a : act;
        }
        return act == null ? null : name(MINE.button(act));
    }

    /** What is written on a button. */
    public static String name(int button) {
        int type = pad == 0L ? SDLGamepad.SDL_GAMEPAD_TYPE_STANDARD : SDLGamepad.SDL_GetGamepadType(pad);
        boolean sony = type == SDLGamepad.SDL_GAMEPAD_TYPE_PS3 || type == SDLGamepad.SDL_GAMEPAD_TYPE_PS4 || type == SDLGamepad.SDL_GAMEPAD_TYPE_PS5;
        if (button == Act.LEFT_TRIGGER) {
            return sony ? "L2" : "LT";
        } else if (button == Act.RIGHT_TRIGGER) {
            return sony ? "R2" : "RT";
        }
        return switch (button) {
            case SDLGamepad.SDL_GAMEPAD_BUTTON_SOUTH, SDLGamepad.SDL_GAMEPAD_BUTTON_EAST, SDLGamepad.SDL_GAMEPAD_BUTTON_WEST, SDLGamepad.SDL_GAMEPAD_BUTTON_NORTH ->
                    switch (pad == 0L ? SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_UNKNOWN : SDLGamepad.SDL_GetGamepadButtonLabel(pad, button)) {
                        case SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_A -> "A";
                        case SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_B -> "B";
                        case SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_X -> "X";
                        case SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_Y -> "Y";
                        case SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_CROSS -> "Cross";
                        case SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_CIRCLE -> "Circle";
                        case SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_SQUARE -> "Square";
                        case SDLGamepad.SDL_GAMEPAD_BUTTON_LABEL_TRIANGLE -> "Triangle";
                        default -> "ABXY".substring(button, button + 1);
                    };
            case SDLGamepad.SDL_GAMEPAD_BUTTON_LEFT_SHOULDER -> sony ? "L1" : "LB";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER -> sony ? "R1" : "RB";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_LEFT_STICK -> "left stick pressed";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_RIGHT_STICK -> "right stick pressed";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_UP -> "D-pad up";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_DOWN -> "D-pad down";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_LEFT -> "D-pad left";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_RIGHT -> "D-pad right";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_BACK -> sony ? "Create" : "View";
            case SDLGamepad.SDL_GAMEPAD_BUTTON_START -> sony ? "Options" : "Menu";
            default -> "button " + (button + 1);
        };
    }

    /** Pure radial deadzone + nonlinear Halo stick curve helper (unit-tested). */
    public static float[] shapeStick(float rawX, float rawY) {
        float mag = (float) Math.hypot(rawX, rawY);
        if (mag <= INNER_DEADZONE) {
            return new float[] {0.0f, 0.0f};
        }
        float norm = Math.clamp((mag - INNER_DEADZONE) / (OUTER_DEADZONE - INNER_DEADZONE), 0.0f, 1.0f);
        float curved = (float) Math.pow(norm, RESPONSE_CURVE);
        float scale = curved / mag;
        return new float[] {rawX * scale, rawY * scale};
    }

    /** The left stick has no curve: half way out is half as fast. */
    static float[] shapeWalk(float rawX, float rawY) {
        float mag = (float) Math.hypot(rawX, rawY);
        if (mag <= INNER_DEADZONE) {
            return new float[] {0.0f, 0.0f};
        }
        float scale = Math.clamp((mag - INNER_DEADZONE) / (OUTER_DEADZONE - INNER_DEADZONE), 0.0f, 1.0f) / mag;
        return new float[] {rawX * scale, rawY * scale};
    }

    // ------------------------------------------------------------------ once a picture

    /** @param dt seconds since the picture before; none while the game stands still */
    public static void frame(Minecraft mc, float dt) {
        if (dev.halo3mc.client.couch.Seats.couch()) {
            return; // on the couch Couchcraft hands out the controllers
        }
        if (!find()) {
            if (move != null || !held.isEmpty()) {
                letGo();
                // It ran out of power or was pulled out in the middle of it.
                if (mc.level != null && mc.gui.screen() == null) {
                    mc.pauseGame(false);
                }
            }
            return;
        }
        float[] walk = read();
        float[] look = shapeStick(axis(SDLGamepad.SDL_GAMEPAD_AXIS_RIGHTX), axis(SDLGamepad.SDL_GAMEPAD_AXIS_RIGHTY));
        last |= look[0] != 0.0f || look[1] != 0.0f;
        if (mc.gui.screen() != null || mc.gui.overlay() != null || mc.player == null || mc.level == null) {
            letGo();
            if (mc.gui.screen() != null && mc.gui.overlay() == null && !(mc.gui.screen() instanceof CutsceneScreen)) {
                PadMenu.frame(mc, walk, look);
            }
            return;
        }
        PadMenu.left();
        play(mc, walk, look, dt);
    }

    /** The same for somebody on the couch, who has been given this controller; Couchcraft calls when he is in the world and it is his turn. */
    public static void couch(Minecraft mc, long his, float dt) {
        pad = his;
        float[] walk = read();
        float[] look = shapeStick(axis(SDLGamepad.SDL_GAMEPAD_AXIS_RIGHTX), axis(SDLGamepad.SDL_GAMEPAD_AXIS_RIGHTY));
        last |= look[0] != 0.0f || look[1] != 0.0f;
        play(mc, walk, look, dt);
    }

    /** He watches a scene: there is no cursor in it, and only one thing to do. */
    public static void couchWatches(long his) {
        pad = his;
        read();
    }

    /** He is in a menu, or has no controller any more: this one may be gone the next moment. */
    public static void couchRests() {
        letGo();
        pad = 0L;
        stale = true;
    }

    /** @return where the left stick is */
    private static float[] read() {
        System.arraycopy(now, 0, before, 0, now.length);
        boolean any = false;
        for (int i = 0; i < Act.BUTTONS; i++) {
            now[i] = i == Act.LEFT_TRIGGER ? axis(SDLGamepad.SDL_GAMEPAD_AXIS_LEFT_TRIGGER) > TRIGGER
                    : i == Act.RIGHT_TRIGGER ? axis(SDLGamepad.SDL_GAMEPAD_AXIS_RIGHT_TRIGGER) > TRIGGER : SDLGamepad.SDL_GetGamepadButton(pad, i);
            any |= now[i];
        }
        float[] walk = shapeWalk(axis(SDLGamepad.SDL_GAMEPAD_AXIS_LEFTX), axis(SDLGamepad.SDL_GAMEPAD_AXIS_LEFTY));
        last |= any || walk[0] != 0.0f || walk[1] != 0.0f;
        if (stale) {
            stale = false;
            System.arraycopy(now, 0, before, 0, now.length);
        }
        return walk;
    }

    private static void play(Minecraft mc, float[] walk, float[] look, float dt) {
        look(mc, look, dt);
        walk(mc, walk);
        for (Act act : Act.values()) {
            int button = MINE.button(act);
            if (now[button] && !before[button]) {
                press(mc, act);
            } else if (!now[button] && act != Act.SPRINT) {
                release(act);
            }
        }
    }

    static boolean down(int button) {
        return now[button];
    }

    static boolean pressed(int button) {
        return now[button] && !before[button];
    }

    private static void look(Minecraft mc, float[] look, float dt) {
        if (dt <= 0.0f || look[0] == 0.0f && look[1] == 0.0f) {
            return;
        }
        float pace = dt * MINE.speed * (MINE.help && aimingAtHostile() ? 0.62f : 1.0f) / Math.max(1.0f, HaloInputHandler.activeZoom(mc));
        mc.player.setYRot(mc.player.getYRot() + look[0] * LOOK_SPEED_X * pace);
        mc.player.setXRot(Math.clamp(mc.player.getXRot() + look[1] * LOOK_SPEED_Y * pace * (MINE.inverted ? -1.0f : 1.0f), -90.0f, 90.0f));
    }

    /** The stick itself says how fast; the keys go along for all that only asks for those. */
    private static void walk(Minecraft mc, float[] walk) {
        boolean was = move != null;
        move = walk[0] == 0.0f && walk[1] == 0.0f ? null : new Vec2(-walk[0], -walk[1]);
        if (move != null || was) {
            hold(mc.options.keyUp, walk[1] < -0.25f);
            hold(mc.options.keyDown, walk[1] > 0.25f);
            hold(mc.options.keyLeft, walk[0] < -0.25f);
            hold(mc.options.keyRight, walk[0] > 0.25f);
        }
        // One press runs until he slows down; in a vehicle it boosts for as long as it is held.
        boolean rides = mc.player.isPassenger();
        if (running && (rides ? !now[MINE.button(Act.SPRINT)] : walk[1] > -0.5f)) {
            release(Act.SPRINT);
            running = false;
        }
    }

    private static void hold(KeyMapping key, boolean down) {
        if (key.isDown() != down) {
            key.setDown(down);
        }
    }

    // ------------------------------------------------------------------ acts

    /** The key an act works, or null when it takes more than one key. */
    private static KeyMapping key(Act act) {
        var o = Minecraft.getInstance().options;
        return switch (act) {
            case FIRE -> o.keyAttack;
            case SECOND -> o.keyUse;
            case JUMP -> o.keyJump;
            case CROUCH -> o.keyShift;
            case SPRINT -> o.keySprint;
            case MELEE -> Halo3Client.MELEE_KEY;
            case GRENADE -> Halo3Client.GRENADE_KEY;
            case HOOK -> Halo3Client.GRAPPLE_KEY;
            case KIND -> Halo3Client.GRENADE_NEXT_KEY;
            case LIGHT -> Halo3Client.LIGHT_KEY;
            case MINE -> Halo3Client.MINING_KEY;
            case BAG -> o.keyInventory;
            case USE, SWAP, SCOPE, PAUSE -> null;
        };
    }

    private static void press(Minecraft mc, Act act) {
        boolean scarab = HaloInputHandler.pilotingScarab(mc), halo = HaloInputHandler.haloControlsActive(mc) || mc.player.isPassenger();
        switch (act) {
            case PAUSE -> mc.pauseGame(false);
            case SWAP -> {
                if (scarab) {
                    HaloInputHandler.swapScarabWeapon(mc);
                } else {
                    turn(mc.player, 1);
                }
            }
            case SCOPE -> {
                if (scarab) {
                    HaloVehicleCameraController.toggleScope();
                } else if (HaloInputHandler.haloControlsActive(mc)) {
                    Hands.INSTANCE.zoom();
                }
            }
            case USE -> press(act, HaloInputHandler.offered(mc) || mc.player.isPassenger() || !HaloInputHandler.wantsReload(mc)
                    ? mc.options.keyInventory : Halo3Client.RELOAD_KEY);
            // Whoever holds a pickaxe or blocks has no use for grenades, but for the rest of his bar.
            case MELEE, GRENADE -> {
                if (halo) {
                    press(act, key(act));
                } else {
                    turn(mc.player, act == Act.MELEE ? 1 : -1);
                }
            }
            case HOOK -> {
                if (scarab) {
                    HaloInputHandler.swapScarabWeapon(mc);
                } else {
                    press(act, key(act));
                }
            }
            case SPRINT -> {
                running = true;
                press(act, key(act));
            }
            default -> press(act, key(act));
        }
    }

    private static void press(Act act, KeyMapping key) {
        release(act);
        ((KeyClicksAccessor) key).halo3mc$clicks(((KeyClicksAccessor) key).halo3mc$clicks() + 1);
        key.setDown(true);
        held.put(act, key);
    }

    private static void release(Act act) {
        KeyMapping key = held.remove(act);
        if (key != null) {
            key.setDown(false);
        }
    }

    private static void letGo() {
        held.values().forEach(k -> k.setDown(false));
        held.clear();
        running = false;
        if (move != null) {
            move = null;
            var o = Minecraft.getInstance().options;
            for (KeyMapping key : new KeyMapping[] {o.keyUp, o.keyDown, o.keyLeft, o.keyRight}) {
                key.setDown(false);
            }
        }
    }

    /** On to the next place of the bar that has something in it. */
    private static void turn(LocalPlayer player, int step) {
        Inventory bag = player.getInventory();
        bag.setSelectedSlot(next(bag.getSelectedSlot(), step, i -> !bag.getItem(i).isEmpty()));
    }

    static int next(int from, int step, java.util.function.IntPredicate full) {
        for (int i = 1; i < 9; i++) {
            int to = Math.floorMod(from + step * i, 9);
            if (full.test(to)) {
                return to;
            }
        }
        return from;
    }

    private static boolean aimingAtHostile() {
        Entity on = Aim.INSTANCE.on();
        return on instanceof HaloMobEntity mob ? mob.hostileToPlayer() : on instanceof Enemy;
    }

    // ------------------------------------------------------------------ the thing itself

    private static float axis(int axis) {
        return SDLGamepad.SDL_GetGamepadAxis(pad, axis) / 32767.0f;
    }

    /** @return whether there is one */
    private static boolean find() {
        if (pad != 0L) {
            SDLGamepad.SDL_UpdateGamepads();
            if (SDLGamepad.SDL_GamepadConnected(pad)) {
                return true;
            }
            SDLGamepad.SDL_CloseGamepad(pad);
            pad = 0L;
            java.util.Arrays.fill(now, false);
        }
        long time = System.nanoTime();
        if (time - lookedAt < LOOK_AGAIN) {
            return false;
        }
        lookedAt = time;
        ready = ready || SDLInit.SDL_InitSubSystem(SDLInit.SDL_INIT_GAMEPAD);
        IntBuffer all = ready ? SDLGamepad.SDL_GetGamepads() : null;
        if (all == null) {
            return false;
        }
        try {
            pad = all.remaining() > PINNED ? SDLGamepad.SDL_OpenGamepad(all.get(PINNED)) : 0L;
            return pad != 0L;
        } finally {
            SDLStdinc.SDL_free(all);
        }
    }
}
