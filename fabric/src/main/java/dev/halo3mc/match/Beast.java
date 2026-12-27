package dev.halo3mc.match;

import dev.halo3mc.arena.MapThings.Thing;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Juggernaut: one is stronger than everybody else, until somebody takes that from him. */
final class Beast extends Mode {
    private static final double ZONE = 2.6;

    private final boolean allied, zones;
    private final List<Thing> all;
    private Seat beast, next;
    private long due;
    private int zone;

    Beast(Match match) {
        super(match);
        allied = match.rules.flag("", "Allied against juggernaut");
        zones = match.rules.flag("", "destination zones enabled");
        all = new ArrayList<>(match.things.things.stream().filter(t -> t.name().equals("juggernaut_destination_static")).sorted(Comparator.comparingInt(Thing::order)).toList());
    }

    @Override
    boolean fits() {
        return !zones || !all.isEmpty();
    }

    @Override
    void begin() {
        crown(null);
        next = null;
        zone = all.isEmpty() ? 0 : match.random.nextInt(all.size());
        wait(0.0f);
    }

    private void wait(float more) {
        due = match.now() + Math.round((match.rules.number("juggernat_delay", 3.0f) + more) * 20.0f);
    }

    /** From now on it is him; for as long as it is nobody, all of them are friends or none is. */
    private void crown(Seat who) {
        beast = who;
        for (Seat s : match.seats) {
            s.crowned = s == who;
            s.pack = !allied ? -1 : s == who ? 0 : 1;
        }
    }

    @Override
    void back(Seat seat) {
        seat.pack = !allied ? -1 : seat == beast ? 0 : 1;
    }

    @Override
    void tick() {
        if (beast != null && !beast.here) {
            crown(null);
            wait(0.0f);
        }
        if (beast == null && match.now() >= due) {
            List<Seat> may = match.seats.stream().filter(Seat::alive).toList();
            Seat who = next != null && next.here ? next : may.isEmpty() ? null : may.get(match.random.nextInt(may.size()));
            if (who == null || !who.alive()) {
                return; // he is out himself; it waits for him
            }
            next = null;
            crown(who);
            Players.feed(who, 1000.0f);
            MatchNet.happens(match, "new juggernaut", who, null);
            if (zones && all.size() > 1 && match.rules.text("zone_movement").equalsIgnoreCase("On switch")) {
                move();
            }
        }
        if (zones && beast != null && beast.alive() && within(beast)) {
            match.points(beast, match.rules.whole("destination_arrival_points", 1));
            move();
        }
    }

    private void move() {
        zone = match.rules.text("zone_order").equalsIgnoreCase("Random") && all.size() > 1 ? (zone + 1 + match.random.nextInt(all.size() - 1)) % all.size() : (zone + 1) % all.size();
        MatchNet.happens(match, "zone moved", null, null);
    }

    private Vec3 where() {
        return floor(all.get(zone).at());
    }

    private boolean within(Seat s) {
        Vec3 at = where(), p = s.body.position();
        return Math.hypot(p.x - at.x, p.z - at.z) < ZONE && Math.abs(p.y - at.y) < 2.5;
    }

    @Override
    void died(Seat victim, Seat killer, Feats.How how) {
        boolean own = killer == null || killer == victim;
        if (own) {
            match.points(victim, match.rules.whole("suicide_points", 0));
        } else if (killer == beast) {
            match.points(killer, match.rules.whole("kill_as_juggernaut_points", 1));
            int n = killer.streaks.merge("juggernaut", 1, Integer::sum);
            if (n == 5 || n == 10) {
                match.feat(killer, victim, "juggernaut kill " + n + "x");
            }
        } else if (victim != beast) {
            match.points(killer, match.rules.whole(killer.friend(victim) ? "betrayal_points" : "kill_points", 0));
        }
        if (victim != beast) {
            return;
        }
        crown(null);
        wait(0.0f);
        next = own ? null : killer;
        if (!own) {
            match.points(killer, match.rules.whole("juggeraut_kill_points", 1));
            MatchNet.happens(match, "kill (of juggernaut)", killer, victim);
            match.feat(killer, victim, "kill juggernaut");
        }
    }

    @Override
    Traits traits(Seat seat) {
        return seat == beast ? match.file.traits(match.rules.text("juggernaut_traits")) : Traits.SAME;
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        if (beast == null || !beast.alive()) {
            return;
        }
        if (viewer != beast && beast.traits.waypoint == 2) {
            out.add(new Mark("kill", beast.body.position(), -1, beast, -1.0f, ""));
        }
        if (zones) {
            out.add(new Mark(viewer == beast ? "goal" : "attack", where().add(0.0, 1.0, 0.0), -1, null, -1.0f, ""));
        }
    }

    @Override
    void places(List<Place> out) {
        if (zones && beast != null) {
            out.add(new Place(where(), 2, (float) ZONE, 0.0f, 1.2f, 0.2f, 0.0f, -1));
        }
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        if (beast == null || !beast.alive()) {
            return;
        }
        if (bot == beast) {
            if (zones) {
                out.add(new Task("run", where(), 9.0f, 1.2f, true));
            }
        } else if (beast.traits.camo < 1.0f) {
            out.add(new Task("hunt", beast.body.position(), 6.5f, 7.0f, false));
        }
    }
}
