package dev.halo3mc.vehicle;

import dev.halo3mc.physics.jolt.HaloJoltChunkBridge;
import dev.halo3mc.HaloDestruction;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Arms.Knock;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Surfaces;
import dev.halo3mc.arms.Touches;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.physics.vehicle.VehicleSim;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * What running into things does, by Halo's own tables: how much each body minds a sudden change of speed, and how hard
 * each machine hits. One blow is worth a hundred points at most; the tables say what share of it lands.
 */
public final class HaloCrash {
    /** How far off the plates still counts as touching, blocks. */
    private static final double SKIN = 0.32;
    /** Ticks before the same body can be run over again. */
    private static final int AGAIN = 9;
    /** Changes of speed below this are just a rough ride, world units a second. */
    private static final float FELT = 0.9f;
    /** From here on a crash sounds like one. */
    private static final float HARD = 3.0f;

    private final HaloVehicleEntity machine;
    private final Map<Integer, Long> struck = new HashMap<>();
    private long quiet;
    private long scraped;

    HaloCrash(HaloVehicleEntity machine) {
        this.machine = machine;
    }

    /** What a body takes from a change of speed, in Halo's points. {@code by} is the machine that ran into it, or null. */
    public static float points(Hurt hurt, Knock mine, Knock by, boolean friends, float change) {
        if (hurt == null) {
            return 0.0f;
        }
        float world = mine.stop(change);
        float game = by == null ? 0.0f : mine.game(change) * (friends ? by.friends() : by.scale());
        return hurt.points(1.0f) * Math.max(world, game);
    }

    private static Hurt hurt() {
        return Arms.get().hurts.get(Arms.get().rules.in("knock").path("hurt"));
    }

    private Knock mine() {
        Body body = Bodies.of(machine);
        return body == null ? Knock.USUAL : machine.boosting() && body.boostKnock != null ? body.boostKnock : body.knock;
    }

    private static boolean friends(Entity a, Entity b) {
        boolean ours = a instanceof Player || a instanceof dev.halo3mc.entity.HaloMobEntity m && !m.hostileToPlayer();
        boolean theirs = b instanceof Player || b instanceof dev.halo3mc.entity.HaloMobEntity n && !n.hostileToPlayer();
        return ours == theirs && !dev.halo3mc.match.Matches.foes(a, b);
    }

    void tick(ServerLevel level, VehicleSim sim) {
        struck.values().removeIf(until -> until < level.getGameTime());
        over(level);
        VehicleSim.Strike stop = sim == null ? null : sim.takeStrike();
        if (stop != null) {
            stopped(level, stop);
        }
    }

    // ------------------------------------------------------------------ running somebody over

    private void over(ServerLevel level) {
        Hulls hulls = Hulls.of(level);
        var hull = hulls == null ? null : hulls.bodyOf(machine);
        Vec3 moved = machine.moved().scale(20.0);
        if (hull == null || moved.lengthSqr() < 4.0) {
            return;
        }
        AABB space = machine.getBoundingBox().inflate(3.0).expandTowards(machine.moved());
        Entity driver = machine.crew().at(0);
        for (Entity e : level.getEntities(machine, space, e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator()
                && e.getVehicle() == null && !machine.isCrew(e) && !struck.containsKey(e.getId()))) {
            Vec3 middle = e.position().add(0.0, e.getBbHeight() * 0.5, 0.0);
            if (!touches(hulls, e)) {
                continue;
            }
            var there = hull.speedAt(middle.x, middle.y, middle.z);
            Vec3 speed = new Vec3(there.x, there.y, there.z).scale(1.0);
            speed = speed.lengthSqr() < moved.lengthSqr() * 0.25 ? moved : speed;
            Vec3 own = (e instanceof Player p ? p.getKnownMovement() : e.getDeltaMovement()).scale(20.0);
            Vec3 toward = middle.subtract(machine.position().add(0.0, machine.getBbHeight() * 0.4, 0.0)).multiply(1.0, 0.35, 1.0);
            Vec3 way = speed.normalize();
            double ahead = toward.dot(way);
            // What stands beside it is brushed aside, what stands in front is hit by all of it.
            Vec3 aside = toward.subtract(way.scale(ahead));
            double wide = machine.getBbWidth() * 0.55 + e.getBbWidth() * 0.5;
            double full = ahead <= 0.0 ? 0.0 : Math.clamp(1.6 - aside.length() / Math.max(0.5, wide), 0.0, 1.0);
            double closing = speed.subtract(own).dot(way) * full;
            if (closing < 2.0) {
                continue;
            }
            float change = (float) closing / Arms.BLOCKS;
            Body body = Bodies.of(e);
            Knock his = body == null ? Knock.USUAL : body.knock;
            float points = points(hurt(), his, mine(), driver != null && friends(driver, e), change);
            struck.put(e.getId(), level.getGameTime() + AGAIN);
            Vec3 out = way.scale(0.92).add(aside.lengthSqr() < 1.0e-4 ? Vec3.ZERO : aside.normalize().scale(0.35)).add(0.0, 0.28, 0.0);
            if (points > 0.0f) {
                Blow blow = new Blow(level, machine, driver, hurt(), points, Bodies.whole(e), middle, way, true);
                e.hurtServer(level, blow, points * Arms.HEALTH);
                Shots.of(level).touched(body == null ? "" : body.surfaces, Touches.KNOCK_MEDIUM, plates(), middle, way.scale(-1.0), way);
            }
            double fast = Math.min(closing / 20.0, 1.6);
            e.setDeltaMovement(out.x * fast * 1.05, Math.max(e.getDeltaMovement().y, out.y * fast + 0.08), out.z * fast * 1.05);
            e.syncVelocity = true;
            e.needsSync = true;
        }
    }

    private Arms.Material plates() {
        Body body = Bodies.of(machine);
        return body == null ? Arms.get().material("hard_metal_thick") : body.whole;
    }

    private boolean touches(Hulls hulls, Entity e) {
        double half = e.getBbWidth() * 0.5 + SKIN;
        double[] nearest = {Double.MAX_VALUE};
        for (double up : new double[] {0.2, 0.5, 0.85}) {
            hulls.near(machine, e.position().add(0.0, e.getBbHeight() * up, 0.0), half + 0.5,
                    (part, far) -> nearest[0] = Math.min(nearest[0], far));
        }
        return nearest[0] <= half;
    }

    // ------------------------------------------------------------------ being stopped

    private void stopped(ServerLevel level, VehicleSim.Strike stop) {
        long now = level.getGameTime();
        float change = stop.size() / Arms.BLOCKS;
        Vec3 toward = new Vec3(-stop.x(), -stop.y(), -stop.z()).normalize();
        if (change < FELT || now < quiet) {
            grind(level, stop, toward, now);
            return;
        }
        quiet = now + (change >= HARD ? 8 : 5);
        Entity other = null;
        double least = Double.MAX_VALUE;
        for (Entity e : level.getEntities(machine, machine.getBoundingBox().inflate(1.2), e -> e instanceof HaloVehicleEntity
                || e instanceof dev.halo3mc.scarab.HaloScarab)) {
            double far = e.distanceToSqr(machine);
            if (far < least && e.position().subtract(machine.position()).dot(toward) > 0.0) {
                least = far;
                other = e;
            }
        }
        Vec3 centre = machine.position().add(0.0, machine.getBbHeight() * 0.45, 0.0);
        BlockHitResult ground = level.clip(new ClipContext(centre, centre.add(toward.scale(machine.getBbWidth() * 0.5 + 3.5)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, machine));
        boolean wall = ground.getType() != HitResult.Type.MISS;
        Vec3 at = wall ? ground.getLocation() : centre.add(toward.scale(machine.getBbWidth() * 0.5));
        Arms.Material what = other != null || !wall ? Arms.get().material("hard_metal_thick") : Surfaces.of(level.getBlockState(ground.getBlockPos()));
        Body body = Bodies.of(machine);
        if (body != null) {
            Shots.of(level).touched(body.surfaces, change >= HARD ? Touches.KNOCK_LARGE : Touches.KNOCK_MEDIUM, what, at, toward.scale(-1.0), toward);
        }
        Entity by = other instanceof HaloVehicleEntity v ? v.crew().at(0) : other;
        Body his = other == null ? null : Bodies.of(other);
        Knock hits = his == null ? null : other instanceof HaloVehicleEntity v && v.boosting() && his.boostKnock != null ? his.boostKnock : his.knock;
        boolean friends = by != null && machine.crew().at(0) != null && friends(by, machine.crew().at(0));
        float points = points(hurt(), body == null ? Knock.USUAL : body.knock, hits, friends, change);
        // A hill is only bumped into; what somebody built gives way.
        if (other == null && wall && machine.crew().at(0) != null && change >= HARD && !HaloJoltChunkBridge.natural(level.getBlockState(ground.getBlockPos()))) {
            // Drives through what is not made to stand it.
            HaloDestruction.blast(level, at, machine.boosting() ? 2.4f : 1.6f, machine.boosting() ? 1.8f : 1.1f, machine.crew().at(0));
        }
        if (points > 0.0f) {
            machine.hurtServer(level, new Blow(level, other == null ? machine : other, by, hurt(), points, Bodies.whole(machine), at, toward.scale(-1.0), true),
                    points * Arms.HEALTH);
        }
    }

    /** Sliding along something throws sparks and dirt. */
    private void grind(ServerLevel level, VehicleSim.Strike stop, Vec3 toward, long now) {
        if (now < scraped || stop.size() < 0.5f || machine.moved().lengthSqr() < 0.09) {
            return;
        }
        scraped = now + 3;
        Vec3 centre = machine.position().add(0.0, machine.getBbHeight() * 0.35, 0.0);
        BlockHitResult ground = level.clip(new ClipContext(centre, centre.add(toward.scale(machine.getBbWidth() * 0.5 + 2.5)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, machine));
        Body body = Bodies.of(machine);
        if (body != null && ground.getType() != HitResult.Type.MISS) {
            Shots.of(level).touched(body.surfaces, Touches.GRIND, Surfaces.of(level.getBlockState(ground.getBlockPos())), ground.getLocation(),
                    toward.scale(-1.0), machine.moved().normalize());
        }
    }
}
