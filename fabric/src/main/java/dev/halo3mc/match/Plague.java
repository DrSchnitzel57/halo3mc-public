package dev.halo3mc.match;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Infection: a few begin as zombies, and whoever they kill becomes one of them, until nobody is left. */
final class Plague extends Mode {
    private static final int PEOPLE = 0, ZOMBIES = 1;
    private Seat last;
    /** Who begins the next round as a zombie, by what this one came to. */
    private final List<Seat> next = new ArrayList<>();
    private long ends;

    Plague(Match match) {
        super(match);
    }

    @Override
    void begin() {
        last = null;
        ends = 0;
        List<Seat> here = new ArrayList<>(match.seats.stream().filter(s -> s.here).toList());
        String many = match.rules.text("initial_zombie_count");
        int n = many.contains("percent") ? Math.round(here.size() * MatchFile.number(many, 25.0f) / 100.0f) : (int) MatchFile.number(many, 1.0f);
        n = Math.clamp(n, 1, Math.max(1, here.size() - 1));
        Collections.shuffle(here, match.random);
        here.sort(java.util.Comparator.comparing(s -> !next.contains(s)));
        for (int i = 0; i < here.size(); i++) {
            Seat s = here.get(i);
            s.zombie = i < n;
            s.alpha = s.zombie;
            s.pack = s.zombie ? ZOMBIES : PEOPLE;
        }
        next.clear();
    }

    private long people() {
        return match.seats.stream().filter(s -> s.here && !s.zombie).count();
    }

    @Override
    void back(Seat seat) {
        if (seat.pack < 0) {
            // Whoever comes in late has nobody to save any more.
            seat.zombie = true;
            seat.pack = ZOMBIES;
        }
        if (seat.zombie && !seat.alpha && seat.alive()) {
            MatchNet.happens(match, "zombie spawn", seat, null);
        } else if (seat.alpha && seat.alive() && seat.deaths == 0) {
            MatchNet.tell(match, seat, "alpha zombie spawn", seat, null);
        }
    }

    @Override
    void tick() {
        if (match.now() % 10 != 0 || ends > 0) {
            return;
        }
        long left = people();
        if (left == 1 && last == null) {
            last = match.seats.stream().filter(s -> s.here && !s.zombie).findFirst().orElse(null);
            if (last != null) {
                match.points(last, match.rules.whole("last_man_bonus_points", 0));
                MatchNet.happens(match, "player survived", last, null);
                match.feat(last, null, "survivor");
                next.add(last);
            }
        }
        if (left == 0 || match.seats.stream().noneMatch(s -> s.here && s.zombie)) {
            ends = match.now() + 40;
        }
    }

    @Override
    boolean done() {
        return ends > 0 && match.now() >= ends;
    }

    @Override
    void died(Seat victim, Seat killer, Feats.How how) {
        boolean man = !victim.zombie;
        if (killer != null && killer != victim) {
            if (killer.zombie == victim.zombie) {
                match.points(killer, match.rules.whole("betrayal_points", -1));
            } else {
                match.points(killer, match.rules.whole(killer.zombie ? "infection_points" : "zombie_kill_points", 1));
            }
        } else {
            match.points(victim, match.rules.whole("suicide_points", -1));
        }
        if (man) {
            victim.zombie = true;
            victim.pack = ZOMBIES;
            MatchNet.happens(match, "new infection", killer == null ? victim : killer, victim);
        }
    }

    @Override
    Traits traits(Seat seat) {
        if (seat.zombie) {
            Traits t = match.file.traits(match.rules.text("zombie_traits_name"));
            return seat.alpha ? t.over(match.file.traits(match.rules.text("first_zombie_traits_name"))) : t;
        }
        return seat == last ? match.file.traits(match.rules.text("last_human_traits_name")) : Traits.SAME;
    }

    @Override
    double pull(Seat seat, Vec3 at) {
        double sum = 0.0;
        for (Seat s : match.seats) {
            if (s != seat && s.alive()) {
                Vec3 p = s.body.position();
                sum += match.file.pull(s.zombie ? "zombie" : "human").at(Math.hypot(p.x - at.x, p.z - at.z), p.y - at.y) * (seat.zombie ? s.zombie ? 0.0 : -0.3 : 1.0);
            }
        }
        return sum;
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        if (last != null && last.alive() && last != viewer && last.traits.waypoint == 2) {
            out.add(new Mark("kill", last.body.position(), -1, last, -1.0f, ""));
        }
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        if (bot.zombie) {
            // Straight at whoever is nearest; they smell them.
            Seat best = null;
            double near = Double.MAX_VALUE;
            for (Seat s : match.seats) {
                if (!s.zombie && s.alive()) {
                    double d = s.body.distanceTo(bot.body);
                    if (d < near) {
                        near = d;
                        best = s;
                    }
                }
            }
            if (best != null) {
                out.add(new Task("brains", best.body.position(), 6.0f, 1.0f, false));
            }
            return;
        }
        // People find a corner and hold it, two or three together.
        List<Spawns.Place> all = match.spawns.all();
        if (!all.isEmpty()) {
            int group = match.seats.indexOf(bot) / 3;
            Vec3 at = all.get(Math.floorMod((group + 1) * 7919 + match.round * 31, all.size())).at();
            out.add(new Task("hold out", at, 4.0f, 2.5f, true));
        }
    }
}
