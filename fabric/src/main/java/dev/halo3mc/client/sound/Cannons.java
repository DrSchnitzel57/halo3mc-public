package dev.halo3mc.client.sound;

import dev.halo3mc.scarab.HaloScarab;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/** The roar of a Scarab's big gun. Halo hangs it on the gun itself, which here is part of the Scarab and never an object of its own. */
public final class Cannons {
    private static final String BURNS = "sound/device_machines/scarab/scarab_fire/scarab_fire";
    private static Map<HaloScarab, HaloSound.Going> GOING = new HashMap<>();

    private Cannons() {
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Cannons::tick);
    }

    private static void tick(Minecraft mc) {
        GOING.entrySet().removeIf(e -> {
            boolean over = mc.level == null || e.getKey().isRemoved() || e.getKey().level() != mc.level || e.getKey().beam() <= 1.0f;
            if (over) {
                e.getValue().stop();
            }
            return over;
        });
        if (mc.level == null) {
            return;
        }
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof HaloScarab s && s.beam() > 1.0f) {
                GOING.computeIfAbsent(s, n -> HaloSound.loop(BURNS, spot -> {
                    var at = s.marker("primary_trigger");
                    spot.at((float) at.x, (float) at.y, (float) at.z);
                    return !s.isRemoved();
                }, 1.0f, false, s.getId()));
            }
        }
    }
}
