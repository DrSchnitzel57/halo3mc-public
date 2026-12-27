package dev.halo3mc.match;

import dev.halo3mc.arena.Chart;
import dev.halo3mc.arena.Field;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Camps;
import dev.halo3mc.frontier.Pitch;
import dev.halo3mc.frontier.Squads;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Everything there is to find on wide land. It is written down first and only really stands where somebody is near; what has
 * been taken from it is remembered.
 */
final class Stash {
    /** What sort of a place it is, from a crate in the grass to what the Covenant holds. */
    enum Sort { CACHE, CAMP, BASE, MACHINE, SUPPLY }

    /** Within so many blocks of somebody a place stands, and beyond so many it is written down again. */
    private static final double NEAR = 135.0, FAR = 175.0;
    private static final List<String> SOME = List.of("assault_rifle", "assault_rifle", "smg", "smg", "magnum", "magnum", "plasma_rifle", "spiker", "needler", "plasma_pistol"),
            GOOD = List.of("battle_rifle", "battle_rifle", "carbine", "shotgun", "mauler", "brute_shot"),
            BEST = List.of("sniper_rifle", "beam_rifle", "rocket_launcher", "energy_sword", "gravity_hammer", "spartan_laser", "fuel_rod_gun"),
            GEAR = List.of("bubble_shield", "regenerator", "power_drainer", "trip_mine", "grav_lift", "deployable_cover");
    private static final String ARMY = "objects/gear/human/military/", THEIRS = "objects/gear/covenant/military/";
    /** What guns lie beside in the open, ours and theirs. */
    private static final List<String> BOXES = List.of(ARMY + "h_ammo_crate_lg/h_ammo_crate_lg", ARMY + "crate_packing/crate_packing@open", ARMY + "h_ammo_crate_sm/h_ammo_crate_sm",
            "objects/gear/human/medical/medical_crate/medical_crate", "objects/gear/human/industrial/crate_multi_single/crate_multi_single", THEIRS + "crate_space/crate_space", THEIRS + "crate_space_small/crate_space_small",
            THEIRS + "cov_food_rations/cov_food_rations");
    private static final List<String> CAMPS = List.of("wreck_1", "wreck_2", "wreck_3", "wreck_4", "wreck_5", "store_1", "nest_1", "nest_2", "phantom_1", "phantom_2", "camp_1", "camp_2", "camp_4", "tower_7"),
            BASES = List.of("tower_1", "tower_2", "gun_2", "camp_5", "nest_2");
    private static final List<String> RIDES = List.of("warthog", "mongoose", "ghost", "warthog", "mongoose", "brute_chopper", "warthog", "ghost", "mongoose", "banshee", "gauss_hog", "prowler", "wraith", "hornet");

    /** Something that lies there, as a stack to begin with and as a thing while it is there. */
    private static final class Lies {
        ItemStack stack;
        final Vec3 off;
        Entity thing;

        Lies(ItemStack stack, Vec3 off) {
            this.stack = stack;
            this.off = off;
        }
    }

    /** One place. */
    static final class Spot {
        final Sort sort;
        final String what;
        Vec3 at;
        final int turn;
        final List<Lies> lies = new ArrayList<>();
        /** What does not go away: crates and walls. */
        private List<Entity> stands = List.of();
        /** Those who hold it, and how many of them are left. */
        private final List<HaloMobEntity> people = new ArrayList<>();
        int left;
        boolean there;
        private HaloVehicleEntity machine;
        private float yaw;
        /** Whether nobody holds it any more. */
        boolean fell;

        Spot(Sort sort, String what, Vec3 at, int turn) {
            this.sort = sort;
            this.what = what;
            this.at = at;
            this.turn = turn;
        }

        boolean empty() {
            return lies.isEmpty();
        }
    }

    private final ServerLevel level;
    private final Field field;
    private final Random random;
    final List<Spot> spots = new ArrayList<>();

    Stash(ServerLevel level, Field field, Random random) {
        this.level = level;
        this.field = field;
        this.random = random;
    }

    // ------------------------------------------------------------------ writing it all down

    /** @param people how many it has to be enough for */
    void plan(int people, boolean bases) {
        int n = !bases ? 0 : people <= 24 ? 3 : people <= 60 ? 5 : 7;
        double start = random.nextDouble() * Math.PI * 2.0;
        for (int i = 0; i < n; i++) {
            Vec3 at = place(field.x + Math.cos(start + i * Math.PI * 2.0 / n) * field.reach * 0.52, field.z + Math.sin(start + i * Math.PI * 2.0 / n) * field.reach * 0.52, field.reach * 0.22, 80.0, 12);
            if (at != null) {
                Spot s = new Spot(Sort.BASE, BASES.get(i % BASES.size()), at, random.nextInt(4));
                s.left = 9;
                for (int k = 0; k < 5; k++) {
                    lay(s, gun(k < 3 ? BEST : GOOD), 2.2 + k * 0.8);
                }
                lay(s, new ItemStack(HaloWeapons.get("plasma_grenade"), 2), 3.0);
                lay(s, gear(), 4.0);
                spots.add(s);
            }
        }
        for (int i = 0; i < Math.round(people * 0.28f); i++) {
            Vec3 at = place(field.x, field.z, field.reach * 0.92, 60.0, 8);
            if (at != null) {
                Spot s = new Spot(Sort.CAMP, CAMPS.get(random.nextInt(CAMPS.size())), at, random.nextInt(4));
                for (int k = 0; k < 4; k++) {
                    lay(s, gun(k == 0 && random.nextInt(4) == 0 ? BEST : k < 2 ? GOOD : SOME), 3.0 + k);
                }
                lay(s, grenades(), 2.5);
                lay(s, gear(), 5.0);
                spots.add(s);
            }
        }
        for (int i = 0; i < Math.round(people * 2.0f); i++) {
            Vec3 at = place(field.x, field.z, field.reach * 0.95, 16.0, 4);
            if (at != null) {
                Spot s = new Spot(Sort.CACHE, BOXES.get(random.nextInt(BOXES.size())), at, random.nextInt(4));
                int guns = 1 + (random.nextInt(3) > 0 ? 1 : 0);
                for (int k = 0; k < guns; k++) {
                    int roll = random.nextInt(100);
                    lay(s, gun(roll < 4 ? BEST : roll < 34 ? GOOD : SOME), 1.5);
                }
                if (random.nextBoolean()) {
                    lay(s, grenades(), 1.4);
                }
                if (random.nextInt(5) == 0) {
                    lay(s, gear(), 1.6);
                }
                spots.add(s);
            }
        }
        for (int i = 0; i < Math.max(4, Math.round(people * 0.28f)); i++) {
            Vec3 at = place(field.x, field.z, field.reach * 0.85, 26.0, 3);
            if (at != null) {
                Spot s = new Spot(Sort.MACHINE, RIDES.get(i % RIDES.size()), at, 0);
                s.yaw = random.nextFloat() * 360.0f;
                spots.add(s);
            }
        }
    }

    private void lay(Spot s, ItemStack stack, double far) {
        if (!stack.isEmpty()) {
            double a = random.nextDouble() * Math.PI * 2.0;
            s.lies.add(new Lies(stack, new Vec3(Math.cos(a) * far, 0.0, Math.sin(a) * far)));
        }
    }

    private ItemStack gun(List<String> of) {
        return HaloGroundWeaponEntity.freshStack(of.get(random.nextInt(of.size())));
    }

    private ItemStack gear() {
        return new ItemStack(HaloWeapons.get(GEAR.get(random.nextInt(GEAR.size()))));
    }

    private ItemStack grenades() {
        return new ItemStack(HaloWeapons.get(List.of("frag_grenade", "plasma_grenade", "spike_grenade").get(random.nextInt(3))), 2);
    }

    /** A dry and fairly even place somewhere about, that far from every other; null when there is none. */
    Vec3 place(double x, double z, double about, double apart, double steep) {
        Chart c = field.chart;
        for (int i = 0; i < 60; i++) {
            double a = random.nextDouble() * Math.PI * 2.0, far = Math.sqrt(random.nextDouble()) * about, px = Math.floor(x + Math.cos(a) * far) + 0.5, pz = Math.floor(z + Math.sin(a) * far) + 0.5;
            if (!c.dry(px, pz) || c.slope(px, pz) > steep + i * 0.15 || Math.hypot(px - field.x, pz - field.z) > field.reach * 0.97
                    || spots.stream().anyMatch(s -> Math.hypot(s.at.x - px, s.at.z - pz) < apart * (s.sort == Sort.CACHE ? 0.4 : 1.0))) {
                continue;
            }
            return new Vec3(px, c.high(px, pz), pz);
        }
        return null;
    }

    // ------------------------------------------------------------------ setting it up and putting it away

    /** @param eyes where whoever counts is */
    void tick(List<Vec3> eyes) {
        int built = 0;
        for (Spot s : List.copyOf(spots)) {
            double near = 1.0e9;
            for (Vec3 e : eyes) {
                near = Math.min(near, Math.hypot(e.x - s.at.x, e.z - s.at.z));
            }
            if (!s.there && near < NEAR && built < 1 && ready(s.at)) {
                built++;
                set(s);
            } else if (s.there && (near > FAR || !level.isLoaded(net.minecraft.core.BlockPos.containing(s.at)))) {
                away(s);
            } else if (s.there) {
                mind(s);
            }
        }
    }

    /** Whether the land there is there, with some about it. */
    boolean ready(Vec3 at) {
        for (int i = 0; i < 4; i++) {
            if (level.getChunkSource().getChunkNow(Mth.floor(at.x + (i % 2 * 2 - 1) * 24.0) >> 4, Mth.floor(at.z + (i / 2 * 2 - 1) * 24.0) >> 4) == null) {
                return false;
            }
        }
        return level.isPositionEntityTicking(net.minecraft.core.BlockPos.containing(at));
    }

    private void set(Spot s) {
        s.there = true;
        s.at = new Vec3(s.at.x, Pod.ground(level, s.at.x, s.at.z), s.at.z);
        if (s.sort == Sort.MACHINE) {
            s.machine = Dropships.machine(level, s.what, s.at.add(0.0, 0.3, 0.0), s.yaw);
            return;
        }
        if (s.sort == Sort.CACHE) {
            HaloProp box = HaloProp.set(level, "map:" + s.what, s.at, new Quaternionf().rotationY((float) (s.turn * Math.PI / 2.0 + 0.4)), -1);
            s.stands = List.of(box);
        } else if (s.sort != Sort.SUPPLY) {
            Camps.Camp camp = Camps.get(s.what);
            if (camp != null) {
                s.stands = Pitch.props(level, camp, s.at, s.turn);
                s.stands.forEach(e -> {
                    if (e instanceof HaloProp p) {
                        p.use(""); // nobody has the time to rummage about in them
                    }
                });
                if (s.sort == Sort.BASE && s.left > 0) {
                    for (Squads.Post post : Squads.roster(camp, HaloFactions.Team.COVENANT, s.left, level.getRandom())) {
                        HaloMobEntity m = Squads.set(level, post, s.at, s.turn);
                        if (m != null) {
                            s.people.add(m);
                        }
                    }
                }
            }
        }
        for (Lies l : s.lies) {
            double x = s.at.x + l.off.x, z = s.at.z + l.off.z;
            HaloGroundWeaponEntity e = HaloGroundWeaponEntity.create(level, x, Pod.ground(level, x, z) + 0.6, z, l.stack.copy(), HaloGroundWeaponEntity.MODE_LOOT, null, random.nextFloat() * 360.0f);
            l.thing = level.addFreshEntity(e) ? e : null;
        }
    }

    /** What has been taken since, and who has fallen. */
    private void mind(Spot s) {
        s.lies.removeIf(l -> l.thing != null && l.thing.isRemoved() && l.thing.getRemovalReason() != Entity.RemovalReason.UNLOADED_TO_CHUNK);
        if (s.sort == Sort.BASE && !s.fell) {
            s.people.removeIf(m -> !m.isAlive() && m.getRemovalReason() != Entity.RemovalReason.UNLOADED_TO_CHUNK);
            s.left = s.people.size();
            s.fell = s.left == 0;
        }
        if (s.machine != null && !s.machine.isRemoved()) {
            s.at = s.machine.position();
            s.yaw = s.machine.getYRot();
        }
    }

    private void away(Spot s) {
        if (s.machine != null && s.machine.isVehicle() && !s.machine.isRemoved()) {
            mind(s); // somebody sits in it
            return;
        }
        mind(s);
        s.there = false;
        for (Lies l : s.lies) {
            if (l.thing instanceof HaloGroundWeaponEntity g) {
                l.stack = g.getItem().isEmpty() ? l.stack : g.getItem().copy();
                g.discard();
            }
            l.thing = null;
        }
        s.stands.forEach(Entity::discard);
        s.stands = List.of();
        s.people.forEach(Entity::discard);
        s.people.clear();
        if (s.machine != null) {
            boolean wreck = s.machine.isRemoved() && s.machine.getRemovalReason() != Entity.RemovalReason.UNLOADED_TO_CHUNK;
            s.machine.discard();
            s.machine = null;
            if (wreck) {
                spots.remove(s);
            }
        }
    }

    void clear() {
        for (Spot s : List.copyOf(spots)) {
            if (s.there) {
                s.lies.forEach(l -> {
                    if (l.thing != null) {
                        l.thing.discard();
                    }
                });
                s.stands.forEach(Entity::discard);
                s.people.forEach(Entity::discard);
                if (s.machine != null) {
                    s.machine.discard();
                }
            }
        }
        spots.clear();
    }

    // ------------------------------------------------------------------ what others ask

    /** Whether somebody holds one of the places. */
    boolean holds(Entity who) {
        return who instanceof HaloMobEntity m && spots.stream().anyMatch(s -> s.people.contains(m));
    }

    /** The nearest place with something to take, no farther than that, or null. */
    Spot nearest(Vec3 to, double far, boolean safe) {
        return spots.stream().filter(s -> !s.empty() && (!safe || s.sort != Sort.BASE || s.fell) && Math.hypot(s.at.x - to.x, s.at.z - to.z) < far)
                .min(Comparator.comparingDouble(s -> Math.hypot(s.at.x - to.x, s.at.z - to.z))).orElse(null);
    }

    /** Takes a gun from a place nobody sees. @return its name, or empty */
    String take(Spot s) {
        for (int i = 0; i < s.lies.size(); i++) {
            if (s.lies.get(i).stack.getItem() instanceof dev.halo3mc.combat.HaloWeaponItem gun) {
                if (s.lies.get(i).thing != null) {
                    s.lies.get(i).thing.discard();
                }
                s.lies.remove(i);
                return gun.weaponId();
            }
        }
        for (Lies l : s.lies) {
            if (l.thing != null) {
                l.thing.discard();
            }
        }
        s.lies.clear();
        return "";
    }

    /** The good things that come from above, at a place. */
    Spot supply(Vec3 at) {
        Spot s = new Spot(Sort.SUPPLY, "", at, 0);
        for (int k = 0; k < 3; k++) {
            lay(s, gun(BEST), 1.9);
        }
        lay(s, gun(GOOD), 2.2);
        lay(s, gear(), 2.0);
        lay(s, grenades(), 2.0);
        spots.add(s);
        return s;
    }

    /** What somebody of whom nobody saw anything has left behind. */
    void leaves(Vec3 at, String... guns) {
        Spot s = new Spot(Sort.SUPPLY, "", at, 0);
        for (String g : guns) {
            if (!g.isEmpty()) {
                lay(s, HaloGroundWeaponEntity.freshStack(g), 1.0);
            }
        }
        if (!s.empty()) {
            spots.add(s);
        }
    }
}
