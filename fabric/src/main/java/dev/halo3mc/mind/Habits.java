package dev.halo3mc.mind;

import dev.halo3mc.entity.HaloCorpse;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** What they do when there is nobody to fight: Bungie's own activities, Grunts asleep on their feet and all. */
final class Habits {
    /** The activities of the animation graphs that need nobody else and nothing to sit at. */
    private static final List<String> KNOWN = List.of("act_examine_1", "act_gaze_1", "act_doze_stand_1", "act_eat_1", "act_guard_1", "act_guard_2",
            "act_guard_3", "act_guard_4", "act_relax_1", "act_sniff_1", "act_smoking");
    static final String ASLEEP = "act_asleep_1";

    private Habits() {
    }

    /** Stands guard, looks about, eats something, or nods off. */
    static final class Pastime extends Acts.Act {
        private int next;
        private int until;
        private String what = "";

        Pastime(Brain b) {
            super(b, "pastime");
        }

        @Override
        boolean wants() {
            if (b.target != null || b.heard() != null || mob.isPassenger() || mob.ordered() != null || mob.follows() != null || !mob.onGround()
                    || b.sinceHurt() < 600 || b.now() - b.foughtAt < 600) {
                next = b.now() + 200 + random.nextInt(300);
                return false;
            }
            if (b.now() < next) {
                return false;
            }
            next = b.now() + 300 + random.nextInt(500);
            HaloMobEntity leader = b.leader();
            if (leader != null && leader.getDeltaMovement().horizontalDistanceSqr() > 1.0e-3) {
                return false;
            }
            what = "";
            if (b.mind.can("fall_sleep") && mob.stage().knows(ASLEEP) && random.nextInt(3) == 0) {
                what = ASLEEP;
            } else {
                List<String> can = KNOWN.stream().filter(mob.stage()::knows).toList();
                if (!can.isEmpty()) {
                    what = can.get(random.nextInt(can.size()));
                }
            }
            return !what.isEmpty();
        }

        @Override
        boolean goes() {
            return b.target == null && b.heard() == null && b.now() < until && b.sinceHurt() > 20 && mob.ordered() == null && mob.follows() == null;
        }

        @Override
        void start() {
            boolean sleeps = what.equals(ASLEEP);
            until = b.now() + (sleeps ? 900 : 240) + random.nextInt(sleeps ? 1800 : 500);
            b.legs.halt();
            mob.stance(what);
            b.asleep = sleeps;
            if (sleeps) {
                b.speech.say("asleep", null);
            }
        }

        @Override
        void think() {
            if (b.asleep && b.now() % 80 < 4) {
                b.speech.say("asleep", null);
            }
        }

        @Override
        void stop() {
            boolean rudely = b.asleep && (b.heard() != null || b.target != null || b.sinceHurt() <= 20);
            b.asleep = false;
            mob.stance("");
            if (rudely) {
                mob.perform(false, null, "surprise_front");
            }
        }
    }

    /** One more into somebody who is dead already. */
    static final class Mock extends Acts.Act {
        private HaloCorpse body;
        private boolean asked;

        Mock(Brain b) {
            super(b, "mock");
        }

        @Override
        boolean wants() {
            boolean just = b.target == null && b.now() - b.foughtAt < 100 && b.foughtAt > 0;
            if (!just) {
                asked = false;
                return false;
            }
            if (asked || b.gun() == null || !b.mind.can("shoot_corpse") || b.heard() != null) {
                return false;
            }
            asked = true;
            if (random.nextInt(5) != 0) {
                return false;
            }
            body = null;
            for (HaloCorpse c : level().getEntitiesOfClass(HaloCorpse.class, mob.getBoundingBox().inflate(9.0))) {
                if (c.faction().team() != mob.team() && mob.hasLineOfSight(c)) {
                    body = c;
                    break;
                }
            }
            return body != null;
        }

        @Override
        boolean goes() {
            return b.target == null && !body.isRemoved() && age() < 45;
        }

        @Override
        void start() {
            b.legs.halt();
            mob.face(body.position().subtract(mob.position()));
            b.speech.say("shoot_corpse", null);
        }

        @Override
        void tick() {
            Vec3 at = body.position().add(0.0, 0.2, 0.0);
            b.gaze = at;
            if (age() > 15) {
                b.firesAt = at;
                b.fires = true;
            }
        }
    }
}
