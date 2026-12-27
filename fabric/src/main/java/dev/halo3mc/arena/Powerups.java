package dev.halo3mc.arena;

import dev.halo3mc.HaloShields;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Row;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.combat.HaloEquipment;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/** The coloured spheres of Halo's maps: whoever walks into one has what it gives at once. */
final class Powerups {
    /** How much shield the red one adds: Halo 3 draws two more bars over the full one. */
    private static final float OVER = 3.0f;

    private Powerups() {
    }

    /** @return whether it did anything for him */
    static boolean take(ServerLevel level, Player player, String what) {
        boolean done;
        if (dev.halo3mc.match.Matches.power(player, what.substring(what.lastIndexOf('_') + 1))) {
            done = true;
        } else if (what.endsWith("blue")) {
            done = HaloEquipment.use(level, player, "active_camo");
        } else {
            float full = dev.halo3mc.arms.Vigour.player().shield();
            if (HaloShields.raw(player.getUUID()) >= full * OVER * 0.99f) {
                return false;
            }
            HaloShields.over(player.getUUID(), full * OVER);
            done = true;
        }
        Arms.Body body = Arms.get().body(what);
        Row row = body == null ? null : body.gear;
        String sound = row == null ? "" : row.path("pickup_sound");
        if (done && !sound.isEmpty()) {
            Shots.of(level).heard(sound, player.position().add(0.0, 1.0, 0.0));
        }
        return done;
    }
}
