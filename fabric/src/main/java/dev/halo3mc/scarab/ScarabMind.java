package dev.halo3mc.scarab;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Mounted;
import dev.halo3mc.vehicle.Battery;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * What a Scarab wants: whom to fight, where to walk, when to fire. Distances, burst lengths and pauses are
 * the ones in Bungie's own Scarab character.
 */
final class ScarabMind {
    private static final double SEES = 300 * 3.048 / 5.0;
    private static final double CLOSE = 12 * 3.048, FAR = 24 * 3.048;
    private static final float HEAD_TURN = 60.0f, HEAD_UP = 30.0f, HEAD_DOWN = -60.0f;
    private static final int CHARGE_TICKS = 34, BURN_TICKS = 70, PAUSE_TICKS = 180;
    /** How long whoever took one waits for the next shot. This number is ours: its own mind takes its time. */
    private static final int RELOAD_TICKS = 8;
    private static final double BEAM_RANGE = 110.0;

    private final HaloScarab scarab;
    float forward, right;
    private LivingEntity target;
    private long provokedUntil;
    private int choose;
    private int shot = -PAUSE_TICKS / 2;
    private Vec3 burn = Vec3.ZERO;
    private Vec3 sweep = Vec3.ZERO;
    private Mounted head;
    private Battery back;
    private int circle = 1;
    private int stuck;
    /** Ticks since it last changed its pace. */
    private int kept;
    private Vec3 home;
    private Vec3 goal;
    private int goalTicks;

    ScarabMind(HaloScarab scarab) {
        this.scarab = scarab;
        shot = scarab.taken() ? -2 : shot; // whoever has just taken it need not wait
    }

    void provoked(LivingEntity by) {
        if (fightable(by)) {
            target = by;
            provokedUntil = scarab.level().getGameTime() + 160;
        }
    }

    private boolean fightable(LivingEntity e) {
        if (!e.isAlive() || e.isRemoved() || e.level() != scarab.level() || scarab.crew.contains(e.getUUID())) {
            return false;
        }
        if (scarab.taken()) {
            return e instanceof HaloMobEntity mob ? mob.hostileToPlayer() : e instanceof net.minecraft.world.entity.monster.Enemy;
        }
        if (e instanceof Player p) {
            return !p.isSpectator() && (!p.isCreative() || dev.halo3mc.HaloSettings.creativeAggro());
        }
        return e instanceof HaloMobEntity mob && (mob.team() == HaloFactions.Team.UNSC || mob.faction().isFlood());
    }

    void tick(ServerLevel level) {
        if (--choose <= 0 || target != null && !fightable(target)) {
            choose = 20;
            if (target == null || !fightable(target) || level.getGameTime() > provokedUntil) {
                target = nearest(level);
            }
        }
        steer(level);
        beam(level);
        gun(level, null, null, false);
    }

    /** Pilot input drives one gun. Manual turret selection also owns the idle state. */
    void fight(ServerLevel level, LivingEntity by, Vec3 at, boolean firing) {
        boolean main = scarab.autoTurret();
        boolean trigger = main && firing;
        ScarabStance s = scarab.stance;
        shot++;
        Vec3 eye = scarab.marker("primary_trigger");
        boolean bears = turn(eye, at, shot >= CHARGE_TICKS ? 1.6f : 3.0f, true);
        if (shot < 0) {
            s.beam = Math.max(0.0f, s.beam - 0.25f);
            shot = shot == -1 && !(trigger && bears) ? -2 : shot;
        } else if (!load(level)) {
            shot = -2;
        } else if (shot >= CHARGE_TICKS && !head.gun.firing() || shot >= CHARGE_TICKS + BURN_TICKS || !trigger || by == null) {
            head.gun.release();
            shot = -RELOAD_TICKS; // and again, for as long as he holds the button
        } else {
            head.tick(level, by, scarab, true, Mounted.Aim.fixed(eye, Vec3.directionFromRotation(-s.headPitch, s.yaw + s.headYaw)), null);
            s.beam = head.gun.firing() ? 2.0f : Math.max(head.gun.charge, shot >= CHARGE_TICKS ? 2.0f : 0.01f);
        }
        if (main) {
            if (gun(level, null, null, false) > 0 && by instanceof net.minecraft.server.level.ServerPlayer p) {
                dev.halo3mc.story.Moments.does(p, "scarab_autoturret");
            }
        } else if (by != null) {
            gun(level, by, at, firing);
        }
    }

    /** Turns the head towards something. @return whether it can point there at all */
    private boolean turn(Vec3 eye, Vec3 aim, float fast) {
        return turn(eye, aim, fast, false);
    }

    /** @param near whether it goes as far that way as it can when it cannot point there: whoever pulls the trigger wants it to fire */
    private boolean turn(Vec3 eye, Vec3 aim, float fast, boolean near) {
        ScarabStance s = scarab.stance;
        float wantYaw = 0.0f, wantPitch = 0.0f;
        boolean bears = false;
        if (aim != null) {
            Vec3 to = aim.subtract(eye);
            wantYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-to.x, to.z)) - s.yaw);
            wantPitch = (float) Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z)));
            if (near) {
                wantYaw = Math.clamp(wantYaw, -HEAD_TURN + 1.0f, HEAD_TURN - 1.0f);
                wantPitch = Math.clamp(wantPitch, HEAD_DOWN + 1.0f, HEAD_UP - 1.0f);
            }
            bears = Math.abs(wantYaw) < HEAD_TURN && wantPitch < HEAD_UP && wantPitch > HEAD_DOWN;
        }
        s.headYaw += Math.clamp((bears ? wantYaw : 0.0f) - s.headYaw, -fast, fast);
        s.headPitch += Math.clamp((bears ? wantPitch : 0.0f) - s.headPitch, -fast, fast);
        return bears;
    }

    /** The gun in its head. @return whether the files have it */
    private boolean load(ServerLevel level) {
        if (head == null) {
            var weapon = Arms.get().weapon("objects/giants/scarab/turrets/head_turret/scarab_head_turret");
            if (weapon == null) {
                return false;
            }
            head = new Mounted(weapon, level.getRandom(), 2, 0);
            head.gun.bottomless = true;
        }
        return true;
    }

    private LivingEntity nearest(ServerLevel level) {
        LivingEntity best = null;
        double least = SEES * SEES;
        for (Player p : level.players()) {
            double d = p.distanceToSqr(scarab);
            if (d < least && fightable(p) && !scarab.aboard(p)) {
                least = d;
                best = p;
            }
        }
        for (HaloMobEntity mob : level.getEntitiesOfClass(HaloMobEntity.class,
                new AABB(scarab.position(), scarab.position()).inflate(90.0, 50.0, 90.0), this::fightable)) {
            double d = mob.distanceToSqr(scarab) * 1.6;
            if (d < least && !scarab.aboard(mob)) {
                least = d;
                best = mob;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ walking

    private void steer(ServerLevel level) {
        Vec3 to = target == null ? stroll(level) : target.position();
        double dx = to.x - scarab.getX(), dz = to.z - scarab.getZ();
        double far = Math.hypot(dx, dz);
        float bearing = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float off = Mth.wrapDegrees(bearing - scarab.stance.yaw);
        float wantTurn;
        float wantGo;
        if (far > FAR || target == null) {
            wantTurn = off / 40.0f;
            wantGo = Math.abs(off) < 70.0f ? 0.75f : 0.2f;
        } else if (far < CLOSE) {
            // Too close for the head to bear: walk on past and come about.
            wantTurn = Math.abs(off) < 50.0f ? circle * 0.35f : off / 60.0f;
            wantGo = 0.7f;
        } else {
            // It fights on the move, keeping them where the head can reach.
            float hold = off - circle * 38.0f;
            wantTurn = hold / 50.0f;
            wantGo = 0.5f;
        }
        // Mind the way: no cliffs, no deep water, nothing that is not there yet.
        double most = scarab.walk().uphill(1.0, 42);
        if (most > 24.0) {
            wantGo = most > 30.0 ? -0.3f : 0.0f;
            wantTurn = circle * 0.8f;
            if (++stuck > 160) {
                stuck = 0;
                circle = -circle;
                goal = null; // not that way, then
            }
        } else {
            stuck = Math.max(0, stuck - 1);
            wantGo *= (float) Math.clamp(1.6 - most / 15.0, 0.4, 1.0);
            if (level.getRandom().nextInt(500) == 0) {
                circle = -circle;
            }
        }
        // One pace for a while, not a new one for every bump ahead.
        if (Math.abs(wantGo - forward) > 0.3f || ++kept > 60) {
            forward = wantGo;
            kept = 0;
        }
        right = Math.clamp(wantTurn, -1.0f, 1.0f);
    }

    /** With nobody to fight it goes its rounds about the place it stood up at. */
    private Vec3 stroll(ServerLevel level) {
        if (home == null) {
            home = scarab.position();
        }
        if (goal == null || --goalTicks <= 0 || goal.subtract(scarab.position()).horizontalDistance() < 16.0) {
            double way = level.getRandom().nextDouble() * Math.PI * 2.0;
            double far = 40.0 + level.getRandom().nextDouble() * 60.0;
            goal = home.add(Math.cos(way) * far, 0.0, Math.sin(way) * far);
            goalTicks = 20 * 60;
        }
        return goal;
    }

    // ------------------------------------------------------------------ the head

    private void beam(ServerLevel level) {
        ScarabStance s = scarab.stance;
        shot++;
        Vec3 eye = scarab.marker("primary_trigger");
        Vec3 aim = shot >= 0 ? burn : target == null || scarab.aboard(target) ? null : target.getEyePosition();
        boolean bears = turn(eye, aim, shot >= CHARGE_TICKS ? 1.6f : 3.0f);
        if (shot < 0) {
            s.beam = Math.max(0.0f, s.beam - 0.25f);
            if (shot >= -1) {
                double far = target == null ? 1e9 : target.getEyePosition().distanceTo(eye);
                if (!bears || far > BEAM_RANGE || far < 12.0 || !sees(level, eye, target.getEyePosition())) {
                    shot = -10;
                    return;
                }
                // It starts beside them and sweeps across, the way the firing pattern has it.
                Vec3 flat = target.position().subtract(eye).multiply(1, 0, 1).normalize();
                Vec3 across = new Vec3(-flat.z, 0, flat.x).scale(level.getRandom().nextBoolean() ? 1 : -1);
                burn = target.position().add(across.scale(9.0 + level.getRandom().nextDouble() * 4.0)).subtract(flat.scale(3.0));
                sweep = Vec3.ZERO;
            }
            return;
        }
        // Its own gun charges and burns; all that is decided here is where it points meanwhile.
        if (!load(level)) {
            return;
        }
        boolean burning = shot >= CHARGE_TICKS;
        if (shot >= CHARGE_TICKS + BURN_TICKS || !bears) {
            head.gun.release();
            shot = -PAUSE_TICKS;
            return;
        }
        if (burning) {
            if (target != null && target.isAlive() && !scarab.aboard(target)) {
                Vec3 after = target.position().subtract(burn);
                double speed = Math.min(0.62, 0.22 + after.length() * 0.05);
                sweep = sweep.lerp(after.normalize().scale(speed), 0.18);
            }
            burn = burn.add(sweep);
        }
        LivingEntity by = crewman(level);
        head.tick(level, by == null ? scarab : by, scarab, true, Mounted.Aim.fixed(eye, burn.add(0, 0.6, 0).subtract(eye).normalize()), null);
        s.beam = head.gun.firing() ? 2.0f : Math.max(head.gun.charge, burning ? 2.0f : 0.01f);
    }

    /** Where the head points now, until something stops it. */
    static Vec3 end(net.minecraft.world.level.Level level, HaloScarab scarab, Vec3 eye, Vec3 along) {
        Vec3 far = eye.add(along.scale(BEAM_RANGE + 20.0));
        var hit = level.clip(new ClipContext(eye, far, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, scarab));
        return hit.getType() == HitResult.Type.MISS ? far : hit.getLocation();
    }

    private boolean sees(ServerLevel level, Vec3 from, Vec3 to) {
        var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, scarab));
        return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(to) < 16.0;
    }

    // ------------------------------------------------------------------ the gun on its back

    /** How far down it reaches and how far up, in degrees. */
    private static final float GUN_LOW = -50.0f, GUN_HIGH = 40.0f;

    /** @param by whoever aims it himself, or null for it to look out for itself */
    private int gun(ServerLevel level, LivingEntity by, Vec3 at, boolean pull) {
        ScarabStance s = scarab.stance;
        double[] origin = new double[3];
        var frame = scarab.frame(origin);
        if (back == null) {
            back = Battery.of(level, "scarab", "gun", 1, 4, "objects/giants/scarab/turrets/main_turret/main_turret");
        }
        if (back == null || frame == null) {
            return 0;
        }
        Vec3 rest = Vec3.directionFromRotation(-4.0f, s.yaw);
        int shots;
        if (by != null) {
            shots = back.hold(level, by, scarab, frame, origin, rest, at, pull, GUN_LOW, GUN_HIGH);
        } else {
            shots = back.tick(level, scarab, frame, origin, rest, e -> fightable(e) && !scarab.aboard(e) && low(e), true);
        }
        Vec3 way = back.way();
        if (way == null) {
            return shots;
        }
        s.gunYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-way.x, way.z)) - s.yaw);
        s.gunPitch = (float) Math.toDegrees(Math.asin(Math.clamp(way.y, -1.0, 1.0)));
        return shots;
    }

    /** Whether somebody is where the gun on its back can point at all. */
    private boolean low(LivingEntity e) {
        Vec3 to = e.position().subtract(scarab.position().add(0.0, 27.0, 0.0));
        return Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z))) > GUN_LOW;
    }

    /** Someone to answer for the shot. */
    private LivingEntity crewman(ServerLevel level) {
        for (var id : scarab.crew) {
            if (level.getEntity(id) instanceof LivingEntity e && e.isAlive()) {
                return e;
            }
        }
        return null;
    }
}
