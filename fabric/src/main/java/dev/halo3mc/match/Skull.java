package dev.halo3mc.match;

import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Oddball: whoever holds the skull gets the points, for as long as he can hold on to it. */
final class Skull extends Mode {
    private final List<Thing> homes;
    private Burden ball;
    private long due;
    private int held;
    private Seat holds;
    private int told = Integer.MAX_VALUE;

    Skull(Match match) {
        super(match);
        homes = match.things.things.stream().filter(t -> t.name().equals("oddball_ball_spawn_point")).toList();
    }

    @Override
    boolean fits() {
        return !homes.isEmpty();
    }

    @Override
    void begin() {
        ball = new Burden(match, "oddball", -1);
        due = match.now() + 20L * match.rules.whole("ball_spawn_delay", 3);
        told = Integer.MAX_VALUE;
    }

    private void spawn(String how) {
        Thing at = homes.get(match.random.nextInt(homes.size()));
        ball.place(at.at().add(0.0, 0.35, 0.0), null);
        MatchNet.happens(match, how, null, null);
        due = 0;
    }

    @Override
    void tick() {
        if (due > 0) {
            if (match.now() >= due) {
                spawn("ball spawned");
            }
            return;
        }
        if (!ball.tick() || ball.state == Burden.State.DOWN && ball.lies() >= match.rules.whole("ball_inactive_respawn", 30) * 20L) {
            spawn("ball reset");
            return;
        }
        if (ball.state == Burden.State.CARRIED) {
            if (holds != ball.holder) {
                holds = ball.holder;
                held = 0;
            }
            if (++held % 20 == 0) {
                match.points(holds, match.rules.whole("carrying_points", 1));
                int s = held / 20;
                if (s == 10 || s == 20 || s == 30 || s == 45 || s == 60) {
                    match.feat(holds, null, "ball hold " + s + "s");
                }
                remains(holds);
            }
            return;
        }
        holds = null;
        for (Seat s : match.seats) {
            if (s.alive() && s.body instanceof Rival && ball.near(s, 0.5)) {
                take(s);
                return;
            }
        }
    }

    private void remains(Seat s) {
        int left = match.goal() - (s.team >= 0 ? match.points[s.team] : s.score);
        for (int mark : new int[] {25, 10}) {
            if (left <= mark && told > mark) {
                told = mark;
                MatchNet.happens(match, mark + " points remaining", s, null);
            }
        }
    }

    private void take(Seat s) {
        ball.take(s);
        MatchNet.happens(match, "ball picked up", s, null);
    }

    @Override
    boolean use(Seat s) {
        if (ball != null && ball.near(s, 0.9)) {
            take(s);
            return true;
        }
        return false;
    }

    @Override
    void end() {
        if (ball != null) {
            ball.clear();
        }
    }

    @Override
    void drop(Seat seat) {
        if (carries(seat)) {
            ball.drop();
            MatchNet.happens(match, "ball dropped", seat, null);
        }
    }

    @Override
    boolean carries(Seat seat) {
        return ball != null && ball.holder == seat && seat != null;
    }

    @Override
    boolean keeps(HaloGroundWeaponEntity thing) {
        return ball != null && ball.mine(thing);
    }

    @Override
    Traits traits(Seat seat) {
        return carries(seat) ? match.file.traits(match.rules.text("carrier_traits_name")) : Traits.SAME;
    }

    @Override
    double pull(Seat seat, Vec3 at) {
        if (ball == null || ball.at == null || ball.state == Burden.State.NONE) {
            return 0.0;
        }
        return match.file.pull("ball").at(Math.hypot(ball.at.x - at.x, ball.at.z - at.z), ball.at.y - at.y);
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        if (ball == null || ball.state == Burden.State.NONE || ball.holder == viewer) {
            return;
        }
        boolean friend = ball.holder != null && ball.holder.friend(viewer);
        out.add(new Mark(ball.holder == null ? "ball" : friend ? "defend" : "kill", ball.at, ball.holder == null ? -1 : ball.holder.team, ball.holder, -1.0f, ""));
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        if (ball == null || ball.state == Burden.State.NONE) {
            return;
        }
        if (ball.holder == bot) {
            // Away from everybody who wants it.
            Vec3 best = null;
            double most = -1.0e9;
            for (Spawns.Place p : match.spawns.all()) {
                double w = -Math.abs(p.at().distanceTo(bot.body.position()) - 14.0) * 0.6;
                for (Seat s : match.seats) {
                    if (s.alive() && !s.friend(bot)) {
                        w += Math.min(24.0, s.body.position().distanceTo(p.at()));
                    } else if (s.alive() && s != bot) {
                        w -= Math.min(24.0, s.body.position().distanceTo(p.at())) * 0.3;
                    }
                }
                if (w > most) {
                    most = w;
                    best = p.at();
                }
            }
            if (best != null) {
                out.add(new Task("keep away", best, 9.0f, 2.0f, true));
            }
            return;
        }
        boolean friend = ball.holder != null && ball.holder.friend(bot);
        out.add(new Task(friend ? "escort" : "ball", ball.at, friend ? 5.0f : ball.holder == null ? 8.2f : 6.5f, friend ? 5.0f : ball.holder == null ? 0.5f : 1.5f, true));
    }

    @Override
    void died(Seat victim, Seat killer, Feats.How how) {
        if (killer != null && killer != victim && !killer.friend(victim)) {
            match.points(killer, match.rules.whole("kill_points", 0));
            if (carries(killer)) {
                match.feat(killer, victim, "oddball carrier kill");
            }
        }
    }
}
