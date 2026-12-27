package dev.halo3mc.match;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;

/**
 * Those in a battle royale whom nobody is near: they walk, find guns and fall by the dice, and get a body as soon as a
 * player could see them. How many are left at what time is about the same every time, so that a match lasts as long as it should.
 */
final class Unseen {
    /** Blocks from the nearest player: nearer they have a body, farther they have none. */
    private static final double NEAR = 125.0, FAR = 185.0;
    /** So many have a body at once. */
    private static final int BODIES = 22;
    /** Seconds since the beginning, and the share of all that is still in it by then. */
    private static final double[][] LEFT = {{0, 1.0}, {70, 0.97}, {200, 0.78}, {400, 0.55}, {600, 0.38}, {780, 0.25}, {930, 0.15}, {1020, 0.08}, {1090, 0.02}, {1.0e6, 0.02}};
    /** Blocks in a tick. */
    private static final double RUNS = 0.32;

    private static final class One {
        Vec3 at;
        Vec3 to;
        String first = "", second = "";
        int grenades;
        /** How well he is, 0 to 1. */
        float well = 1.0f;
        /** When he touches the ground, 0 once he has. */
        long down;
        Pod pod;
        Stash.Spot after;
        long busy;

        int worth() {
            return (int) (Rival.use(first, 14.0) + Rival.use(second, 14.0) * 0.5 + grenades);
        }
    }

    private final Royale game;
    private final Match match;
    private final Map<Seat, One> all = new LinkedHashMap<>();
    private int people;

    Unseen(Royale game) {
        this.game = game;
        match = game.match;
    }

    Vec3 at(Seat s) {
        One o = all.get(s);
        return o == null ? null : o.pod != null ? o.pod.position() : o.at;
    }

    void forget(Seat s) {
        all.remove(s);
    }

    void clear() {
        all.values().forEach(o -> {
            if (o.pod != null) {
                o.pod.discard();
            }
        });
        all.clear();
    }

    /** He falls, to somewhere there is something to find; whoever is with a player comes down beside him. */
    void falls(Seat seat, Vec3 from) {
        One o = new One();
        people = Math.max(people, match.seats.size());
        Stash.Spot spot = null;
        for (int i = 0; i < 12 && spot == null; i++) {
            Stash.Spot s = game.stash.spots.get(match.random.nextInt(game.stash.spots.size()));
            spot = Math.hypot(s.at.x - from.x, s.at.z - from.z) < 190.0 && (s.sort != Stash.Sort.BASE || i > 9) ? s : null;
        }
        double a = match.random.nextDouble() * Math.PI * 2.0, far = 4.0 + match.random.nextDouble() * 14.0;
        o.at = spot == null ? from : new Vec3(spot.at.x + Math.cos(a) * far, spot.at.y, spot.at.z + Math.sin(a) * far);
        o.down = match.now() + 260 + match.random.nextInt(120);
        // Where the world stands still nothing falls.
        if ((game.seen(o.at, 260.0) || game.seen(from, 200.0)) && ticks(from) && ticks(o.at)) {
            o.pod = Pod.drop(match.level, from, match.random.nextFloat() * 360.0f, o.at, false, p -> {
                o.at = p.before();
                o.down = 0;
                o.pod = null;
            });
        }
        all.put(seat, o);
    }

    // ------------------------------------------------------------------ every tick

    void tick(long now) {
        for (Map.Entry<Seat, One> e : all.entrySet()) {
            One o = e.getValue();
            if (o.down == 0) {
                continue;
            }
            if (o.pod != null && !o.pod.isRemoved() && now < o.down + 200) {
                Seat lead = lead(e.getKey());
                Vec3 by = lead == null || !lead.alive() ? null : lead.body.position();
                if (by != null) {
                    double a = game.crew(e.getKey()).indexOf(e.getKey()) * 2.1;
                    o.pod.aim(by.add(Math.cos(a) * 7.0, 0.0, Math.sin(a) * 7.0));
                }
            } else if (now >= o.down) {
                if (o.pod != null) {
                    o.pod.discard();
                }
                o.down = 0;
                o.pod = null;
            }
        }
        if (now % 10 == 0) {
            for (Map.Entry<Seat, One> e : List.copyOf(all.entrySet())) {
                if (e.getValue().down == 0) {
                    goes(e.getKey(), e.getValue(), now);
                }
            }
            bodies();
        }
        if (now % (game.hurries() ? 14 : 20) == 0) {
            dice(now);
        }
    }

    private Seat lead(Seat of) {
        return game.crew(of).stream().filter(s -> !s.bot && s.alive()).findFirst().orElse(null);
    }

    /** Half a second of somebody's way. */
    private void goes(Seat seat, One o, long now) {
        if (game.outside(o.at)) {
            o.well -= game.burns() / 115.0f * 0.5f;
            if (o.well <= 0.0f) {
                match.gone(seat, null, o.at);
                all.remove(seat);
                return;
            }
        } else {
            o.well = Math.min(1.0f, o.well + 0.05f);
        }
        if (now < o.busy) {
            return;
        }
        Seat lead = lead(seat);
        double off = Math.hypot(o.at.x - game.nextX, o.at.z - game.nextZ) - game.nextWide * 0.85;
        if (lead != null) {
            o.after = null;
            o.to = lead.body.position();
        } else if (off > 0.0 && (game.closing || game.clock() < off / RUNS + 200.0)) {
            o.after = null;
            double a = match.random.nextDouble() * Math.PI * 2.0;
            o.to = o.to != null && Math.hypot(o.to.x - game.nextX, o.to.z - game.nextZ) < game.nextWide ? o.to
                    : new Vec3(game.nextX + Math.cos(a) * game.nextWide * 0.6, o.at.y, game.nextZ + Math.sin(a) * game.nextWide * 0.6);
        } else if (o.worth() < 13 && (o.after == null || o.after.empty())) {
            o.after = game.stash.nearest(o.at, 200.0, true);
            o.to = o.after == null ? null : o.after.at;
        }
        if (o.to == null) {
            double a = match.random.nextDouble() * Math.PI * 2.0, far = Math.sqrt(match.random.nextDouble()) * game.nextWide * 0.85;
            o.to = new Vec3(game.nextX + Math.cos(a) * far, o.at.y, game.nextZ + Math.sin(a) * far);
        }
        Vec3 way = new Vec3(o.to.x - o.at.x, 0.0, o.to.z - o.at.z);
        double step = RUNS * 10.0;
        if (way.length() <= step) {
            if (o.after != null) {
                takes(o, game.stash.take(o.after));
                o.busy = now + 50;
            }
            o.after = null;
            o.to = null;
            return;
        }
        Vec3 at = o.at.add(way.normalize().scale(step));
        o.at = new Vec3(at.x, game.land.height(at.x, at.z), at.z);
    }

    private void takes(One o, String gun) {
        if (gun.isEmpty()) {
            return;
        }
        o.grenades = Math.min(2, o.grenades + match.random.nextInt(2));
        if (o.first.isEmpty() || Rival.use(gun, 14.0) > Rival.use(o.first, 14.0)) {
            o.second = o.first;
            o.first = gun;
        } else if (o.second.isEmpty() || Rival.use(gun, 14.0) > Rival.use(o.second, 14.0)) {
            o.second = gun;
        }
    }

    // ------------------------------------------------------------------ bodies

    /** No body goes on where the world stands still. */
    private double far() {
        int goes = match.level.getServer().getPlayerList().getSimulationDistance();
        return goes <= 0 ? FAR : Math.min(FAR, goes * 16.0 - 10.0);
    }

    /** Where somebody has room to stand at a place or beside it: not in a tree. */
    static Vec3 stand(net.minecraft.server.level.ServerLevel level, Vec3 at) {
        for (int i = 0; i < 24; i++) {
            double a = i * 2.4, far = i * 0.22, x = at.x + Math.cos(a) * far, z = at.z + Math.sin(a) * far, y = Pod.ground(level, x, z);
            if (Math.abs(y - at.y) < 4.0 && level.noCollision(new net.minecraft.world.phys.AABB(x - 0.45, y + 0.05, z - 0.45, x + 0.45, y + 2.3, z + 0.45))) {
                return new Vec3(x, y + 0.05, z);
            }
        }
        return at.add(0.0, 0.05, 0.0);
    }

    /** Whether there is water where he would stand; he swims on without a body there. */
    private boolean wet(Vec3 at) {
        double y = Pod.ground(match.level, at.x, at.z);
        return !match.level.getFluidState(net.minecraft.core.BlockPos.containing(at.x, y - 0.5, at.z)).isEmpty();
    }

    private boolean ticks(Vec3 at) {
        return match.level.isPositionEntityTicking(net.minecraft.core.BlockPos.containing(at));
    }

    private double near(Vec3 at) {
        double near = 1.0e9;
        for (Vec3 p : game.eyes()) {
            near = Math.min(near, Math.hypot(p.x - at.x, p.z - at.z));
        }
        return near;
    }

    /** Whether a bot is stuck where nobody finds a way out: in a cave, or in deep water. He goes on without a body then, and is up on the land again. */
    private boolean stuck(Seat s, Rival r, long now) {
        Rest at = rests.get(s);
        if (at == null || at.at.distanceToSqr(r.position()) > 9.0) {
            rests.put(s, new Rest(r.position(), now));
            return false;
        }
        boolean fights = r.brain().target != null && !r.isInWater();
        return now - at.since > (r.isInWater() ? 240 : 500) && !fights && near(r.position()) > 40.0;
    }

    private record Rest(Vec3 at, long since) {
    }

    private final Map<Seat, Rest> rests = new java.util.HashMap<>();

    private void bodies() {
        double far = far();
        int have = 0;
        for (Seat s : match.seats) {
            if (!s.bot || !s.alive() || !(s.body instanceof Rival r)) {
                continue;
            }
            if (near(r.position()) <= far && ticks(r.position()) && !stuck(s, r, match.now())) {
                have++;
                continue;
            }
            One o = new One();
            o.at = r.position();
            o.first = r.carried(0);
            o.second = r.carried(1);
            o.grenades = r.brain().supplies();
            o.well = r.getHealth() / r.getMaxHealth();
            all.put(s, o);
            rests.remove(s);
            s.away = true;
            s.body = null;
            r.stopRiding();
            r.discard();
        }
        List<Map.Entry<Seat, One>> come = new ArrayList<>(all.entrySet().stream().filter(e -> e.getValue().down == 0 && near(e.getValue().at) < Math.min(NEAR, far - 40.0)).toList());
        come.sort(Comparator.comparingDouble(e -> near(e.getValue().at)));
        for (Map.Entry<Seat, One> e : come) {
            One o = e.getValue();
            if (have >= BODIES || !ticks(o.at) || wet(o.at) && near(o.at) > 45.0) {
                continue;
            }
            Vec3 at = stand(match.level, new Vec3(o.at.x, Pod.ground(match.level, o.at.x, o.at.z), o.at.z));
            Rival r = Rival.set(match, e.getKey(), new Spawns.Place(at, match.random.nextFloat() * 360.0f));
            if (r == null) {
                continue;
            }
            r.arm(o.first, o.second, o.grenades);
            r.setHealth(Math.max(1.0f, r.getMaxHealth() * o.well));
            e.getKey().body = r;
            e.getKey().away = false;
            e.getKey().cameOn = match.now();
            all.remove(e.getKey());
            have++;
        }
    }

    // ------------------------------------------------------------------ who gets whom

    private double due(long ticks) {
        double t = ticks / 20.0;
        for (int i = 1; i < LEFT.length; i++) {
            if (t < LEFT[i][0]) {
                double share = (t - LEFT[i - 1][0]) / (LEFT[i][0] - LEFT[i - 1][0]);
                return 1.0 + (people - 1) * (LEFT[i - 1][1] + (LEFT[i][1] - LEFT[i - 1][1]) * share);
            }
        }
        return 1.0;
    }

    private float pace = 1.0f;

    /** 1 when as many are left as there should be or more, 0 when a fifth of them is missing. */
    float pace() {
        return pace;
    }

    private void dice(long now) {
        double due = due(now - game.began), more = game.left() - due;
        pace = game.hurries() ? 1.0f : (float) Math.clamp(1.0 + more / Math.max(1.0, due * 0.2), 0.0, 1.0);
        if (!game.hurries() && (more <= 0.0 || match.random.nextDouble() > Math.min(0.75, more * 0.3))) {
            return;
        }
        List<Seat> who = new ArrayList<>(all.entrySet().stream().filter(e -> e.getValue().down == 0).map(Map.Entry::getKey).toList());
        if (game.hurries()) {
            match.seats.stream().filter(s -> s.bot && s.alive()).forEach(who::add);
        }
        Seat victim = null, killer = null;
        double most = -1.0e9;
        for (int i = 0; i < 24 && who.size() > 1; i++) {
            Seat a = who.get(match.random.nextInt(who.size())), b = who.get(match.random.nextInt(who.size()));
            if (a == b || a.friend(b) || lead(a) != null) {
                continue;
            }
            double w = worth(b) - worth(a) + match.random.nextDouble() * 12.0 - where(a).distanceTo(where(b)) * 0.2;
            if (w > most) {
                most = w;
                victim = a;
                killer = b;
            }
        }
        if (victim == null) {
            return;
        }
        Vec3 at = where(victim);
        One o = all.remove(victim), k = all.get(killer);
        if (o != null) {
            game.stash.leaves(at, k == null || k.worth() > 12 ? o.first : "", o.second);
            if (k != null) {
                takes(k, o.first);
                k.well = Math.max(0.2f, k.well - match.random.nextFloat() * 0.5f);
            }
        } else {
            victim.body.discard();
            victim.body = null;
        }
        match.gone(victim, killer, at);
    }

    private double worth(Seat s) {
        One o = all.get(s);
        return o == null ? 8.0 : o.worth() * (0.5 + o.well * 0.5);
    }

    private Vec3 where(Seat s) {
        One o = all.get(s);
        return o == null ? s.body.position() : o.at;
    }
}
