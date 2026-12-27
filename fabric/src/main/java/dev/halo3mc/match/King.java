package dev.halo3mc.match;

import dev.halo3mc.arena.MapThings.Thing;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** King of the hill: points for being in the right place while nobody else is. */
final class King extends Mode {
    private final List<Thing> hills;
    private int hill = -1;
    private long moves;
    private int ticks;
    /** Who has it: a seat, or a team. */
    private Object king;
    private boolean contested;
    private int empty;

    King(Match match) {
        super(match);
        List<Thing> all = new ArrayList<>();
        for (Thing t : match.things.things) {
            if (t.name().equals("koth_hill_static") && all.stream().noneMatch(o -> o.order() == t.order())) {
                all.add(t);
            }
        }
        all.sort(java.util.Comparator.comparingInt(Thing::order));
        hills = all;
    }

    @Override
    boolean fits() {
        return !hills.isEmpty();
    }

    private long stays() {
        String t = match.rules.text("moving_hill");
        return t.equals("off") || t.isEmpty() ? Long.MAX_VALUE / 2 : Math.round(match.rules.seconds("moving_hill") * 20.0f);
    }

    @Override
    void begin() {
        hill = 0;
        moves = match.now() + stays();
        king = null;
        contested = false;
        ticks = 0;
    }

    @Override
    void tick() {
        if (match.now() >= moves && hills.size() > 1) {
            int next = match.random.nextInt(hills.size() - 1);
            hill = next >= hill ? next + 1 : next;
            moves = match.now() + stays();
            king = null;
            contested = false;
            MatchNet.happens(match, "hill move", null, null);
        }
        List<Seat> in = inside();
        Object now = null;
        boolean many = false;
        for (Seat s : in) {
            Object side = s.team >= 0 ? (Object) s.team : s;
            many |= now != null && !now.equals(side);
            now = side;
        }
        String of = match.teams > 0 ? " team" : "";
        if (many) {
            if (!contested && king != null) {
                Seat held = in.stream().filter(s -> king.equals(s.team >= 0 ? (Object) s.team : s)).findFirst().orElse(null);
                if (held != null) {
                    MatchNet.happens(match, "hill contested" + of, held, null);
                }
            }
            contested = true;
            return;
        }
        if (now != null && (!now.equals(king) || contested)) {
            if (!now.equals(king)) {
                MatchNet.happens(match, "hill controlled" + of, in.getFirst(), null);
            }
            king = now;
        }
        contested = false;
        if (now == null) {
            // Whoever steps out for a moment has not lost it yet.
            if (king != null && ++empty > 50) {
                king = null;
            }
            return;
        }
        empty = 0;
        if (++ticks % 20 == 0) {
            int each = match.rules.whole("inside_hill_points", 1);
            int alone = match.rules.whole("uncontested_hill_bonus_points", 0);
            // A team has its points once a second however many of it stand there.
            Seat s = in.get(ticks / 20 % in.size());
            match.points(s, Math.max(each, alone));
        }
    }

    private List<Seat> inside() {
        List<Seat> out = new ArrayList<>();
        Thing t = hills.get(hill);
        for (Seat s : match.seats) {
            if (s.alive() && t.holds(s.body.position().add(0.0, 0.3, 0.0))) {
                out.add(s);
            }
        }
        return out;
    }

    Thing where() {
        return hill < 0 || match.stage != Match.Stage.PLAY ? null : hills.get(hill);
    }

    @Override
    Traits traits(Seat seat) {
        String in = match.rules.text("inside_hill_traits_name");
        return hill >= 0 && !in.isEmpty() && !in.equals("unchanged") && seat.alive() && hills.get(hill).holds(seat.body.position().add(0.0, 0.3, 0.0))
                ? match.file.traits(in) : Traits.SAME;
    }

    @Override
    double pull(Seat seat, Vec3 at) {
        if (hill < 0) {
            return 0.0;
        }
        Vec3 h = hills.get(hill).at();
        return match.file.pull("hill").at(Math.hypot(h.x - at.x, h.z - at.z), h.y - at.y);
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        if (where() != null) {
            boolean own = king != null && (king.equals(viewer) || king.equals(viewer.team));
            out.add(new Mark(contested ? "contested" : king == null ? "hill" : own ? "defend" : "attack", hills.get(hill).at().add(0.0, 1.5, 0.0),
                    king instanceof Integer team ? team : king instanceof Seat s ? s.team : -1, null, moves > match.now() + 100000 ? -1.0f
                    : (moves - match.now()) / (float) stays(), ""));
        }
    }

    @Override
    void places(List<Place> out) {
        if (where() != null) {
            out.add(Place.of(where(), -1));
        }
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        Thing t = where();
        if (t == null) {
            return;
        }
        // Not all on one spot: everybody has his own corner of it.
        int n = match.seats.indexOf(bot);
        double turn = n * 2.4 + match.now() / 200;
        double wide = t.shape() == 3 ? Math.min(t.wide(), t.deep()) * 0.5 : t.wide() > 0.0f ? t.wide() : 2.0;
        Vec3 at = t.at().add(Math.cos(turn) * wide * 0.55, 0.0, Math.sin(turn) * wide * 0.55);
        boolean in = t.holds(bot.body.position());
        out.add(new Task("hill", at, in ? 5.0f : 8.0f, 1.6f, true));
    }

    @Override
    void died(Seat victim, Seat killer, Feats.How how) {
        Thing t = where();
        if (killer == null || killer == victim || killer.friend(victim) || t == null) {
            return;
        }
        match.points(killer, match.rules.whole("points_per_kill", 0));
        boolean in = killer.alive() && t.holds(killer.body.position().add(0.0, 0.3, 0.0));
        if (in) {
            int n = killer.streaks.merge("hill", 1, Integer::sum);
            if (n == 5) {
                match.feat(killer, victim, "hill kill 5x");
            }
        }
    }
}
