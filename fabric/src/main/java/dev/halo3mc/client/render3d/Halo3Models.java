package dev.halo3mc.client.render3d;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.combat.HaloGrenadeItem;
import dev.halo3mc.combat.HaloWeaponItem;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.motion.HaloMotions;
import java.util.Map;

/** Which model belongs to an item, in the world and in its holder's hands. */
public final class Halo3Models {
    private Halo3Models() {
    }

    /** Guns whose model Halo calls something else. */
    private static final Map<String, String> MESH_ALIAS =
            Map.of("sentinel_beam", "sentinel_gun", "detached_turret", "machinegun_turret");

    public static String modelId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        return modelId(stack.getItem());
    }

    public static String modelId(Item item) {
        if (item instanceof HaloWeaponItem weapon) {
            return MESH_ALIAS.getOrDefault(weapon.weaponId(), weapon.weaponId());
        }
        if (item instanceof HaloGrenadeItem grenade) {
            return grenade.grenadeId();
        }
        return null;
    }

    public static Halo3Mesh mesh(ItemStack stack) {
        String id = modelId(stack);
        return id == null ? null
                : Halo3Mesh.get(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "model3d/" + id));
    }

    /** The gun's own name, whatever its model is called. */
    public static String weaponId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        Item item = stack.getItem();
        if (item instanceof HaloWeaponItem weapon) {
            return weapon.weaponId();
        }
        if (item instanceof HaloGrenadeItem grenade) {
            return grenade.grenadeId();
        }
        return null;
    }

    public static Halo3Mesh avatar(dev.halo3mc.HaloSpartanMode.Appearance appearance) {
        return Halo3Mesh.get(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "model3d/" + player(appearance, dev.halo3mc.client.match.MatchClient.plays())));
    }

    /** Whose body that is: in a match armour that takes the paint of a team, which neither the Chief's nor the Arbiter's does. */
    public static String player(dev.halo3mc.HaloSpartanMode.Appearance appearance, boolean match) {
        return !match ? appearance.model() : appearance.elite() ? "player_elite" : "player_spartan";
    }

    /** The arms of whoever plays here. */
    public static Halo3Mesh firstPersonArms() {
        var who = dev.halo3mc.HaloSpartanMode.who(net.minecraft.client.Minecraft.getInstance().player);
        return Halo3Mesh.get(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "model3d/"
                + (!who.elite() && dev.halo3mc.client.match.MatchClient.plays() ? "player_spartan_fp" : who.arms())));
    }

    /** The weapon as its holder sees it, made for a Spartan's or an Elite's hands. */
    public static Halo3Mesh inHand(ItemStack stack, boolean elite) {
        String id = modelId(stack);
        return id == null ? null
                : Halo3Mesh.inHand(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "model3d/" + id), elite);
    }

    /** The first-person motions of a held weapon, or null. */
    public static HaloMotions firstPersonMotions(ItemStack stack, boolean elite) {
        String id = modelId(stack);
        HaloModels.Entry entry = id == null ? null : HaloModels.entry(id);
        if (entry == null || entry.object() == null) {
            return null;
        }
        Map<String, String> moves = entry.object().firstPersonAnimation;
        HaloMotions own = HaloMotions.get(moves.get(elite ? "elite" : "spartan"));
        return own != null ? own : HaloMotions.get(moves.get("spartan"));
    }

    public static HaloComponents.WeaponState state(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof HaloWeaponItem weapon)) {
            return null;
        }
        return dev.halo3mc.arms.Guns.state(stack);
    }
}
