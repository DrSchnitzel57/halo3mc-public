package dev.halo3mc.client.hud;

import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.combat.Skulls;
import dev.halo3mc.combat.Skulls.Skull;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Which skulls have been found in the world one is in, and which are on. */
public final class SkullNews {
    private static volatile int found, on;

    private SkullNews() {
    }

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(Skulls.Payload.TYPE, (says, context) -> {
            found = says.found();
            on = says.on();
            if (says.just() >= 0 && says.just() < Skull.values().length) {
                Skull s = Skull.values()[says.just()];
                HudFrontier.title("Skull found: " + s.title, s.about + " Turn it on under Skulls in the menu.");
                HaloSound.ui("sound/game_sfx/multiplayer/pickup_health");
            }
        });
        dev.halo3mc.client.Farewell.when(handler -> found = on = 0);
    }

    public static boolean found(Skull s) {
        return (found & s.bit()) != 0;
    }

    /** Whether one is on for whoever sits here; matches have rules of their own. */
    public static boolean on(Skull s) {
        return (on & s.bit()) != 0 && !dev.halo3mc.client.match.MatchClient.plays();
    }

    public static boolean turned(Skull s) {
        return (on & s.bit()) != 0;
    }
}
