package dev.halo3mc.mind;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/**
 * What only the Flood's pure forms do, by the {@code morph} row of their character files: Stalkers keep
 * their distance and out of sight until they are close enough to be something worse, Ranged Forms draw in
 * their heads, Tanks cover up, spew and, shot from too far away, grow spines instead.
 */
final class Pure {
    private Pure() {
    }

    static boolean is(Brain b) {
        return b.mind.morph != null && (form(b.mob, HaloFactions.FLOOD_PURE_STALKER) || form(b.mob, HaloFactions.FLOOD_PURE_RANGED)
                || form(b.mob, HaloFactions.FLOOD_PURE_TANK));
    }

    private static boolean form(HaloMobEntity mob, HaloFactions f) {
        return mob.faction() == f;
    }

    static List<Acts.Act> of(Brain b) {
        return List.of(new Change(b), new Turtle(b), new Shield(b), new Spew(b), new Stalk(b));
    }

    /** One shape into another. */
    private static final class Change extends Acts.Act {
        private HaloFactions into;
        private int until;
        private int far;
        private int looked;
        private int never;

        Change(Brain b) {
            super(b, "morph");
        }

        @Override
        boolean wants() {
            if (b.now() < never || mob.isPassenger() || !mob.onGround()) {
                return false;
            }
            if (never == 0) {
                never = b.now() + 40 + random.nextInt(40); // nobody is born in the wrong shape
                return false;
            }
            Minds.Morph m = b.mind.morph;
            into = null;
            if (form(mob, HaloFactions.FLOOD_PURE_TANK)) {
                // Shot at from where it cannot get anybody.
                boolean helpless = b.target != null && b.sinceHurt() < 20 && b.target.far > m.distanceDamageOuterRadius();
                int now = b.now();
                far = helpless ? far + Math.min(10, now - looked) : now - looked > m.distanceDamageResetTime() * 20.0f ? 0 : far;
                looked = helpless || far == 0 ? now : looked;
                if (far > m.distanceDamageTime() * 20.0f && b.mind.can("tank_distance_damage_morph")) {
                    into = HaloFactions.FLOOD_PURE_RANGED;
                }
            } else if (form(mob, HaloFactions.FLOOD_PURE_RANGED)) {
                if (b.target != null && b.target.seen && b.target.far < m.rangedProximityDistance() && b.mind.can("ranged_proximity_morph")) {
                    into = random.nextInt(3) == 0 ? HaloFactions.FLOOD_PURE_STALKER : HaloFactions.FLOOD_PURE_TANK;
                } else if (b.target == null && b.now() - b.foughtAt > 200 && b.foughtAt > 0 && b.mind.can("search_morph")) {
                    into = HaloFactions.FLOOD_PURE_STALKER;
                }
            } else if (b.target != null) {
                boolean hurt = b.bodyLost > m.stealthMorphDamageThreshold() && b.mind.can("stealth_damage_morph");
                boolean near = b.target.far < m.stealthMorphDistanceThreshold() && b.mind.can("stealth_morph");
                if (hurt || near) {
                    into = b.target.far < m.stealthMorphDistanceThreshold() * 1.6f ? HaloFactions.FLOOD_PURE_TANK : HaloFactions.FLOOD_PURE_RANGED;
                }
            }
            if (into == null) {
                return false;
            }
            // Those around take the hint, but not all of them at once.
            for (HaloMobEntity f : Field.of(level()).friends(mob, m.groupMorphRange())) {
                if (f.brain().doing().equals(name)) {
                    never = b.now() + 20 + random.nextInt(30);
                    return false;
                }
            }
            return true;
        }

        @Override
        boolean goes() {
            return true;
        }

        @Override
        void start() {
            b.legs.halt();
            if (b.target != null) {
                mob.face(b.target.at.subtract(mob.position()));
            }
            float takes = mob.perform(false, null, into == HaloFactions.FLOOD_PURE_TANK ? "to_tank" : into == HaloFactions.FLOOD_PURE_RANGED ? "to_ranged" : "to_stalker");
            until = b.now() + Math.max(4, Math.round(takes * 20.0f) - 1);
            b.speech.say("morph", null);
        }

        @Override
        void tick() {
            if (b.now() >= until) {
                HaloMobEntity one = HaloWeapons.spawnFaction(level(), into.id(), mob.position());
                if (one == null) {
                    never = b.now() + 100;
                    until = Integer.MAX_VALUE;
                    return;
                }
                one.becomes(mob, form(mob, HaloFactions.FLOOD_PURE_TANK) ? "from_tank" : form(mob, HaloFactions.FLOOD_PURE_RANGED) ? "from_ranged" : "from_stalker");
                mob.vanish();
            }
        }

        @Override
        boolean stubborn() {
            return true;
        }
    }

    /** A Ranged Form hurt badly enough sits it out under its shell. */
    private static final class Turtle extends Acts.Act {
        private int until;

        Turtle(Brain b) {
            super(b, "turtle");
        }

        @Override
        boolean wants() {
            Minds.Morph m = b.mind.morph;
            return form(mob, HaloFactions.FLOOD_PURE_RANGED) && b.mind.can("ranged_turtle") && b.target != null && b.bodyLost > m.turtleDamageThreshold()
                    && b.target.far > m.turtleDistance() && b.now() > until + 100;
        }

        @Override
        boolean goes() {
            return b.now() < until && (b.target == null || b.target.far > b.mind.morph.turtleAbortDistance());
        }

        @Override
        void start() {
            until = b.now() + Math.round(b.mind.morph.turtleTime().roll(random) * 20.0f);
            b.legs.halt();
            mob.stance("crouch");
        }

        @Override
        void stop() {
            mob.stance("");
        }

        @Override
        boolean stubborn() {
            return true;
        }
    }

    /** A Tank throws its arms up in front of itself. */
    private static final class Shield extends Acts.Act {
        private int until;

        Shield(Brain b) {
            super(b, "protect");
        }

        @Override
        boolean wants() {
            Minds.Morph m = b.mind.morph;
            return form(mob, HaloFactions.FLOOD_PURE_TANK) && b.bodyLost > m.protectDamageAmount() && b.sinceHurt() < 20 && b.now() > until + 120
                    && b.target != null && b.target.far > 4.0;
        }

        @Override
        boolean goes() {
            return b.now() < until;
        }

        @Override
        void start() {
            until = b.now() + Math.round(b.mind.morph.protectTime() * 20.0f);
            b.legs.halt();
            mob.stance("protected");
        }

        @Override
        void stop() {
            mob.stance("");
        }

        @Override
        boolean stubborn() {
            return true;
        }
    }

    /** A Tank brings up Infection Forms at whoever keeps away from it. */
    private static final class Spew extends Acts.Act {
        private static final int MOST = 9;
        private int next = -1;
        private int drop;
        private int left;
        private float takes;

        Spew(Brain b) {
            super(b, "spew");
        }

        @Override
        boolean wants() {
            if (!form(mob, HaloFactions.FLOOD_PURE_TANK) || b.target == null || !b.target.seen || !b.mind.can("perimeter_infection_spew") || !mob.onGround()) {
                return false;
            }
            if (next < 0) {
                next = b.now() + 60 + random.nextInt(100);
            }
            if (b.now() < next || b.target.far < b.mind.morph.throttleDistance().low() || b.target.far > 40.0) {
                return false;
            }
            next = b.now() + 240 + random.nextInt(200);
            return random.nextFloat() < b.mind.morph.spewChance() && forms() < 14;
        }

        private int forms() {
            return level().getEntitiesOfClass(HaloMobEntity.class, mob.getBoundingBox().inflate(28.0), e -> e.faction() == HaloFactions.FLOOD_INFECTION).size();
        }

        @Override
        void start() {
            b.legs.halt();
            mob.face(b.target.at.subtract(mob.position()));
            left = MOST;
            takes = mob.perform(false, null, "infection_spew");
            drop = Math.round(takes * 20.0f * 0.42f);
        }

        @Override
        boolean goes() {
            return age() < takes * 20.0f;
        }

        @Override
        void tick() {
            if (left > 0 && age() >= drop && age() < takes * 18.0f) {
                left--;
                drop = age() + Math.max(1, Math.round(b.mind.morph.spewFrequency().roll(random) * 20.0f));
                Vec3 look = Vec3.directionFromRotation(0.0f, mob.yBodyRot);
                HaloMobEntity one = HaloWeapons.spawnFaction(level(), HaloFactions.FLOOD_INFECTION.id(),
                        mob.position().add(look.scale(1.1)).add(0.0, mob.getBbHeight() * 0.55, 0.0));
                if (one != null) {
                    one.joins(mob);
                    double fast = 0.3 + random.nextDouble() * 0.25;
                    one.leap(look.scale(fast).add((random.nextDouble() - 0.5) * 0.3, 0.15 + random.nextDouble() * 0.2, (random.nextDouble() - 0.5) * 0.3), null);
                    if (b.target != null) {
                        one.brain().tell(b.target.who, b.target.at);
                    }
                }
            }
        }

        @Override
        boolean stubborn() {
            return true;
        }
    }

    /** A Stalker circles out of sight and only now and then comes at somebody. */
    private static final class Stalk extends Acts.Act {
        private Vec3 lair;
        private int waits;
        private int misses;
        private int lairs;
        private boolean charges;
        private int next;

        Stalk(Brain b) {
            super(b, "stalk");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            return form(mob, HaloFactions.FLOOD_PURE_STALKER) && b.target != null && b.mind.can("stealth_stalk") && b.now() > next && b.sinceHurt() > 30
                    && b.target.far < b.mind.morph.stalkRangeHardMax() * 1.4f;
        }

        @Override
        boolean goes() {
            if (b.target == null || b.sinceHurt() < 10) {
                return false;
            }
            return !charges;
        }

        @Override
        void start() {
            charges = false;
            misses = 0;
            lairs = 0;
            lair = null;
            mob.gaze(b.target.eye(), 20.0f);
        }

        private Vec3 lair() {
            Minds.Morph m = b.mind.morph;
            Vec3 eye = b.target.eye();
            Vec3 looks = b.target.who.getLookAngle();
            Vec3 here = mob.position();
            return Spots.best(level(), mob, random, b.target.at, m.stalkRangeMin(), m.stalkRangeMax(), 16, p -> {
                Vec3 to = p.subtract(eye).normalize();
                double worth = 3.0 + (Spots.hidden(level(), eye, p, mob.getBbHeight()) ? 6.0 : 0.0) - 2.5 * Math.max(0.0, to.dot(looks));
                return worth - p.distanceTo(here) * 0.08;
            });
        }

        @Override
        void think() {
            if (b.legs.lost() && ++misses > 2) {
                charges = true; // no way to any of them
                return;
            }
            if (lair == null || b.legs.lost() || lair.distanceTo(b.target.at) > b.mind.morph.stalkRangeHardMax()) {
                lair = lair();
                waits = 0;
                if (lair == null) {
                    charges = true;
                    return;
                }
                chase(lair, Acts.RUN);
            }
            if (b.legs.there(1.6)) {
                if (!Spots.hidden(level(), b.target.eye(), mob.position(), mob.getBbHeight()) && b.mind.can("stealth_stalk_thwarted")) {
                    charges = true; // nowhere to lurk: it comes out into the open
                } else if (waits == 0) {
                    waits = b.now() + 15 + random.nextInt(35);
                    b.legs.halt();
                } else if (b.now() > waits) {
                    // The file gives the odds; bad luck does not keep one lurking all day.
                    if (random.nextFloat() < b.mind.morph.stalkChargeChance() || ++lairs > 3) {
                        charges = true;
                    }
                    lair = null;
                }
            }
        }

        @Override
        void stop() {
            b.legs.halt();
            if (charges) {
                b.nextMelee = 0;
                next = b.now() + 200 + random.nextInt(100);
            }
        }
    }
}
