package dev.halo3mc.combat;

import java.util.List;
import java.util.Set;

import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import net.minecraft.world.level.storage.loot.functions.SetComponentsFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;
import net.minecraft.world.level.storage.loot.providers.number.ints.ConstantValue;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.combat.HaloWeapons;

/**
 * Once in a while a chest in one of Minecraft's more dangerous places has a heavy gun in it, loaded. How often is ours to
 * say; Halo has no chests. Whatever else is in the chest stays as it is.
 */
public final class HaloChestLoot {

    /** How likely one is in a chest. */
    public static final float HEAVY_CHANCE = 0.04f;

    /** How often it is one of the first kind rather than of the second. */
    public static final int HEAVY_WEIGHT = 65;
    public static final int RARE_WEIGHT = 35;

    public static final List<String> HEAVY_WEAPONS =
            List.of("rocket_launcher", "spartan_laser", "fuel_rod_gun");
    public static final List<String> RARE_WEAPONS =
            List.of("missile_pod", "flamethrower", "brute_shot");

    public static final Set<ResourceKey<LootTable>> AUTHORISED_TABLES = Set.of(
            table("village/village_weaponsmith"),
            table("ancient_city"),
            table("bastion_other"),
            table("bastion_treasure"),
            table("desert_pyramid"),
            table("jungle_temple"),
            table("nether_bridge"),
            table("stronghold_corridor"),
            table("stronghold_crossing"),
            table("stronghold_library"),
            table("abandoned_mineshaft"));

    private static boolean registered;

    private HaloChestLoot() {
    }

    private static ResourceKey<LootTable> table(String id) {
        return ResourceKey.create(Registries.LOOT_TABLE,
                Identifier.fromNamespaceAndPath("minecraft", "chests/" + id));
    }

    public static synchronized void init() {
        if (registered) {
            return;
        }
        registered = true;
        LootTableEvents.MODIFY.register(HaloChestLoot::modify);
    }

    static void modify(ResourceKey<LootTable> key, LootTable.Builder table,
                               net.fabricmc.fabric.api.loot.v3.LootTableSource source,
                               net.minecraft.core.HolderLookup.Provider registries) {
        if (!AUTHORISED_TABLES.contains(key)) {
            return;
        }
        table.withPool(heavyPoolBuilder());
    }

    static LootPool.Builder heavyPoolBuilder() {
        return heavyPoolBuilder(HaloWeapons::weaponItem);
    }

    static LootPool.Builder heavyPoolBuilder(
            java.util.function.Function<String, net.minecraft.world.item.Item> itemLookup) {
        LootPool.Builder pool = LootPool.lootPool()
                .setRolls(Holder.direct(new ConstantValue(1)))
                .when(LootItemRandomChanceCondition.randomChance(HEAVY_CHANCE));
        for (String id : HEAVY_WEAPONS) {
            if (itemLookup.apply(id) != null) {
                pool.add(weaponEntry(id, HEAVY_WEIGHT, itemLookup));
            }
        }
        for (String id : RARE_WEAPONS) {
            if (itemLookup.apply(id) != null) {
                pool.add(weaponEntry(id, RARE_WEIGHT, itemLookup));
            }
        }
        return pool;
    }

    /** @param itemLookup what a gun's name stands for; those it does not know are left out */
    static LootPool heavyPool(
            java.util.function.Function<String, net.minecraft.world.item.Item> itemLookup) {
        return heavyPoolBuilder(itemLookup).build();
    }

    private static LootPoolEntryContainer.Builder<?> weaponEntry(String weaponId, int weight,
            java.util.function.Function<String, net.minecraft.world.item.Item> itemLookup) {
        HaloComponents.WeaponState state = HaloWeaponBundles.dropState(weaponId, -1);
        return LootItem.lootTableItem(itemLookup.apply(weaponId))
                .setWeight(weight)
                .apply(SetComponentsFunction.setComponent(HaloComponents.WEAPON_STATE, state));
    }
}
