package dev.halo3mc.match;

import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Capture the flag: with a flag each, or with one that the teams defend in turns. */
final class Flags extends Mode {
    private static final double GOAL = 1.9;

    private final boolean single;
    private final List<Burden> flags = new ArrayList<>();
    /** How long somebody of its own has stood by a flag that lies about, in ticks. */
    private final int[] touched;

    Flags(Match match) {
        super(match);
        single = match.rules.text("game_type").equals("single flag");
        touched = new int[Math.max(2, match.teams)];
    }

    private Thing thing(String name, int team) {
        for (Thing t : match.things.things) {
            if (t.name().equals(name) && t.team() == match.side(team)) {
                return t;
            }
        }
        return null;
    }

    @Override
    boolean fits() {
        return thing("ctf_flag_spawn_point", 0) != null && thing("ctf_flag_spawn_point", 1) != null;
    }

    /** Whether a team has a flag to look after in this round. */
    private boolean defends(int team) {
        return !single || match.side(team) == 1;
    }

    private Burden flag(int team) {
        return flags.stream().filter(f -> f.team == team).findFirst().orElse(null);
    }

    @Override
    void begin() {
        flags.clear();
        for (int team = 0; team < match.teams; team++) {
            Thing home = thing("ctf_flag_spawn_point", team);
            if (home != null && defends(team)) {
                Burden f = new Burden(match, "flag", team);
                f.place(home.at(), home.turn());
                flags.add(f);
            }
            if (single) {
                Seat any = member(team);
                if (any != null && defends(team)) {
                    MatchNet.happens(match, "flag new defensive team", any, null);
                }
            }
        }
    }

    private Seat member(int team) {
        return match.seats.stream().filter(s -> s.here && s.team == team).findFirst().orElse(null);
    }

    private Vec3 goal(int team) {
        Thing t = thing("ctf_flag_return_area", team);
        t = t == null ? thing("ctf_flag_spawn_point", team) : t;
        return t == null ? null : t.at();
    }

    @Override
    void tick() {
        for (Burden f : flags) {
            if (!f.tick() || f.state == Burden.State.DOWN && f.lies() >= Math.max(1, match.rules.whole("flag_reset_time", 30)) * 20L) {
                home(f, "flag returned by timeout", member(f.team));
                continue;
            }
            if (f.state == Burden.State.CARRIED) {
                Seat s = f.holder;
                Vec3 goal = goal(s.team);
                if (goal != null && Math.hypot(s.body.getX() - goal.x, s.body.getZ() - goal.z) < GOAL && Math.abs(s.body.getY() - goal.y) < 2.5) {
                    scores(f, s);
                }
                continue;
            }
            boolean minded = false;
            for (Seat s : match.seats) {
                if (!s.alive() || !f.near(s, 0.6)) {
                    continue;
                }
                if (s.team == f.team) {
                    minded |= f.state == Burden.State.DOWN;
                } else if (s.body instanceof Rival) {
                    take(f, s);
                    break;
                }
            }
            touched[f.team] = minded ? touched[f.team] + 1 : 0;
            float needs = match.rules.seconds("touch_return_time");
            if (minded && touched[f.team] >= needs * 20.0f) {
                Seat by = match.seats.stream().filter(s -> s.alive() && s.team == f.team && f.near(s, 0.6)).findFirst().orElse(null);
                home(f, "flag returned by player", by);
                if (by != null) {
                    match.feat(by, null, "flag returned");
                }
            }
        }
    }

    private void take(Burden f, Seat s) {
        boolean home = f.state == Burden.State.HOME;
        f.take(s);
        touched[f.team] = 0;
        MatchNet.happens(match, home ? "flag grabbed from stand" : "flag taken", s, member(f.team));
    }

    /** A player reaches for one. */
    @Override
    boolean use(Seat s) {
        for (Burden f : flags) {
            if (s.team != f.team && f.near(s, 0.9)) {
                take(f, s);
                return true;
            }
        }
        return false;
    }

    private void home(Burden f, String how, Seat who) {
        Thing home = thing("ctf_flag_spawn_point", f.team);
        f.place(home.at(), home.turn());
        touched[f.team] = 0;
        MatchNet.happens(match, how, who, who);
    }

    private void scores(Burden f, Seat s) {
        f.clear();
        MatchNet.happens(match, "flag captured", s, member(f.team));
        match.feat(s, null, "flag capture");
        match.points(s, 1);
        Thing home = thing("ctf_flag_spawn_point", f.team);
        f.place(home.at(), home.turn());
        if (match.rules.text("capture_respawn").startsWith("on any")) {
            for (Seat o : match.seats) {
                if (o.back > match.now() && o.back != Long.MAX_VALUE) {
                    o.back = match.now() + 20;
                }
            }
        }
    }

    @Override
    boolean mayEnd() {
        return flags.stream().noneMatch(f -> f.state == Burden.State.CARRIED || f.state == Burden.State.DOWN);
    }

    @Override
    void end() {
        flags.forEach(Burden::clear);
        flags.clear();
    }

    @Override
    void drop(Seat seat) {
        for (Burden f : flags) {
            if (f.holder == seat) {
                f.drop();
                MatchNet.happens(match, "flag dropped", seat, member(f.team));
            }
        }
    }

    @Override
    boolean carries(Seat seat) {
        return flags.stream().anyMatch(f -> f.holder == seat);
    }

    @Override
    boolean keeps(HaloGroundWeaponEntity thing) {
        return flags.stream().anyMatch(f -> f.mine(thing));
    }

    @Override
    Traits traits(Seat seat) {
        return carries(seat) ? match.file.traits(match.rules.text("carrier_traits_name")) : Traits.SAME;
    }

    @Override
    boolean zone(Thing zone) {
        if (zone.name().equals("ctf_flag_away_respawn_zone")) {
            return single && !mayEnd();
        }
        if (zone.name().equals("ctf_flag_at_home_respawn_zone")) {
            return single && mayEnd();
        }
        return super.zone(zone);
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        for (Burden f : flags) {
            boolean own = f.team == viewer.team;
            if (f.state == Burden.State.CARRIED) {
                // One's own flag is out of sight while somebody has it.
                if (!own && f.holder != viewer) {
                    out.add(new Mark("defend", f.at, f.team, f.holder, -1.0f, ""));
                }
                if (f.holder == viewer) {
                    Vec3 goal = goal(viewer.team);
                    if (goal != null) {
                        out.add(new Mark("goal", goal, viewer.team, null, -1.0f, ""));
                    }
                }
                continue;
            }
            float share = f.state == Burden.State.DOWN ? 1.0f - f.lies() / (20.0f * Math.max(1, match.rules.whole("flag_reset_time", 30))) : -1.0f;
            out.add(new Mark(own ? "defend" : "flag", f.at, f.team, null, share, ""));
        }
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        Burden own = flag(bot.team);
        int rank = (int) match.seats.stream().filter(s -> s.bot && s.team == bot.team && match.seats.indexOf(s) < match.seats.indexOf(bot)).count();
        for (Burden f : flags) {
            if (f.holder == bot) {
                Vec3 goal = goal(bot.team);
                if (goal != null) {
                    out.add(new Task("home", goal, 10.0f, 0.8f, true));
                }
                return;
            }
        }
        if (own != null && own.state == Burden.State.CARRIED && own.holder.alive()) {
            out.add(new Task("stop thief", own.at, 7.5f, 1.5f, false));
        } else if (own != null && own.state == Burden.State.DOWN) {
            out.add(new Task("save flag", own.at, 8.2f, 0.7f, true));
        }
        for (Burden f : flags) {
            if (f.team == bot.team) {
                continue;
            }
            if (f.state == Burden.State.CARRIED) {
                out.add(new Task("escort", f.at, rank % 2 == 0 ? 6.0f : 4.0f, 5.0f, false));
            } else if (rank % 3 != 2 || single) {
                out.add(new Task("steal", f.at, f.state == Burden.State.DOWN ? 8.0f : bot.body.position().distanceTo(f.at) < 9.0 ? 8.5f : 5.0f, 0.6f, true));
            }
        }
        if (own != null && own.state == Burden.State.HOME && (rank % 3 == 2 || single && rank % 3 == 0)) {
            // Somebody stays at home and walks about there.
            Vec3 post = own.at.add(Math.cos(rank * 2.1 + match.now() / 400) * 7.0, 0.0, Math.sin(rank * 2.1 + match.now() / 400) * 7.0);
            out.add(new Task("guard", post, 4.0f, 2.5f, true));
        }
    }

    @Override
    void died(Seat victim, Seat killer, Feats.How how) {
        if (killer != null && killer != victim && !killer.friend(victim) && carries(killer)) {
            match.feat(killer, victim, "flag carrier kill");
        }
    }
}
