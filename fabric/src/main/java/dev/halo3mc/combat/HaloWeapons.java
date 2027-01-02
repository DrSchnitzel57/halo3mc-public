package dev.halo3mc.combat;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.HaloDestruction;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.HaloVehicleItem;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Item registry for the full Halo 3 arsenal: 20 converted weapons plus two code-authored
 * fallbacks for weapons the retail extraction does not ship an item tag for (Spartan Laser's
 * sentry beam sibling and the Hunter's fuel rod cannon), 3 grenades, 7 faction spawn eggs and
 * 5 vehicle spawners (creative tab "Halo 3"). Also owns hitscan and projectile spawning.
 */
public final class HaloWeapons {
    public static final List<String> WEAPON_IDS = List.of(
            "assault_rifle", "battle_rifle", "smg", "magnum", "shotgun", "sniper_rifle",
            "spartan_laser", "rocket_launcher", "missile_pod", "flamethrower",
            "plasma_pistol", "plasma_rifle", "spiker", "mauler", "needler", "carbine",
            "beam_rifle", "brute_shot", "energy_sword", "gravity_hammer"
    );

    /** Code-authored additions implemented as fully working weapons (no retail item tag). */
    public static final List<String> BONUS_WEAPON_IDS =
            List.of("sentinel_beam", "fuel_rod_gun", "detached_turret", "plasma_cannon");

    /** What games are about. Nobody shoots with these, but they hit hard. */
    public static final List<String> BURDEN_IDS = List.of("flag", "oddball", "assault_bomb", "power_cell");

    public static final List<String> GRENADE_IDS = List.of("frag_grenade", "plasma_grenade", "spike_grenade",
            "firebomb_grenade");
    public static final List<String> VEHICLE_IDS =
            List.of("warthog", "banshee", "ghost", "mongoose", "chopper", "scorpion", "wraith", "hornet",
                    "gauss_hog", "prowler", "elephant", "shade");

    private static final Map<String, Item> ITEMS = new LinkedHashMap<>();
    private static final Map<String, Item> SPAWN_EGGS = new LinkedHashMap<>();
    private static final Map<String, Item> VEHICLE_ITEMS = new LinkedHashMap<>();

    private HaloWeapons() {}

    public static void registerAll() {
        if (!ITEMS.isEmpty()) return;
        for (String id : WEAPON_IDS) {
            registerItem(id, new HaloWeaponItem(id, new Item.Properties().stacksTo(1).setId(key(id))));
        }
        for (String id : BONUS_WEAPON_IDS) {
            registerItem(id, new HaloWeaponItem(id, new Item.Properties().stacksTo(1).setId(key(id))));
        }
        for (String id : BURDEN_IDS) {
            registerItem(id, new HaloWeaponItem(id, new Item.Properties().stacksTo(1).setId(key(id))));
        }
        for (String id : GRENADE_IDS) {
            registerItem(id, new HaloGrenadeItem(id, new Item.Properties().stacksTo(4).setId(key(id))));
        }
        for (String id : HaloEquipment.IDS) {
            registerItem(id, new HaloEquipmentItem(id, new Item.Properties().stacksTo(4).setId(key(id))));
        }
        for (String faction : HaloFactions.ids()) {
            EntityType<HaloMobEntity> type = HaloEntities.mobs().get(faction);
            ResourceKey<Item> eggKey = key(faction + "_spawn_egg");
            Item egg = new SpawnEggItem(new Item.Properties().spawns(type).setId(eggKey));
            Registry.register(BuiltInRegistries.ITEM, eggKey, egg);
            ITEMS.put(faction + "_spawn_egg", egg);
            SPAWN_EGGS.put(faction, egg);
        }
        Item scarab = new dev.halo3mc.scarab.ScarabEgg(false, new Item.Properties()
                .stacksTo(1).setId(key("scarab_spawn_egg")));
        registerItem("scarab_spawn_egg", scarab);
        SPAWN_EGGS.put("scarab", scarab);
        for (String vehicleId : VEHICLE_IDS) {
            ResourceKey<Item> vehicleKey = key(vehicleId + "_spawner");
            Item vehicleItem = new HaloVehicleItem(vehicleId, new Item.Properties().stacksTo(1).setId(vehicleKey));
            Registry.register(BuiltInRegistries.ITEM, vehicleKey, vehicleItem);
            ITEMS.put(vehicleId + "_spawner", vehicleItem);
            VEHICLE_ITEMS.put(vehicleId, vehicleItem);
        }
        registerItem("scarab_spawner", new dev.halo3mc.scarab.ScarabEgg(true, new Item.Properties().stacksTo(1).setId(key("scarab_spawner"))));
        // Deprecated alias kept for old-save compatibility: the detached turret shipped as a
        // `warthog_turret_spawner` item for one build before the portable `detached_turret` gun
        // replaced it. Registering the ID (but NOT adding it to ITEMS, so it stays out of the creative
        // tab) means a stray old stack still resolves to a real item instead of silently becoming air;
        // using one deploys a usable static gun. The portable gun is the only advertised source now.
        ResourceKey<Item> legacyTurretKey = key("warthog_turret_spawner");
        Registry.register(BuiltInRegistries.ITEM, legacyTurretKey,
                new HaloVehicleItem("warthog_turret", new Item.Properties().stacksTo(1).setId(legacyTurretKey)));
    }

    private static void registerItem(String id, Item item) {
        Registry.register(BuiltInRegistries.ITEM, key(id), item);
        ITEMS.put(id, item);
    }

    public static ResourceKey<Item> key(String path) {
        return ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, path));
    }

    public static Map<String, Item> all() {
        return Collections.unmodifiableMap(ITEMS);
    }

    public static Item get(String id) {
        return ITEMS.get(id);
    }

    public static Item weaponItem(String id) {
        Item item = ITEMS.get(id);
        return item;
    }

    /** Spawn one faction member at a position (used by commands, map loading and gametests). */
    /** Who somebody is after a promotion. */
    private static String promoted(String who) {
        String next = switch (who) {
            case "grunt" -> "grunt_major";
            case "grunt_major", "grunt_heavy" -> "grunt_ultra";
            case "jackal" -> "jackal_major";
            case "brute" -> "brute_major";
            case "brute_major" -> "brute_ultra";
            case "brute_ultra", "brute_bodyguard" -> "brute_captain";
            case "elite" -> "elite_major";
            default -> who;
        };
        return HaloEntities.mobs().containsKey(next) ? next : who;
    }

    public static HaloMobEntity spawnFaction(ServerLevel level, String faction, Vec3 pos) {
        return spawnFaction(level, faction, pos.x, pos.y, pos.z);
    }

    public static HaloMobEntity spawnFaction(ServerLevel level, String faction, double x, double y, double z) {
        EntityType<HaloMobEntity> type = HaloEntities.mobs().get(dev.halo3mc.combat.Skulls.on(level, dev.halo3mc.combat.Skulls.Skull.THUNDERSTORM) ? promoted(faction) : faction);
        if (type == null) return null;
        HaloMobEntity mob = type.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (mob == null) return null;
        mob.setPos(x, y, z);
        mob.equip();
        mob.setPersistenceRequired();
        // Surface a refused add: a false return means the level did NOT take the entity at
        // all (callers must not book it into any ledger). An ACCEPTED add into an unloaded
        // chunk lands in the entity storage and materialises on load — the same uuid — so
        // ledger owners treat "unresolved" as alive-offscreen, never as a failed spawn.
        if (!level.addFreshEntity(mob)) {
            return null;
        }
        return mob;
    }

    public static List<String> allWeaponIds() {
        List<String> ids = new ArrayList<>(WEAPON_IDS);
        ids.addAll(BONUS_WEAPON_IDS);
        return ids;
    }
}
