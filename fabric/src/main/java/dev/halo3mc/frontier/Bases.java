package dev.halo3mc.frontier;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloComponents;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Camps.Camp;
import dev.halo3mc.frontier.Camps.Thing;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.war.Wars;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** What a place turns into once it is ours: Marines behind sandbags, ammunition, a rack of guns, and a radio to call for more. */
public final class Bases {
    private static final String TAG = "halo3mc_base", MILITARY = "objects/gear/human/military/";
    /** What stands in every base, and what it is for. */
    private static final String[][] KIT = {{MILITARY + "hu_mil_radio_big/hu_mil_radio_big", "radio"}, {MILITARY + "h_ammo_crate_lg/h_ammo_crate_lg", "ammo"},
            {MILITARY + "crate_h_gun_rack_2/crate_h_gun_rack_2", "guns"}, {MILITARY + "generator_light/generator_flood", ""},
            {MILITARY + "antennae_mast/antennae_mast", ""}, {"objects/gear/human/residential/bunkbed/bunkbed", "rest"}};
    private static final int MOST = 6;
    /** Ticks between two times somebody helps himself to ammunition, and to a gun. */
    private static final int AMMO = 20 * 20, GUN = 20 * 60;
    private static final Map<UUID, Long> SERVED = new HashMap<>(), ARMED = new HashMap<>();

    /**
     * Something one can call for.
     *
     * @param ship  what the Pelican brings, by the name of its load
     * @param cost  orders it takes
     * @param level how well the base has to be kept
     */
    public record Order(String id, String title, String about, String ship, int cost, int level) {
    }

    public static final List<Order> ORDERS = List.of(
            new Order("marines", "Fireteam", "Six Marines who come with you.", "marines", 1, 1),
            new Order("mongoose", "Mongoose", "Small, fast, and room for one more.", "mongoose", 1, 1),
            new Order("warthog", "Warthog", "The M12, with its gun.", "warthog", 1, 1),
            new Order("odst", "ODST Squad", "Four of the best there are. They come with you.", "odst", 2, 2),
            new Order("gauss_hog", "Gauss Warthog", "For whoever comes with armor.", "gauss_hog", 2, 2),
            new Order("scorpion", "Scorpion", "The M808B main battle tank.", "scorpion", 3, 2),
            new Order("hornet", "Hornet", "For whoever comes from above.", "hornet", 3, 3));
    /** What a base can use, and what one of it is worth; nobody has to bring any. */
    public static final Map<Item, Integer> WORTH = worth();
    /** What an order is worth, and what has to have been brought for a base to be kept better. */
    public static final int ORDER = 32;
    public static final int[] KEPT = {0, 0, 256, 768};

    private static Map<Item, Integer> worth() {
        Map<Item, Integer> out = new java.util.LinkedHashMap<>();
        out.put(Items.IRON_INGOT, 4);
        out.put(Items.IRON_BLOCK, 36);
        out.put(Items.RAW_IRON, 4);
        out.put(Items.COPPER_INGOT, 1);
        out.put(Items.GOLD_INGOT, 8);
        out.put(Items.GOLD_BLOCK, 72);
        out.put(Items.REDSTONE, 1);
        out.put(Items.REDSTONE_BLOCK, 9);
        out.put(Items.QUARTZ, 2);
        out.put(Items.AMETHYST_SHARD, 2);
        out.put(Items.OBSIDIAN, 6);
        out.put(Items.EMERALD, 24);
        out.put(Items.DIAMOND, 40);
        out.put(Items.DIAMOND_BLOCK, 360);
        out.put(Items.NETHERITE_INGOT, 240);
        return out;
    }

    /** What is on the rack, by how well the base is kept. */
    public static final List<List<String>> GUNS = List.of(List.of("assault_rifle", "battle_rifle", "smg", "magnum", "shotgun"), List.of("sniper_rifle", "rocket_launcher"),
            List.of("spartan_laser", "missile_pod"));

    private Bases() {
    }

    // ------------------------------------------------------------------ what it looks like

    /** Brings what a base of its level has and is not there yet. */
    static void dress(ServerLevel level, Site s) {
        List<HaloProp> there = level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(s.at(), 80.0, 60.0, 80.0), p -> p.entityTags().contains(TAG));
        RandomSource random = level.getRandom();
        for (String[] thing : KIT) {
            if (there.stream().anyMatch(p -> p.what().equals("map:" + thing[0]))) {
                continue;
            }
            Vec3 at = room(level, s, 3.5, 8.0, thing[1].equals("rest") ? 1.6 : 1.1);
            if (at != null) {
                Vec3 in = s.at().subtract(at);
                HaloProp prop = HaloProp.set(level, "map:" + thing[0], at, new Quaternionf().rotationY((float) Math.atan2(-in.x, -in.z)), -1);
                prop.use(thing[1]);
                prop.addTag(TAG);
            }
        }
        for (int i = 0; i < s.level; i++) {
            String mark = TAG + "_" + i;
            if (there.stream().anyMatch(p -> p.entityTags().contains(mark))) {
                continue;
            }
            Camp post = Camps.get(i % 2 == 0 ? "post_1" : "post_2");
            if (post == null) {
                continue;
            }
            for (int k = 0; k < 8; k++) {
                int way = s.turn + i * 2 + i / 2 + k & 3; // across from one another first
                double far = 12.0 + k / 4 * 4.0;
                Vec3 at = s.at().add(Pitch.spin(new Vec3(0.0, 0.0, far), way));
                if (level(level, at, 3.0) > 2.0 || k < 7 && crowded(level, new Vec3(at.x, Pitch.ground(level, at.x, at.z), at.z), 3.2)) {
                    continue;
                }
                for (Entity e : Pitch.props(level, post, at, way + 3)) {
                    e.addTag(TAG);
                    e.addTag(mark);
                }
                for (Thing t : post.things()) {
                    if (t.name().equals("machinegun_turret")) {
                        HaloVehicleEntity gun = Dropships.machine(level, i == 2 ? "missile_turret" : "warthog_turret", Pitch.place(level, at, way + 3, t.at()), Pitch.spin(0.0f, way));
                        if (gun != null) {
                            gun.addTag(TAG);
                            gun.addTag(mark);
                        }
                    }
                }
                break;
            }
        }
        if (s.level >= 2 && random.nextBoolean() && level.getEntitiesOfClass(HaloVehicleEntity.class, AABB.ofSize(s.at(), 60.0, 30.0, 60.0), v -> !v.tearable()).isEmpty()) {
            Pitch.park(level, "warthog", s.at(), 14.0, 24.0);
        }
    }

    /** Takes away what the Marines had, when they have lost it. */
    static void strip(ServerLevel level, Site s) {
        for (Entity e : level.getEntities((Entity) null, AABB.ofSize(s.at(), 90.0, 60.0, 90.0), e -> e.entityTags().contains(TAG))) {
            if (e instanceof HaloProp p && !p.use().isEmpty()) {
                p.use("");
            }
            e.discard();
        }
    }

    /** How uneven the ground about a place is. */
    private static double level(ServerLevel level, Vec3 at, double reach) {
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (int i = 0; i < 9; i++) {
            double y = Pitch.ground(level, at.x + (i % 3 - 1) * reach, at.z + (i / 3 - 1) * reach);
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        return high - low;
    }

    private static boolean crowded(ServerLevel level, Vec3 at, double reach) {
        return !level.getEntities((Entity) null, AABB.ofSize(at.add(0.0, 1.0, 0.0), reach * 2.0, 2.4, reach * 2.0), e -> e instanceof HaloProp || e instanceof HaloVehicleEntity).isEmpty();
    }

    /** A free place on level ground, or null. */
    private static Vec3 room(ServerLevel level, Site s, double least, double most, double size) {
        for (int i = 0; i < 40; i++) {
            double a = level.getRandom().nextDouble() * Math.PI * 2.0, far = least + level.getRandom().nextDouble() * (most - least);
            double x = s.at().x + Math.cos(a) * far, z = s.at().z + Math.sin(a) * far;
            Vec3 at = new Vec3(x, Pitch.ground(level, x, z), z);
            if (level(level, at, size * 0.7) < 0.6 && !crowded(level, at, size)) {
                return at;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ keeping it

    static void tick(ServerLevel level, Frontier f, Site s, List<ServerPlayer> all) {
        long day = level.getOverworldClockTime() / Frontier.DAY;
        if (day != s.day) {
            s.orders = Math.min(MOST, s.orders + s.level);
            s.day = day;
            f.changed();
        }
        double far = all.stream().mapToDouble(p -> s.far(p.position())).min().orElse(1.0e9);
        s.near = far < 90.0 ? s.near + 1 : 0;
        if (far < 20.0) {
            Rest.seen(level, all);
        }
        int want = 3 + s.level * 2;
        if (--s.relief <= 0 && s.friends.size() <= want / 2 && far < 130.0 && s.assault == null) {
            s.relief = 2 * 5;
            if (Frontier.enemies(level, s, 60.0).isEmpty() && relieve(level, f, s, want - s.friends.size())) {
                s.relief = 2 * 90;
            }
        }
        if (s.assault == null && s.near > 2 * 60 && level.getGameTime() >= s.calm && HaloSettings.naturalSpawns() && level.getDifficulty() != Difficulty.PEACEFUL
                && Wars.in(level).stream().noneMatch(w -> w.near(s.at()))) {
            attack(level, s);
        }
    }

    static void attack(ServerLevel level, Site s) {
        s.assault = new Assault(level, s);
        for (ServerPlayer p : level.players()) {
            if (s.known.contains(p.getUUID())) {
                FrontierNet.happens(p, "attack", s);
            }
        }
    }

    /** Where one of its garrison stands. */
    private static Vec3 post(ServerLevel level, Site s) {
        for (int i = 0; i < 12; i++) {
            double a = level.getRandom().nextDouble() * Math.PI * 2.0, far = 5.0 + level.getRandom().nextDouble() * 9.0;
            double x = s.at().x + Math.cos(a) * far, z = s.at().z + Math.sin(a) * far, y = Pitch.ground(level, x, z);
            if (Math.abs(y - s.middle.getY()) < 5.0) {
                return new Vec3(x, y, z);
            }
        }
        return s.at();
    }

    /** Marines for the garrison, by Pelican when one can land. @return whether some are on their way */
    private static boolean relieve(ServerLevel level, Frontier f, Site s, int many) {
        int n = Math.min(6, many);
        java.util.function.Consumer<HaloMobEntity> briefing = mob -> {
            s.friends.add(mob.getUUID());
            mob.order(post(level, s));
            f.changed();
        };
        if (++s.tried < 4) {
            Vec3 zone = Dropships.zone(level, s.at(), 16.0, 34.0);
            List<HaloDropship.Trooper> troops = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                troops.add(new HaloDropship.Trooper(Squads.MARINES.get(i % Squads.MARINES.size()), ""));
            }
            if (zone != null && Dropships.send(level, "pelican", Team.UNSC, zone, level.getRandom().nextFloat() * 360.0f, new Dropships.Load(troops, List.of(), "", false), 40,
                    briefing) != null) {
                s.tried = 0;
                return true;
            }
            return false;
        }
        s.tried = 0;
        for (int i = 0; i < n; i++) {
            Vec3 at = post(level, s);
            HaloMobEntity mob = Squads.set(level, new Squads.Post(Squads.MARINES.get(i % Squads.MARINES.size()), "", at.subtract(s.at()).multiply(1, 0, 1), 0.0f), s.at(), 0);
            if (mob != null) {
                briefing.accept(mob);
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ what one can do there

    /** The base somebody stands in, or null. */
    static Site here(ServerPlayer p) {
        return p.level() instanceof ServerLevel level ? Frontier.of(level).nearest(p.position(), 45.0, s -> s.ours()) : null;
    }

    /** Whether it is too soon for somebody to be served again; another world's clock says nothing about that. */
    private static boolean waits(Map<UUID, Long> last, ServerPlayer p, long now, int least) {
        long since = now - last.getOrDefault(p.getUUID(), Long.MIN_VALUE / 2);
        return since >= 0 && since < least;
    }

    /** Somebody puts a hand on something. */
    public static void use(ServerPlayer p, HaloProp prop) {
        ServerLevel level = (ServerLevel) p.level();
        long now = level.getGameTime();
        if (prop.use().startsWith(dev.halo3mc.arena.Stake.USE)) {
            if (dev.halo3mc.forge.Forge.may(p)) {
                FrontierNet.stake(p, prop.getId());
            }
            return;
        }
        if (prop.use().equals(dev.halo3mc.story.Recorders.USE)) {
            dev.halo3mc.story.Recorders.take(p, prop);
            return;
        }
        if (prop.use().startsWith(dev.halo3mc.combat.Skulls.USE)) {
            dev.halo3mc.combat.Skulls.take(p, prop);
            return;
        }
        switch (prop.use()) {
            case "search" -> {
                prop.use("");
                boolean theirs = prop.what().contains("/covenant/");
                LootTable table = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                        Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, theirs ? "site/covenant" : "site/unsc")));
                LootParams with = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, prop.position()).create(LootContextParamSets.CHEST);
                Vec3 out = p.position().subtract(prop.position()).multiply(1, 0, 1).normalize().scale(0.16);
                table.getRandomItems(with).forEach(stack -> {
                    var item = new net.minecraft.world.entity.item.ItemEntity(level, prop.getX(), prop.getBoundingBox().maxY + 0.1, prop.getZ(), full(stack));
                    item.setDeltaMovement(out.x, 0.2, out.z);
                    item.setDefaultPickUpDelay();
                    level.addFreshEntity(item);
                });
                FrontierNet.sound(p, "search");
            }
            case "ammo" -> {
                if (here(p) == null) {
                    return;
                }
                if (waits(SERVED, p, now, AMMO)) {
                    FrontierNet.happens(p, "ammo_wait", null);
                    return;
                }
                SERVED.put(p.getUUID(), now);
                supply(p);
                FrontierNet.happens(p, "ammo", null);
            }
            case "rest" -> Rest.lie(p, prop);
            case "guns", "radio" -> {
                Site s = here(p);
                if (s != null) {
                    FrontierNet.open(p, prop.use(), s);
                }
            }
            default -> dev.halo3mc.story.Saga.uses(p, prop);
        }
    }

    /** Guns come out of a crate with their magazines full. */
    private static ItemStack full(ItemStack stack) {
        if (stack.getItem() instanceof HaloWeaponItem) {
            stack.set(HaloComponents.WEAPON_STATE, dev.halo3mc.arms.Guns.full(stack));
        }
        return stack;
    }

    public static void give(ServerPlayer p, ItemStack stack) {
        if (!p.getInventory().add(stack) && !stack.isEmpty()) {
            p.level().addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(p.level(), p.getX(), p.getEyeY() - 0.3, p.getZ(), stack));
        }
    }

    /** Fills up every gun somebody has, and his grenades. */
    static void supply(ServerPlayer p) {
        var bag = p.getInventory();
        for (int i = 0; i < bag.getContainerSize(); i++) {
            full(bag.getItem(i));
        }
        Item frag = HaloWeapons.get("frag_grenade");
        int has = frag == null ? 4 : bag.countItem(frag);
        if (has < 4) {
            give(p, new ItemStack(frag, 4 - has));
        }
    }

    /** Takes a gun off the rack. */
    static void arm(ServerPlayer p, String gun) {
        Site s = here(p);
        long now = p.level().getGameTime();
        if (s == null) {
            return;
        }
        boolean kept = false;
        for (int i = 0; i < Math.min(s.level, GUNS.size()); i++) {
            kept |= GUNS.get(i).contains(gun);
        }
        if (!kept) {
            return;
        }
        if (waits(ARMED, p, now, GUN)) {
            FrontierNet.happens(p, "gun_wait", null);
            return;
        }
        ItemStack stack = HaloGroundWeaponEntity.freshStack(gun);
        if (!stack.isEmpty()) {
            ARMED.put(p.getUUID(), now);
            give(p, stack);
        }
    }

    /** Somebody hands over what a base can use of one thing he carries. @return what is wrong with that, or null */
    static String supply(ServerPlayer p, String id) {
        Site s = here(p);
        Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
        Integer worth = WORTH.get(item);
        if (s == null || worth == null) {
            return "nowhere";
        }
        int need = Math.max((MOST - s.orders) * ORDER - s.bank, s.level < 3 ? KEPT[3] - s.given : 0);
        if (need <= 0) {
            return "full";
        }
        int left = Mth.positiveCeilDiv(need, worth), took = 0;
        var bag = p.getInventory();
        for (int i = 0; i < bag.getContainerSize() && left > 0; i++) {
            ItemStack stack = bag.getItem(i);
            if (stack.is(item)) {
                int n = Math.min(left, stack.getCount());
                stack.shrink(n);
                left -= n;
                took += n;
            }
        }
        if (took == 0) {
            return "none";
        }
        s.given = Math.min(KEPT[3], s.given + took * worth);
        s.bank += took * worth;
        while (s.bank >= ORDER && s.orders < MOST) {
            s.bank -= ORDER;
            s.orders++;
        }
        s.bank = Math.min(s.bank, ORDER - 1);
        for (int i = 3; i > s.level; i--) {
            if (s.given >= KEPT[i]) {
                s.level = i;
                dress(p.level(), s);
                FrontierNet.happens(p, "stronger", s);
            }
        }
        Frontier.of(p.level()).changed();
        return null;
    }

    /** Calls for something by radio. @return what is wrong with that, or null */
    static String call(ServerPlayer p, String what) {
        Site s = here(p);
        Order order = ORDERS.stream().filter(o -> o.id.equals(what)).findFirst().orElse(null);
        if (s == null || order == null) {
            return "nowhere";
        }
        ServerLevel level = (ServerLevel) p.level();
        if (s.level < order.level || s.orders < order.cost) {
            return "orders";
        }
        if (s.fighting() && !order.id.equals("marines") && !order.id.equals("odst")) {
            return "hot";
        }
        Vec3 zone = Dropships.zone(level, p.position().add(p.getLookAngle().multiply(1, 0, 1).normalize().scale(14.0)), 0.0, 24.0);
        boolean follow = order.id.equals("marines") || order.id.equals("odst");
        HaloDropship ship = zone == null ? null : Dropships.send(level, "pelican", Team.UNSC, zone, level.getRandom().nextFloat() * 360.0f, Loads.of("pelican", order.ship), 60, mob -> {
            if (follow) {
                mob.join(p);
            } else {
                s.friends.add(mob.getUUID());
                mob.order(post(level, s));
            }
        });
        if (ship == null) {
            return "zone";
        }
        s.orders -= order.cost;
        Frontier.of(level).changed();
        return null;
    }
}
