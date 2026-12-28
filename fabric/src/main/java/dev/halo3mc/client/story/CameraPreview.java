package dev.halo3mc.client.story;

import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.client.HaloCameraOwner;
import dev.halo3mc.client.Pictures;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/** A short, player-relative location scout for staging scenes in generated terrain. */
public final class CameraPreview extends Screen implements LiveCamera {
    private static final double DURATION = 9.0;
    private static final double HOLD = 0.6;
    private static final Component SKIP = Component.literal("Hold Space or Esc to skip");
    private final LocalPlayer viewer;
    private final Vec3 origin;
    private final Vec3 forward;
    private final Vec3 right;
    private final float yaw;
    private final float pitch;
    private final double start;
    private int held;
    private double pressed;
    private double reach = 1.0;

    private CameraPreview(LocalPlayer player) {
        super(Component.literal("Camera preview"));
        viewer = player;
        origin = player.getEyePosition();
        yaw = player.getYRot();
        pitch = player.getXRot();
        forward = Vec3.directionFromRotation(0, yaw);
        right = new Vec3(-forward.z, 0, forward.x);
        start = Pictures.clock();
    }

    public static boolean start(Minecraft mc) {
        if (mc.getSingleplayerServer() == null || mc.player == null || !mc.player.isCreative()
                || mc.player.isPassenger() || !mc.player.isAlive() || !mc.options.getCameraType().isFirstPerson()) {
            return false;
        }
        mc.gui.setScreen(new CameraPreview(mc.player));
        return true;
    }

    /** Sweep over the player's sightline, then ease back to the exact starting view. */
    @Override
    public LiveCamera.Pose camera() {
        double t = Math.clamp(elapsed() / DURATION, 0, 1);
        double rise = arc(t);
        double slide = Math.sin(2 * Math.PI * t) * rise;
        Vec3 offset = forward.scale(5 * rise).add(right.scale(9 * slide)).add(0, 7 * rise, 0);
        Vec3 target = origin.add(offset);
        var hit = viewer.level().clip(new ClipContext(origin, target, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer));
        Vec3 safe = HaloCameraOwner.shortOf(origin, target, hit);
        // Pull in immediately at a wall and ease back out after clearing it.
        double limit = offset.lengthSqr() < 1e-8 ? 1 : safe.distanceTo(origin) / offset.length();
        reach = Math.min(limit, reach + Pictures.seconds() * 2);
        Vec3 position = origin.add(offset.scale(reach));
        Vec3 aim = origin.add(forward.scale(19)).subtract(position);
        float tilt = (float) Math.toDegrees(Math.atan2(-aim.y, aim.horizontalDistance()));
        return new LiveCamera.Pose(position, yaw + (float) Math.toDegrees(Math.atan2(-aim.dot(right), aim.dot(forward))),
                (float) (pitch + (tilt - pitch) * rise));
    }

    private static double arc(double t) {
        return Math.pow(Math.sin(Math.PI * t), 2);
    }

    private double elapsed() {
        return Pictures.clock() - start;
    }

    @Override
    public float fovScale() {
        double t = Math.clamp(elapsed() / DURATION, 0, 1);
        return (float) (1 - 0.18 * arc(t));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean isInGameUi() {
        return true;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor gui, int x, int y, float partial) {
        // Leave the live camera view clear of menu blur and tint.
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (held == 0 && (key.key() == InputConstants.KEY_SPACE || key.key() == InputConstants.KEY_ESCAPE)) {
            held = key.key();
            pressed = elapsed();
        }
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent key) {
        if (held == key.key()) held = 0;
        return true;
    }

    @Override
    public void tick() {
        if (viewer != minecraft.player || !viewer.isCreative() || !viewer.isAlive() || viewer.isPassenger()
                || elapsed() >= DURATION || held != 0 && elapsed() - pressed >= HOLD) {
            onClose();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int x, int y, float partial) {
        double time = elapsed();
        double fade = Math.clamp(Math.min(time, DURATION - time) / 0.55, 0, 1);
        int bar = (int) Math.round(height * 0.11 * fade);
        gui.fill(0, 0, width, bar, 0xff000000);
        gui.fill(0, height - bar, width, height, 0xff000000);
        if (bar >= 13 && (time < 2.5 || held != 0)) {
            gui.centeredText(font, SKIP, width / 2, height - bar / 2 - 4, 0xffe6edf2);
        }
        if (held != 0) {
            int length = (int) (Math.clamp((time - pressed) / HOLD, 0, 1) * 100);
            gui.fill(width / 2 - 50, height - 3, width / 2 - 50 + length, height - 1, 0xff94daff);
        }
    }
}
