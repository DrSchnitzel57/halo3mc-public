package dev.halo3mc.mind;

import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * A Brute who is after somebody to carry off, and not after a fight: he runs up to him, throws him over his shoulder and makes off with him to where he was told to
 * bring him. There he puts him down on his knees and stands over him. Whoever kills the Brute sets the other one free.
 */
public final class Snatch {
    /** What somebody does who hangs over a shoulder, who kneels, and who gets up from that. */
    private static final String HANGS = "held_by_bug", KNEELS = "act_captured_kneel:idle:var0", RISES = "act_captured_kneel:exit";
    private static final int GIVES_UP = 18 * 20;

    private final HaloMobEntity mob, whom;
    private final Vec3 away;
    private int since;
    private boolean reaches, has, there;

    private Snatch(HaloMobEntity mob, HaloMobEntity whom, Vec3 away) {
        this.mob = mob;
        this.whom = whom;
        this.away = away;
    }

    /** Has one of them carry off another one. */
    public static Snatch of(HaloMobEntity mob, HaloMobEntity whom, Vec3 away) {
        return new Snatch(mob, whom, away);
    }

    public HaloMobEntity whom() {
        return whom;
    }

    /** Whether he has got hold of him. */
    public boolean has() {
        return has;
    }

    /** Whether he has brought him where he was to be. */
    public boolean there() {
        return there;
    }

    /** @return whether there is anything left of it */
    public boolean goesOn() {
        return whom.isAlive() && !whom.isRemoved() && whom.level() == mob.level() && (has || since < GIVES_UP);
    }

    /** A tick of it. @return whether he has no other thought */
    public boolean tick(ServerLevel level) {
        since++;
        if (there) {
            return false;
        }
        Legs legs = mob.brain().legs;
        if (!has) {
            if (reaches) {
                legs.halt();
                mob.face(whom.position().subtract(mob.position()));
                return true;
            }
            legs.go(whom.position(), 1.0f);
            legs.tick();
            if (mob.distanceTo(whom) < 2.4 && Math.abs(mob.getY() - whom.getY()) < 1.6 && !mob.stage().busy()) {
                reaches = true;
                float took = mob.perform(false, this::takes, "melee");
                if (took <= 0.0f) {
                    takes();
                }
            }
            return true;
        }
        if (whom.getVehicle() != mob && !whom.startRiding(mob, true, true)) {
            over();
            return true;
        }
        legs.go(away, 0.8f);
        legs.tick();
        if (Legs.flat(mob.position(), away) < 2.5 || legs.lost() && since % 200 == 199) {
            there = true;
            legs.halt();
            Vec3 down = mob.position().add(Vec3.directionFromRotation(0.0f, mob.yBodyRot).scale(1.6));
            whom.stopRiding();
            whom.setPos(level.noCollision(whom, whom.getDimensions(whom.getPose()).makeBoundingBox(down)) ? down : mob.position());
            whom.turnTo(mob.yBodyRot);
            whom.captive(true);
            mob.hold(mob.position());
        }
        return true;
    }

    private void takes() {
        reaches = false;
        if (whom.isAlive() && !whom.taken() && mob.distanceTo(whom) < 4.0 && whom.startRiding(mob, true, true)) {
            has = true;
            whom.brain().speech.cry("panic_infctnfrm", "pain_mjr");
        }
    }

    /** He is dead, or has let go of him. */
    public void over() {
        if (whom.getVehicle() == mob) {
            whom.stopRiding();
            whom.setPos(mob.position());
            frees(whom);
        } else if (there && whom.captive()) {
            whom.captive(false);
        }
    }

    /** What somebody acts out who can do nothing else. */
    public static void endures(HaloMobEntity who) {
        who.getNavigation().stop();
        if (!who.stage().busy()) {
            plays(who, who.captive() ? KNEELS : HANGS);
        }
    }

    /** Lets somebody get up again. */
    public static void frees(HaloMobEntity who) {
        who.stage().stop();
        plays(who, RISES);
    }

    private static void plays(HaloMobEntity who, String name) {
        var graph = who.stage().graph();
        var m = graph == null ? null : graph.named(name);
        if (m != null) {
            who.stage().play(m, false, null);
        }
    }
}
