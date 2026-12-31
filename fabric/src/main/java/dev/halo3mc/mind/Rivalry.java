package dev.halo3mc.mind;

import dev.halo3mc.arena.Roads;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.BotGun;
import dev.halo3mc.match.Rival;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** What bots in a match do: they fight the way people play, not the way soldiers do. */
public final class Rivalry {
    private static final float SPRINT = 1.3f;

    private Rivalry() {
    }

    static List<Acts.Act> of(Brain b) {
        Rival r = (Rival) b.mob;
        List<Acts.Act> all = new ArrayList<>();
        all.add(new Ride(b, r));
        all.add(new Errand(b, r, true));
        all.add(new Acts.Cover(b));
        all.add(new Ride.Board(b, r));
        all.add(new Duel(b, r));
        all.add(new Hunt(b, r));
        all.add(new Errand(b, r, false));
        return all;
    }

    /** How a kind of gun likes to be used, in blocks. */
    private static float[] range(Rival r) {
        BotGun gun = r.gun();
        if (gun == null) {
            return new float[] {0.0f, 1.6f};
        }
        String p = gun.def.path;
        return p.contains("shotgun") || p.contains("excavator") || p.contains("flamethrower") ? new float[] {1.5f, 5.0f}
                : p.contains("sniper") || p.contains("beam_rifle") || p.contains("spartan_laser") ? new float[] {16.0f, 60.0f}
                : p.contains("battle_rifle") || p.contains("carbine") ? new float[] {9.0f, 30.0f}
                : p.contains("rocket") || p.contains("flak") || p.contains("missile") || p.contains("brute_shot") ? new float[] {7.0f, 24.0f}
                : p.contains("magnum") || p.contains("needler") || p.contains("plasma_pistol") ? new float[] {5.0f, 17.0f} : new float[] {3.0f, 11.0f};
    }

    /** Face to face: goes round and round, jumps, closes in for the last blow. */
    static final class Duel extends Acts.Act {
        private final Rival rival;
        private double side = 1.0;
        private int turns;
        private int hops;
        private int blow;
        /** Until when he leaves somebody alone who is too far off for his gun and nowhere he can walk to. */
        private int hopeless;
        /** Where he was when he last got anywhere, and when that was. */
        private Vec3 stood = Vec3.ZERO;
        private int stoodAt;

        Duel(Brain b, Rival rival) {
            super(b, "duel");
            this.rival = rival;
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            return b.target != null && b.now() - b.target.seenAt < 25 && (rival.gun() != null || b.target.far < 14.0)
                    && (b.now() >= hopeless || b.target.far <= range(rival)[1]);
        }

        @Override
        void start() {
            turns = 0;
            stood = mob.position();
            stoodAt = b.now();
            hops = b.now() + 10 + random.nextInt(30);
        }

        @Override
        void think() {
            rival.arms(b.target.far);
            float[] range = range(rival);
            // Too far off for what he has, or he has nothing but his fists: closer, along the roads.
            if (b.target.far > range[1] || rival.gun() == null) {
                chase(b.target.at, rival.haste(false));
                if (mob.position().distanceToSqr(stood) > 1.0) {
                    stood = mob.position();
                    stoodAt = b.now();
                } else if (b.legs.lost() || b.now() - stoodAt > 50) {
                    hopeless = b.now() + 160;
                }
            } else if (b.legs.to() != null) {
                b.legs.halt();
            }
        }

        @Override
        void tick() {
            LivingEntity who = b.target.living();
            b.fires = b.target.seen && rival.gun() != null;
            if (who == null) {
                return;
            }
            double far = who.position().distanceTo(mob.position());
            if (b.target.seen && far < rival.reach() && b.now() >= blow && Math.abs(who.getY() - mob.getY()) < 1.8) {
                blow = b.now() + rival.swing(who);
                return;
            }
            if (b.legs.to() != null || !mob.onGround() || rival.gun() == null) {
                return;
            }
            Roads roads = Walk.roads(mob);
            Vec3 to = who.position().subtract(mob.position()).multiply(1.0, 0.0, 1.0);
            double off = Math.max(0.1, to.length());
            to = to.scale(1.0 / off);
            if (b.now() >= turns) {
                side = random.nextInt(4) == 0 ? side : -side;
                turns = b.now() + 9 + random.nextInt(26 - rival.skill() * 4);
            }
            float[] range = range(rival);
            // Those who can already taste it run in.
            boolean kills = rival.shieldFraction() > 0.4f && !Rival.shielded(who) && off < 9.0;
            double near = kills ? 1.0 : off < range[0] ? -0.9 : off > range[1] * 0.8 ? 0.7 : 0.0;
            Vec3 way = new Vec3(-to.z * side + to.x * near, 0.0, to.x * side + to.z * near).normalize();
            if (roads != null && !roads.straight(mob.position(), mob.position().add(way.scale(1.6)))) {
                side = -side;
                turns = b.now() + 12;
                way = new Vec3(-to.z * side, 0.0, to.x * side);
                if (!roads.straight(mob.position(), mob.position().add(way.scale(1.2)))) {
                    return;
                }
            }
            mob.steer(way, 1.0f);
            if (b.now() >= hops) {
                hops = b.now() + 30 + random.nextInt(110 - rival.skill() * 20);
                // Not where there is nothing to come down on.
                Vec3 on = mob.getDeltaMovement().multiply(1.0, 0.0, 1.0);
                if (far < 16.0 && (roads == null || roads.straight(mob.position(), mob.position().add(on.lengthSqr() < 1.0e-4 ? Vec3.ZERO : on.normalize().scale(4.5)), 0.6))) {
                    rival.hop();
                }
            }
        }

        @Override
        void stop() {
            b.legs.halt();
        }
    }

    /** He was there a moment ago. */
    static final class Hunt extends Acts.Act {
        private final Rival rival;

        Hunt(Brain b, Rival rival) {
            super(b, "hunt");
            this.rival = rival;
        }

        @Override
        boolean needsFoe() {
            return true;
        }

        @Override
        boolean wants() {
            return b.target != null && b.now() - b.target.seenAt < 120 && b.target.far < 32.0 && rival.shieldFraction() > 0.35f;
        }

        @Override
        void think() {
            chase(b.target.at, rival.haste(false));
            if (b.legs.there(2.0) || b.legs.lost()) {
                b.forget();
            } else if (b.gun() != null && b.gun().full() < 0.4f) {
                b.gun().refill();
            }
        }

        @Override
        void stop() {
            b.legs.halt();
        }
    }

    /** Whatever has to be done: the flag, the hill, a better gun, or just a look around the next corner. */
    static final class Errand extends Acts.Act {
        private final Rival rival;
        /** Whether only what cannot wait for a fight to end. */
        private final boolean urgent;
        private Rival.Goal goal;
        private int next;
        private int glance;
        private int moves;
        private Vec3 looks;

        Errand(Brain b, Rival rival, boolean urgent) {
            super(b, urgent ? "mission" : "errand");
            this.rival = rival;
            this.urgent = urgent;
        }

        @Override
        String says() {
            return goal == null ? name : String.format(java.util.Locale.ROOT, "%s %s %.1f off at %.1f %.1f %.1f (%s)", name, goal.name(), mob.position().distanceTo(goal.at()), goal.at().x, goal.at().y, goal.at().z, b.legs.says());
        }

        private void pick() {
            if (b.now() < next && goal != null && rival.still(goal)) {
                return;
            }
            next = b.now() + (urgent ? 20 : 40) + random.nextInt(20);
            Rival.Goal best = rival.goal(urgent, goal);
            goal = best;
        }

        @Override
        boolean wants() {
            if (urgent && b.now() < next) {
                return false;
            }
            pick();
            return goal != null;
        }

        @Override
        boolean goes() {
            pick();
            return goal != null;
        }

        @Override
        void think() {
            Vec3 to = goal.at();
            if (b.gun() != null && b.gun().full() < 0.5f && b.target == null) {
                b.gun().refill();
            }
            rival.arms(b.target == null ? 14.0 : b.target.far);
            if (mob.position().distanceTo(to) < goal.near() || b.legs.there(goal.near()) && mob.position().distanceTo(to) < goal.near() + 1.5) {
                if (rival.arrived(goal)) {
                    b.legs.halt();
                    goal = null;
                    next = 0;
                } else {
                    guards(to);
                }
                return;
            }
            chase(to, rival.haste(b.target == null));
            if (b.legs.lost()) {
                rival.gaveUp(goal);
                goal = null;
                next = 0;
            }
        }

        /** Watches over a place, now from here, now from there. */
        private void guards(Vec3 place) {
            if (b.now() < moves) {
                return;
            }
            moves = b.now() + 60 + random.nextInt(120);
            Roads roads = Walk.roads(mob);
            Vec3 best = roads == null || goal.near() < 2.0f ? null : post(roads, place);
            if (best != null) {
                chase(best, 0.7f);
                return;
            }
            for (int i = 0; roads != null && i < 6; i++) {
                double turn = random.nextDouble() * Math.PI * 2.0, off = 1.0 + random.nextDouble() * Math.max(2.0, goal.near() * 1.2);
                int n = roads.near(place.add(Math.cos(turn) * off, 0.0, Math.sin(turn) * off), 1.5);
                if (n >= 0 && roads.straight(mob.position(), roads.at(n))) {
                    chase(roads.at(n), 0.7f);
                    return;
                }
            }
            b.legs.halt();
        }

        /** A place from where he sees what he looks after, none of his own beside him: that is worth more than a circle about it. */
        private Vec3 post(Roads roads, Vec3 place) {
            Vec3 best = null;
            double most = -1.0e9;
            var friends = Field.of((net.minecraft.server.level.ServerLevel) mob.level()).friends(mob, 24.0f);
            for (int i = 0; i < 10; i++) {
                double turn = random.nextDouble() * Math.PI * 2.0, off = 1.0 + random.nextDouble() * goal.near();
                int n = roads.near(place.add(Math.cos(turn) * off, 0.0, Math.sin(turn) * off), 1.5);
                Vec3 at = n < 0 ? null : roads.at(n);
                if (at == null || at.distanceTo(place) > goal.near() + 1.0 || !dev.halo3mc.arms.Paths.clear(mob.level(), at.add(0.0, 1.6, 0.0), place.add(0.0, 1.0, 0.0))) {
                    continue;
                }
                double worth = random.nextDouble() * 2.0 - friends.stream().filter(f -> f.position().distanceTo(at) < 3.0).count() * 3.0 + Math.clamp(at.y - place.y, 0.0, 2.0);
                if (worth > most) {
                    most = worth;
                    best = at;
                }
            }
            return best;
        }

        @Override
        void tick() {
            b.fires = b.target != null && b.target.seen && rival.gun() != null && !rival.isSprinting();
            LivingEntity who = b.target == null ? null : b.target.living();
            if (who != null && b.target.seen && who.distanceTo(mob) < rival.reach() && b.now() >= glance) {
                glance = b.now() + rival.swing(who);
            } else if (b.target == null && b.legs.to() == null && b.now() >= glance) {
                // Standing guard, he looks about.
                glance = b.now() + 20 + random.nextInt(40);
                double turn = random.nextDouble() * Math.PI * 2.0;
                looks = mob.getEyePosition().add(Math.cos(turn) * 10.0, 0.0, Math.sin(turn) * 10.0);
            }
            if (b.target == null && b.legs.to() == null) {
                b.gaze = looks;
            }
        }

        @Override
        void stop() {
            goal = null;
            b.legs.halt();
        }
    }

    /** What somebody's motion tracker shows him: whoever moves near him, even behind a wall. */
    public static void feel(Rival r) {
        Brain b = r.brain();
        float far = r.tracker();
        if (far <= 0.0f || b == null || (r.tickCount + r.getId()) % 10 != 0) {
            return;
        }
        for (LivingEntity e : Field.of(b.level()).fighters()) {
            if (e == r || !r.foe(e) || e.distanceTo(r) > far || e.isShiftKeyDown() && e.onGround() || b.known(e) != null && b.known(e).sure) {
                continue;
            }
            Vec3 moved = e instanceof net.minecraft.world.entity.player.Player p ? p.getKnownMovement() : e.getDeltaMovement();
            if (moved.horizontalDistance() > 0.05 && b.random.nextInt(6) < 2 + r.skill()) {
                b.tell(e, e.position());
            }
        }
    }

    /** How a bot aims: his hand wanders, lags behind whoever runs, and gets better the longer he looks. */
    public static final class Hand extends Trigger {
        private static final float[] WANDERS = {0.062f, 0.036f, 0.021f, 0.011f};
        private static final float[] WAITS = {0.65f, 0.42f, 0.27f, 0.16f};
        private static final float[] LAGS = {3.5f, 2.2f, 1.2f, 0.5f};
        /** How often he goes for the head when it counts. */
        private static final float[] HEADS = {0.15f, 0.45f, 0.75f, 0.95f};
        private static final float[] CLICKS = {0.42f, 0.30f, 0.21f, 0.15f};

        private final int skill;
        private Vec3 off = Vec3.ZERO;
        private Vec3 drift = Vec3.ZERO;
        private float wait;
        private float held;
        private float burst;
        private float pause;
        private float charge;
        private boolean head;
        private net.minecraft.world.entity.Entity at;

        public Hand(Minds.Mind mind, Arms.Weapon def, net.minecraft.util.RandomSource random, int skill) {
            super(mind, def, random);
            this.skill = Math.clamp(skill, 0, 3);
        }

        private boolean sprays() {
            return def.triggers.isEmpty() || def.triggers.getFirst().pull == Arms.Pull.SPEW;
        }

        @Override
        public float harm() {
            return 1.0f;
        }

        @Override
        public Vec3 stray(Vec3 way) {
            return way;
        }

        @Override
        public boolean bursting() {
            return burst > 0.0f || charge > 0.0f;
        }

        @Override
        public void rest() {
            super.rest();
            burst = 0.0f;
            charge = 0.0f;
            at = null;
            held = 0.0f;
        }

        @Override
        public boolean step(float dt, dev.halo3mc.HaloDifficulty tier, Vec3 from, net.minecraft.world.entity.Entity target, Vec3 point, boolean may) {
            if (target == null || point == null) {
                rest();
                return false;
            }
            if (target != at) {
                at = target;
                held = 0.0f;
                wait = WAITS[skill] * (0.7f + random.nextFloat() * 0.6f);
                burst = 0.0f;
                pause = 0.0f;
                off = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(WANDERS[skill] * 1.5);
                aims(target);
            }
            held += dt;
            float wide = WANDERS[skill] * (sprays() ? 1.0f : 0.6f) * (1.0f + 1.4f / (1.0f + held * 2.0f));
            // Drifts about the right place, always pulled back to it.
            drift = drift.scale(0.86).add(new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(wide * 0.16)).subtract(off.scale(0.09));
            off = off.add(drift);
            way = aim(from, target, point);
            if (!may || held < wait) {
                burst = 0.0f;
                charge = 0.0f;
                return false;
            }
            if (!def.triggers.isEmpty() && def.triggers.getFirst().pull == Arms.Pull.CHARGE) {
                return charge(dt, target);
            }
            pause -= dt;
            double far = point.distanceTo(from);
            if (sprays()) {
                if (burst > 0.0f) {
                    burst -= dt;
                    pause = burst <= 0.0f ? far < 7.0 ? 0.05f : 0.1f + random.nextFloat() * 0.25f : pause;
                    return true;
                }
                if (pause <= 0.0f) {
                    burst = far < 7.0 ? 1.2f : far < 16.0 ? 0.35f + random.nextFloat() * 0.45f : 0.15f + random.nextFloat() * 0.2f;
                    return true;
                }
                return false;
            }
            if (pause > 0.0f) {
                return false;
            }
            boolean slow = def.path.contains("sniper") || def.path.contains("beam_rifle") || def.path.contains("rocket");
            pause = CLICKS[skill] * (0.8f + random.nextFloat() * 0.5f) * (slow ? 3.0f : 1.0f);
            aims(target);
            return true;
        }

        private boolean charge(float dt, net.minecraft.world.entity.Entity target) {
            float needs = def.triggers.getFirst().chargeSeconds;
            if (charge > 0.0f) {
                charge -= dt;
                return charge > 0.0f;
            }
            pause -= dt;
            if (pause > 0.0f) {
                return false;
            }
            boolean pistol = def.path.contains("plasma_pistol");
            if (pistol && (!(target instanceof LivingEntity l) || !Rival.shielded(l) || random.nextInt(4) != 0)) {
                pause = CLICKS[skill];
                return true;
            }
            charge = needs + 0.25f;
            pause = pistol ? 0.8f : 1.5f;
            return true;
        }

        private void aims(net.minecraft.world.entity.Entity target) {
            boolean precise = def.path.contains("battle_rifle") || def.path.contains("carbine") || def.path.contains("magnum");
            boolean sniper = def.path.contains("sniper") || def.path.contains("beam_rifle");
            head = target instanceof LivingEntity l && random.nextFloat() < HEADS[skill] * (sniper ? 0.6f : precise && !Rival.shielded(l) ? 1.0f : precise ? 0.35f : 0.0f);
        }

        private Vec3 aim(Vec3 from, net.minecraft.world.entity.Entity target, Vec3 point) {
            Vec3 moved = target instanceof net.minecraft.world.entity.player.Player p ? p.getKnownMovement() : target.getDeltaMovement();
            if (target.onGround()) {
                moved = moved.multiply(1.0, 0.0, 1.0);
            }
            Vec3 goal = head && target instanceof LivingEntity l ? l.getEyePosition().add(0.0, 0.06, 0.0) : point;
            // With a gun for single shots people wait until they are on it; with one that sprays they run after it.
            float lag = LAGS[skill] * (sprays() ? 1.0f : 0.5f);
            Arms.Round round = def.barrels.isEmpty() ? null : Arms.get().rounds.get(def.barrels.getFirst().round);
            if (round != null && round.bursts() && target.onGround() && def.path.contains("rocket")) {
                goal = target.position().add(0.0, 0.25, 0.0);
            }
            double far = goal.distanceTo(from);
            if (round != null && !round.instant()) {
                double fast = Math.max(5.0, round.overall(far));
                goal = goal.add(moved.scale(20.0 * Math.min(1.6, far / fast) * (0.6 + skill * 0.13)));
                goal = goal.subtract(moved.scale(lag * 0.4)).add(off.scale(far));
                if (round.gravity > 0.0f) {
                    return dev.halo3mc.arms.Grenades.arc(from, goal, fast, round.gravity);
                }
            } else {
                goal = goal.subtract(moved.scale(lag)).add(off.scale(far));
            }
            Vec3 line = goal.subtract(from);
            return line.lengthSqr() < 1.0e-6 ? target.getLookAngle() : line.normalize();
        }
    }

    static float sprint() {
        return SPRINT;
    }
}
