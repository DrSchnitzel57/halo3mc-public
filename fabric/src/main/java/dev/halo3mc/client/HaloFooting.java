package dev.halo3mc.client;

import dev.halo3mc.physics.HaloChiefMovement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/** Keeps the eyes level when the feet go up a step in one go. */
public final class HaloFooting {
    /** Share of what is left that is made up each second, as an exponent. */
    private static final double SPEED = 16.0;

    private static double shown = Double.NaN;
    private static long at;
    private static boolean grounded;

    private HaloFooting() {
    }

    /** What to add to the height of the eyes this picture. */
    public static double offset(double height) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - at) / 1.0e9);
        at = now;
        boolean feet = player != null && player.onGround() && HaloChiefMovement.appliesTo(player);
        boolean level = feet && grounded;
        grounded = feet;
        if (!level || Double.isNaN(shown) || Math.abs(height - shown) > 1.3) {
            shown = height;
            return 0.0;
        }
        shown += (height - shown) * (1.0 - Math.exp(-SPEED * dt));
        return shown - height;
    }
}
