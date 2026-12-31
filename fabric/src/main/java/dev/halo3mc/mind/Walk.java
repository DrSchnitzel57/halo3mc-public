package dev.halo3mc.mind;

import dev.halo3mc.arena.Roads;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.physics.HaloChiefMovement;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Gets somebody about in one of Halo's maps by its {@link Roads}: around corners, over gaps, off ledges and up lifts. */
final class Walk {
    private final HaloMobEntity mob;
    private List<Roads.Step> steps;
    private int at;
    private CompletableFuture<List<Roads.Step>> asked;
    private Vec3 askedFor;
    private int askedOn = -100;
    private Vec3 goal;
    private boolean lost;
    /** How long he has been in the air on purpose. */
    private int flies;
    private Vec3 was = Vec3.ZERO;
    private int still;

    /** Ticks since the last bit of his way has brought him nearer, -1 once it no longer does; and how near he was. */
    private int tries = -1;
    private double nearest;
    /** How often in a row there was no way at all from where he stands, and ticks he still goes without one. */
    private int stranded, wild;

    Walk(HaloMobEntity mob) {
        this.mob = mob;
    }

    static Roads roads(HaloMobEntity mob) {
        return mob.flies() || !(mob.level() instanceof ServerLevel level) ? null : Roads.of(level);
    }

    boolean lost() {
        return lost;
    }

    /** For whoever looks into his head. */
    String says() {
        return (steps == null ? "no way" : "way " + at + "/" + steps.size() + (at < steps.size() ? " how " + steps.get(at).how() + String.format(java.util.Locale.ROOT, " %.1f %.1f %.1f",
                steps.get(at).at().x, steps.get(at).at().y, steps.get(at).at().z) : "")) + (asked != null ? " asked" : "") + (lost ? " lost" : "") + " still " + still + " flies " + flies
                + " tries " + tries + " wild " + wild + (goal == null ? " aimless" : "");
    }

    /** Whether he has nowhere left to go. */
    boolean done() {
        return steps == null && asked == null;
    }

    void halt() {
        steps = null;
        asked = null;
        askedFor = null;
        goal = null;
        tries = -1;
        lost = false;
        still = 0;
    }

    /** Sends him there. Asks for another way only when the old one no longer leads to the right place. */
    void go(Roads roads, Vec3 to) {
        goal = to;
        int now = mob.tickCount;
        Vec3 end = askedFor;
        double left = to.distanceTo(mob.position());
        boolean off = end == null || end.distanceTo(to) > Math.max(1.0, left * 0.12);
        if (!off && (steps != null || asked != null)) {
            return;
        }
        if (now - askedOn < (left > 24.0 ? 20 : 8) || !mob.onGround() && !mob.isInLiquid()) {
            return;
        }
        askedOn = now;
        askedFor = to;
        tries = -1;
        asked = roads.ask(mob.position(), to, mob.getId() * 31 + now / 600);
    }

    /** @return false when he stands still */
    boolean tick(Roads roads, float pace) {
        if (asked != null && asked.isDone()) {
            steps = asked.isCompletedExceptionally() ? null : asked.join();
            asked = null;
            stranded = steps == null ? stranded + 1 : 0;
            if (stranded >= 5) {
                // From here no road leads anywhere: on top of something a cannon has thrown him onto. He goes where he wants to, and falls.
                stranded = 0;
                wild = 70;
            }
            lost = steps == null || goal != null && steps.getLast().at().distanceTo(goal) > Math.max(6.0, 0.8 * mob.position().distanceTo(goal));
            at = steps == null || steps.size() < 2 ? 0 : 1;
            still = 0;
        }
        if (wild > 0 && goal != null) {
            wild--;
            if (mob.onGround()) {
                Vec3 way = goal.subtract(mob.position()).multiply(1.0, 0.0, 1.0);
                if (wild % 20 == 0 && way.lengthSqr() > 1.0) {
                    HaloChiefMovement.Pace p = HaloChiefMovement.pace();
                    Vec3 leap = way.normalize().scale(p.forward());
                    mob.leap(new Vec3(leap.x, p.jump() * 0.8, leap.z), null);
                } else {
                    steer(mob.position(), goal, 1.0f);
                }
            }
            return true;
        }
        if (steps == null) {
            return last(mob.position(), pace);
        }
        Vec3 here = mob.position();
        if (!mob.onGround() && !mob.isInLiquid()) {
            flies++;
            Vec3 v = mob.getDeltaMovement();
            if (flies > 30 && Math.abs(v.y) < 0.15) {
                // A lift holds him up and lets go of nobody who does not walk out of it.
                Vec3 way = (at < steps.size() ? steps.get(at).at() : goal == null ? here : goal).subtract(here).multiply(1.0, 0.0, 1.0);
                way = way.lengthSqr() < 0.04 ? Vec3.directionFromRotation(0.0f, mob.getId() * 77.0f) : way.normalize();
                double fast = HaloChiefMovement.pace().forward();
                mob.setDeltaMovement(way.x * fast, v.y, way.z * fast);
                return true;
            }
            if (at < steps.size() && (steps.get(at).how() == Roads.WALK || steps.get(at).how() == Roads.DROP)) {
                aim(here, steps.get(at).at());
            }
            return true; // whatever threw him knows where he comes down
        }
        if (flies > 0) {
            // Landed: goes on from the nearest of the next steps.
            int from = flies > 4 ? nearest(here, at, at + 12) : at;
            flies = 0;
            if (from < 0) {
                askedFor = null;
                steps = null;
                return false;
            }
            at = from;
        }
        while (at < steps.size() && reached(here, steps.get(at).at())) {
            at++;
        }
        if (at >= steps.size()) {
            steps = null;
            tries = 0;
            return last(here, pace);
        }
        Roads.Step next = steps.get(at);
        if (next.how() == Roads.WALK || next.how() == Roads.DROP) {
            ahead(roads, here);
            next = steps.get(at);
        }
        Vec3 to = next.at();
        if (next.how() == Roads.LEAP && at > 0) {
            Vec3 from = steps.get(at - 1).at();
            if (Legs.flat(here, from) > 0.45 && Legs.flat(here, to) > Legs.flat(from, to) - 0.2) {
                to = from;
            } else if (leap(here, to)) {
                return true;
            }
        } else if (next.how() == Roads.LIFT && at > 0) {
            to = steps.get(at - 1).at(); // stands in it until it takes him
        }
        if (next.how() == Roads.DROP) {
            // Off the ledge no faster than brings him down where he wants to be.
            double most = Legs.flat(here, to) / falling(here.y - to.y, 0.0) / HaloChiefMovement.pace().forward();
            pace = Math.min(pace, (float) Math.clamp(most * 1.3, 0.3, 1.0));
        } else if (at == steps.size() - 1) {
            pace = Math.min(pace, (float) Math.clamp(Legs.flat(here, to) / 1.6, 0.35, 1.0));
        }
        steer(here, to, pace);
        watch(roads, here);
        return true;
    }

    /** The roads end near most things and not at them. What is left he walks straight on, as long as that brings him nearer. */
    private boolean last(Vec3 here, float pace) {
        if (goal == null || lost || tries < 0 || !mob.onGround() || Math.abs(goal.y - here.y) > 1.6) {
            return false;
        }
        double left = Legs.flat(here, goal);
        if (left < 0.3 || left > 4.0) {
            return false;
        }
        nearest = tries == 0 ? left + 1.0 : nearest;
        tries = left < nearest - 0.05 ? 1 : tries + 1;
        nearest = Math.min(nearest, left);
        if (tries > 12) {
            tries = -1; // as near as it gets
            return false;
        }
        steer(here, goal, Math.min(pace, (float) Math.clamp(left / 1.6, 0.35, 1.0)));
        return true;
    }

    /** Whether he means to leave the ground: a leap, a drop or a lift is next. */
    boolean leaves() {
        return steps != null && at < steps.size() && steps.get(at).how() != Roads.WALK;
    }

    /** Ticks until somebody who falls at {@code down} is so much lower. */
    private static double falling(double height, double down) {
        double g = HaloChiefMovement.pace().gravity();
        return height <= 0.0 ? 2.0 : Math.max(2.0, (Math.sqrt(down * down + 2.0 * g * height) - down) / g);
    }

    /** In the air he pulls towards where he wants to come down, as anybody does who has run off a step too fast. */
    private void aim(Vec3 here, Vec3 to) {
        Vec3 v = mob.getDeltaMovement();
        double left = falling(here.y - to.y, Math.max(0.0, -v.y));
        double wx = (to.x - here.x) / left;
        double wz = (to.z - here.z) / left;
        double fast = Math.hypot(wx, wz);
        double most = Math.max(Math.hypot(v.x, v.z), HaloChiefMovement.pace().forward() * 0.5);
        double by = fast > most ? most / fast : 1.0;
        mob.setDeltaMovement(v.x + (wx * by - v.x) * 0.22, v.y, v.z + (wz * by - v.z) * 0.22);
    }

    private static boolean reached(Vec3 here, Vec3 p) {
        return Legs.flat(here, p) < 0.55 && Math.abs(here.y - p.y) < 1.4;
    }

    private int nearest(Vec3 here, int from, int to) {
        int best = -1;
        double most = 3.5;
        for (int i = Math.max(0, from - 2); i < Math.min(steps.size(), to); i++) {
            double d = here.distanceTo(steps.get(i).at());
            if (d < most) {
                most = d;
                best = i;
            }
        }
        return best;
    }

    /** Cuts corners wherever one can walk straight on. */
    private void ahead(Roads roads, Vec3 here) {
        int most = at;
        while (most + 1 < steps.size() && most < at + 14 && steps.get(most + 1).how() == Roads.WALK) {
            most++;
        }
        for (int i = most; i > at; i = i > at + 4 ? i - 3 : i - 1) {
            if (roads.straight(here, steps.get(i).at())) {
                at = i;
                return;
            }
        }
    }

    private boolean leap(Vec3 here, Vec3 to) {
        HaloChiefMovement.Pace p = HaloChiefMovement.pace();
        double far = Legs.flat(here, to);
        double[] v = Roads.throwTo(far, to.y - here.y, p.forward() * 1.15, p.jump(), p.gravity());
        if (v == null) {
            return false;
        }
        Vec3 along = to.subtract(here).multiply(1.0, 0.0, 1.0);
        along = far < 0.01 ? Vec3.ZERO : along.scale(v[0] / far);
        mob.leap(new Vec3(along.x, v[1], along.z), null);
        flies = 1;
        return true;
    }

    private void steer(Vec3 here, Vec3 to, float pace) {
        mob.steer(to.subtract(here).multiply(1.0, 0.0, 1.0), pace);
    }

    /** Whoever does not get on tries another way. */
    private void watch(Roads roads, Vec3 here) {
        if (mob.tickCount % 10 != 0) {
            return;
        }
        still = Legs.flat(here, was) < 0.25 && Math.abs(here.y - was.y) < 0.25 ? still + 1 : 0;
        was = here;
        boolean waits = steps.get(at).how() == Roads.LIFT && at > 0;
        if (still == 2 && mob.onGround() && !waits) {
            HaloChiefMovement.Pace p = HaloChiefMovement.pace();
            Vec3 way = steps.get(at).at().subtract(here).multiply(1.0, 0.0, 1.0);
            way = way.lengthSqr() < 1.0e-4 ? Vec3.ZERO : way.normalize().scale(p.forward() * 0.6);
            mob.leap(new Vec3(way.x, p.jump() * 0.8, way.z), null); // over whatever it is
            flies = 1;
        } else if (still >= 4) {
            still = 0;
            roads.stuck(steps.get(waits ? at - 1 : at).node());
            steps = null;
            askedFor = null;
            lost = true;
        }
    }
}
