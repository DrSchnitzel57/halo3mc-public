package dev.halo3mc.mind;

import dev.halo3mc.arena.Roads;
import dev.halo3mc.match.Rival;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.Machines;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Somebody in a match who has got hold of a machine: it takes him where he has to go, and he fights with it on the way. */
final class Ride extends Acts.Act {
    private final Rival rival;
    private HaloVehicleEntity machine;
    private Wheel wheel;
    private Rival.Goal goal;
    private List<Roads.Step> way;
    private int at;
    private CompletableFuture<List<Roads.Step>> asked;
    private Vec3 askedFor;
    private int askedOn;
    private int next;
    private int waits;
    private int idle;
    private int stalls;
    /** Since when he has stood in a tank and looked after something, or -1. */
    private int parked = -1;
    private Vec3 beat;
    private int beats;

    Ride(Brain b, Rival rival) {
        super(b, "riding");
        this.rival = rival;
    }

    @Override
    boolean wants() {
        return mob.isPassenger();
    }

    @Override
    String says() {
        return machine == null ? name : String.format(java.util.Locale.ROOT, "%s %s %s, way %s, asked %s, waits %d, stalls %s, parked %d", name, wheel == null ? "along" : "drives",
                goal == null ? "nowhere" : "to " + goal.name() + " " + goal.worth() + " " + Math.round(left()) + " off", way == null ? "none" : at + "/" + way.size(), asked != null, waits - b.now(),
                wheel == null ? "-" : wheel.stalls() - stalls, parked < 0 ? 0 : b.now() - parked);
    }

    @Override
    void start() {
        b.legs.halt();
        machine = mob.getVehicle() instanceof HaloVehicleEntity v ? v : null;
        wheel = Wheel.of(b);
        goal = null;
        way = null;
        asked = null;
        askedFor = null;
        next = 0;
        idle = b.now();
        stalls = 0;
        parked = -1;
        // Whoever has room for friends gives them a moment.
        waits = b.now() + (wheel != null && friend(16.0) ? 70 : 0);
    }

    private boolean friend(double within) {
        if (Machines.isStaticTurret(machine.vehicleId()) || !machine.crew().offersMore()) {
            return false;
        }
        for (LivingEntity e : Field.of(b.level()).fighters()) {
            if (e != mob && !e.isPassenger() && !mob.foe(e) && (e instanceof Rival || e instanceof net.minecraft.world.entity.player.Player)
                    && e.distanceTo(mob) < within) {
                return true;
            }
        }
        return false;
    }

    private void out(int ticks) {
        rival.leave(machine, ticks);
        machine.crew().leave(mob);
    }

    private double left() {
        return goal == null ? 0.0 : Legs.flat(goal.at(), machine.position());
    }

    @Override
    void think() {
        if (machine == null) {
            return;
        }
        if (machine.wrecked() || machine.isFlipped()) {
            out(200);
            return;
        }
        if (wheel == null && machine.crew().at(0) == mob) {
            wheel = Wheel.of(b);
        }
        if (b.now() >= next || goal != null && !rival.still(goal)) {
            next = b.now() + 40 + random.nextInt(30);
            goal = rival.ride(goal);
        }
        boolean must = goal != null && goal.worth() >= 5.0f;
        boolean fights = b.target != null && b.now() - b.target.seenAt < 80;
        if (fights) {
            idle = b.now();
        }
        if (wheel == null) {
            rides(must, fights);
            return;
        }
        if (b.now() < waits && !fights && friend(16.0)) {
            wheel.park();
            return;
        }
        boolean armed = !machine.gunPath(mob).isEmpty() || machine.vehicleId().equals("chopper");
        boolean first = must && goal.worth() >= 8.0f && left() > 24.0 && !wheel.flies();
        if (fights && armed && !first && b.target.far < 70.0) {
            wheel.think();
            way = null;
            askedFor = null;
            return;
        }
        if (goal == null) {
            wheel.park();
            return;
        }
        if (wheel.flies()) {
            if (wheel.stalls() >= stalls + 5) {
                out(900);
                return;
            }
            boolean drops = must && goal.worth() >= 8.0f;
            if (drops && left() < 9.0 && !fights) {
                out(400);
            } else if (drops && left() > 40.0 || drops && !fights && left() < 60.0) {
                wheel.follow(goal.at().add(0.0, left() < 30.0 ? 8.0 : 24.0, 0.0), false, left() > 60.0);
            } else {
                // Otherwise he keeps an eye on the whole map from above.
                if (beat == null || Legs.flat(beat, machine.position()) < 26.0 || b.now() > beats) {
                    beat = rival.beat(60.0);
                    beats = b.now() + 300;
                }
                wheel.follow(beat, false, false);
            }
            return;
        }
        drives(must);
    }

    private void drives(boolean must) {
        Roads roads = Roads.of(b.level());
        if (wheel.stalls() >= stalls + 3) {
            out(900);
            return;
        }
        Vec3 here = machine.position();
        double left = left();
        if (left < (must ? 11.0 : 16.0) && Math.abs(goal.at().y - here.y) < 6.0) {
            arrived(must);
            return;
        }
        if (roads == null) {
            wheel.heads(goal.at(), left > 60.0); // on open land he looks out for himself
            return;
        }
        if (asked != null && asked.isDone()) {
            way = asked.isCompletedExceptionally() ? null : asked.join();
            asked = null;
            at = 0;
            if (way == null) {
                out(400);
                return;
            }
        }
        boolean off = askedFor == null || askedFor.distanceTo(goal.at()) > Math.max(3.0, left * 0.15);
        if (asked == null && (way == null || off) && b.now() - askedOn > 20 || way != null && at < way.size() && Legs.flat(here, way.get(at).at()) > 14.0) {
            askedOn = b.now();
            askedFor = goal.at();
            asked = roads.drive(here, goal.at(), mob.getId() * 17, (int) Math.ceil(machine.getBbWidth() * 0.5));
            way = off ? way : null;
        }
        if (way == null) {
            return; // goes on the way he goes until he knows better
        }
        // On along the way as he passes its places.
        int most = at;
        double least = Double.MAX_VALUE;
        for (int i = at; i < Math.min(way.size(), at + 14); i++) {
            double d = here.distanceTo(way.get(i).at());
            if (d < least) {
                least = d;
                most = i;
            }
        }
        at = most;
        if (at >= way.size() - 3) {
            // As near as wheels get.
            way = null;
            askedFor = null;
            if (left < 40.0 || must) {
                arrived(true);
            }
            return;
        }
        double ahead = 6.0 + machine.getDeltaMovement().horizontalDistance() * 9.0;
        int aim = Math.min(way.size() - 1, at + 3);
        for (int i = Math.min(way.size() - 1, at + (int) ahead); i > at + 3; i -= 2) {
            if (roads.straight(here, way.get(i).at(), machine.getBbWidth() * 0.4)) {
                aim = i;
                break;
            }
        }
        wheel.follow(way.get(aim).at(), false, left > 40.0 && aim > at + 12);
    }

    /** There: on foot from here, unless the machine is worth more than he is. */
    private void arrived(boolean must) {
        goal = must ? goal : null;
        next = must ? next : 0;
        boolean gun = !machine.gunPath(mob).isEmpty();
        if (must && !(gun && machine.vehicleId().matches("scorpion|wraith"))) {
            out(300);
            return;
        }
        parked = parked < 0 ? b.now() : parked;
        if (must && b.now() - parked > 140 + mob.getId() % 5 * 20) {
            // A tank that only stands in its own base helps nobody: once round, and back.
            goal = rival.round();
            next = b.now() + 300;
            parked = -1;
            return;
        }
        wheel.park();
    }

    /** With somebody else at the wheel, or nobody. */
    private void rides(boolean must, boolean fights) {
        if (Machines.isStaticTurret(machine.vehicleId())) {
            if (b.now() - idle > 160 || must && goal.worth() >= 8.0f && !fights) {
                out(500);
            }
            return;
        }
        Entity driver = machine.crew().at(0);
        double fast = machine.getDeltaMovement().horizontalDistance();
        if (driver != null) {
            waits = b.now() + 40;
            if (must && goal.worth() >= 6.0f && left() < 14.0 && fast < 0.4) {
                out(300);
            }
        } else if (b.now() > waits && fast < 0.3) {
            out(30); // comes back for the wheel
        }
    }

    @Override
    void tick() {
        b.fires = b.target != null && b.target.seen;
        if (wheel != null) {
            wheel.tick();
        }
    }

    @Override
    void stop() {
        if (wheel != null) {
            wheel.let();
        }
        wheel = null;
        machine = null;
    }

    /** Goes for a machine that is worth it. */
    static final class Board extends Acts.Act {
        private final Rival rival;
        private HaloVehicleEntity machine;
        private boolean steals;
        private int next;

        Board(Brain b, Rival rival) {
            super(b, "climb");
            this.rival = rival;
        }

        @Override
        boolean wants() {
            if (b.now() < next || mob.isPassenger() || rival.driving() < 0.0f) {
                return false;
            }
            next = b.now() + 25 + random.nextInt(20);
            boolean fights = b.target != null && b.now() - b.target.seenAt < 60;
            Rival.Goal goal = rival.ride(null);
            double trip = goal == null ? 0.0 : goal.at().distanceTo(mob.position());
            machine = null;
            double most = 9.0;
            for (HaloVehicleEntity v : level().getEntitiesOfClass(HaloVehicleEntity.class, mob.getBoundingBox().inflate(28.0, 10.0, 28.0))) {
                if (v.wrecked() || v.isFlipped() || !v.isAlive() || rival.noUse(v)) {
                    continue;
                }
                double far = v.distanceTo(mob);
                boolean foes = v.crew().seated().stream().anyMatch(e -> e instanceof LivingEntity l && mob.foe(l));
                double fast = v.getDeltaMovement().horizontalDistance();
                double worth;
                if (foes) {
                    if (far > 9.0 || fast > 0.45 || !v.crew().grabs(mob)) {
                        continue;
                    }
                    worth = 40.0;
                } else if (!v.crew().seatFor(mob, "") || fast > 0.3) {
                    continue;
                } else if (Machines.isStaticTurret(v.vehicleId())) {
                    worth = fights && b.target.far > 10.0 && far < 10.0 ? 24.0 : 0.0;
                } else {
                    boolean waits = v.crew().at(0) != null;
                    worth = (v.gunPath().isEmpty() ? 0.0 : 26.0) + (trip > 45.0 ? 26.0 : 0.0) + (waits ? 14.0 : 0.0) + (rival.driving() - 0.5) * 24.0
                            - (fights && far > 8.0 ? 30.0 : 0.0);
                }
                worth -= far * 0.8;
                if (worth > most) {
                    most = worth;
                    machine = v;
                    steals = foes;
                }
            }
            return machine != null;
        }

        @Override
        boolean goes() {
            return !mob.isPassenger() && machine.isAlive() && !machine.wrecked() && age() < 200 && !b.legs.lost() && machine.distanceTo(mob) < 32.0f
                    && (steals ? machine.crew().grabs(mob) : machine.crew().seatFor(mob, ""));
        }

        @Override
        void think() {
            Vec3 at = machine.crew().door(mob);
            chase(at == null ? machine.position() : at, rival.haste(b.target == null));
            if (machine.distanceTo(mob) < 7.0f && machine.crew().climb(mob)) {
                b.legs.halt();
            }
        }

        @Override
        void tick() {
            b.fires = b.target != null && b.target.seen && rival.gun() != null && !rival.isSprinting();
        }

        @Override
        void stop() {
            if (!mob.isPassenger() && machine != null) {
                rival.leave(machine, 200);
            }
            b.legs.halt();
            next = b.now() + 40;
        }
    }
}
