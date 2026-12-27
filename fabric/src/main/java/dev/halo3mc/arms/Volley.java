package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Cone;
import dev.halo3mc.arms.Arms.Round;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.combat.HaloEquipment;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/**
 * Everything that leaves a gun at one moment. From these numbers every side works out the same shots.
 *
 * @param weapon the gun, or null for what is thrown
 * @param owner  number of whoever fired
 * @param number counts what that one has fired
 * @param slot   which gun of theirs: 0 the right hand, 1 the left, more for what a machine carries
 * @param from   where shots start as far as striking things goes; what is seen leaves the muzzle
 * @param stray  how far off its way each shot may go, in radians
 * @param least  and at least
 * @param pace   how fast against what its file says; in blocks a second when that says nothing
 * @param target number of what it chases, or -1
 * @param machine number of what the gun is part of, or -1: whoever fires it need not sit in that
 */
public record Volley(Weapon weapon, int barrel, Round round, int owner, int number, int slot, Vec3 from, Vec3 way, float stray,
                     float least, int seed, float pace, int target, float targetHeight, int machine) {
    /** From a gun that is held, or thrown. */
    public Volley(Weapon weapon, int barrel, Round round, int owner, int number, int slot, Vec3 from, Vec3 way, float stray,
                  float least, int seed, float pace, int target, float targetHeight) {
        this(weapon, barrel, round, owner, number, slot, from, way, stray, least, seed, pace, target, targetHeight, -1);
    }

    /** How much of somebody under active camouflage it shows. */
    public float shows() {
        return weapon == null ? HaloEquipment.THROW_SHOWS : weapon.shows;
    }

    /** Shots of one volley; the first is number 0. */
    public List<Flight> flights() {
        List<Flight> out = new ArrayList<>();
        int shots = weapon == null ? 1 : weapon.barrels.get(barrel).projectiles;
        for (int i = 0; i < shots; i++) {
            Vec3 on = Flight.astray(way, 1.0, 0.0f, 0.0f);
            if (stray > 0.0f) {
                float share = Flight.roll(seed, 100 + i * 2);
                on = Flight.astray(way, least + (stray - least) * share, 1.0f, Flight.roll(seed, 101 + i * 2));
            }
            Cone cone = round.cone;
            if (cone == null) {
                out.add(flight(out.size(), on));
                continue;
            }
            for (int ring = 0; ring < cone.rings(); ring++) {
                for (int spoke = 0; spoke < cone.around(); spoke++) {
                    int n = 1000 + out.size() * 2;
                    double part = Math.pow((ring + Flight.roll(seed, n)) / cone.rings(), cone.power() <= 0.0f ? 1.0 : cone.power());
                    out.add(flight(out.size(), Flight.astray(on, cone.angle() * part, 1.0f,
                            (spoke + Flight.roll(seed, n + 1)) / cone.around())));
                }
            }
        }
        return out;
    }

    private Flight flight(int index, Vec3 on) {
        Flight f = new Flight(round, seed * 31 + index, from, on);
        if (round.startSpeed <= 0.0f) {
            f.speed = on.normalize().scale(pace); // only as fast as somebody throws it
            return f;
        }
        return pace == 1.0f ? f : f.paced(pace);
    }

    /** Whether one of a run of shots leaves a line of light. */
    public boolean traced() {
        int between = weapon == null ? 0 : weapon.barrels.get(barrel).tracers;
        return between <= 0 || number % (between + 1) == 0;
    }
}
