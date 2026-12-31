package dev.halo3mc.mind;

import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Gets somebody where he wants to go, on foot or through the air. */
public final class Legs {
    private final HaloMobEntity mob;
    private Vec3 to;
    private float pace;
    private int asked = -100;
    private int still;
    private Vec3 was = Vec3.ZERO;
    private boolean lost;
    private final Deck deck;
    private final Walk walk;

    Legs(HaloMobEntity mob) {
        this.mob = mob;
        deck = new Deck(mob);
        walk = new Walk(mob);
    }

    /** Whether he means to leave the ground just now. */
    public boolean leaves() {
        return walk.leaves();
    }

    /** Where he is going; null when he stands. */
    public Vec3 to() {
        return to;
    }

    String says() {
        return (to == null ? "stands, " : "goes, ") + walk.says();
    }

    /** He could not get there. */
    public boolean lost() {
        return lost;
    }

    public boolean there(double within) {
        return to == null || flat(mob.position(), to) <= within && Math.abs(mob.getY() - to.y) < 2.5;
    }

    static double flat(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    /** Sends him somewhere, at a share of his running speed. */
    public void go(Vec3 place, float speed) {
        boolean far = to == null || to.distanceToSqr(place) > 0.6;
        to = place;
        if (deck.under()) {
            pace = speed;
            lost = false;
            deck.go(place, far);
            return;
        }
        if (mob.flies()) {
            pace = speed;
            lost = false;
            return;
        }
        dev.halo3mc.arena.Roads roads = Walk.roads(mob);
        if (roads != null) {
            pace = speed;
            walk.go(roads, place);
            lost = walk.lost();
            return;
        }
        if (!far && !mob.getNavigation().isDone()) {
            if (speed != pace) {
                pace = speed;
                mob.getNavigation().setSpeedModifier(speed);
            }
            return;
        }
        pace = speed;
        path();
    }

    private void path() {
        int now = mob.tickCount;
        // A path is dear; somebody who chases a runner asks for a new one a few times a second at most.
        double left = to.distanceTo(mob.position());
        if (now - asked < (left > 24.0 ? 20 : left > 8.0 ? 10 : 5)) {
            return;
        }
        if (!mob.onGround() && !mob.isInLiquid() && !mob.onClimbable()) {
            return; // nobody finds his way in the middle of a leap; he looks again when he has landed
        }
        if (!Field.of((net.minecraft.server.level.ServerLevel) mob.level()).afford(mob, 1)) {
            return;
        }
        asked = now;
        Path path = mob.getNavigation().createPath(to.x, to.y, to.z, 1);
        lost = path == null || !path.canReach() && path.getEndNode() != null
                && path.getEndNode().asVec3().distanceTo(to) > 0.8 * mob.position().distanceTo(to);
        if (path != null) {
            mob.getNavigation().moveTo(path, pace);
        }
    }

    public void halt() {
        deck.halt();
        walk.halt();
        to = null;
        lost = false;
        still = 0;
        mob.getNavigation().stop();
    }

    void tick() {
        if (deck.under()) {
            deck.tick(pace);
            if (to != null && !deck.walks()) {
                to = null; // as near as the deck goes
            }
            return;
        }
        if (to == null) {
            return;
        }
        if (mob.flies()) {
            mob.fly(to, pace);
            if (mob.position().distanceTo(to) < 1.0) {
                to = null;
            }
            return;
        }
        dev.halo3mc.arena.Roads roads = Walk.roads(mob);
        if (roads != null) {
            walk.go(roads, to);
            if (!walk.tick(roads, pace) && walk.done() && mob.onGround()) {
                if (there(1.6) || walk.lost()) {
                    to = null;
                }
            }
            lost = walk.lost();
            return;
        }
        if (mob.getNavigation().isDone()) {
            if (there(1.2)) {
                to = null;
                return;
            }
            path();
        }
        // Somebody who has not come a hand's breadth further in two seconds is stuck.
        if (mob.tickCount % 10 == 0) {
            still = mob.position().distanceToSqr(was) < 0.04 ? still + 1 : 0;
            was = mob.position();
            if (still >= 4) {
                lost = true;
                still = 0;
                mob.getNavigation().stop();
            }
        }
    }
}
