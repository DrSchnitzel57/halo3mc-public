package dev.halo3mc.client;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.render3d.HaloAnimClock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * The player's own feet while he looks out of his own eyes: nobody draws his body then, so it is only moved, for the
 * footfalls its motions make.
 */
public final class HaloSteps {
    private static HaloActor actor;
    private static String of = "";

    private HaloSteps() {
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.isPaused() || !mc.options.getCameraType().isFirstPerson() || player.isPassenger()
                || !HaloSpartanMode.isOn(player) || player.isSpectator() || !player.isAlive()) {
            actor = null;
            return;
        }
        String model = HaloSpartanMode.who(player).model();
        if (actor == null || !model.equals(of)) {
            actor = HaloActor.of(model);
            of = model;
        }
        if (actor == null) {
            return;
        }
        var body = actor.body;
        body.mode = player.isCrouching() ? "crouch" : "combat";
        body.aimYaw = player.getYRot();
        body.vx = (player.getX() - player.xo) * 20.0;
        body.vy = (player.getY() - player.yo) * 20.0;
        body.vz = (player.getZ() - player.zo) * 20.0;
        body.ground = player.onGround() || player.getAbilities().flying || player.isInWater();
        body.update(HaloAnimClock.frameSeconds(mc));
        actor.sound(player.getId(), player.getX(), player.getY(), player.getZ(), 0.6f);
    }
}
