package dev.halo3mc.match;

import dev.halo3mc.arena.MapThings.Thing;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Territories: whoever stands in one long enough, with nobody else there, has it. */
final class Land extends Mode {
    /** One of them. */
    private static final class Field {
        final Thing thing;
        final int number;
        int owner = -1;
        boolean locked, fought;
        /** Who is about to have it, and for how many ticks he has been. */
        int taker = -1;
        float ticks;

        Field(Thing thing, int number) {
            this.thing = thing;
            this.number = number;
        }
    }

    /** What every further man does for it. This number is ours: the files only say how long one takes. */
    private static final float MORE = 0.35f;

    private final boolean one, locks;
    private final List<Field> fields = new ArrayList<>();
    private final List<Thing> all = new ArrayList<>();

    Land(Match match) {
        super(match);
        one = match.rules.flag("", "One-Sided");
        locks = match.rules.flag("", "Lock after first capture");
        for (Thing t : match.things.things) {
            if (t.name().equals("territory_static") && (t.even() == 0 || t.even() == (one ? 2 : 1))) {
                all.add(t);
            }
        }
        all.sort(Comparator.comparingInt(Thing::order));
    }

    @Override
    boolean fits() {
        return !all.isEmpty();
    }

    private Seat member(int team) {
        return match.seats.stream().filter(s -> s.here && s.team == team).findFirst().orElse(null);
    }

    private int defender() {
        for (int team = 0; one && team < match.teams; team++) {
            if (match.side(team) == 0) {
                return team;
            }
        }
        return -1;
    }

    @Override
    void begin() {
        fields.clear();
        for (Thing t : all) {
            Field f = new Field(t, fields.size() + 1);
            f.owner = defender();
            fields.add(f);
        }
        if (one) {
            MatchNet.happens(match, "side switch", member(defender()), null);
        }
    }

    private boolean in(Seat s, Field f) {
        return s.alive() && f.thing.holds(s.body.position().add(0.0, 0.3, 0.0));
    }

    private float needs() {
        return Math.max(1.0f, match.rules.seconds("capture_time") * 20.0f);
    }

    @Override
    void tick() {
        for (Field f : fields) {
            if (f.locked) {
                continue;
            }
            int team = -1, many = 0;
            boolean fought = false;
            Seat first = null;
            for (Seat s : match.seats) {
                if (in(s, f)) {
                    fought |= team >= 0 && team != s.team;
                    team = s.team;
                    many++;
                    first = first == null ? s : first;
                }
            }
            f.fought = fought;
            if (fought) {
                continue;
            }
            if (team < 0 || team == f.owner || team != f.taker) {
                f.ticks = Math.max(0.0f, f.ticks - (team < 0 ? 1.0f : 3.0f));
                f.taker = f.ticks <= 0.0f ? team == f.owner ? -1 : team : f.taker;
                continue;
            }
            f.ticks += 1.0f + MORE * (Math.min(4, many) - 1);
            if (f.ticks >= needs()) {
                take(f, team, first);
            }
        }
    }

    private void take(Field f, int team, Seat by) {
        int before = f.owner;
        f.owner = team;
        f.locked = locks;
        f.ticks = 0.0f;
        f.taker = -1;
        match.points(by, 1);
        if (before >= 0 && !one) {
            match.team(before, -1);
        }
        MatchNet.happens(match, "territory captured", by, before < 0 ? null : member(before), f.number);
        match.feat(by, null, "territory captured");
    }

    @Override
    boolean done() {
        return !fields.isEmpty() && (one ? fields.stream().allMatch(f -> f.owner != defender()) : locks && fields.stream().allMatch(f -> f.locked));
    }

    /** Not while somebody is about to take one. */
    @Override
    boolean mayEnd() {
        return fields.stream().noneMatch(f -> !f.locked && f.taker >= 0 && f.ticks > 0.0f && match.seats.stream().anyMatch(s -> s.team == f.taker && in(s, f)));
    }

    @Override
    Traits traits(Seat seat) {
        return !one ? Traits.SAME : match.file.traits(match.rules.text(seat.team == defender() ? "defender_traits" : "attacker_traits"));
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        for (Field f : fields) {
            if (f.locked && (one || f.owner == viewer.team)) {
                continue;
            }
            String kind = f.fought ? "contested" : f.locked ? "locked" : f.owner < 0 ? "hill" : f.owner == viewer.team ? "defend" : "attack";
            out.add(new Mark(kind, f.thing.at().add(0.0, 1.5, 0.0), f.owner, null, f.ticks > 0.0f ? f.ticks / needs() : -1.0f, String.valueOf(f.number)));
        }
    }

    @Override
    void places(List<Place> out) {
        for (Field f : fields) {
            if (!f.locked || !one) {
                out.add(Place.of(f.thing, f.owner));
            }
        }
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        int rank = (int) match.seats.stream().filter(s -> s.team == bot.team && match.seats.indexOf(s) < match.seats.indexOf(bot)).count();
        List<Field> open = fields.stream().filter(f -> !f.locked).toList();
        for (Field f : open) {
            boolean own = f.owner == bot.team;
            double turn = rank * 2.4 + match.now() / 200, wide = f.thing.wide() > 0.0f ? f.thing.wide() * 0.4 : 1.5;
            Vec3 at = f.thing.at().add(Math.cos(turn) * wide, 0.0, Math.sin(turn) * wide);
            double far = at.distanceTo(bot.body.position());
            if (own) {
                // Somebody is at it, or it is his turn to stand there.
                if (f.taker >= 0 && f.ticks > 0.0f || f.fought) {
                    out.add(new Task("hold field", at, (float) Math.max(5.0, 8.5 - far / 40.0), 1.8f, true));
                } else if (one && open.indexOf(f) == rank % open.size()) {
                    out.add(new Task("watch field", at, 4.5f, 2.0f, true));
                }
            } else {
                // Two and two to the same one, the near ones first; whoever stands in one stays.
                boolean his = open.indexOf(f) == rank / 2 % open.size();
                out.add(new Task("take field", at, (float) (in(bot, f) ? 9.0 : (his ? 7.0 : 5.5) - far / 60.0), 1.8f, true));
            }
        }
    }
}
