package dev.halo3mc.match;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.arena.Roads;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Guns;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Where somebody comes back. Bungie put many places for it on every map; everything that goes on around each of them,
 * friends, enemies, what they aim at, hills and flags, speaks for or against it, and the best one is taken.
 */
final class Spawns {
    /** Somewhere to stand, and which way to look from there. */
    record Place(Vec3 at, float yaw) {
    }

    private static final List<String> GAMES = List.of("ctf", "slayer", "oddball", "koth", "juggernaut", "territories", "assault", "vip", "infection");

    private final Match match;
    private final List<Place> places = new ArrayList<>();
    private boolean checked;

    Spawns(Match match) {
        this.match = match;
        int game = GAMES.indexOf(match.rules.kind);
        for (Thing t : match.things.things) {
            if (t.name().equals("respawn_point") && (t.games() == 0 || game < 0 || (t.games() >> game & 1) != 0)) {
                places.add(new Place(t.at(), t.yaw()));
            }
        }
    }

    /** Sets every place right on the ground, once it is known where people can walk. */
    private void check() {
        Roads roads = checked ? null : Roads.of(match.level);
        if (roads == null) {
            return;
        }
        checked = true;
        List<Place> good = new ArrayList<>();
        for (Place p : places) {
            int node = roads.near(p.at, 2.0);
            if (node < 0) {
                continue;
            }
            Vec3 there = roads.at(node);
            // Where he was set down if the floor goes on that far, or else in the middle of the nearest block.
            boolean own = Math.hypot(there.x - p.at.x, there.z - p.at.z) < 0.75 && Math.abs(there.y - p.at.y) < 0.6;
            Vec3 at = there.add(0.0, 0.02, 0.0);
            if (own) {
                // Ground that has not been loaded yet has no height of its own.
                Vec3 stands = Arenas.stand(match.level, new Vec3(p.at.x, there.y + 0.1, p.at.z));
                at = Math.abs(stands.y - there.y) < 0.6 ? stands : new Vec3(p.at.x, there.y + 0.05, p.at.z);
            }
            good.add(new Place(at, p.yaw));
        }
        if (!good.isEmpty()) {
            places.clear();
            places.addAll(good);
        }
    }

    /** Where a team begins, or null. */
    private Vec3 home(int team) {
        Thing any = null;
        for (Thing t : match.things.things) {
            if (t.name().endsWith("_initial_spawn_point") && t.team() == match.side(team)) {
                if (t.name().startsWith(match.rules.kind)) {
                    return t.at();
                }
                any = t;
            }
        }
        return any == null ? null : any.at();
    }

    /** @param first whether it is the beginning of a round, when teams stand together */
    Place pick(Seat seat, boolean first) {
        check();
        if (places.isEmpty()) {
            return new Place(new Vec3(0.0, 100.0, 0.0), 0.0f);
        }
        Vec3 home = first && seat.team >= 0 ? home(seat.team) : null;
        Place best = null;
        double most = -Double.MAX_VALUE;
        for (Place p : places) {
            double worth = match.random.nextDouble() * 25.0;
            if (home != null) {
                worth -= home.distanceTo(p.at) * 40.0;
                for (Seat o : match.seats) {
                    worth -= o != seat && o.alive() && o.body.position().distanceTo(p.at) < 1.6 ? 1.0e5 : 0.0;
                }
            } else {
                worth += worth(seat, p.at);
            }
            if (worth > most) {
                most = worth;
                best = p;
            }
        }
        return best;
    }

    private double worth(Seat seat, Vec3 at) {
        MatchFile f = match.file;
        double worth = 0.0;
        for (Seat o : match.seats) {
            if (o == seat) {
                continue;
            }
            boolean friend = seat.friend(o);
            if (o.alive()) {
                Vec3 there = o.body.position();
                double aside = Math.hypot(there.x - at.x, there.z - at.z), above = there.y - at.y;
                worth += f.pull("crowd").at(aside, above) + f.pull(friend ? "ally" : "enemy").at(aside, above);
                if (!friend) {
                    worth += aims(o.body, at);
                }
            }
            if ((friend || seat == o) && o.diedAt != null && match.now() - o.diedOn < 160) {
                worth += dead(o, at);
            }
        }
        if (seat.diedAt != null && match.now() - seat.diedOn < 300) {
            worth += dead(seat, at);
        }
        if (seat.team >= 0) {
            for (Thing t : match.things.things) {
                if (!t.name().endsWith("_respawn_zone") || !t.name().startsWith(match.rules.kind) || !match.mode.zone(t) || !t.holds(at)) {
                    continue;
                }
                worth += f.pull(t.team() == match.side(seat.team) ? "ours" : "theirs").weight();
            }
        }
        return worth + match.mode.pull(seat, at);
    }

    private double dead(Seat who, Vec3 at) {
        MatchFile.Pull p = match.file.pull("dead");
        // The whole of it only right where he fell; the file has one number for everywhere within 45 blocks.
        return p.at(Math.hypot(who.diedAt.x - at.x, who.diedAt.z - at.z), who.diedAt.y - at.y) * Math.max(0.0, 1.0 - who.diedAt.distanceTo(at) / 45.0);
    }

    /** What a long gun looks at is no place to come back to. */
    private double aims(LivingEntity who, Vec3 at) {
        Arms.Weapon held = who instanceof dev.halo3mc.entity.HaloMobEntity mob ? mob.gun() == null ? null : mob.gun().def : Guns.of(who.getMainHandItem());
        if (held == null) {
            return 0.0;
        }
        for (MatchFile.Aim a : match.file.aims) {
            if (a.what().equals(held.path)) {
                Vec3 to = at.add(0.0, 1.0, 0.0).subtract(who.getEyePosition());
                double along = to.dot(who.getLookAngle());
                if (along <= 0.0 || along > a.fades()) {
                    return 0.0;
                }
                double off = to.subtract(who.getLookAngle().scale(along)).length();
                double share = along <= a.whole() ? 1.0 : (a.fades() - along) / (a.fades() - a.whole());
                return off >= a.wide() ? 0.0 : a.weight() * share * (1.0 - off / a.wide());
            }
        }
        return 0.0;
    }

    /** Whoever comes back there dies of the place itself. */
    void avoid(Place place) {
        if (place != null && places.size() > 4 && places.remove(place)) {
            dev.halo3mc.Halo3Mod.LOGGER.warn("{} is no place to come back at in {}", place.at, match.map);
        }
    }

    List<Place> all() {
        check();
        return places;
    }
}
