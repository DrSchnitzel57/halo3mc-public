package dev.halo3mc.client.hud;

import dev.halo3mc.combat.HaloEquipmentItem;
import java.util.Map;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Which piece of Halo's equipment each of the game's is. */
final class HudGear {
    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("bubble_shield", "bubbleshield"), Map.entry("regenerator", "regenerator"), Map.entry("power_drainer", "powerdrain"),
            Map.entry("trip_mine", "tripmine"), Map.entry("grav_lift", "gravlift"), Map.entry("flare", "superflare"),
            Map.entry("radar_jammer", "jammer"), Map.entry("deployable_cover", "instantcover"), Map.entry("active_camo", "invisibility"),
            Map.entry("invincibility", "invincibility"), Map.entry("auto_turret", "autoturret"));

    private HudGear() {
    }

    /** Its kit path. */
    static String path(String id) {
        String name = NAMES.getOrDefault(id, id.replace("_", ""));
        return "objects/equipment/" + name + "_equipment/" + name + "_equipment";
    }

    /** The kit path of the piece a player would use next, or "". */
    static String carried(Player player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            int slot = i == 0 ? player.getInventory().getSelectedSlot() : i - 1;
            ItemStack s = player.getInventory().getItem(slot);
            if (s.getItem() instanceof HaloEquipmentItem e) {
                return path(e.equipmentId());
            }
        }
        return "";
    }
}
