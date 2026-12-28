package dev.halo3mc.client.input;

import dev.halo3mc.HaloNetworking;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.arms.Aim;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.nio.IntBuffer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import org.lwjgl.sdl.SDLGamepad;
import org.lwjgl.sdl.SDLInit;
import org.lwjgl.sdl.SDLStdinc;

/**
 * Native CouchCraft gamepad support powered by MC 26.3's bundled LWJGL SDL3 gamepad API.
 *
 * <p>Polls controllers directly via SDL3 so each player's controller works even when their
 * split-screen window does not have OS keyboard focus. Set {@code -Dhalo3mc.gamepad=0} (or 1..N)
 * to pin a client window to a specific connected gamepad index; otherwise slot 0 is used.</p>
 */
public final class Gamepad {
    private static final float INNER_DEADZONE = 0.14f;
    private static final float OUTER_DEADZONE = 0.95f;
    private static final float RESPONSE_CURVE = 2.1f;
    private static final float LOOK_SPEED_X = 210.0f;
    private static final float LOOK_SPEED_Y = 145.0f;

    private static final int PINNED = Integer.getInteger("halo3mc.gamepad", 0);
    private static final boolean[] PREV_BUTTONS = new boolean[SDLGamepad.SDL_GAMEPAD_BUTTON_COUNT];
    private static boolean sdlReady;
    private static long openHandle;
    private static int scanCooldown;
    private static boolean owningKeys;
    private static boolean scarabCannonZoom;
    private static boolean cutsceneSkip;

    private Gamepad() {
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Gamepad::tick);
    }

    /** Per-frame right-stick camera look so controller turning runs at full render FPS (60/120/144 Hz). */
    public static void lookFrame(Minecraft mc, float dt) {
        if (openHandle == 0L || dt <= 0.0f || mc.player == null || mc.level == null || mc.gui.screen() != null) {
            return;
        }
        SDLGamepad.SDL_UpdateGamepads();
        if (!SDLGamepad.SDL_GamepadConnected(openHandle)) {
            return;
        }
        float[] look = shapeStick(axis(openHandle, SDLGamepad.SDL_GAMEPAD_AXIS_RIGHTX),
                axis(openHandle, SDLGamepad.SDL_GAMEPAD_AXIS_RIGHTY));
        if (Math.abs(look[0]) > 0.001f || Math.abs(look[1]) > 0.001f) {
            float zoom = Math.max(1.0f, HaloInputHandler.activeZoom(mc));
            float assist = aimingAtHostile() ? 0.62f : 1.0f;
            float dyaw = look[0] * LOOK_SPEED_X * dt * assist / zoom;
            float dpitch = look[1] * LOOK_SPEED_Y * dt * assist / zoom;
            mc.player.setYRot(mc.player.getYRot() + dyaw);
            mc.player.setXRot(Mth.clamp(mc.player.getXRot() + dpitch, -90.0f, 90.0f));
        }
    }

    /** True while the controller is holding the Scarab front-cannon zoom button (LB or RS click). */
    public static boolean cannonZoomHeld() {
        return scarabCannonZoom;
    }

    /** True while the controller is holding South/East/Start to skip a live cutscene. */
    public static boolean cutsceneSkipHeld() {
        return cutsceneSkip;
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

    private static long ensureGamepad() {
        if (!sdlReady) {
            sdlReady = SDLInit.SDL_InitSubSystem(SDLInit.SDL_INIT_GAMEPAD);
            if (!sdlReady) {
                return 0L;
            }
        }
        SDLGamepad.SDL_UpdateGamepads();
        if (openHandle != 0L && SDLGamepad.SDL_GamepadConnected(openHandle)) {
            return openHandle;
        }
        if (openHandle != 0L) {
            SDLGamepad.SDL_CloseGamepad(openHandle);
            openHandle = 0L;
        }
        if (--scanCooldown > 0) {
            return 0L;
        }
        scanCooldown = 40;
        IntBuffer ids = SDLGamepad.SDL_GetGamepads();
        if (ids == null) {
            return 0L;
        }
        try {
            if (ids.remaining() <= PINNED) {
                return 0L;
            }
            int instanceId = ids.get(PINNED);
            openHandle = SDLGamepad.SDL_OpenGamepad(instanceId);
            return openHandle;
        } finally {
            SDLStdinc.SDL_free(ids);
        }
    }

    private static float axis(long pad, int axis) {
        return SDLGamepad.SDL_GetGamepadAxis(pad, axis) / 32767.0f;
    }

    private static boolean button(long pad, int btn) {
        return SDLGamepad.SDL_GetGamepadButton(pad, btn);
    }

    private static boolean edgePressed(long pad, int btn) {
        return button(pad, btn) && !PREV_BUTTONS[btn];
    }

    private static void tick(Minecraft mc) {
        long pad = ensureGamepad();
        if (pad == 0L) {
            if (owningKeys) {
                releaseKeys(mc);
            }
            scarabCannonZoom = false;
            cutsceneSkip = false;
            return;
        }
        if (mc.player == null || mc.level == null || mc.gui.screen() != null) {
            if (owningKeys) {
                releaseKeys(mc);
            }
            scarabCannonZoom = false;
            cutsceneSkip = mc.gui.screen() instanceof dev.halo3mc.client.story.CutsceneScreen
                    && (button(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_SOUTH)
                    || button(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_EAST)
                    || button(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_START));
            saveButtons(pad);
            return;
        }
        cutsceneSkip = false;

        float[] move = shapeStick(axis(pad, SDLGamepad.SDL_GAMEPAD_AXIS_LEFTX), axis(pad, SDLGamepad.SDL_GAMEPAD_AXIS_LEFTY));
        boolean stickMoved = Math.abs(move[0]) > 0.05f || Math.abs(move[1]) > 0.05f;
        boolean fire = axis(pad, SDLGamepad.SDL_GAMEPAD_AXIS_RIGHT_TRIGGER) > 0.35f;
        boolean alt = axis(pad, SDLGamepad.SDL_GAMEPAD_AXIS_LEFT_TRIGGER) > 0.35f;
        boolean jump = button(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_SOUTH);
        boolean crouch = button(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_EAST);
        boolean sprint = button(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_LEFT_STICK);
        boolean anyHeld = stickMoved || fire || alt || jump || crouch || sprint;

        if (anyHeld || owningKeys) {
            mc.options.keyUp.setDown(move[1] < -0.22f);
            mc.options.keyDown.setDown(move[1] > 0.22f);
            mc.options.keyLeft.setDown(move[0] < -0.22f);
            mc.options.keyRight.setDown(move[0] > 0.22f);
            mc.options.keyJump.setDown(jump);
            mc.options.keyShift.setDown(crouch);
            mc.options.keySprint.setDown(sprint);
            mc.options.keyAttack.setDown(fire);
            mc.options.keyUse.setDown(alt);
            owningKeys = anyHeld;
        }

        boolean scarab = HaloInputHandler.pilotingScarab(mc);
        scarabCannonZoom = scarab && (button(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_LEFT_SHOULDER)
                || button(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_RIGHT_STICK));
        if (!scarab && edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_RIGHT_STICK) && HaloInputHandler.haloControlsActive(mc)) {
            Hands.INSTANCE.zoom();
        }
        if (edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_START)) {
            mc.pauseGame(false);
        }

        if (edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_WEST)) {
            if (HaloInputHandler.offered(mc) || mc.player.getVehicle() instanceof HaloVehicleEntity) {
                HaloInputHandler.onVehicleKey(mc);
            } else if (HaloInputHandler.wantsReload(mc)) {
                Hands.INSTANCE.reload();
            }
        }
        if (edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_NORTH)) {
            int nextSlot = (mc.player.getInventory().getSelectedSlot() + 1) % 9;
            mc.player.getInventory().setSelectedSlot(nextSlot);
        }
        if (edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER) && HaloInputHandler.wantsMelee(mc)) {
            Hands.INSTANCE.swing(mc.player, false);
        }
        if (edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_LEFT_SHOULDER) && !scarab && HaloInputHandler.wantsGrenade(mc)) {
            Hands.INSTANCE.throwGrenade(mc.player);
        }
        if (edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_UP)) {
            if (scarab) {
                HaloVehicleEntity v = HaloInputHandler.riddenVehicle(mc);
                if (v != null && ClientPlayNetworking.canSend(HaloNetworking.VehicleActionPayload.TYPE)) {
                    ClientPlayNetworking.send(new HaloNetworking.VehicleActionPayload("scarab_auto_turret", v.getId()));
                }
            } else {
                dev.halo3mc.client.grapple.Tether.press();
            }
        }
        if (edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_RIGHT) && HaloInputHandler.wantsGrenade(mc)) {
            Hands.INSTANCE.nextGrenade(mc.player);
        }
        if (edgePressed(pad, SDLGamepad.SDL_GAMEPAD_BUTTON_DPAD_LEFT) && dev.halo3mc.HaloSpartanMode.isOn(mc.player)
                && ClientPlayNetworking.canSend(dev.halo3mc.arms.HandMessage.TYPE)) {
            ClientPlayNetworking.send(dev.halo3mc.arms.HandMessage.of(dev.halo3mc.arms.HandMessage.What.LIGHT, false));
        }

        saveButtons(pad);
    }

    private static boolean aimingAtHostile() {
        Entity on = Aim.INSTANCE.on();
        if (on instanceof HaloMobEntity mob) {
            return mob.hostileToPlayer();
        }
        return on instanceof Enemy;
    }

    private static void releaseKeys(Minecraft mc) {
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keyJump.setDown(false);
        mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(false);
        mc.options.keyAttack.setDown(false);
        mc.options.keyUse.setDown(false);
        owningKeys = false;
    }

    private static void saveButtons(long pad) {
        for (int i = 0; i < PREV_BUTTONS.length; i++) {
            PREV_BUTTONS[i] = button(pad, i);
        }
    }
}
