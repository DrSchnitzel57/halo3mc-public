package dev.halo3mc.mind;

import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mind.Minds.Span;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Everything one of Halo's creatures can be doing. Each is tried in order, the most pressing first; a character
 * only has those its style lists.
 */
public final class Acts {
    /** Shares of running speed. */
    static final float RUN = 1.0f;
    static final float WALK = 0.45f;

    private Acts() { }

    abstract static class Act {
        final Brain b;
        final String name;
        final HaloMobEntity mob;
        final RandomSource random;
        int since;

        Act(Brain b, String name) {
            this.b = b;
            this.name = name;
            mob = b.mob;
            random = b.random;
        }

        /** What he does, for whoever looks into his head. */
        String says() {
            return name;
        }

        abstract boolean wants();

        boolean goes() {
            return wants();
        }

        void start() { }

        /** Every few ticks. */
        void think() { }

        void tick() { }

        void stop() { }

        /** Nothing on the spur of the moment gets in between. */
        boolean stubborn() {
            return false;
        }

        /** There is no point in it without somebody to do it to. */
        boolean needsFoe() {
            return false;
        }

        final int age() {
            return b.now() - since;
        }

        final ServerLevel level() {
            return b.level();
        }

        /** Runs after somebody. */
        final void chase(Vec3 to, float speed) {
            b.legs.go(to, speed);
        }
    }

    static List<Act> of(Brain b) {
        List<Act> all = new ArrayList<>();
        String type = b.mind.general.type();
        all.add(new Riding(b));
        if (type.equals("infection_form")) {
            all.add(new Swarm(b));
            all.add(new Follow(b));
            all.add(new Idle(b));
            return all;
        }
        all.add(new Stunned(b));
        all.add(new Kamikaze(b));
        all.add(new Retreat(b));
        all.add(new FallBack(b));
        all.add(new Cover(b));
        if (type.equals("carrier_form")) {
            all.add(new Burst(b));
        }
        if (Pure.is(b)) {
            all.addAll(Pure.of(b));
        }
        all.add(new Climb(b));
        all.add(new Charge(b));
        all.add(new Fight(b));
        all.add(new Presearch(b));
        all.add(new Uncover(b));
        all.add(new Search(b));
        all.add(new Investigate(b));
        all.add(new Habits.Mock(b));
        all.add(new After(b));
        all.add(new Orders(b));
        all.add(new Follow(b));
        all.add(new Habits.Pastime(b));
        all.add(new Idle(b));
        return all;
    }

    // ------------------------------------------------------------------ in the way of everything else

    /** Sits in a machine: the machine's gun is his ({@code HaloVehicleEntity}), and the wheel is {@link Wheel}'s. */
    static final class Riding extends Act {
        private Wheel wheel;

        Riding(Brain b) {
            super(b, "riding");
        }

        @Override
        boolean wants() {
            return mob.isPassenger();
        }

        @Override
        void start() {
            b.legs.halt();
            wheel = Wheel.of(b);
        }

        @Override
        void think() {
            if (wheel != null) {
                wheel.think();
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
        }
    }

    /** Too much at once: he staggers about until his head is clear. */
    static final class Stunned extends Act {
        Stunned(Brain b) {
            super(b, "stunned");
        }

        @Override
        boolean wants() {
            return mob.stunned();
        }

        @Override
        void start() {
            b.legs.halt();
            mob.stance("stunned");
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

    /** A Grunt who has lost everything but his grenades. */
    static final class Kamikaze extends Act {
        private boolean lit;

        Kamikaze(Brain b) {
            super(b, "kamikaze");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            if (!b.leaderDied || b.target == null || !b.mind.can("broken_kamikaze_impulse") || b.grenades <= 0) {
                return false;
            }
            Minds.Charge c = Minds.row(b.mind.charge, b.attitude);
            int limit = c.difficultyLimits().isEmpty() ? 0
                    : c.difficultyLimits().get(Math.min(c.difficultyLimits().size() - 1, b.tier().ordinal())).maxKamikazeCount();
            int others = 0;
            for (HaloMobEntity f : Field.of(level()).friends(mob, 40.0)) {
                others += f.brain().doing().equals(name) ? 1 : 0;
            }
            if (others >= limit || random.nextFloat() >= c.brokenKamikazeChance()) {
                return false;
            }
            return true;
        }

        @Override
        boolean goes() {
            return b.target != null && age() < 240;
        }

        @Override
        void start() {
            lit = false;
            mob.perform(false, () -> {
                lit = true;
                mob.lightUp();
            }, "go_kamikaze");
            b.speech.say("berserk", b.target.who);
        }

        @Override
        void think() {
            chase(b.target.at, 1.25f);
            if (lit && b.target.far < 2.2) {
                mob.lettingGo();
            }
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

    // ------------------------------------------------------------------ away from it

    /** Runs for it, and cowers where nobody sees him until he dares to come out. */
    static final class Retreat extends Act {
        private Vec3 refuge;
        private int cowerUntil;
        private int cowerMost;
        private boolean cowers;
        private int nextCheck;
        private String why = "";
        private int saw;

        Retreat(Brain b) {
            super(b, "retreat");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            Minds.Retreat r = Minds.row(b.mind.retreat, b.attitude);
            boolean leader = b.leaderDied;
            int friends = b.friendsDied;
            if (b.target == null || b.foeWith(dev.halo3mc.combat.Skulls.Skull.TOUGH_LUCK) || !b.mind.can("retreat") && !b.mind.can("flee") || mob.isBerserk() || mob.flies() && !b.mind.can("flee")) {
                return false;
            }
            why = "";
            if (leader && b.mind.can("leader_dead_retreat") && random.nextFloat() < r.leaderDeadRetreatChance()) {
                why = "retreat_from_dead_leader";
            } else if (friends > 0 && b.mind.can("peer_dead_retreat")
                    && random.nextFloat() < (saw++ > 0 ? r.secondPeerDeadRetreatChance() : r.peerDeadRetreatChance())) {
                why = "retreat";
            }
            if (why.isEmpty() && b.now() >= nextCheck) {
                nextCheck = b.now() + 40;
                boolean sees = b.target.seen;
                if (r.shieldThreshold() > 0.0f && b.mind.can("low_shield_retreat") && mob.shieldCapacity() > 0.0f
                        && mob.shieldFraction() <= r.shieldThreshold() && b.sinceHurt() < 60) {
                    why = "retreat_from_low_shield";
                } else if (sees && r.scaryTargetThreshold() > 0.0f && b.mind.can("scary_target_retreat") && b.target.scary >= r.scaryTargetThreshold()
                        && b.target.far < 30.0) {
                    why = "retreat_from_scary_target";
                } else if (sees && r.proximityThreshold() > 0.0f && b.mind.can("proximity_retreat") && b.target.far < r.proximityThreshold() + 1.0) {
                    why = "retreat_from_proximity";
                } else if (r.dangerThreshold() > 0.0f && b.mind.can("danger_retreat") && b.danger >= r.dangerThreshold()) {
                    why = "retreat";
                }
                if (!why.isEmpty()) {
                    nextCheck = b.now() + 200;
                }
            }
            return !why.isEmpty();
        }

        @Override
        void start() {
            cowers = false;
            refuge = refuge();
            mob.stance(b.mind.can("flee") ? "flee" : "");
            b.speech.say(why, b.target.who);
        }

        private Vec3 refuge() {
            Vec3 eye = b.target.eye();
            Vec3 from = b.target.at;
            Vec3 here = mob.position();
            double now = Legs.flat(here, from);
            Vec3 at = Spots.best(level(), mob, random, here, 6.0, 26.0, 18, p -> {
                double gain = Legs.flat(p, from) - now;
                Vec3 way = p.subtract(here).multiply(1.0, 0.0, 1.0).normalize();
                boolean towards = way.dot(from.subtract(here).multiply(1.0, 0.0, 1.0).normalize()) > 0.4;
                return towards ? 0.0 : 4.0 + gain * 0.4 + (Spots.hidden(level(), eye, p, mob.getBbHeight()) ? 8.0 : 0.0) - p.distanceTo(here) * 0.05;
            });
            return at != null ? at : here.add(here.subtract(from).multiply(1.0, 0.0, 1.0).normalize().scale(12.0));
        }

        @Override
        boolean goes() {
            Minds.Retreat r = Minds.row(b.mind.retreat, b.attitude);
            if (b.target == null) {
                return false;
            }
            if (!cowers) {
                return age() < Math.max(3.0f, r.fleeTimeout()) * 20.0f + 60;
            }
            if (b.now() < cowerUntil) {
                return true;
            }
            // Whoever comes too close to a cowering one gets it from him.
            boolean close = b.target.seen && b.target.far < r.proximityAmbushThreshold();
            return b.now() < cowerMost && !close && !(mob.shieldCapacity() > 0.0f && mob.shieldFraction() >= 1.0f);
        }

        @Override
        void think() {
            Minds.Retreat r = Minds.row(b.mind.retreat, b.attitude);
            if (cowers) {
                return;
            }
            if (b.legs.there(1.5) && age() > 10 || b.legs.lost() || age() > Math.max(2.0f, r.fleeTimeout()) * 20.0f) {
                cowers = true;
                cowerUntil = b.now() + Math.round(r.minMaxForcedCowerTimeBounds().roll(random) * 20.0f);
                cowerMost = cowerUntil + Math.round(r.minMaxCowerTimeoutBounds().roll(random) * 20.0f);
                b.legs.halt();
                boolean shows = b.mind.can("cower");
                mob.stance(shows ? "panic" : "");
                if (shows) {
                    b.speech.say("cowering", b.target.who);
                }
                if (b.gun() != null && b.gun().full() < 0.9f) {
                    b.gun().refill();
                }
                return;
            }
            Vec3 to = refuge;
            if (r.retreatFlags().contains("zig_zag_when_fleeing") && b.target.seen && r.zigZagPeriod() > 0.0f && refuge.distanceTo(mob.position()) > 7.0) {
                double side = Math.signum(Math.sin(age() / 20.0 * Math.PI * 2.0 / r.zigZagPeriod())) * r.zigZagAngle();
                Vec3 way = refuge.subtract(mob.position()).multiply(1.0, 0.0, 1.0).normalize();
                Vec3 bent = new Vec3(way.x * Math.cos(side) - way.z * Math.sin(side), 0.0, way.x * Math.sin(side) + way.z * Math.cos(side));
                Vec3 at = Spots.ground(level(), mob, mob.getX() + bent.x * 5.0, mob.getY(), mob.getZ() + bent.z * 5.0, 2, 3);
                to = at == null ? refuge : at;
            }
            chase(to, RUN);
        }

        @Override
        void tick() {
            if (cowers) {
                b.ducks = !b.mind.can("cower");
            } else {
                b.gaze = mob.position().add(mob.getDeltaMovement().multiply(20.0, 0.0, 20.0)).add(0.0, mob.getEyeHeight(), 0.0);
            }
        }

        @Override
        void stop() {
            mob.stance("");
            b.legs.halt();
            if (b.target != null && b.target.seen) {
                b.speech.say("emerge", b.target.who);
            }
        }
    }

    /** Runs back to where the line is drawn next, with the others. */
    static final class FallBack extends Act {
        private boolean runs;

        FallBack(Brain b) {
            super(b, "fall back");
        }

        @Override
        boolean wants() {
            Vec3 to = b.falls;
            if (to == null || mob.isBerserk() || mob.isPassenger()) {
                return false;
            }
            if (b.now() > b.fallsUntil || to.distanceTo(mob.position()) < 2.5 || runs && age() > 40 && b.legs.lost()) {
                b.falls = null;
                return false;
            }
            return true;
        }

        @Override
        void start() {
            runs = true;
        }

        @Override
        void think() {
            chase(b.falls, RUN);
        }

        @Override
        void stop() {
            runs = false;
            b.legs.halt();
        }
    }

    /** Gets out of the line of fire for a while. */
    static final class Cover extends Act {
        private Vec3 spot;
        private boolean hides;
        private int until;
        private boolean wasOver;
        /** Until when he still wants to, having had no time to look for a place. */
        private int owed;
        /** The nook he is in, if there is one, and whether he looks out of it just now. */
        private Nook nook;
        private boolean peeks;
        private int turn;

        Cover(Brain b) {
            super(b, "cover");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            boolean broke = b.shieldBroke;
            if (b.target == null || !b.mind.can("cover") || mob.isBerserk() || mob.flies() || b.target.far < 3.0) {
                return false;
            }
            Minds.Cover c = Minds.row(b.mind.cover, b.attitude);
            boolean due = false;
            if (broke && b.mind.can("shield_depleted_cover")) {
                due = random.nextFloat() < c.shieldDepletedCoverChance();
            }
            boolean over = b.danger >= c.coverDangerThreshold() && c.coverDangerThreshold() > 0.0f && b.mind.can("danger_cover_impulse");
            if (!due && over && (!wasOver || b.now() >= b.nextCover)) {
                b.nextCover = b.now() + Math.max(40, Math.round(c.coverCheckDelay() * 20.0f));
                Span chance = mob.hasShield() && c.shieldedCoverChance().high() > 0.0f ? c.shieldedCoverChance() : c.coverChance();
                float share = (b.danger - c.coverDangerThreshold()) / Math.max(0.1f, c.dangerUpperThreshold() - c.coverDangerThreshold());
                due = random.nextFloat() < chance.at(share);
            } else if (!due && b.target.seen && b.now() >= b.nextCover && b.mind.can("scary_target_cover") && c.scaryTargetThreshold() > 0.0f
                    && b.target.scary >= c.scaryTargetThreshold() + 4.0f && b.danger >= 4.0f) {
                b.nextCover = b.now() + 80;
                due = random.nextFloat() < c.coverChance().low();
            }
            wasOver = over;
            if (!due && b.now() >= owed || c.hideBehindCoverTime().high() < 0.0f) {
                return false;
            }
            if (!Field.of(level()).afford(mob, 2)) {
                owed = due ? b.now() + 30 : owed;
                return false;
            }
            owed = 0;
            Vec3 eye = b.target.eye();
            Vec3 here = mob.position();
            Vec3 foe = b.target.at;
            Span range = b.range();
            java.util.function.ToDoubleFunction<Vec3> worth = p -> {
                if (!Spots.hidden(level(), eye, p, mob.getBbHeight())) {
                    return 0.0;
                }
                double away = Legs.flat(p, foe);
                boolean made = Nook.of(level(), mob, p, foe) != null; // a corner to look round, or something to look over
                return 20.0 + (made ? 8.0 : 0.0) - p.distanceTo(here) - (away < 5.0 ? 12.0 : 0.0) - Math.max(0.0, away - range.high() * 1.3) * 0.5;
            };
            spot = Spots.best(level(), mob, random, here, 0.0, 14.0, 20, worth);
            // Corners and low walls are easily missed: he looks along whatever is next to him, and next to the place he has found.
            Vec3 nook = Spots.around(level(), mob, here, 5, p -> Nook.of(level(), mob, p, foe) == null ? 0.0 : worth.applyAsDouble(p));
            if (nook == null && spot != null && spot.distanceTo(here) > 4.0) {
                nook = Spots.around(level(), mob, spot, 3, p -> Nook.of(level(), mob, p, foe) == null ? 0.0 : worth.applyAsDouble(p));
            }
            spot = nook != null && (spot == null || worth.applyAsDouble(nook) > worth.applyAsDouble(spot)) ? nook : spot;
            return spot != null;
        }

        @Override
        void start() {
            hides = false;
            peeks = false;
            nook = null;
            until = b.now() + 120;
            b.speech.say("cover", b.target.who);
        }

        @Override
        boolean goes() {
            if (b.target == null || b.now() >= until) {
                return false;
            }
            Minds.Cover c = Minds.row(b.mind.cover, b.attitude);
            boolean stormed = b.target.seen && b.target.far < Math.max(3.0f, c.proximityMeleeDistance());
            if (stormed) {
                return false;
            }
            // Found out: this is no cover any more.
            return !hides || nook != null && (peeks || b.now() - turn < 12) || !b.target.seen || age() % 40 < 30;
        }

        @Override
        void think() {
            Minds.Cover c = Minds.row(b.mind.cover, b.attitude);
            if (!hides) {
                chase(spot, RUN);
                if (b.legs.there(1.0) || b.legs.lost()) {
                    hides = true;
                    b.legs.halt();
                    // The one he picked the place for, even when he pulls up a step short of it.
                    nook = spot.distanceToSqr(mob.position()) < 3.2 ? Nook.of(level(), mob, spot, b.target.at) : null;
                    nook = nook != null ? nook : Nook.of(level(), mob, mob.position(), b.target.at);
                    turn = b.now();
                    if (nook != null) {
                        mob.sidle(nook.den());
                        mob.stance(nook.hides());
                    }
                    float time = c.hideBehindCoverTime().roll(random);
                    until = b.now() + Math.round(time * 20.0f);
                    if (b.gun() != null && b.gun().full() < 0.6f) {
                        b.gun().refill();
                    }
                }
                return;
            }
            if (nook != null && b.mind.can("cover_peek")) {
                peek(c);
            }
            if (mob.shieldCapacity() > 0.0f && c.emergeFromCoverWhenShieldFractionReachesThreshold() > 0.0f) {
                boolean full = mob.shieldFraction() >= c.emergeFromCoverWhenShieldFractionReachesThreshold();
                if (full) {
                    until = b.now();
                } else if (until - b.now() < 20 && age() < 500) {
                    until = b.now() + 20;
                }
            }
        }

        /** Leans out for a burst when it is quiet enough, and back in. */
        private void peek(Minds.Cover c) {
            int since = b.now() - turn;
            boolean bare = mob.shieldCapacity() > 0.0f && mob.shieldFraction() < 0.3f;
            boolean hit = b.sinceHurt() < 10;
            if (peeks ? hit && since > 12 || since > 28 + random.nextInt(40) : !bare && !hit && since > 24 + random.nextInt(36)) {
                peeks = !peeks;
                turn = b.now();
                mob.sidle(peeks ? nook.brink() : nook.den());
                mob.stance(peeks ? nook.shows() : nook.hides());
            }
        }

        @Override
        void tick() {
            if (hides && nook != null) {
                b.gaze = peeks ? b.target.middle() : nook.ahead(mob);
                b.fires = peeks && b.target.seen && b.now() - turn > 6;
            } else if (hides) {
                b.ducks = true;
                b.gaze = b.target.eye();
            } else {
                b.fires = b.target.seen;
            }
        }

        @Override
        void stop() {
            if (nook != null) {
                mob.sidle(null);
                mob.stance("");
                nook = null;
            }
            b.nextCover = b.now() + 60 + random.nextInt(80);
            b.legs.halt();
            if (b.target != null) {
                b.speech.say("emerge", b.target.who);
            }
        }
    }

    // ------------------------------------------------------------------ at them

    /** Loses his head when his shield goes or when everybody has left him, sometimes. */
    static void rage(Brain b) {
        HaloMobEntity mob = b.mob;
        if (mob.isBerserk() || b.now() < b.nextBerserk || b.target == null || mob.isPassenger()) {
            return;
        }
        Minds.Charge c = Minds.row(b.mind.charge, b.attitude);
        if (b.mind.general.type().equals("combat_form")) {
            Minds.Combatform f = Minds.row(b.mind.combatform, b.attitude);
            b.nextBerserk = b.now() + 20;
            if (b.target.seen && f.berserkDistance() > 0.0f && b.target.far < f.berserkDistance() && b.random.nextFloat() < f.berserkChance()) {
                mob.goBerserk();
            }
            return;
        }
        if (b.shieldBroke && b.mind.can("shield_depleted_berserk") && c.shieldDownBerserkChance().high() > 0.0f && allowed(b, c)) {
            Span far = c.shieldDownBerserkRanges();
            float share = (float) (b.target.far - far.low()) / (far.high() - far.low() == 0.0f ? 1.0f : far.high() - far.low());
            if (b.random.nextFloat() < c.shieldDownBerserkChance().at(share)) {
                mob.goBerserk();
            }
        } else if (b.leaderAbandoned() && b.mind.can("leader_abandoned_berserk") && b.random.nextFloat() < c.leaderAbandonedBerserkChance()) {
            mob.goBerserk();
        }
    }

    private static boolean allowed(Brain b, Minds.Charge c) {
        if (c.difficultyLimits().isEmpty()) {
            return true;
        }
        int most = c.difficultyLimits().get(Math.min(c.difficultyLimits().size() - 1, b.tier().ordinal())).maxBerserkCount();
        int others = 0;
        for (HaloMobEntity f : Field.of(b.level()).friends(b.mob, 40.0)) {
            others += f.isBerserk() ? 1 : 0;
        }
        return others < most;
    }

    /** Runs up to somebody and strikes; a Brute who has lost his armour does nothing else any more. */
    static final class Charge extends Act {
        private int swung;
        private int strikes;
        private boolean leapt;

        Charge(Brain b) {
            super(b, "charge");
        }

        private Minds.Charge row() {
            return Minds.row(b.mind.charge, b.attitude);
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            if (b.target == null || b.target.giant != null) {
                return false;
            }
            Minds.Charge c = row();
            boolean must = mob.isBerserk() || b.unarmed();
            if (!must && !b.mind.can("melee_charge") && !b.mind.can("proximity_melee")) {
                return false;
            }
            if (!must && (!b.target.seen || b.target.far > c.meleeConsiderRange() || b.now() < b.nextMelee || b.target.who.getVehicle() != null)) {
                return false;
            }
            if (must) {
                return b.now() - b.target.seenAt < 200;
            }
            b.nextMelee = b.now() + delay(c.meleeDelayTimer());
            return random.nextFloat() < c.meleeChance();
        }

        private int delay(float seconds) {
            return Math.max(8, Math.round(seconds * Math.max(0.1f, b.hardness().meleeDelayBase() * b.hardness().meleeDelayScale()) * 20.0f));
        }

        @Override
        boolean goes() {
            Minds.Charge c = row();
            if (b.target == null || b.target.giant != null || !b.target.who.isAlive()) {
                return false;
            }
            if (mob.isBerserk() || b.unarmed()) {
                return b.now() - b.target.seenAt < 200;
            }
            return b.target.seen && strikes == 0 && b.target.far < Math.max(c.meleeAbortRange(), 3.0f)
                    && age() < Math.max(1.0f, c.meleeAttackTimeout()) * 20.0f;
        }

        @Override
        void start() {
            strikes = 0;
            swung = -1000;
            leapt = false;
            b.speech.say("melee", b.target.who);
        }

        @Override
        void think() {
            Minds.Charge c = row();
            double reach = Math.max(1.6, c.meleeAttackRange()) + b.target.who.getBbWidth() * 0.5;
            // A Tank comes on at a walk and only breaks into a run once it is near.
            boolean heavy = b.mind.morph != null && b.mind.can("tank_throttle_control");
            chase(b.target.seen ? b.target.at.add(b.target.moved.scale(4.0)) : b.target.at,
                    heavy && b.target.far > b.mind.morph.throttleDistance().low() ? 0.7f : RUN);
            int pause = strikes == 0 ? 0 : delay(c.meleeAttackDelayTimer());
            if (b.target.seen && b.target.far <= reach && b.now() - swung >= pause) {
                swing();
                return;
            }
            Span leap = c.meleeLeapRange();
            if (!leapt && b.target.seen && leap.high() > 0.0f && b.mind.can("melee_leaping_charge") && mob.onGround()
                    && b.target.far >= Math.min(leap.low(), leap.high()) && b.target.far <= Math.max(leap.low(), leap.high())) {
                leapt = true;
                if (random.nextFloat() < c.meleeLeapChance()) {
                    leap(c);
                }
            }
        }

        private void swing() {
            swung = b.now();
            strikes++;
            var who = b.target.who;
            mob.face(who.position().subtract(mob.position()));
            boolean behind = b.mind.can("melee_charge") && mob.getLookAngle().dot(who.position().subtract(mob.position()).normalize()) < -0.3;
            float took = mob.perform(false, () -> strike(who), behind ? "melee_back" : random.nextInt(3) == 0 ? "melee_tackle" : "melee", "melee", "melee_strike_1");
            if (took <= 0.0f) {
                strike(who);
            }
        }

        private void strike(net.minecraft.world.entity.Entity what) {
            if (!(what instanceof net.minecraft.world.entity.LivingEntity who)) {
                return;
            }
            Minds.Charge c = row();
            double reach = Math.max(1.6, c.meleeAttackRange()) + who.getBbWidth() * 0.5 + 0.9;
            if (who.isAlive() && who.distanceTo(mob) <= reach) {
                mob.strike(level(), who);
            }
        }

        /** Throws himself at somebody in an arc. */
        private void leap(Minds.Charge c) {
            Vec3 to = b.target.at.add(b.target.moved.scale(8.0));
            Vec3 way = to.subtract(mob.position());
            double flat = Math.hypot(way.x, way.z);
            double fall = 0.08;
            double up = Math.sqrt(2.0 * fall * Math.max(0.9, flat * Math.max(0.1f, c.meleeLeapBallistic()) + Math.max(0.0, way.y)));
            double time = 2.0 * up / fall;
            double fast = Math.min(flat / time, Math.max(6.0, c.maxLeapVelocity() * 1.6) / 20.0);
            mob.face(way);
            b.legs.halt();
            var who = b.target.who;
            mob.leap(new Vec3(way.x / flat * fast, up, way.z / flat * fast), () -> {
                strikes++;
                swung = b.now();
                strike(who);
            });
            b.speech.say("leap", who);
        }

        @Override
        void tick() {
            // On his way he keeps shooting, unless he has lost his mind.
            b.fires = !mob.isBerserk() && b.target != null && b.target.seen;
        }

        @Override
        void stop() {
            b.nextMelee = b.now() + delay(row().meleeDelayTimer());
            if (mob.isBerserk() && (b.target == null || b.now() - b.target.seenAt >= 200)) {
                mob.calmDown();
                b.nextBerserk = b.now() + Math.round(Math.max(3.0f, row().beserkCooldown()) * 20.0f);
            }
            b.legs.halt();
        }
    }

    /** Runs for a machine: an empty one, a seat beside one of his own, or an enemy's. */
    static final class Climb extends Act {
        private dev.halo3mc.vehicle.HaloVehicleEntity machine;
        private boolean steals;
        private int next;

        Climb(Brain b) {
            super(b, "climb");
        }

        @Override
        boolean wants() {
            if (b.now() < next || mob.isPassenger() || mob.isBerserk() || mob.flies() || mob.holdsPost() && b.target == null) {
                return false;
            }
            next = b.now() + 30 + random.nextInt(20);
            Minds.Boarding file = b.mind.boarding;
            boolean fights = b.target != null;
            machine = null;
            double least = Double.MAX_VALUE;
            for (var v : level().getEntitiesOfClass(dev.halo3mc.vehicle.HaloVehicleEntity.class, mob.getBoundingBox().inflate(20.0))) {
                if (v.wrecked() || v.isFlipped() || !v.isAlive()) {
                    continue;
                }
                double far = v.distanceTo(mob);
                boolean foes = v.crew().seated().stream().anyMatch(e -> e instanceof net.minecraft.world.entity.LivingEntity l && mob.foe(l));
                if (foes) {
                    boolean slow = v.getDeltaMovement().horizontalDistance() * 20.0 < Math.max(4.0f, file.maxSpeed());
                    if (!b.mind.can("vehicle_board") || far > Math.max(8.0f, file.maxDistance()) || !slow || !v.crew().grabs(mob)) {
                        continue;
                    }
                } else if (!v.crew().seatFor(mob, fights ? "enter_vehicle" : "enter_friendly_vehicle") || far > (fights ? 14.0 : 20.0)) {
                    continue;
                }
                if (far < least) {
                    least = far;
                    machine = v;
                    steals = foes;
                }
            }
            return machine != null;
        }

        @Override
        boolean goes() {
            return !mob.isPassenger() && machine.isAlive() && !machine.wrecked() && age() < 160
                    && machine.distanceTo(mob) < Math.max(24.0f, b.mind.boarding.abortDistance())
                    && (steals ? machine.crew().grabs(mob) : machine.crew().seatFor(mob, ""));
        }

        @Override
        void start() {
            b.speech.say(steals ? "evict_driver" : "vehicle_entry_start_driver", null);
        }

        @Override
        void think() {
            Vec3 at = machine.crew().door(mob);
            chase(at == null ? machine.position() : at, RUN);
            if (machine.distanceTo(mob) < 7.0f && machine.crew().climb(mob)) {
                b.legs.halt();
            }
        }

        @Override
        void stop() {
            b.legs.halt();
            next = b.now() + 60;
        }
    }

    /** Shoots, from one good place after another. */
    static final class Fight extends Act {
        private Vec3 spot;
        private int until;
        private int blind;

        Fight(Brain b) {
            super(b, "fight");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            return b.target != null && !b.unarmed() && b.now() - b.target.seenAt < 30;
        }

        @Override
        void start() {
            spot = null;
            until = 0;
            blind = 0;
            if (b.now() - b.foughtAt() > 100 || b.now() < 100) {
                b.lead(true);
            }
        }

        @Override
        void think() {
            Span range = b.range();
            double far = b.target.far;
            blind = b.target.seen ? 0 : blind + 4;
            boolean far0 = far > range.high() * 1.2;
            boolean close = far < range.low() * 0.6;
            boolean moves = b.now() >= until;
            if (spot == null || b.legs.lost() || blind > 16 || (far0 || close) && b.legs.to() == null || moves) {
                if (moves || spot == null || b.now() > until - 20 || blind > 16) {
                    pick(range, far, moves && (b.danger > 0.0f || random.nextInt(3) == 0));
                }
            }
            if (spot != null && spot.distanceTo(mob.position()) > 1.3) {
                Minds.Weapon w = b.habits();
                boolean plants = w != null && w.is("bursting_inhibits_movement") && b.gun().bursting();
                if (plants) {
                    b.legs.halt();
                } else {
                    double left = spot.distanceTo(mob.position());
                    chase(spot, b.danger < 2.0f && left < b.mind.movement.walkDistance() ? WALK : RUN);
                }
            }
            b.lead(false);
        }

        private void pick(Span range, double far, boolean pressed) {
            Minds.Engage e = Minds.row(b.mind.engage, b.attitude);
            Span wait = e.repositionBounds().high() > 0.0f ? e.repositionBounds() : new Span(2.0f, 5.0f);
            if (!Field.of(level()).afford(mob, 2)) {
                return;
            }
            until = b.now() + Math.max(20, Math.round(wait.roll(random) * 20.0f));
            Vec3 foe = b.target.at;
            Vec3 aim = b.target.middle();
            Vec3 here = mob.position();
            HaloMobEntity leader = b.leader();
            List<HaloMobEntity> friends = Field.of(level()).friends(mob, 24.0);
            double eye = mob.getEyeHeight();
            double reach = far > range.high() * 1.3 ? Math.min(20.0, far - range.high() * 0.8) : 9.0;
            double lead = b.mind.general.maxLeaderDist();
            Vec3 at = Spots.best(level(), mob, random, here, pressed ? 3.0 : 0.0, reach, 14, p -> {
                double off = Legs.flat(p, foe);
                double worth = 20.0;
                worth -= off < range.low() ? (range.low() - off) * 2.0 : off > range.high() ? (off - range.high()) * 1.0 : 0.0;
                worth -= p.distanceTo(here) * 0.25;
                worth += Math.clamp(p.y - foe.y, -4.0, 4.0) * 0.6; // high ground
                for (HaloMobEntity f : friends) {
                    Vec3 to = f.brain().legs.to();
                    double d = Math.min(f.position().distanceTo(p), to == null ? 99.0 : to.distanceTo(p));
                    worth -= d < 2.5 ? (2.5 - d) * 3.0 : 0.0;
                }
                if (leader != null && lead > 0.0) {
                    worth -= Math.max(0.0, leader.position().distanceTo(p) - lead * 1.5) * 0.3;
                }
                if (worth > 2.0 && !Spots.open(level(), p, eye, aim)) {
                    worth -= 14.0;
                }
                return worth;
            });
            if (at != null) {
                spot = at;
            } else if (far > range.high() || !b.target.seen) {
                spot = foe;
            }
        }

        @Override
        void tick() {
            Minds.Engage e = Minds.row(b.mind.engage, b.attitude);
            b.fires = b.target.seen;
            b.ducks = b.legs.to() == null && b.mind.can("danger_crouch_impulse") && b.danger >= e.crouchDangerThreshold() && e.crouchDangerThreshold() > 0.0f;
        }

        @Override
        void stop() {
            b.legs.halt();
        }
    }

    /** A Carrier walks up to somebody, falls over and bursts. */
    static final class Burst extends Act {
        private boolean falls;

        Burst(Brain b) {
            super(b, "burst");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            return b.target != null;
        }

        @Override
        void think() {
            if (falls) {
                return;
            }
            Minds.Charge c = Minds.row(b.mind.charge, b.attitude);
            chase(b.target.at, RUN);
            if (b.target.far <= Math.clamp(c.meleeAttackRange(), 2.0f, 3.2f) && b.target.seen) {
                falls = true;
                b.legs.halt();
                if (mob.perform(false, () -> mob.detonate(level()), "melee_suicide", "melee") <= 0.0f) {
                    mob.detonate(level());
                }
            }
        }
    }

    // ------------------------------------------------------------------ after them

    /** He was there a moment ago: keeps his gun on the place, and fires at it. */
    static final class Presearch extends Act {
        private int until;
        private int spells;
        private int spell;
        private boolean tried;

        Presearch(Brain b) {
            super(b, "presearch");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            return b.target != null && !b.target.seen && b.mind.can("presearch") && b.now() - b.target.seenAt < 100;
        }

        @Override
        boolean goes() {
            return b.target != null && !b.target.seen && b.now() < until;
        }

        @Override
        void start() {
            Minds.PreSearch p = Minds.row(b.mind.preSearch, b.attitude);
            float least = p.minPresearchTime().roll(random);
            until = b.now() + Math.round(Mth.lerp(random.nextFloat(), least, Math.max(least, p.maxPresearchTime().roll(random))) * 20.0f);
            spells = p.maxSuppressCount();
            spell = 0;
            tried = false;
            b.legs.halt();
            b.speech.say("lost_contact", b.target.who);
        }

        @Override
        void think() {
            Minds.PreSearch p = Minds.row(b.mind.preSearch, b.attitude);
            if (spell == 0 && spells > 0 && age() > 20 && b.mind.can("suppressing_fire") && b.target.far < b.reach()) {
                spells--;
                spell = Math.round(p.minSuppressingTime().roll(random) * 20.0f);
                b.speech.say("suppressing_fire", b.target.who);
            } else if (spell < 0) {
                spell = Math.min(0, spell + 4);
            } else if (spell > 0) {
                spell -= 4;
                if (spell <= 0) {
                    spell = -40 - random.nextInt(40);
                }
            }
            Minds.Grenade g = b.mind.grenade();
            if (!tried && age() > 30 && g != null && b.grenades > 0 && b.mind.can("grenade_uncover") && g.grenadeRanges().holds(b.target.far)) {
                tried = true;
                if (random.nextFloat() < g.grenadeUncoverChance() * b.hardness().grenadeChanceScale() && b.lob(level(), g, b.target.at)) {
                    b.speech.say("grenade_uncover", b.target.who);
                }
            }
        }

        @Override
        void tick() {
            b.gaze = b.target.middle();
            b.firesAt = b.target.middle();
            b.fires = spell > 0;
        }
    }

    /** Goes round the corner after him. */
    static final class Uncover extends Act {
        private Vec3 spot;

        Uncover(Brain b) {
            super(b, "uncover");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            if (b.target == null || b.target.seen || !b.mind.can("uncover") && !b.mind.can("presearch_uncover") || searched(b.target)) {
                return false;
            }
            Vec3 goal = b.target.at;
            Vec3 aim = b.target.middle();
            Span off = Minds.row(b.mind.search, b.attitude).uncoverDistanceBounds();
            if (!Field.of(level()).afford(mob, 2)) {
                return false;
            }
            spot = Spots.best(level(), mob, random, goal, Math.max(1.0, off.low()), Math.max(6.0, off.high()), 14,
                    p -> Spots.open(level(), p, mob.getEyeHeight(), aim) ? 30.0 - p.distanceTo(mob.position()) * 0.4 : 0.0);
            if (spot == null) {
                spot = goal;
            }
            return true;
        }

        private static boolean searched(Brain.Known k) {
            return k.moved == null;
        }

        @Override
        boolean goes() {
            return b.target != null && !b.target.seen && age() < 300 && !searched(b.target);
        }

        @Override
        void start() {
            b.speech.say("pursuit_start", b.target.who);
        }

        @Override
        void think() {
            boolean sees = Spots.open(level(), mob.position(), mob.getEyeHeight(), b.target.middle());
            chase(spot, b.mind.search.getFirst().searchFlags().contains("walk_on_pursuit") ? 0.7f : RUN);
            if (sees && mob.position().distanceTo(b.target.at) < 14.0 || b.legs.there(1.2) || b.legs.lost()) {
                b.target.moved = null; // he is not here
                b.legs.halt();
            }
        }

        @Override
        void tick() {
            b.gaze = b.target.middle();
        }
    }

    /** Looks for him, here and there, until it is no use any more. */
    static final class Search extends Act {
        private int until;
        private int next;
        private Vec3 look;
        private Vec3 base;

        Search(Brain b) {
            super(b, "search");
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            return b.target != null && !b.target.seen && b.mind.can("search");
        }

        @Override
        boolean goes() {
            if (b.target == null || b.target.seen) {
                return false;
            }
            if (b.now() < until) {
                return true;
            }
            b.speech.say("abandoned_search_time", b.target.who);
            b.forget();
            return false;
        }

        @Override
        void start() {
            until = b.now() + Math.round(Minds.row(b.mind.search, b.attitude).searchTime().roll(random) * 20.0f);
            next = 0;
            base = b.target.at;
            b.speech.say("investigate_start", b.target.who);
        }

        @Override
        void think() {
            if (b.now() < next && !b.legs.lost()) {
                return;
            }
            float far = Math.max(12.0f, Minds.row(b.mind.search, b.attitude).searchDistance() * 0.6f);
            if (!Field.of(level()).afford(mob, 2)) {
                return;
            }
            Vec3 at = Spots.best(level(), mob, random, base, 2.0, far, 8, p -> 10.0 + random.nextDouble() * 10.0 - p.distanceTo(mob.position()) * 0.15);
            next = b.now() + 60 + random.nextInt(60);
            if (at != null) {
                chase(at, 0.7f);
                look = at.add(0.0, mob.getEyeHeight(), 0.0);
            }
        }

        @Override
        void tick() {
            b.gaze = b.legs.to() != null ? look : look == null ? null
                    : mob.getEyePosition().add(Vec3.directionFromRotation(0.0f, mob.yBodyRot + 70.0f * Mth.sin((b.now() + mob.getId()) * 0.05f)).scale(5.0));
        }

        @Override
        void stop() {
            b.legs.halt();
        }
    }

    /** Heard something: goes to see. */
    static final class Investigate extends Act {
        Investigate(Brain b) {
            super(b, "investigate");
        }

        @Override
        boolean wants() {
            return b.target == null && b.heard() != null;
        }

        @Override
        boolean goes() {
            return wants() && age() < 300;
        }

        @Override
        void start() {
            b.legs.halt();
        }

        @Override
        void think() {
            Vec3 at = b.heard();
            boolean goes = b.mind.can("investigate") && at.distanceTo(mob.position()) < 40.0 && age() > 30 && !mob.holdsPost();
            if (goes) {
                chase(at, WALK);
            }
            if (at.distanceTo(mob.position()) < 5.0 || b.legs.lost() || !goes && age() > 120) {
                b.speech.say("investigate_failed", null);
                b.heardNothing();
                b.legs.halt();
            }
        }

        @Override
        void tick() {
            b.gaze = b.heard() == null ? null : b.heard().add(0.0, 1.0, 0.0);
        }

        @Override
        void stop() {
            if (b.target == null) {
                b.heardNothing();
            }
        }
    }

    /** It is over: they look around, cheer, or make sure of a body. */
    static final class After extends Act {
        private boolean shown;

        After(Brain b) {
            super(b, "after");
        }

        @Override
        boolean wants() {
            return b.target == null && b.now() - b.foughtAt() < 40 && b.mind.can("postcombat");
        }

        @Override
        boolean goes() {
            return b.target == null && b.heard() == null && age() < 100;
        }

        @Override
        void start() {
            shown = false;
            b.legs.halt();
            b.chatter.won();
        }

        @Override
        void think() {
            if (!shown && age() > 20 + mob.getId() % 40) {
                shown = true;
                if (random.nextInt(3) == 0) {
                    mob.perform(false, null, random.nextBoolean() ? "cheer" : "taunt", "taunt", "shakefist", "posing");
                }
                if (b.gun() != null && b.gun().full() < 0.9f) {
                    b.gun().refill();
                }
            }
        }
    }

    // ------------------------------------------------------------------ when nobody shoots

    /** Somebody told him where to be. */
    static final class Orders extends Act {
        Orders(Brain b) {
            super(b, "orders");
        }

        @Override
        boolean wants() {
            Vec3 to = mob.ordered();
            return b.target == null && to != null && to.distanceTo(mob.position()) > 3.0;
        }

        @Override
        void think() {
            Vec3 to = mob.ordered();
            if (to != null) {
                chase(to, !mob.marches() && to.distanceTo(mob.position()) > 10.0 ? RUN : WALK);
            }
        }

        @Override
        void stop() {
            b.legs.halt();
        }
    }

    /** Stays with whoever leads. */
    static final class Follow extends Act {
        private Vec3 at;

        Follow(Brain b) {
            super(b, "follow");
        }

        private net.minecraft.world.entity.LivingEntity whom() {
            Player p = mob.follows();
            if (p != null) {
                return p;
            }
            return mob.holdsPost() ? null : b.leader();
        }

        private double near() {
            double d = b.mind.general.maxLeaderDist();
            return d > 0.0 ? d : 3.0 * Minds.WU;
        }

        @Override
        boolean wants() {
            var who = whom();
            return b.target == null && who != null && who.distanceTo(mob) > near() * (mob.follows() != null ? 0.8 : 1.0);
        }

        @Override
        boolean goes() {
            var who = whom();
            return b.target == null && who != null && who.distanceTo(mob) > near() * 0.4 && !(b.legs.to() == null && age() > 20);
        }

        @Override
        void start() {
            pick();
        }

        private void pick() {
            var who = whom();
            Vec3 lead = who.position().add(who.getDeltaMovement().multiply(20.0, 0.0, 20.0));
            boolean behind = b.mind.general.followerPositioning().equals("behind_me");
            Vec3 way = Vec3.directionFromRotation(0.0f, who.getYRot()).scale(behind || who instanceof Player ? -1.0 : 1.0);
            at = Spots.best(level(), mob, random, lead, 2.0, near() * 0.6 + 1.0, 8,
                    p -> 10.0 + p.subtract(lead).normalize().dot(way) * 3.0 - p.distanceTo(mob.position()) * 0.1);
            if (at == null) {
                at = who.position();
            }
        }

        @Override
        void think() {
            var who = whom();
            if (who == null) {
                return;
            }
            if (age() % 20 < 4 && at.distanceTo(who.position()) > near()) {
                pick();
            }
            chase(at, who.distanceTo(mob) > b.mind.movement.walkDistance() + 3.0 ? RUN : WALK);
        }

        @Override
        void stop() {
            b.legs.halt();
        }
    }

    /** Nothing goes on: he stands about, walks his round, or sleeps through the night. */
    static final class Idle extends Act {
        private int next;
        private int scan;
        private float bearing;
        private int pose;

        Idle(Brain b) {
            super(b, "idle");
        }

        @Override
        boolean wants() {
            return b.target == null;
        }

        @Override
        void start() {
            next = b.now() + 40 + random.nextInt(200);
            pose = b.now() + 200 + random.nextInt(200);
            b.legs.halt();
        }

        @Override
        void think() {
            if (mob.holdsPost() && !mob.isPassenger() && !b.asleep && b.heard() == null && b.legs.to() == null && b.now() >= scan) {
                // Keep the sweep centred on the original post direction.
                if (scan == 0) {
                    bearing = mob.getYRot();
                }
                scan = b.now() + 45 + random.nextInt(65);
                Vec3 toward = mob.getEyePosition().add(Vec3.directionFromRotation(0, bearing + random.nextFloat() * 110.0f - 55.0f).scale(10));
                b.attend(() -> toward, 35);
            }
            if (b.now() >= pose) {
                pose = b.now() + 200 + random.nextInt(200);
                if (b.legs.to() == null) {
                    mob.perform(false, null, "posing");
                }
                b.speech.say("idle", null);
            }
            if (b.now() < next || !Field.of(level()).afford(mob, 2)) {
                return;
            }
            Vec3 post = mob.post();
            boolean strolls = !mob.holdsPost() && (b.mind.can("patrol") || b.mind.can("wander_behavior")) && b.leader() == null;
            next = b.now() + 200 + random.nextInt(300);
            if (post.distanceTo(mob.position()) > (mob.holdsPost() ? 4.0 : 24.0)) {
                chase(post, WALK);
                next = b.now() + 100;
            } else if (strolls) {
                Vec3 at = Spots.best(level(), mob, random, post, 3.0, 14.0, 6, p -> 10.0 + random.nextDouble() * 5.0);
                if (at != null) {
                    chase(at, WALK);
                }
            }
        }

        @Override
        void stop() {
            b.legs.halt();
        }
    }

    // ------------------------------------------------------------------ the Flood's smallest

    /** Infection Forms come as a swarm, weaving, and spring at the first body they get to. */
    static final class Swarm extends Act {
        private float phase;
        private int nextLeap;

        Swarm(Brain b) {
            super(b, "swarm");
        }

        @Override
        boolean wants() {
            return b.target != null || mob.feeds();
        }

        @Override
        void start() {
            phase = random.nextFloat() * 10.0f;
        }

        @Override
        void think() {
            if (mob.feeds() || b.target == null) {
                b.legs.halt();
                return;
            }
            Minds.Swarm s = b.mind.swarm;
            Vec3 to = b.target.at;
            Vec3 way = to.subtract(mob.position()).multiply(1.0, 0.0, 1.0);
            double far = way.length();
            if (far > 3.0) {
                double side = Math.sin(b.now() * 0.12 + phase) * Math.min(3.0, far * 0.3);
                Vec3 n = way.scale(1.0 / far);
                to = mob.position().add(n.scale(Math.min(far, 4.0))).add(-n.z * side, 0.0, n.x * side);
                Vec3 ground = Spots.ground(level(), mob, to.x, mob.getY(), to.z, 2, 4);
                to = ground == null ? b.target.at : ground;
            }
            chase(to, RUN);
            float low = s == null ? 9.0f : s.houndMinDistance();
            float high = s == null ? 15.0f : s.houndMaxDistance();
            if (b.target.seen && mob.onGround() && b.now() >= nextLeap && far < Math.min(high, 7.0f)) {
                nextLeap = b.now() + 30 + random.nextInt(30);
                Vec3 at = b.target.who.position().add(0.0, b.target.who.getBbHeight() * 0.5, 0.0);
                Vec3 off = at.subtract(mob.position());
                double flat = Math.max(0.1, Math.hypot(off.x, off.z));
                double fast = 0.55;
                double time = flat / fast;
                double up = Math.clamp(off.y / time + 0.04 * time, 0.2, 0.75);
                b.legs.halt();
                mob.leap(new Vec3(off.x / flat * fast, up, off.z / flat * fast), null);
            }
        }

        @Override
        boolean stubborn() {
            return true;
        }
    }
}
