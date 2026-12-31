package dev.halo3mc.match;

import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Assault: a bomb has to be carried into the other base and armed there, and nobody may get to it until it goes off. */
final class Bombs extends Mode {
    private static final double GOAL = 2.4, REACH = 2.0;

    /** One bomb, and what has become of it. */
    private static final class Bomb {
        final Burden it;
        final Thing home;
        /** Ticks somebody has been arming it, ticks until it goes off or less than 0, and ticks somebody has been at it since. */
        int arming, fuse = -1, disarming;
        Seat planter;
        /** Whose base it is about to blow up. */
        int base = -1;

        Bomb(Burden it, Thing home) {
            this.it = it;
            this.home = home;
        }

        boolean lit() {
            return fuse >= 0;
        }
    }

    private final boolean single, neutral;
    private final List<Bomb> bombs = new ArrayList<>();
    private final Vec3[] bases;

    Bombs(Match match) {
        super(match);
        single = match.rules.text("game_type").equals("one bomb");
        neutral = match.rules.text("game_type").equals("neutral bomb");
        bases = new Vec3[Math.max(2, match.teams)];
    }

    private Thing thing(String name, int side) {
        return match.things.things.stream().filter(t -> t.name().equals(name) && t.team() == side).findFirst().orElse(null);
    }

    @Override
    boolean fits() {
        return thing("assault_bomb_goal_area", 0) != null && thing("assault_bomb_goal_area", 1) != null && (neutral ? thing("assault_bomb_spawn_point", 8) != null
                : thing("assault_bomb_spawn_point", 0) != null && thing("assault_bomb_spawn_point", 1) != null);
    }

    /** Whether a team has a base to look after in this round, and whether it has a bomb to bring. */
    private boolean defends(int team) {
        return !single || match.side(team) == 0;
    }

    private boolean attacks(int team) {
        return !single || match.side(team) != 0;
    }

    private Seat member(int team) {
        return match.seats.stream().filter(s -> s.here && s.team == team).findFirst().orElse(null);
    }

    /** Where a team's base is to be blown up, or null. */
    private Vec3 base(int team) {
        if (team < 0 || team >= bases.length || !defends(team)) {
            return null;
        }
        if (bases[team] == null) {
            Thing t = thing("assault_bomb_goal_area", match.side(team));
            bases[team] = t == null ? null : floor(t.at());
        }
        return bases[team];
    }

    @Override
    void begin() {
        bombs.clear();
        java.util.Arrays.fill(bases, null);
        if (neutral) {
            add(-1, thing("assault_bomb_spawn_point", 8));
        } else {
            for (int team = 0; team < match.teams; team++) {
                if (attacks(team)) {
                    add(team, thing("assault_bomb_spawn_point", match.side(team)));
                }
            }
        }
    }

    private void add(int team, Thing home) {
        if (home != null) {
            Bomb b = new Bomb(new Burden(match, "assault_bomb", team), home);
            bombs.add(b);
            rest(b);
        }
    }

    /** Back where it belongs. */
    private void rest(Bomb b) {
        Vec3 there = floor(b.home.at());
        b.it.place(there, b.home.turn());
        b.fuse = -1;
        b.arming = b.disarming = 0;
        b.base = -1;
        b.planter = null;
    }

    @Override
    void tick() {
        for (Bomb b : bombs) {
            if (b.lit()) {
                burn(b);
                continue;
            }
            if (!b.it.tick() || b.it.state == Burden.State.DOWN && b.it.lies() >= Math.max(1, match.rules.whole("bomb_reset_time", 30)) * 20L) {
                rest(b);
                MatchNet.happens(match, neutral ? "neutral bomb returned" : "bomb returned by timeout", null, member(b.it.team));
                continue;
            }
            if (b.it.state != Burden.State.CARRIED) {
                b.arming = 0;
                for (Seat s : match.seats) {
                    if (s.alive() && s.body instanceof Rival && mayTake(b, s) && b.it.near(s, 0.6)) {
                        take(b, s);
                        break;
                    }
                }
                continue;
            }
            Seat s = b.it.holder;
            int at = -1;
            for (int team = 0; team < match.teams; team++) {
                Vec3 base = team == s.team ? null : base(team);
                if (base != null && within(s.body.position(), base, GOAL)) {
                    at = team;
                }
            }
            b.arming = at < 0 ? 0 : b.arming + 1;
            if (at >= 0 && b.arming >= match.rules.seconds("bomb_arming_time") * 20.0f) {
                b.planter = s;
                b.base = at;
                b.fuse = Math.max(20, Math.round(match.rules.seconds("bomb_fuse_time") * 20.0f));
                b.disarming = 0;
                b.it.plant(s.body.position());
                MatchNet.happens(match, "bomb placed on enemy post", s, member(at));
            }
        }
    }

    private static boolean within(Vec3 who, Vec3 at, double wide) {
        return Math.hypot(who.x - at.x, who.z - at.z) < wide && Math.abs(who.y - at.y) < 2.5;
    }

    /** It ticks, and those whose base it is try to get at it. */
    private void burn(Bomb b) {
        b.it.tick();
        Seat at = match.seats.stream().filter(s -> s.alive() && s.team == b.base && within(s.body.position(), b.it.at, REACH)).findFirst().orElse(null);
        b.disarming = at == null ? Math.max(0, b.disarming - 2) : b.disarming + 1;
        if (at != null && b.disarming >= match.rules.seconds("bomb_disarming_time") * 20.0f) {
            MatchNet.happens(match, "bomb returned by defusing", at, b.planter);
            match.feat(at, null, "bomb defused");
            if (match.rules.flag("", "reset bomb on disarm")) {
                rest(b);
            } else {
                Vec3 there = b.it.at;
                b.fuse = -1;
                b.base = -1;
                b.it.place(there.add(0.0, 0.1, 0.0), null);
            }
            return;
        }
        if (--b.fuse < 0) {
            blow(b);
        }
    }

    private void blow(Bomb b) {
        Vec3 at = b.it.at;
        Seat by = b.planter;
        int base = b.base;
        Shots shots = Shots.of(match.level);
        if (match.file.bomb.size() > 1) {
            shots.show(match.file.bomb.getFirst(), match.level.getPlayerByUUID(by.id), at, new Vec3(0.0, 1.0, 0.0), Vec3.ZERO);
            shots.burst(null, Arms.get().hurts.get(match.file.bomb.get(1)), at.add(0.0, 0.6, 0.0), null);
        }
        rest(b);
        MatchNet.happens(match, "bomb captured", by, member(base));
        match.feat(by, null, "bomb planted");
        match.points(by, 1);
        if (match.rules.text("respawn_type").startsWith("on any")) {
            for (Seat o : match.seats) {
                if (o.back > match.now() && o.back != Long.MAX_VALUE) {
                    o.back = match.now() + 20;
                }
            }
        }
    }

    private boolean mayTake(Bomb b, Seat s) {
        return !b.lit() && (b.it.team < 0 || b.it.team == s.team);
    }

    private void take(Bomb b, Seat s) {
        b.it.take(s);
        MatchNet.happens(match, "bomb taken", s, null);
    }

    @Override
    boolean use(Seat s) {
        for (Bomb b : bombs) {
            if (mayTake(b, s) && b.it.near(s, 0.9)) {
                take(b, s);
                return true;
            }
        }
        return false;
    }

    @Override
    boolean mayEnd() {
        return bombs.stream().allMatch(b -> b.it.state == Burden.State.HOME);
    }

    @Override
    void end() {
        bombs.forEach(b -> b.it.clear());
        bombs.clear();
    }

    @Override
    void drop(Seat seat) {
        for (Bomb b : bombs) {
            if (b.it.holder == seat) {
                b.it.drop();
                MatchNet.happens(match, "bomb dropped", seat, null);
            }
        }
    }

    @Override
    boolean carries(Seat seat) {
        return bombs.stream().anyMatch(b -> b.it.holder == seat);
    }

    @Override
    boolean keeps(HaloGroundWeaponEntity thing) {
        return bombs.stream().anyMatch(b -> b.it.mine(thing));
    }

    @Override
    Traits traits(Seat seat) {
        return carries(seat) ? match.file.traits(match.rules.text("carrier_traits_name")) : Traits.SAME;
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        boolean carries = false;
        for (Bomb b : bombs) {
            if (b.lit()) {
                float share = b.disarming > 0 ? 1.0f - b.disarming / Math.max(1.0f, match.rules.seconds("bomb_disarming_time") * 20.0f)
                        : b.fuse / Math.max(1.0f, match.rules.seconds("bomb_fuse_time") * 20.0f);
                out.add(new Mark(viewer.team == b.base ? "kill" : "bomb", b.it.at, viewer.team == b.base ? viewer.team : b.planter.team, null, share, ""));
            } else if (b.it.state == Burden.State.CARRIED) {
                carries |= b.it.holder == viewer;
                if (b.it.holder != viewer && b.it.holder.friend(viewer)) {
                    out.add(new Mark("defend", b.it.at, viewer.team, b.it.holder, -1.0f, ""));
                }
            } else {
                float share = b.it.state == Burden.State.DOWN ? 1.0f - b.it.lies() / (20.0f * Math.max(1, match.rules.whole("bomb_reset_time", 30))) : -1.0f;
                out.add(new Mark("bomb", b.it.at, b.it.team, null, share, ""));
            }
        }
        for (int team = 0; team < match.teams; team++) {
            Vec3 at = base(team);
            if (at != null && (team == viewer.team || carries)) {
                out.add(new Mark(team == viewer.team ? "defend" : "goal", at, team, null, -1.0f, ""));
            }
        }
    }

    @Override
    void places(List<Place> out) {
        for (int team = 0; team < match.teams; team++) {
            Vec3 at = base(team);
            if (at != null) {
                out.add(new Place(at, 2, (float) GOAL, 0.0f, 1.2f, 0.2f, 0.0f, team));
            }
        }
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        int rank = (int) match.seats.stream().filter(s -> s.bot && s.team == bot.team && match.seats.indexOf(s) < match.seats.indexOf(bot)).count();
        Vec3 own = base(bot.team);
        for (Bomb b : bombs) {
            if (b.it.holder == bot) {
                Vec3 best = null;
                for (int team = 0; team < match.teams; team++) {
                    Vec3 at = team == bot.team ? null : base(team);
                    best = at != null && (best == null || at.distanceToSqr(bot.body.position()) < best.distanceToSqr(bot.body.position())) ? at : best;
                }
                if (best != null) {
                    out.add(new Task("plant", best, 10.0f, 0.9f, true));
                }
                return;
            }
        }
        for (Bomb b : bombs) {
            if (b.lit()) {
                // The two who are nearest see to it, the others keep whoever comes away from them.
                double far = bot.body.position().distanceToSqr(b.it.at);
                boolean ours = b.base == bot.team && match.seats.stream().filter(s -> s != bot && s.team == bot.team && s.alive() && s.body.position().distanceToSqr(b.it.at) < far).count() < 2;
                out.add(new Task(ours ? "disarm" : "guard bomb", b.it.at, ours ? 9.5f : 6.0f, ours ? 0.9f : 5.0f, true));
            } else if (b.it.state == Burden.State.CARRIED) {
                boolean friend = b.it.holder.friend(bot);
                out.add(new Task(friend ? "escort" : "stop bomb", b.it.at, friend ? rank % 2 == 0 ? 6.0f : 4.0f : 7.5f, friend ? 5.0f : 1.5f, false));
            } else if (mayTake(b, bot)) {
                boolean down = b.it.state == Burden.State.DOWN;
                out.add(new Task("bomb", b.it.at, neutral || down ? 8.2f : rank % 3 != 2 ? 5.5f : 2.0f, 0.5f, true));
            } else if (b.it.state == Burden.State.DOWN) {
                out.add(new Task("watch bomb", b.it.at, 6.0f, 3.0f, false));
            }
        }
        if (own != null && (rank % 3 == 2 || single)) {
            double turn = rank * 2.1 + match.now() / 400;
            out.add(new Task("guard", own.add(Math.cos(turn) * 6.0, 0.0, Math.sin(turn) * 6.0), 4.5f, 2.5f, true));
        }
    }
}
