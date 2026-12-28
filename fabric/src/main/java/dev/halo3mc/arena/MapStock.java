package dev.halo3mc.arena;

import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.combat.HaloEquipment;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/**
 * Keeps one of Halo's maps stocked: weapons, equipment, grenades, power-ups, vehicles and crates stand where Bungie put
 * them, and come back as long after somebody took them as Bungie said.
 */
public final class MapStock {
    private static final String TAG = "halo3mc_spot_";
    /** Kit paths and what the game calls the item or vehicle. */
    private static final Map<String, String> VEHICLES = Map.ofEntries(Map.entry("warthog", "warthog"), Map.entry("mongoose", "mongoose"),
            Map.entry("ghost", "ghost"), Map.entry("banshee", "banshee"), Map.entry("brute_chopper", "chopper"), Map.entry("wraith", "wraith"),
            Map.entry("scorpion", "scorpion"), Map.entry("hornet", "hornet"), Map.entry("mauler", "prowler"), Map.entry("behemoth", "elephant"),
            Map.entry("shade", "shade"), Map.entry("machinegun_turret", "warthog_turret"), Map.entry("plasma_cannon", "plasma_turret"),
            Map.entry("missile_pod", "missile_turret"));
    private static final Map<String, String> GEAR = Map.of("bubbleshield", "bubble_shield", "powerdrain", "power_drainer", "regenerator", "regenerator",
            "tripmine", "trip_mine", "gravlift", "grav_lift", "instantcover", "deployable_cover", "superflare", "flare", "jammer", "radar_jammer",
            "autoturret", "auto_turret", "invincibility", "invincibility");

    /** One place something belongs. */
    private static final class Spot {
        final int number;
        final Thing thing;
        Entity here;
        /** The tick it is due again, 0 while it is there. */
        long due;
        boolean looked;

        Spot(int number, Thing thing) {
            this.number = number;
            this.thing = thing;
        }
    }

    private static final Map<ServerLevel, MapStock> STOCKS = new WeakHashMap<>();
    private final ServerLevel level;
    private final Map<Integer, Spot> spots = new HashMap<>();
    private Predicate<Thing> wanted = t -> true;
    /** What is not there, because the scripts of a level have not brought it yet or have taken it away. */
    private final java.util.Set<Integer> away = new java.util.TreeSet<>();
    private final MapThings things;

    private MapStock(ServerLevel level, MapThings things) {
        this.level = level;
        this.things = things;
        for (int i = 0; i < things.things.size(); i++) {
            Thing t = things.things.get(i);
            if (stands(t) || things.hung.containsKey(i)) {
                spots.put(i, new Spot(i, t));
            }
        }
        resetScript();
    }

    /** Restore the initial script visibility before replaying a mission. */
    public void resetScript() {
        away.clear();
        for (Spot spot : spots.values()) {
            var call = spot.thing.called();
            if (call != null && call.waits()) {
                away.add(spot.number);
            }
        }
    }

    /** Null for a level that is not one of Halo's maps. */
    public static MapStock of(ServerLevel level) {
        MapThings things = Arenas.things(level);
        return things == null ? null : STOCKS.compute(level, (l, s) -> s == null || s.things != things ? new MapStock(l, things) : s);
    }

    /** Whether it is a thing of its own rather than part of the scenery or a mark for a match. */
    static boolean stands(Thing t) {
        String name = t.name();
        return switch (t.kind()) {
            case "weapons", "equipment", "vehicles", "machines", "controls", "effect scenery", "giants" -> true;
            case "scenery" -> !name.contains("respawn_") && !name.contains("spawn_point") && !name.endsWith("_zone");
            // The boxes and walls of the map editor wait high above the map.
            case "crates" -> !name.matches("(box|wall)_x*[lms]") && !name.contains("spawn_point") && !name.endsWith("_area") && !name.endsWith("_static")
                    && !name.startsWith("nutblocker");
            default -> false;
        };
    }

    /**
     * Puts out what a match wants, or everything again when it is over.
     *
     * @param file     the rules, null after a match
     * @param guns     which weapon lies where another one would, by their names in the files; null for as they are
     * @param rides    the same for vehicles
     * @param grenades whether any grenades lie about
     */
    public void match(dev.halo3mc.match.MatchFile file, Map<String, String> guns, Map<String, String> rides, boolean grenades) {
        weapons = file == null ? null : guns;
        vehicles = file == null ? null : rides;
        names = file;
        only(t -> !(t.kind().equals("weapons") && weapons != null && other(weapons, t.what(), names.weaponNames).isEmpty())
                && !(t.kind().equals("vehicles") && vehicles != null && other(vehicles, t.what(), names.vehicleNames).isEmpty())
                && (grenades || !t.name().endsWith("_grenade")));
        restock();
    }

    private Map<String, String> weapons;
    private Map<String, String> vehicles;
    private dev.halo3mc.match.MatchFile names;

    /** What lies there instead of something, by the kit's path; empty for nothing. */
    private static String other(Map<String, String> table, String what, Map<String, String> paths) {
        for (Map.Entry<String, String> e : paths.entrySet()) {
            if (e.getValue().equals(what) && table.containsKey(e.getKey())) {
                String to = table.get(e.getKey());
                if ("random".equals(to)) {
                    List<String> any = paths.entrySet().stream().filter(p -> !p.getKey().contains("turret") && !p.getKey().equals("golf_club") && !p.getKey().equals("flamethrower")
                            && !p.getKey().equals("missile_pod")).map(Map.Entry::getValue).toList();
                    return any.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(any.size()));
                }
                return paths.getOrDefault(to, "");
            }
        }
        return what;
    }

    /** Which things this match has; a sandbox has them all. */
    void only(Predicate<Thing> which) {
        wanted = which;
        for (Spot s : spots.values()) {
            if (!which.test(s.thing) && s.here != null) {
                s.here.discard();
                s.here = null;
            }
        }
    }

    /** Everything back in its place at once, and nothing else lying about. */
    public void restock() {
        List<Entity> old = new java.util.ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ItemEntity || e instanceof HaloProp || e instanceof HaloVehicleEntity || e instanceof dev.halo3mc.combat.HaloGear) {
                old.add(e);
            }
        }
        old.forEach(Entity::discard);
        for (Spot s : spots.values()) {
            s.here = null;
            s.due = level.getGameTime();
            s.looked = true;
        }
    }

    void tick() {
        long now = level.getGameTime();
        if (now % 10 != 0) {
            return;
        }
        for (Spot s : spots.values()) {
            if (s.thing.kind().equals("sky") || !wanted.test(s.thing) || away.contains(s.number) || !level.isPositionEntityTicking(BlockPos.containing(s.thing.at()))) {
                continue;
            }
            if (s.here != null && s.here.isRemoved() && !s.here.getRemovalReason().shouldDestroy() && s.here.position().distanceToSqr(s.thing.at()) < 200 * 200) {
                s.here = null; // only out of sight for a while
                s.looked = false;
            }
            if (!s.looked) {
                // What was there when the world was last open is there still.
                s.looked = true;
                List<Entity> old = level.getEntities((Entity) null, AABB.ofSize(s.thing.at(), 400, 400, 400), e -> e.entityTags().contains(TAG + s.number));
                s.here = old.isEmpty() ? null : old.getFirst();
                s.due = s.here == null ? now : 0;
            }
            if (s.here != null && !gone(s)) {
                continue;
            }
            if (s.here != null) {
                s.here = null;
                // Without a time of its own a thing stays gone, as crates do in Halo, until the map is put in order.
                s.due = s.thing.every() > 0 ? now + s.thing.every() * 20L : s.thing.kind().equals("weapons") || s.thing.kind().equals("equipment")
                        ? now + 600 : Long.MAX_VALUE;
            }
            if (now >= s.due) {
                s.here = make(s);
                s.due = s.here == null ? Long.MAX_VALUE : 0;
            }
        }
    }

    // ------------------------------------------------------------------ for the scripts of a level

    /** The numbers of all that is called so, or lies in a folder called so. */
    public List<Integer> called(String name, boolean folder) {
        return spots.values().stream().filter(s -> s.thing.called() != null && (folder ? s.thing.called().folder() : s.thing.called().name()).equals(name))
                .map(s -> s.number).sorted().toList();
    }

    public Thing thing(int number) {
        return spots.get(number).thing;
    }

    /** What stands there, or null while nobody is near enough for it to. */
    public Entity here(int number) {
        Spot s = spots.get(number);
        if (s.here == null || s.here.isRemoved()) {
            return null;
        }
        return s.here;
    }

    /** All devices one switch moves. */
    public List<Integer> moved(int group) {
        return spots.values().stream().filter(s -> s.thing.called() != null && s.thing.called().position() == group).map(s -> s.number).toList();
    }

    /** Brings something, or puts it there anew. */
    public void bring(int number) {
        Spot s = spots.get(number);
        if (away.remove(number) || here(number) == null) {
            s.due = level.getGameTime();
            s.looked |= s.here != null;
        }
    }

    public void take(int number) {
        Spot s = spots.get(number);
        away.add(number);
        if (s.here != null) {
            s.here.discard();
            s.here = null;
        }
        s.due = level.getGameTime();
    }

    public java.util.Set<Integer> away() {
        return away;
    }

    public void away(java.util.Collection<Integer> numbers) {
        away.clear();
        away.addAll(numbers);
    }

    private boolean gone(Spot s) {
        if (s.here.isRemoved()) {
            return true;
        }
        // A vehicle that has been driven off counts as taken; it comes again when nobody is near where it belongs.
        return s.here instanceof HaloVehicleEntity && s.here.distanceToSqr(s.thing.at()) > 20 * 20;
    }

    private Entity make(Spot s) {
        Entity e = switch (s.thing.kind()) {
            case "weapons" -> weapon(s.thing);
            case "equipment" -> equipment(s);
            case "vehicles" -> vehicle(s);
            case "giants" -> giant(s.thing);
            default -> HaloProp.set(level, s.thing.look(), s.thing.at(), s.thing.turn(), s.number);
        };
        if (e != null) {
            e.addTag(TAG + s.number);
        }
        return e;
    }

    /** Something out of a map somebody built, by the names the kit has for it, so that a match can put other things in its place. */
    static Thing known(Thing t) {
        int cut = t.what().indexOf(':');
        if (cut < 0) {
            return t;
        }
        String id = t.what().substring(cut + 1), what = t.what(), variant = "";
        if (t.kind().equals("weapons")) {
            what = Arms.get().ids().getOrDefault(id, what);
        } else if (t.kind().equals("vehicles")) {
            variant = id.equals("gauss_hog") ? "gauss" : "";
            String own = variant.isEmpty() ? id : "warthog";
            for (Map.Entry<String, String> e : VEHICLES.entrySet()) {
                if (e.getValue().equals(own)) {
                    what = own.endsWith("_turret") ? "objects/weapons/turret/" + e.getKey() + "/" + e.getKey() : "objects/vehicles/" + e.getKey() + "/" + e.getKey();
                }
            }
        }
        return new Thing(what, t.kind(), t.at(), t.turn(), t.size(), variant, t.games(), t.even(), t.team(), t.order(), t.least(), t.most(), t.every(), t.gone(), t.channel(), t.shape(), t.wide(), t.deep(),
                t.up(), t.down(), t.called());
    }

    private Entity weapon(Thing t) {
        return weapon(level, t, weapons == null ? t.what() : other(weapons, t.what(), names.weaponNames));
    }

    /** Lays down a gun or a piece of equipment that belongs to no level. */
    static void lay(ServerLevel level, Thing t) {
        if (t.kind().equals("weapons")) {
            weapon(level, t, t.what());
        } else {
            Item item = t.name().endsWith("_grenade") ? HaloWeapons.get(t.name()) : gear(t.name());
            if (item != null) {
                lay(level, new ItemStack(item), t);
            }
        }
    }

    private static Entity weapon(ServerLevel level, Thing t, String what) {
        String id = null;
        for (Map.Entry<String, String> known : Arms.get().ids().entrySet()) {
            if (known.getValue().equals(what) && HaloWeapons.weaponItem(known.getKey()) != null) {
                id = known.getKey();
                break;
            }
        }
        return id == null ? null : lay(level, HaloGroundWeaponEntity.freshStack(id), t);
    }

    private static Entity lay(ServerLevel level, ItemStack stack, Thing t) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        HaloGroundWeaponEntity e = HaloGroundWeaponEntity.create(level, t.at().x, t.at().y, t.at().z, stack, HaloGroundWeaponEntity.MODE_LOOT, null, t.yaw());
        if (!Wilds.is(level)) {
            e.lie(t.turn()); // there it lies as it falls: nobody has set it down by hand
        }
        level.addFreshEntity(e);
        return e;
    }

    /** What the kit calls a piece of equipment as the item it is here, or null. */
    public static Item gear(String name) {
        String id = GEAR.get(name.replace("_equipment", ""));
        return id == null ? null : HaloWeapons.get(id);
    }

    private Entity equipment(Spot s) {
        String name = s.thing.name();
        if (name.startsWith("item:")) {
            Item own = HaloWeapons.get(name.substring(5));
            return own == null ? null : lay(level, new ItemStack(own), s.thing);
        }
        if (name.startsWith("powerup_")) {
            return HaloProp.set(level, s.thing.look(), s.thing.at(), s.thing.turn(), s.number);
        }
        Item item = name.endsWith("_grenade") ? HaloWeapons.get(name) : gear(name);
        return item == null ? null : lay(level, new ItemStack(item), s.thing);
    }

    /** A Scarab that nobody is aboard of, for whoever gets to its screens first. */
    private Entity giant(Thing t) {
        dev.halo3mc.scarab.HaloScarab scarab = dev.halo3mc.scarab.Scarabs.stand(level, t.at().x, t.at().z, t.yaw());
        if (scarab != null) {
            scarab.take(null);
        }
        return scarab;
    }

    /** What the kit calls a vehicle as the game has it, or null. */
    public static String ride(String name, String variant) {
        String id = VEHICLES.get(name);
        return "warthog".equals(id) && variant.equals("gauss") ? "gauss_hog" : id;
    }

    private Entity vehicle(Spot s) {
        String what = vehicles == null ? s.thing.what() : other(vehicles, s.thing.what(), names.vehicleNames);
        String id = ride(what.substring(what.lastIndexOf('/') + 1), s.thing.variant());
        if (id == null) {
            return HaloProp.set(level, s.thing.look(), s.thing.at(), s.thing.turn(), s.number);
        }
        EntityType<HaloVehicleEntity> type = HaloEntities.vehicles().get(id);
        HaloVehicleEntity v = type == null ? null : type.create(level, EntitySpawnReason.COMMAND);
        if (v == null) {
            return null;
        }
        v.snapTo(s.thing.at().x, s.thing.at().y + 0.1, s.thing.at().z, s.thing.yaw(), 0.0f);
        level.addFreshEntity(v);
        return v;
    }
}
