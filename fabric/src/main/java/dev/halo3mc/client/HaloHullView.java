package dev.halo3mc.client;

import dev.halo3mc.physics.hull.Hulls;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

/** The local side of standing on something that moves: keeps hulls in step and turns the view with them. */
public final class HaloHullView {
    private static ClientLevel level;
    /** This tick's turn, and how much of it the frames so far have shown. */
    private static float turn, shown;

    private HaloHullView() {
    }

    public static void endTick(ClientLevel ticked) {
        if (level != ticked) {
            clear();
            level = ticked;
        }
        finishTurn();
        Hulls.endTick(ticked);
        Hulls hulls = Hulls.of(ticked);
        turn = hulls == null ? 0 : hulls.takeViewTurn();
        shown = 0;
    }

    /** Every frame, before the mouse is read: a turning Scarab turns its riders smoothly, not 20 times a second. */
    public static void beforeFrame() {
        if (turn == 0) return;
        float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        apply(turn * Math.clamp(partial, 0f, 1f) - shown);
    }

    private static void finishTurn() {
        if (turn != 0) apply(turn - shown);
        turn = 0;
    }

    private static void apply(float degrees) {
        LocalPlayer player = Minecraft.getInstance().player;
        shown += degrees;
        if (player == null || degrees == 0) return;
        player.setYRot(player.getYRot() + degrees);
        player.yRotO += degrees;
    }

    public static void clear() {
        if (level != null) Hulls.close(level);
        level = null;
        turn = 0;
        shown = 0;
    }
}
