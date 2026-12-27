package dev.halo3mc.match;

import dev.halo3mc.arena.MapThings.Thing;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** VIP: one of the team matters more than the others. */
final class Escort extends Mode {
    private static final double ZONE = 2.6;

    private final boolean single, zones, ends;
    private final List<Thing> all = new ArrayList<>();
    private final Seat[] vip;
    /** Teams whose next one to die becomes it. */
    private final boolean[] open;
    private int zone;
    private long over;

    Escort(Match match) {
        super(match);
        single = match.rules.flag("", "Single VIP");
        zones = match.rules.flag("", "destination zones enabled");
        ends = match.rules.flag("", "end round on VIP death");
        vip = new Seat[Math.max(2, match.teams)];
        open = new boolean[vip.length];
        for (Thing t : match.things.things) {
            if (t.name().equals("vip_destination_static") && (t.even() == 0 || t.even() == (single ? 2 : 1))) {
                all.add(t);
            }
        }
        all.sort(Comparator.comparingInt(Thing::order));
    }

    @Override
    boolean fits() {
        return !zones || !all.isEmpty();
    }

    private boolean has(int team) {
        return team >= 0 && (!single || match.side(team) == 0);
    }

    @Override
    void begin() {
        over = 0;
        zone = 0;
        for (Seat s : match.seats) {
            s.crowned = false;
        }
        for (int team = 0; team < vip.length; team++) {
            vip[team] = null;
            open[team] = false;
            if (team < match.teams && has(team)) {
                choose(team);
                if (single) {
                    MatchNet.happens(match, "side switch", vip[team], null);
                }
            }
        }
    }

    private void choose(int team) {
        List<Seat> may = match.seats.stream().filter(s -> s.here && s.team == team).toList();
        if (!may.isEmpty()) {
            crown(team, may.get(match.random.nextInt(may.size())));
        }
    }

    private void crown(int team, Seat who) {
        if (vip[team] != null) {
            vip[team].crowned = false;
        }
        vip[team] = who;
        open[team] = false;
        if (who != null) {
            who.crowned = true;
            MatchNet.happens(match, "new vip", who, null);
        }
    }

    private boolean is(Seat s) {
        return s != null && s.team >= 0 && vip[s.team] == s;
    }

    @Override
    void tick() {
        for (int team = 0; team < match.teams; team++) {
            if (has(team) && !open[team] && (vip[team] == null || !vip[team].here)) {
                choose(team);
            }
            Seat s = vip[team];
            if (zones && s != null && s.alive() && within(s)) {
                match.points(s, match.rules.whole("destination_arrival_points", 1));
                MatchNet.happens(match, "arrive at destination", s, null);
                if (all.size() > 1) {
                    zone = match.rules.text("zone_order").equalsIgnoreCase("Random") ? (zone + 1 + match.random.nextInt(all.size() - 1)) % all.size() : (zone + 1) % all.size();
                }
            }
        }
    }

    private Vec3 where() {
        return floor(all.get(zone).at());
    }

    private boolean within(Seat s) {
        Vec3 at = where(), p = s.body.position();
        return Math.hypot(p.x - at.x, p.z - at.z) < ZONE && Math.abs(p.y - at.y) < 2.5;
    }

    @Override
    boolean done() {
        return over > 0 && match.now() >= over;
    }

    @Override
    void died(Seat victim, Seat killer, Feats.How how) {
        boolean own = killer == null || killer == victim, friend = !own && killer.friend(victim);
        int team = victim.team;
        if (own) {
            match.points(victim, match.rules.whole("suicide_points", 0));
        } else if (friend) {
            match.points(killer, match.rules.whole(is(victim) ? "vip_friendly_death_points" : "betrayal_points", 0));
        } else {
            match.points(killer, match.rules.whole(is(killer) ? "kill_as_vip_points" : "kill_points", 0));
        }
        if (!is(victim)) {
            if (team >= 0 && open[team]) {
                crown(team, victim);
            }
            return;
        }
        match.points(victim, match.rules.whole("vip_death_points", 0));
        if (own || friend) {
            MatchNet.happens(match, "vip died", null, victim);
        } else {
            match.points(killer, match.rules.whole("takedown_points", 1));
            MatchNet.happens(match, "vip killed", killer, victim);
            match.feat(killer, victim, "kill vip");
        }
        if (ends) {
            over = match.now() + 40;
        }
        if (match.rules.text("vip_selection").equalsIgnoreCase("Next kill") && match.seats.stream().anyMatch(s -> s.here && s != victim && s.team == team)) {
            victim.crowned = false;
            vip[team] = null;
            open[team] = true;
        }
    }

    @Override
    Traits traits(Seat seat) {
        if (is(seat)) {
            return match.file.traits(match.rules.text("vip_traits"));
        }
        Traits t = has(seat.team) ? match.file.traits(match.rules.text("vip_team_traits")) : Traits.SAME;
        // Halo counts this one in its own meters.
        double reach = match.rules.number("influence_radius", 0.0f);
        Seat own = seat.team < 0 ? null : vip[seat.team];
        return reach > 0.0 && own != null && own.alive() && seat.alive() && own.body.distanceTo(seat.body) <= reach
                ? t.over(match.file.traits(match.rules.text("vip_influence_traits"))) : t;
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        for (Seat s : vip) {
            if (s == null || !s.alive()) {
                continue;
            }
            boolean friend = s.friend(viewer);
            if (s != viewer && (friend || s.traits.waypoint == 2)) {
                out.add(new Mark(friend ? "vip" : "kill", s.body.position(), s.team, s, -1.0f, ""));
            }
            if (zones) {
                out.add(new Mark(friend ? "goal" : "attack", where().add(0.0, 1.0, 0.0), s.team, null, -1.0f, ""));
            }
        }
    }

    @Override
    void places(List<Place> out) {
        if (zones) {
            out.add(new Place(where(), 2, (float) ZONE, 0.0f, 1.2f, 0.2f, 0.0f, -1));
        }
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        int rank = (int) match.seats.stream().filter(s -> s.team == bot.team && match.seats.indexOf(s) < match.seats.indexOf(bot)).count();
        Seat own = bot.team < 0 ? null : vip[bot.team];
        if (own == bot) {
            if (zones) {
                out.add(new Task("go", where(), 8.0f, 1.2f, true));
            } else {
                // Where most of his own are.
                Vec3 sum = Vec3.ZERO;
                int n = 0;
                for (Seat s : match.seats) {
                    if (s != bot && s.alive() && s.friend(bot)) {
                        sum = sum.add(s.body.position());
                        n++;
                    }
                }
                if (n > 0) {
                    out.add(new Task("stay close", floor(sum.scale(1.0 / n)), 4.5f, 6.0f, false));
                }
            }
            return;
        }
        if (own != null && own.alive() && rank % 2 == 0) {
            out.add(new Task("escort", own.body.position(), 5.5f, 6.0f, false));
        }
        for (Seat s : vip) {
            if (s != null && s.alive() && !s.friend(bot)) {
                if (s.traits.waypoint == 2) {
                    out.add(new Task("hunt", s.body.position(), 6.0f, 7.0f, false));
                } else if (zones) {
                    out.add(new Task("wait for vip", where(), 5.5f, 6.0f, true));
                }
            }
        }
    }
}
