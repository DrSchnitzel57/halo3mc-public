package dev.halo3mc.vehicle;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Grenades;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.arms.Row;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloMotions.Mark;
import dev.halo3mc.motion.HaloMotions.Motion;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Who sits where in a machine, and what he is doing there: climbing in or out, being thrown out, or hanging on to a
 * machine that belongs to somebody else. Everybody keeps the seat he took; the places to grab hold of a machine are
 * numbered from {@link #GRAB} on. How long each of these takes, and when in it the deed is done, are the lengths and
 * marks of Halo's own motions for it.
 */
public final class HaloCrew {
    /** Numbers of the places to hang on to a machine start here. */
    public static final int GRAB = 100;
    private static final String CHIEF = "objects/characters/masterchief/masterchief";
    /** How far his own body reaches past Halo's distance to a door, blocks. */
    private static final double ARM = 0.6;

    /** What somebody aboard is doing. */
    public enum Act {
        SIT(""), ENTER("enter"), EXIT("exit"), EJECT("ejection"), GRAB("enter"), BOARD("board"), HOLD(""), MELEE("melee"),
        GRENADE("throw_grenade");

        /** What Halo calls the motion for it; empty when he just stays as he is. */
        public final String motion;

        Act(String motion) {
            this.motion = motion;
        }
    }

    /** Somebody aboard. */
    public static final class Rider {
        public final int id;
        final Entity who;
        public int seat;
        public Act act;
        /** Goes up each time he starts something. */
        public int serial;
        int ticks;
        boolean done;
        /** The seat he just came from by a motion that ends in the one he has now. */
        boolean arrived;

        Rider(int id, Entity who, int seat, Act act) {
            this.id = id;
            this.who = who;
            this.seat = seat;
            this.act = act;
        }

        /** Whether he can use what is at his place. */
        public boolean ready() {
            return seat < GRAB && act == Act.SIT;
        }

        /** Whether he slid into this seat out of another motion, rather than climbing in. */
        public boolean arrived() {
            return arrived;
        }
    }

    /** Where he can get in or grab hold: a seat, or {@link #GRAB} and more. */
    public record Offer(int seat, String label) {
        public boolean grab() {
            return seat >= GRAB;
        }
    }

    private record Planted(LivingEntity by, String kind, String mount, String marker, int[] left) {
    }

    private final HaloVehicleEntity machine;
    private List<Rider> riders = List.of();
    private final Map<UUID, Integer> remembered = new HashMap<>();
    private final List<Planted> planted = new ArrayList<>();
    private int wanted = -1;
    private Act beginning = Act.SIT;

    HaloCrew(HaloVehicleEntity machine) {
        this.machine = machine;
    }

    // ------------------------------------------------------------------ who

    /** What is known about somebody aboard, or null. */
    public Rider of(Entity who) {
        for (Rider r : riders) {
            if (r.id == who.getId()) {
                return r;
            }
        }
        return null;
    }

    /** The number of his seat, or -1 when he is not aboard. */
    public int seat(Entity who) {
        Rider r = of(who);
        // A client can hear who is aboard a moment before it hears where.
        return r != null ? r.seat : machine.level().isClientSide() ? machine.getPassengers().indexOf(who) : -1;
    }

    /** Whoever has a seat, or null. */
    public Entity at(int seat) {
        for (Entity e : machine.getPassengers()) {
            if (seat(e) == seat) {
                return e;
            }
        }
        return null;
    }

    /** Whoever has a seat and is ready to use what is there, or null. */
    public Entity working(int seat) {
        Entity e = at(seat);
        Rider r = e == null ? null : of(e);
        return r == null || r.ready() ? e : null;
    }

    /** Everybody in a real seat. */
    public List<Entity> seated() {
        List<Entity> out = new ArrayList<>();
        for (Entity e : machine.getPassengers()) {
            if (seat(e) < GRAB) {
                out.add(e);
            }
        }
        return out;
    }

    /** Whoever hangs on to it, or null. */
    public Entity boarder() {
        for (Entity e : machine.getPassengers()) {
            if (seat(e) >= GRAB) {
                return e;
            }
        }
        return null;
    }

    private static boolean hostile(Entity who, Entity to) {
        if (who == to) {
            return false;
        }
        if (who instanceof dev.halo3mc.entity.HaloMobEntity mob && to instanceof LivingEntity t) {
            return mob.canAttack(t) && mob.mayStrikeVictim(t);
        }
        if (to instanceof dev.halo3mc.entity.HaloMobEntity mob) {
            return mob.hostileToPlayer();
        }
        return dev.halo3mc.match.Matches.foes(who, to)
                || to instanceof net.minecraft.world.entity.monster.Enemy;
    }

    // ------------------------------------------------------------------ where he can get in

    /** What pressing the button here would do, or null. */
    public Offer offer(Entity who) {
        if (machine.wrecked() || !machine.isAlive() || !machine.admits(who)) {
            return null;
        }
        if (!dev.halo3mc.match.Matches.rides(who, false)) {
            return null;
        }
        List<Entity> crew = seated();
        boolean enemy = false;
        for (Entity e : crew) {
            enemy |= hostile(who, e);
        }
        String id = machine.vehicleId();
        Vec3 from = who.position().add(0.0, who.getBbHeight() * 0.5, 0.0);
        boolean mob = !(who instanceof Player);
        Offer best = null;
        double least = Double.MAX_VALUE;
        if (enemy) {
            HaloMotions graph = graph(who);
            List<HaloVehicleSeats.Grab> grabs = HaloVehicleSeats.grabs(id);
            for (int i = 0; i < grabs.size() && boarder() == null; i++) {
                HaloVehicleSeats.Grab g = grabs.get(i);
                if (graph == null || graph.find(g.seat().label(), "any", "any", Act.GRAB.motion) == null || !g.heavy() && at(g.taken()) == null) {
                    continue;
                }
                double far = far(from, g.seat(), g.door());
                if (far < least && far <= g.door().radius() + ARM) {
                    least = far;
                    best = new Offer(GRAB + i, g.seat().label());
                }
            }
            return best;
        }
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(id);
        for (int i = 0; seats != null && i < seats.length; i++) {
            HaloVehicleSeats.Door door = HaloVehicleSeats.door(id, i);
            if (at(i) != null && !yields(who, at(i)) || (mob ? !fits(who, i) : door.aiOnly()) || door.needsDriver() && at(0) == null) {
                continue;
            }
            double far = far(from, seats[i], door);
            if (far > door.radius() + ARM) {
                continue;
            }
            far += at(i) != null ? 1.2 : 0.0; // an empty one is as good, if it is not much farther
            // Those who play a match think of the wheel first.
            boolean plays = who instanceof dev.halo3mc.match.Rival;
            far -= mob && (plays ? i == 0 : i > 0 && seats[i].turret()) ? 100.0 : 0.0;
            if (far < least) {
                least = far;
                best = new Offer(i, seats[i].label());
            }
        }
        return best;
    }

    /**
     * Whether a seat is for one of Halo's creatures: its body has to know how to sit there. The wheel it only
     * takes when it knows how to drive, and leaves it to a player of its own side who might want it.
     */
    private boolean fits(Entity who, int seat) {
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(machine.vehicleId());
        HaloMotions graph = graph(who);
        if (seats == null || graph == null || !graph.modes().contains(seats[seat].label())) {
            return false;
        }
        if (seat != 0 || Machines.isStaticTurret(machine.vehicleId())) {
            return true;
        }
        if (!(who instanceof dev.halo3mc.entity.HaloMobEntity mob) || !dev.halo3mc.mind.Brain.drives(mob, machine.vehicleId())) {
            return false;
        }
        boolean aboard = seated().stream().anyMatch(e -> e instanceof Player);
        for (Player p : machine.level().players()) {
            if (!aboard && !p.isSpectator() && !mob.foe(p) && p.distanceToSqr(machine) < 24.0 * 24.0) {
                return false;
            }
        }
        return true;
    }

    /** Whether there is a seat for one of Halo's creatures; {@code how} is what its style calls getting there, or "". */
    public boolean seatFor(dev.halo3mc.entity.HaloMobEntity who, String how) {
        if (machine.isAlive() && !machine.wrecked() && !machine.isFlipped() && machine.admits(who) && dev.halo3mc.match.Matches.rides(who, true) && (how.isEmpty() || who.brain().mind.can(how))) {
            for (Entity e : seated()) {
                if (hostile(who, e)) {
                    return false;
                }
            }
            return room(who);
        }
        return false;
    }

    /** Whether it could grab hold of the machine. */
    public boolean grabs(dev.halo3mc.entity.HaloMobEntity who) {
        HaloMotions graph = graph(who);
        if (graph == null || boarder() != null || !machine.isAlive() || !machine.admits(who)) {
            return false;
        }
        for (HaloVehicleSeats.Grab g : HaloVehicleSeats.grabs(machine.vehicleId())) {
            if (graph.find(g.seat().label(), "any", "any", Act.GRAB.motion) != null && (g.heavy() || at(g.taken()) != null)) {
                return true;
            }
        }
        return false;
    }

    /** Where it would have to go to get in, or null. */
    public Vec3 door(dev.halo3mc.entity.HaloMobEntity who) {
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(machine.vehicleId());
        boolean foes = seated().stream().anyMatch(e -> hostile(who, e));
        Vec3 best = null;
        double least = Double.MAX_VALUE;
        List<HaloVehicleSeats.Grab> grabs = foes ? HaloVehicleSeats.grabs(machine.vehicleId()) : List.of();
        for (int i = 0; seats != null && i < (foes ? grabs.size() : seats.length); i++) {
            HaloVehicleSeats.Seat seat = foes ? grabs.get(i).seat() : seats[i];
            HaloVehicleSeats.Door door = foes ? grabs.get(i).door() : HaloVehicleSeats.door(machine.vehicleId(), i);
            if (!foes && (at(i) != null || !fits(who, i))) {
                continue;
            }
            Vec3 at = place(seat.mount(), door.marker().isEmpty() ? seat.marker() : door.marker(), null);
            if (at != null && at.distanceToSqr(who.position()) < least) {
                least = at.distanceToSqr(who.position());
                best = at;
            }
        }
        return best;
    }

    /** Whether somebody sits where he can use his own gun. */
    public boolean handsFree(Entity who) {
        Rider r = of(who);
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(machine.vehicleId());
        return r != null && r.ready() && r.seat > 0 && r.seat < GRAB && seats != null && !seats[r.seat].turret()
                && !HaloVehicleSeats.door(machine.vehicleId(), r.seat).quiet();
    }

    /** Whether anybody could still get in at all, ignoring where he stands. */
    boolean room(Entity who) {
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(machine.vehicleId());
        for (int i = 0; seats != null && i < seats.length; i++) {
            HaloVehicleSeats.Door door = HaloVehicleSeats.door(machine.vehicleId(), i);
            if (at(i) == null && (who instanceof Player ? !door.aiOnly() : fits(who, i)) && !(door.needsDriver() && at(0) == null)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a friend of whoever drives could still sit down. */
    public boolean offersMore() {
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(machine.vehicleId());
        for (int i = 1; seats != null && i < seats.length; i++) {
            if (at(i) == null && !HaloVehicleSeats.door(machine.vehicleId(), i).aiOnly()) {
                return true;
            }
        }
        return false;
    }

    private double far(Vec3 from, HaloVehicleSeats.Seat seat, HaloVehicleSeats.Door door) {
        Vec3 at = place(seat.mount(), door.marker().isEmpty() ? seat.marker() : door.marker(), null);
        return at == null ? machine.position().distanceTo(from) : at.distanceTo(from);
    }

    /** Where a marker of the machine is now, or a point given relative to it. */
    Vec3 place(String mount, String marker, Vector3f within) {
        double[] origin = new double[3];
        Frame frame = machine.frame(origin);
        Frame.Piece piece = frame == null ? null : frame.at(mount);
        Matrix4f m = piece == null ? null : piece.marker(marker, new Matrix4f());
        if (m == null) {
            return null;
        }
        Vector3f p = m.transformPosition(within == null ? new Vector3f() : new Vector3f(within));
        return new Vec3(origin[0] + p.x, origin[1] + p.y, origin[2] + p.z);
    }

    // ------------------------------------------------------------------ in and out

    /** He gets in at the nearest door, or grabs hold of it. */
    public boolean climb(LivingEntity who) {
        Offer o = offer(who);
        if (o != null && !o.grab() && at(o.seat()) != null) {
            move(at(o.seat()), o.seat());
        }
        return o != null && take(who, o.seat(), o.grab() ? Act.GRAB : Act.ENTER);
    }

    /** Whether one of Halo's people gets up for a player of his own side who wants to sit there. */
    private boolean yields(Entity who, Entity sits) {
        Rider r = of(sits);
        return who instanceof Player && sits instanceof dev.halo3mc.entity.HaloMobEntity mob && r != null && r.act == Act.SIT && !mob.hostileToPlayer();
    }

    /** He moves over to another seat, or gets out when there is none. */
    private void move(Entity who, int from) {
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(machine.vehicleId());
        int to = -1;
        for (int i = 1; seats != null && i < seats.length && to < 0; i++) {
            to = i != from && at(i) == null && fits(who, i) ? i : -1;
        }
        who.stopRiding();
        if (to >= 0) {
            take(who, to, Act.SIT);
        }
    }

    /** Puts somebody at a place. */
    public boolean take(Entity who, int seat, Act how) {
        wanted = seat;
        beginning = how;
        try {
            return who.startRiding(machine, true, true);
        } finally {
            wanted = -1;
            beginning = Act.SIT;
        }
    }

    /** He is aboard now. */
    void joined(Entity who) {
        if (machine.level().isClientSide() || of(who) != null) {
            return;
        }
        Integer before = remembered.remove(who.getUUID());
        int seat = wanted >= 0 ? wanted : before != null && at(before) == null ? before : 0;
        while (wanted < 0 && at(seat) != null) {
            seat++;
        }
        Rider r = new Rider(who.getId(), who, seat, Act.SIT);
        riders = new ArrayList<>(riders);
        riders.add(r);
        go(r, beginning);
    }

    void left(Entity who) {
        Rider r = machine.level().isClientSide() ? null : of(who);
        if (r != null) {
            gone = r;
            riders = new ArrayList<>(riders);
            riders.remove(r);
            tell();
        }
    }

    /** He wants out. */
    public void leave(Entity who) {
        Rider r = of(who);
        if (r != null && (r.act == Act.SIT || r.act == Act.HOLD)) {
            go(r, Act.EXIT);
        } else if (r == null) {
            who.stopRiding();
        }
    }

    /** Whoever hangs on strikes it or pushes a grenade in. */
    public void strike(LivingEntity who, String grenade) {
        Rider r = of(who);
        if (r == null || r.act != Act.HOLD) {
            return;
        }
        if (grenade.isEmpty()) {
            go(r, Act.MELEE);
        } else if (!(who instanceof Player p) || Guns.bottomless(p) || Grenades.count(p, grenade) > 0) {
            pushing = grenade;
            go(r, Act.GRENADE);
        }
    }

    private String pushing = "";

    private void go(Rider r, Act act) {
        r.act = act;
        r.ticks = 0;
        r.done = false;
        r.serial = r.serial + 1 & 0xFF;
        tell();
    }

    // ------------------------------------------------------------------ as time goes by

    private static HaloMotions graph(Entity who) {
        Body body = who instanceof Player ? null : Bodies.of(who);
        return HaloMotions.get(body == null || body.graph.isEmpty() ? CHIEF : body.graph);
    }

    private Motion motion(Rider r) {
        HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(machine.vehicleId(), r.seat);
        HaloMotions graph = seat == null || r.act.motion.isEmpty() ? null : graph(r.who);
        return graph == null ? null : graph.find(seat.label(), "any", "any", r.act.motion);
    }

    void tick(ServerLevel level) {
        for (Rider r : List.copyOf(riders)) {
            if (r.act == Act.SIT || !riders.contains(r)) {
                continue;
            }
            if (r.act == Act.HOLD) {
                if (seated().isEmpty()) {
                    go(r, Act.EXIT); // nobody left inside to bother
                }
                continue;
            }
            Motion m = motion(r);
            int most = m == null ? 0 : Math.round(m.seconds() * 20.0f);
            r.ticks++;
            if (!r.done && (r.act == Act.BOARD || r.act == Act.MELEE || r.act == Act.GRENADE)
                    && r.ticks >= (m == null ? 0 : m.when(Mark.KEY, m.seconds() * 0.5f) * 20.0f)) {
                r.done = true;
                deed(level, r);
            }
            if (r.ticks < most || !riders.contains(r)) {
                continue;
            }
            switch (r.act) {
                case ENTER -> go(r, Act.SIT);
                case GRAB -> go(r, grab(r).heavy() ? Act.HOLD : Act.BOARD);
                case BOARD -> settle(level, r);
                case MELEE -> go(r, Act.HOLD);
                case GRENADE -> go(r, Act.EXIT);
                case EXIT, EJECT -> out(r, m);
                default -> {
                }
            }
        }
        for (Iterator<Planted> all = planted.iterator(); all.hasNext(); ) {
            Planted p = all.next();
            if (--p.left[0] <= 0) {
                all.remove();
                Vec3 at = place(p.mount, p.marker, null);
                Grenades.board(level, p.by, p.kind, at == null ? machine.position().add(0.0, 1.5, 0.0) : at);
            }
        }
    }

    private HaloVehicleSeats.Grab grab(Rider r) {
        return HaloVehicleSeats.grabs(machine.vehicleId()).get(r.seat - GRAB);
    }

    private void deed(ServerLevel level, Rider r) {
        HaloVehicleSeats.Grab g = grab(r);
        LivingEntity who = (LivingEntity) r.who;
        Body body = Bodies.of(who);
        switch (r.act) {
            case BOARD -> {
                Entity victim = at(g.taken());
                Rider out = victim == null ? null : of(victim);
                if (out != null) {
                    go(out, Act.EJECT);
                    if (g.taken() == 0) {
                        dev.halo3mc.match.Matches.jacked(who, victim, machine.vehicleId());
                    }
                    strike(level, who, victim, body == null ? "" : body.unit.path("eviction_melee_damage"));
                }
            }
            case MELEE -> strike(level, who, machine, body == null ? "" : body.unit.path("boarding_melee_damage"));
            case GRENADE -> {
                if (who instanceof Player p && !Guns.bottomless(p)) {
                    Grenades.find(p, pushing).shrink(1);
                }
                planted.add(new Planted(who, pushing, g.seat().mount(), g.grenadeMarker(),
                        new int[] {Math.round(Grenades.boardingSeconds(pushing) * 20.0f)}));
            }
            default -> {
            }
        }
    }

    private static void strike(ServerLevel level, LivingEntity who, Entity victim, String path) {
        // The blow itself only shakes; what it does to whatever it lands on is filed beside it.
        Hurt hurt = Arms.get().hurts.get(path + "_effect");
        hurt = hurt != null ? hurt : Arms.get().hurts.get(path);
        if (hurt == null) {
            return;
        }
        Vec3 at = victim.position().add(0.0, victim.getBbHeight() * 0.5, 0.0);
        Vec3 way = at.subtract(who.getEyePosition());
        Blow blow = new Blow(level, who, who, hurt, hurt.points(1.0f), Bodies.whole(victim), at,
                way.lengthSqr() < 1.0e-6 ? new Vec3(0.0, -1.0, 0.0) : way.normalize(), true);
        victim.hurtServer(level, blow, blow.points * Arms.HEALTH);
    }

    /** The seat he emptied is his. */
    private void settle(ServerLevel level, Rider r) {
        HaloVehicleSeats.Grab g = grab(r);
        Entity still = at(g.taken());
        if (still != null) {
            Rider out = of(still);
            if (out == null) {
                still.stopRiding();
            } else {
                out(out, motion(out));
            }
        }
        r.seat = g.taken();
        r.arrived = g.enters();
        go(r, g.enters() ? Act.SIT : Act.ENTER);
        r.arrived = false;
    }

    /** Off it, where the motion brought him, with the speed it gave him. */
    private void out(Rider r, Motion m) {
        HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(machine.vehicleId(), r.seat);
        Vector3f from = m == null ? null : m.hips(0);
        Vector3f to = m == null ? null : m.hips(m.frames - 1);
        Vec3 start = seat == null || from == null ? null : place(seat.mount(), seat.marker(), from);
        Vec3 end = seat == null || to == null ? null : place(seat.mount(), seat.marker(), to);
        landing = end;
        try {
            r.who.stopRiding();
        } finally {
            landing = null;
        }
        Vec3 speed = machine.travelling();
        if (r.act == Act.EJECT) {
            Vec3 way = start == null || end == null || start.distanceToSqr(end) < 0.04 ? r.who.position().subtract(machine.position()).add(0.0, 0.6, 0.0)
                    : end.subtract(start);
            speed = speed.add(way.normalize().scale(0.42)).add(0.0, 0.22, 0.0);
        }
        r.who.setDeltaMovement(speed);
        r.who.syncVelocity = true;
    }

    /** Where the hips of whoever gets out just now are, or null. */
    private Vec3 landing;
    /** Who got out last. */
    private Rider gone;

    /** Where his feet come to stand when he gets out now, or null to leave it to the game. */
    Vec3 landing(LivingEntity who) {
        Vec3 near = landing;
        Rider r = gone != null && gone.id == who.getId() ? gone : of(who);
        if (near == null && r != null) {
            HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(machine.vehicleId(), r.seat);
            HaloVehicleSeats.Door door = HaloVehicleSeats.door(machine.vehicleId(), r.seat);
            near = seat == null ? null : place(seat.mount(), door.marker().isEmpty() ? seat.marker() : door.marker(), null);
        }
        if (near == null) {
            return null;
        }
        Vec3 out = near.subtract(machine.position()).multiply(1.0, 0.0, 1.0);
        out = out.lengthSqr() < 1.0e-3 ? who.getLookAngle().multiply(-1.0, 0.0, -1.0) : out;
        out = out.lengthSqr() < 1.0e-6 ? new Vec3(1.0, 0.0, 0.0) : out.normalize();
        for (double aside = 0.0; aside <= 3.0; aside += 0.5) {
            for (double up = 0.0; up <= 2.5; up += 0.25) {
                Vec3 feet = near.add(out.scale(aside)).add(0.0, up - who.getBbHeight() * 0.55, 0.0);
                // Nobody in particular: people pass the boxes of Halo's blocks, so theirs would always be free.
                if (who.level().noCollision(null, who.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(feet).deflate(1.0e-3))) {
                    return feet;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ telling clients, and the disk

    private void tell() {
        StringBuilder out = new StringBuilder();
        for (Rider r : riders) {
            out.append(out.isEmpty() ? "" : ";").append(r.id).append(':').append(r.seat).append(':').append(r.act.ordinal())
                    .append(':').append(r.serial).append(r.arrived ? ":1" : "");
        }
        machine.showCrew(out.toString());
    }

    /** What the server told. */
    void heard(String text) {
        List<Rider> now = new ArrayList<>();
        for (String one : text.isEmpty() ? new String[0] : text.split(";")) {
            String[] part = one.split(":");
            Rider r = new Rider(Integer.parseInt(part[0]), null, Integer.parseInt(part[1]), Act.values()[Integer.parseInt(part[2])]);
            r.serial = Integer.parseInt(part[3]);
            r.arrived = part.length > 4;
            now.add(r);
        }
        riders = now;
    }

    String saved() {
        StringBuilder out = new StringBuilder();
        for (Rider r : riders) {
            if (r.seat < GRAB) {
                out.append(out.isEmpty() ? "" : ";").append(r.who.getUUID()).append('=').append(r.seat);
            }
        }
        return out.toString();
    }

    void restore(String text) {
        for (String one : text.isEmpty() ? new String[0] : text.split(";")) {
            int cut = one.indexOf('=');
            try {
                remembered.put(UUID.fromString(one.substring(0, cut)), Integer.parseInt(one.substring(cut + 1)));
            } catch (RuntimeException ignored) {
                // Somebody edited it; he sits where there is room.
            }
        }
    }
}
