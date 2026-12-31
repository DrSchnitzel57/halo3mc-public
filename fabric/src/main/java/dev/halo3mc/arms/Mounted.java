package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Weapon;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** A gun the server itself pulls the trigger of: one on a machine, or in the hands of something that thinks for itself. */
public final class Mounted {
    private static final String VEHICLES = "objects/vehicles/";
    /** What each machine carries: the driver's or gunner's first gun, then the second. */
    private static final Map<String, String[]> CARRIED = Map.ofEntries(
            Map.entry("warthog", new String[] {VEHICLES + "warthog/turrets/chaingun/weapon/chaingun_turret"}),
            Map.entry("warthog_turret", new String[] {"objects/weapons/turret/machinegun_turret/machinegun_turret_integrated"}),
            Map.entry("plasma_turret", new String[] {"objects/weapons/turret/plasma_cannon/plasma_cannon_integrated"}),
            Map.entry("missile_turret", new String[] {"objects/weapons/turret/missile_pod/missile_pod_integrated"}),
            Map.entry("gauss_hog", new String[] {VEHICLES + "warthog/turrets/gauss/weapon/gauss_turret"}),
            Map.entry("scorpion", new String[] {VEHICLES + "scorpion/turrets/cannon/weapon/cannon_turret",
                    VEHICLES + "scorpion/turrets/anti_infantry/weapon/anti_infantry_turret"}),
            Map.entry("ghost", new String[] {VEHICLES + "ghost/weapon/ghost_gun"}),
            Map.entry("banshee", new String[] {VEHICLES + "banshee/weapon/banshee_gun"}),
            Map.entry("chopper", new String[] {VEHICLES + "brute_chopper/weapon/chopper_gun"}),
            Map.entry("wraith", new String[] {VEHICLES + "wraith/turrets/mortar/mortar_turret",
                    VEHICLES + "wraith/turrets/anti_infantry/weapon/wraith_anti_infantry_turret"}),
            Map.entry("elephant", new String[] {"objects/levels/multi/shrine/behemoth/weapon/behemoth_chaingun_turret"}),
            Map.entry("prowler", new String[] {VEHICLES + "mauler/anti_infantry/weapon/anti_infantry"}),
            Map.entry("hornet", new String[] {VEHICLES + "hornet/weapon/hornet_missile"}),
            Map.entry("gear_auto_turret", new String[] {"objects/equipment/autoturret/autoturret_beam"}),
            Map.entry("shade", new String[] {VEHICLES + "shade/weapon/shade_turret"}),
            Map.entry("phantom", new String[] {VEHICLES + "phantom/plasma_turret/weapons/phantom_turret"}),
            Map.entry("pelican", new String[] {VEHICLES + "pelican/pelican_rocket_pod/weapon/pelican_rocket_pod"}));

    /** Files that were converted before the Elephant's gun was among them have the Warthog's, which is the same model. */
    private static String known(String gun) {
        return gun.contains("/behemoth/") && Arms.get().weapon(gun) == null ? CARRIED.get("warthog")[0] : gun;
    }

    /** Where a gun's shots leave it and where they go. */
    public interface Aim {
        /** @param shot how many have left it before, for guns that take turns between their barrels */
        Vec3 from(Arms.Barrel barrel, int shot);

        Vec3 way(Vec3 from);

        static Aim fixed(Vec3 from, Vec3 way) {
            return new Aim() {
                @Override
                public Vec3 from(Arms.Barrel barrel, int shot) {
                    return from;
                }

                @Override
                public Vec3 way(Vec3 at) {
                    return way;
                }
            };
        }

        /** From one of a gun's own muzzles. */
        static Vec3 muzzle(Frame frame, double[] origin, int number, Arms.Barrel barrel, int shot) {
            var all = frame.muzzles(barrel.marker.isEmpty() ? "primary_trigger" : barrel.marker, number);
            if (all.isEmpty()) {
                return null;
            }
            var at = all.get(barrel.flags.contains("stagger_fire_across_multiple_markers") ? shot % all.size() : 0);
            return new Vec3(origin[0] + at.m30(), origin[1] + at.m31(), origin[2] + at.m32());
        }
    }

    public final Gun gun;
    /** Which of its owner's guns it is, for those who draw it. */
    public final int slot;
    /** Shots so far. */
    public int fired;
    private boolean pulled;

    public Mounted(Weapon weapon, RandomSource chance, int slot, int trigger) {
        gun = new Gun(weapon, chance::nextInt, trigger);
        this.slot = slot;
    }

    /** Whether a machine has a gun at all. */
    public static boolean carries(String vehicle) {
        return CARRIED.containsKey(vehicle);
    }

    /** The kit path of a gun a machine carries, or "". */
    public static String path(String vehicle, int number) {
        String[] guns = CARRIED.get(vehicle);
        return guns == null || number < 0 || number >= guns.length ? "" : known(guns[number]);
    }

    /** The gun a machine carries, or null. {@code number} counts guns, {@code trigger} the triggers of one. */
    public static Mounted on(String vehicle, int number, int trigger, RandomSource chance) {
        String[] guns = CARRIED.get(vehicle);
        Weapon w = guns == null || number >= guns.length ? null : Arms.get().weapon(known(guns[number]));
        if (w == null || trigger >= w.triggers.size()) {
            return null;
        }
        Mounted m = new Mounted(w, chance, 2 + number * 2 + trigger, trigger);
        m.gun.bottomless = true;
        return m;
    }

    /**
     * One tick; returns how many shots left it.
     *
     * @param machine what it is part of
     */
    public int tick(ServerLevel level, Entity owner, Entity machine, boolean pull, Aim aim, Entity target) {
        int before = fired;
        boolean charged = gun.charge > 0.0f;
        pulled = pull;
        gun.step(0.05f, pull, (barrel, ago, worked, run, opens) -> {
            Vec3 from = aim.from(gun.def.barrels.get(barrel), fired++);
            Shots.of(level).fire(owner, machine, gun.def, barrel, slot, from, aim.way(from), worked, ago, target);
        });
        // Some light up while they gather strength.
        String charging = gun.def.triggers.isEmpty() ? "" : gun.def.triggers.getFirst().chargingEffect;
        if (!charged && gun.charge > 0.0f && !charging.isEmpty()) {
            Shots.of(level).wear(charging, machine == null ? owner : machine, "primary_trigger", owner);
        }
        return fired - before;
    }

    public boolean pulled() {
        return pulled;
    }
}
