package dev.halo3mc.entity;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/** Everything of Halo's that Minecraft has to know as an entity. Somebody added to {@link HaloFactions} is here by himself, with his spawn egg. */
public final class HaloEntities {
    /**
     * The sizes are what other entities bump into, smaller than the machines, so that these fit where people do. What
     * the ground meets are their real hulls, and what shots meet their real shapes.
     */
    public static final EntityType<HaloVehicleEntity> WARTHOG = vehicle("warthog", 1.8f, 1.6f);
    public static final EntityType<HaloVehicleEntity> BANSHEE = vehicle("banshee", 2.0f, 1.8f);
    public static final EntityType<HaloVehicleEntity> GHOST = vehicle("ghost", 1.6f, 1.4f);
    public static final EntityType<HaloVehicleEntity> MONGOOSE = vehicle("mongoose", 1.2f, 1.3f);
    public static final EntityType<HaloVehicleEntity> CHOPPER = vehicle("chopper", 1.8f, 2.2f);
    public static final EntityType<HaloVehicleEntity> SCORPION = vehicle("scorpion", 3.2f, 2.2f);
    public static final EntityType<HaloVehicleEntity> WRAITH = vehicle("wraith", 3.0f, 2.1f);
    public static final EntityType<HaloVehicleEntity> HORNET = vehicle("hornet", 2.6f, 2.0f);
    public static final EntityType<HaloVehicleEntity> GAUSS_HOG = vehicle("gauss_hog", 2.4f, 1.9f);
    public static final EntityType<HaloVehicleEntity> PROWLER = vehicle("prowler", 3.4f, 2.1f);
    public static final EntityType<HaloVehicleEntity> ELEPHANT = vehicle("elephant", 13.6f, 11.6f);
    public static final EntityType<HaloVehicleEntity> SHADE = vehicle("shade", 3.2f, 3.6f);
    /** The Warthog's gun on a stand of its own: somebody can stand at it, or tear it off. */
    public static final EntityType<HaloVehicleEntity> TURRET = vehicle("warthog_turret", 1.0f, 1.1f);
    public static final EntityType<HaloVehicleEntity> PLASMA_TURRET = vehicle("plasma_turret", 1.0f, 1.1f);
    public static final EntityType<HaloVehicleEntity> MISSILE_TURRET = vehicle("missile_turret", 1.0f, 1.1f);

    public static final EntityType<dev.halo3mc.dropship.HaloDropship> PHANTOM = dropship("phantom");
    public static final EntityType<dev.halo3mc.dropship.HaloDropship> PELICAN = dropship("pelican");

    /** Its size is only where it is asked for; the hull is what people walk on and shoot at. */
    public static final EntityType<dev.halo3mc.scarab.HaloScarab> SCARAB = register(
            "scarab", EntityType.Builder.<dev.halo3mc.scarab.HaloScarab>of(
                            dev.halo3mc.scarab.HaloScarab::new, MobCategory.MISC)
                    .sized(1.0f, 1.0f).fireImmune().updateInterval(20).clientTrackingRange(32));

    public static final EntityType<HaloCorpse> CORPSE = register(
            "corpse", EntityType.Builder.<HaloCorpse>of(HaloCorpse::new, MobCategory.MISC)
                    .sized(0.7f, 0.4f).updateInterval(2).noSave().noSummon()
                    .clientTrackingRange(10));

    /** A bot in a match. */
    public static final EntityType<dev.halo3mc.match.Rival> RIVAL = register("rival",
            EntityType.Builder.<dev.halo3mc.match.Rival>of(dev.halo3mc.match.Rival::new, MobCategory.MISC)
                    .sized(HaloFactions.SPARTAN.hitboxWidth(), HaloFactions.SPARTAN.hitboxHeight()).eyeHeight(1.72f).updateInterval(1).noSave().noSummon()
                    .clientTrackingRange(16));

    /** A gun on the ground. */
    public static final EntityType<dev.halo3mc.combat.HaloGroundWeaponEntity> GROUND_WEAPON = register(
            "ground_weapon",
            EntityType.Builder.<dev.halo3mc.combat.HaloGroundWeaponEntity>of(
                    dev.halo3mc.combat.HaloGroundWeaponEntity::new, MobCategory.MISC)
                    .sized(0.98f, 0.98f).clientTrackingRange(6).updateInterval(20));

    /** Equipment that was let go of. */
    public static final EntityType<dev.halo3mc.combat.HaloGear> GEAR = register("gear",
            EntityType.Builder.<dev.halo3mc.combat.HaloGear>of(dev.halo3mc.combat.HaloGear::new, MobCategory.MISC)
                    .sized(0.4f, 0.35f).fireImmune().clientTrackingRange(10).updateInterval(1));

    /** What stands about in Halo's maps. */
    public static final EntityType<dev.halo3mc.arena.HaloProp> PROP = register("prop",
            EntityType.Builder.<dev.halo3mc.arena.HaloProp>of(dev.halo3mc.arena.HaloProp::new, MobCategory.MISC)
                    .sized(0.8f, 0.8f).fireImmune().clientTrackingRange(16).updateInterval(20));

    /** A pod out of orbit, with somebody in it or something for whoever gets there first. */
    public static final EntityType<dev.halo3mc.match.Pod> POD = register("pod", EntityType.Builder.<dev.halo3mc.match.Pod>of(dev.halo3mc.match.Pod::new, MobCategory.MISC)
            .sized(0.8f, 0.8f).fireImmune().clientTrackingRange(32).updateInterval(1));

    /** The place on a Scarab where whoever drives it stands. */
    public static final EntityType<HaloVehicleEntity> SCARAB_HELM = vehicle(dev.halo3mc.vehicle.Machines.HELM, 0.8f, 1.2f);

    private static final Map<String, EntityType<HaloMobEntity>> MOBS = new LinkedHashMap<>();
    private static final Map<String, EntityType<HaloVehicleEntity>> VEHICLES = new LinkedHashMap<>();

    static {
        for (HaloFactions faction : HaloFactions.values()) {
            MOBS.put(faction.id(), mob(faction));
        }
        VEHICLES.put("warthog", WARTHOG);
        VEHICLES.put("banshee", BANSHEE);
        VEHICLES.put("ghost", GHOST);
        VEHICLES.put("mongoose", MONGOOSE);
        VEHICLES.put("chopper", CHOPPER);
        VEHICLES.put("scorpion", SCORPION);
        VEHICLES.put("wraith", WRAITH);
        VEHICLES.put("hornet", HORNET);
        VEHICLES.put("gauss_hog", GAUSS_HOG);
        VEHICLES.put("prowler", PROWLER);
        VEHICLES.put("elephant", ELEPHANT);
        VEHICLES.put("shade", SHADE);
        VEHICLES.put("warthog_turret", TURRET);
        VEHICLES.put("plasma_turret", PLASMA_TURRET);
        VEHICLES.put("missile_turret", MISSILE_TURRET);
    }

    private HaloEntities() {}

    public static void registerAll() {
        for (EntityType<HaloMobEntity> type : MOBS.values()) {
            FabricDefaultAttributeRegistry.register(type, HaloMobEntity.createAttributes());
        }
        FabricDefaultAttributeRegistry.register(RIVAL, HaloMobEntity.createAttributes());
    }

    public static Map<String, EntityType<HaloMobEntity>> mobs() {
        return MOBS;
    }

    public static Map<String, EntityType<HaloVehicleEntity>> vehicles() {
        return VEHICLES;
    }

    /** Null when nobody is called that. */
    public static EntityType<HaloMobEntity> mob(String id) {
        return MOBS.get(id);
    }

    /** The UNSC's people come as creatures, so that a peaceful world can have them; everybody else as a monster. */
    private static EntityType<HaloMobEntity> mob(HaloFactions faction) {
        boolean hostile = faction.hostileToPlayer();
        EntityType.Builder<HaloMobEntity> builder = EntityType.Builder.<HaloMobEntity>of(
                        (type, level) -> new HaloMobEntity(type, level, faction),
                        hostile ? MobCategory.MONSTER : MobCategory.CREATURE)
                .sized(faction.hitboxWidth(), faction.hitboxHeight())
                .updateInterval(1) // they turn on their heel and leap; every third tick would cut the corners off that
                .clientTrackingRange(10);
        if (hostile) {
            builder.notInPeaceful();
        }
        return register(faction.id(), builder);
    }

    private static EntityType<HaloVehicleEntity> vehicle(String id, float width, float height) {
        return register(id, EntityType.Builder.<HaloVehicleEntity>of(
                        (type, level) -> new HaloVehicleEntity(type, level, id),
                        MobCategory.MISC)
                .sized(width, height)
                .updateInterval(1)
                .clientTrackingRange(10));
    }

    private static EntityType<dev.halo3mc.dropship.HaloDropship> dropship(String id) {
        return register(id, EntityType.Builder.<dev.halo3mc.dropship.HaloDropship>of(
                        (type, level) -> new dev.halo3mc.dropship.HaloDropship(type, level, id), MobCategory.MISC)
                .sized(6.0f, 3.0f).fireImmune().updateInterval(1).clientTrackingRange(24));
    }

    /** The ships that bring troops and machines, by name. */
    public static Map<String, EntityType<dev.halo3mc.dropship.HaloDropship>> dropships() {
        return Map.of("phantom", PHANTOM, "pelican", PELICAN);
    }

    private static <T extends net.minecraft.world.entity.Entity> EntityType<T> register(
            String path, EntityType.Builder<T> builder) {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE,
                Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, path));
        EntityType<T> type = builder.build(key);
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, key, type);
    }

    /** Its friends see somebody die, and whoever looked up to him is without a leader. */
    public static void onFactionDeath(ServerLevel level, HaloMobEntity dead, LivingEntity by) {
        for (HaloMobEntity friend : dev.halo3mc.mind.Field.of(level).friends(dead, 45.0)) {
            boolean led = friend.brain().followed(dead) || dead.getUUID().equals(friend.squadLeaderId());
            if (led || friend.distanceToSqr(dead) < 20.0 * 20.0 && friend.hasLineOfSight(dead)) {
                friend.brain().friendDied(dead, led, by);
            }
        }
    }
}
