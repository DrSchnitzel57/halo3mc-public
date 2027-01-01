package dev.halo3mc.physics.hull;

import dev.halo3mc.arena.Terrain;
import dev.halo3mc.physics.jolt.HaloJoltNative;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * One level's moving hulls and everyone on them. Runs the same on both sides: a player's own game
 * decides where that player stands, and the server decides for mobs and items, against hulls posed
 * the way that side sees them.
 */
public final class Hulls implements AutoCloseable {
    /** Kept on every level by {@code LevelHullMixin}. */
    public interface Holder {
        Hulls halo3mc$hulls();

        void halo3mc$hulls(Hulls hulls);
    }

    private static final int FORGET_AFTER = 40;

    private final Level level;
    private final HullWorld world = new HullWorld();
    /** Every tracked object: its hull first, then its limbs (null where the files have none). */
    private final Map<Entity, HullWorld.Body[]> placed = new IdentityHashMap<>();
    private final List<HullRide> rides = new ArrayList<>();
    private final HullPose scratch = new HullPose();
    private final double[] out = new double[3];
    /** Turn of the local player's hull this tick, for the client to spread over its frames. */
    private float viewTurn;

    private Hulls(Level level) {
        this.level = level;
    }

    /** This level's hulls, or null while it has none. */
    public static Hulls of(Level level) {
        return ((Holder) level).halo3mc$hulls();
    }

    /** Announces an entity with a hull. Call every tick from the entity; cheap when already known. */
    public static <E extends Entity & HullCarrier> void track(E carrier) {
        Hulls hulls = of(carrier.level());
        if (hulls != null && hulls.placed.containsKey(carrier)) return;
        if (!carrier.hullSolid() || carrier.isRemoved() || !hasHull(carrier.hullId())) return;
        if (hulls == null) {
            hulls = new Hulls(carrier.level());
            ((Holder) carrier.level()).halo3mc$hulls(hulls);
        }
        String[] limbs = carrier.hullLimbs();
        HullWorld.Body[] bodies = new HullWorld.Body[limbs.length + 1];
        for (int i = 0; i < bodies.length; i++) {
            pose(carrier, HullLibrary.get(carrier.hullId()), i - 1, hulls.scratch);
            bodies[i] = hulls.world.add(carrier.hullId(), limbs, i - 1, carrier.wrecked(), hulls.scratch);
            if (bodies[i] != null) bodies[i].owner = carrier;
        }
        if (bodies[0] == null) {
            for (HullWorld.Body body : bodies) {
                if (body != null) hulls.world.remove(body);
            }
            return;
        }
        hulls.placed.put(carrier, bodies);
        hulls.world.commitPoses();
    }

    private static void pose(HullCarrier carrier, HullSpec spec, int limb, HullPose out) {
        if (limb < 0) {
            carrier.hullPose(spec, out);
        } else {
            carrier.limbPose(limb, out);
        }
    }

    /** Forgets an object so that it is tracked afresh, with the collision it has now. */
    public static void refresh(Entity carrier) {
        Hulls hulls = of(carrier.level());
        HullWorld.Body[] bodies = hulls == null ? null : hulls.placed.remove(carrier);
        if (bodies != null) hulls.drop(bodies);
    }

    private void drop(HullWorld.Body[] bodies) {
        for (HullWorld.Body body : bodies) {
            if (body == null) continue;
            for (HullRide ride : rides) {
                if (ride.riding == body) ride.leave(false);
            }
            world.remove(body);
        }
    }

    /** Whether this object collides through its real hull rather than a plain box. */
    public static boolean hasHull(String hullId) {
        return HaloJoltNative.isAvailable() && HullWorld.model(hullId) != null;
    }

    /** Makes the faces of a level's {@link Terrain} something to stand on. */
    private static Hulls ground(Level level, Terrain terrain) {
        Hulls hulls = of(level);
        if (hulls == null) {
            hulls = new Hulls(level);
            ((Holder) level).halo3mc$hulls(hulls);
        }
        hulls.world.ground(terrain);
        return hulls;
    }

    /** Whether a body of this size has no room at a place because of hulls or of faces people stand on. */
    public static boolean blocked(Entity entity, float width, float height) {
        Hulls hulls = of(entity.level());
        return hulls != null && hulls.world.blocked(entity.getX(), entity.getY(), entity.getZ(), width, height);
    }

    /** Whether a wall, a crate or whatever else has been set down there stands between two points. Nobody hides behind a shield, a fence or a pane. */
    public static boolean between(Level level, Vec3 from, Vec3 to) {
        Hulls hulls = of(level);
        return hulls != null && hulls.world.hit(from.x, from.y, from.z, to.x - from.x, to.y - from.y, to.z - from.z,
                body -> body.owner() instanceof dev.halo3mc.arena.HaloProp p && !SEEN_THROUGH.matcher(p.what()).find()) != null;
    }

    private static final java.util.regex.Pattern SEEN_THROUGH = java.util.regex.Pattern.compile("shield|sheild|airlock_field|fence|glass|window|rail|antenn|light");

    public static void close(Level level) {
        Hulls hulls = of(level);
        if (hulls == null) return;
        ((Holder) level).halo3mc$hulls(null);
        hulls.close();
    }

    public HullWorld world() {
        return world;
    }

    /** Everything here that has a hull. */
    public java.util.Set<Entity> carriers() {
        return placed.keySet();
    }

    public HullWorld.Body bodyOf(Entity carrier) {
        HullWorld.Body[] bodies = placed.get(carrier);
        return bodies == null ? null : bodies[0];
    }

    /** Every solid piece of an object within reach of a point, and how far off it is. */
    public void near(Entity carrier, Vec3 centre, double radius, java.util.function.ObjDoubleConsumer<HullSpec.Part> each) {
        HullWorld.Body[] bodies = placed.get(carrier);
        if (bodies == null) return;
        for (HullWorld.Body body : bodies) {
            if (body == null || !body.near(centre.x, centre.y, centre.z, centre.x, centre.y, centre.z, radius)) continue;
            Vector3d p = body.pose.toLocal(new Vector3d(centre.x, centre.y, centre.z));
            for (HullSpec.Part part : body.model.solid()) {
                double distance = part.volume().distance(p.x, p.y, p.z);
                if (distance <= radius) each.accept(part, distance);
            }
        }
    }

    /** Whether something stands on an object, holds on to it or is inside it. */
    public static boolean aboard(Entity entity, Entity carrier) {
        HullRide ride = ((HullRide.Holder) entity).halo3mc$hullRide();
        if (ride != null && ride.riding != null) return ride.riding.owner() == carrier;
        Hulls hulls = of(carrier.level());
        HullWorld.Body body = hulls == null ? null : hulls.bodyOf(carrier);
        return body != null && body.insideCarryZone(entity.getX(), entity.getY() + entity.getBbHeight() * 0.5, entity.getZ());
    }

    /** Whether a machine has somebody: in one of its seats, on its deck or in its rooms. */
    public static boolean onBoard(Entity entity) {
        if (entity.getVehicle() instanceof dev.halo3mc.vehicle.Carrier || entity.getVehicle() instanceof HaloVehicleEntity) return true;
        if (deck(entity) != null) return true;
        Hulls hulls = of(entity.level());
        if (hulls == null) return false;
        for (Entity carrier : hulls.placed.keySet()) {
            if (carrier instanceof dev.halo3mc.vehicle.Carrier && aboard(entity, carrier)) return true;
        }
        return false;
    }

    /** The big machine somebody stands on and is carried along by, or null. */
    public static HullWorld.Body deck(Entity entity) {
        HullRide ride = ((HullRide.Holder) entity).halo3mc$hullRide();
        return ride != null && ride.riding != null && ride.riding.owner() instanceof dev.halo3mc.vehicle.Carrier ? ride.riding : null;
    }

    // ------------------------------------------------------------------ moving

    /** Called from {@link Entity#move} after blocks had their say. */
    public static Vec3 collide(Entity entity, Vec3 wanted, Vec3 clipped) {
        Hulls hulls = of(entity.level());
        Terrain terrain = HaloJoltNative.isAvailable() ? Terrain.known(entity.level()) : null;
        if (terrain != null && (hulls == null || !hulls.world.grounded(terrain))) hulls = ground(entity.level(), terrain);
        if (hulls == null || hulls.placed.isEmpty() && terrain == null || !hulls.governs(entity)) return clipped;
        if (terrain != null && terrain.map != null && !Terrain.arrived(entity.level(), entity.blockPosition())) return Vec3.ZERO;
        return hulls.slide(entity, wanted, clipped);
    }

    /** Players answer to their own game, so the server never second-guesses where one stands. */
    private boolean governs(Entity entity) {
        return !(entity instanceof HullCarrier) && !entity.isPassenger()
                && (level.isClientSide() || !(entity instanceof Player));
    }

    /** How high a foot is set on a thing of Halo's: over its edges and kerbs, not up on a crate or somebody's bonnet. */
    private static final float FEET = 0.6f;

    private Vec3 slide(Entity entity, Vec3 wanted, Vec3 clipped) {
        AABB box = entity.getBoundingBox();
        AABB swept = box.expandTowards(clipped);
        HullRide ride = ((HullRide.Holder) entity).halo3mc$hullRide();
        if (!world.anyNear(swept.minX, swept.minY, swept.minZ, swept.maxX, swept.maxY, swept.maxZ, 0.75)) {
            if (ride != null && ride.riding != null) ride.leave(false);
            return clipped;
        }
        if (ride == null || !ride.mover.usable()) {
            ride = new HullRide(entity, world.mover(entity.getBbWidth(), entity.getBbHeight()));
            ((HullRide.Holder) entity).halo3mc$hullRide(ride);
            rides.add(ride);
        }
        long now = level.getGameTime();
        if (now - ride.lastMove > 1 && ride.riding == null) ride.mover.unsettle();
        ride.lastMove = now;
        ride.mover.resize(entity.getBbWidth(), entity.getBbHeight());

        double x = entity.getX(), y = entity.getY(), z = entity.getZ();
        float step = Math.min(entity.maxUpStep(), entity instanceof Player ? FEET : 9.0f);
        boolean touched = ride.mover.move(x, y, z, clipped.x, clipped.y, clipped.z, entity.onGround(), step, out);
        if (touched && wanted.y <= 0.0 && clipped.y > out[1] + 1.0e-3 && clipped.y > 0.05) {
            // Up on a block, but Halo's ceiling is too low for that: then he does not go up at all, instead of hanging between the two.
            clipped = Entity.collideBoundingBox(entity, wanted, box, level, List.of());
            touched = ride.mover.move(x, y, z, clipped.x, clipped.y, clipped.z, entity.onGround(), step, out);
        }
        Vec3 got = clipped;
        if (touched) {
            got = new Vec3(out[0], out[1], out[2]);
            if (got.distanceToSqr(clipped) > 1.0e-10) {
                got = Entity.collideBoundingBox(entity, got, box, level, List.of());
            }
            if (ride.mover.held() && wanted.y < 0 && Math.abs(got.y - wanted.y) < 1.0e-4) {
                // Vanilla only believes in a floor that changed the fall.
                got = got.add(0, 2.0e-4, 0);
            }
            ride.moved(entity.getDeltaMovement(), wanted, clipped, got);
        }
        got = afloat(entity, got);
        follow(ride, entity, got, wanted.y < 0 && clipped.y > wanted.y + 1.0e-6);
        return got;
    }

    /**
     * Faces have no inside, so somebody set down a little too low would drop through them. Whoever has ground between his
     * waist and his feet is lifted on to it.
     */
    private Vec3 afloat(Entity entity, Vec3 move) {
        Terrain terrain = move.y > 0.0 ? null : Terrain.known(level);
        if (terrain == null) return move;
        double x = entity.getX() + move.x, y = entity.getY(), z = entity.getZ() + move.z;
        double waist = Math.min(0.9, entity.getBbHeight() * 0.5);
        if (walled(x, y + waist, z)) {
            Vec3 way = opening(new Vec3(entity.getX(), y, entity.getZ()), waist);
            return way == null ? move : way;
        }
        Terrain.Meeting under = terrain.meet(new Vec3(x, y + waist, z), new Vec3(x, y + move.y, z), true);
        return under == null || under.normal().y < 0.6 || under.at().y <= y + move.y + 1.0e-3 ? move : new Vec3(move.x, under.at().y - y, move.z);
    }

    private boolean walled(double x, double y, double z) {
        BlockState state = level.getBlockState(BlockPos.containing(x, y, z));
        return state.getBlock() instanceof dev.halo3mc.arena.HaloBlock && dev.halo3mc.arena.HaloBlock.form(state) == dev.halo3mc.arena.Form.FULL;
    }

    /** The way out for somebody who came to be inside of solid ground: a step to the nearest open place, rather up than aside. */
    private Vec3 opening(Vec3 feet, double waist) {
        for (int far = 1; far <= 6; far++) {
            for (Direction to : new Direction[] {Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
                Vec3 there = Vec3.atBottomCenterOf(BlockPos.containing(feet.x + to.getStepX() * far, feet.y + to.getStepY() * far, feet.z + to.getStepZ() * far));
                if (!walled(there.x, there.y + 0.1, there.z) && !walled(there.x, there.y + waist + 0.6, there.z)) {
                    Vec3 way = there.add(0.0, 0.05, 0.0).subtract(feet);
                    return way.scale(Math.min(1.0, 0.6 / Math.max(way.length(), 1.0e-6)));
                }
            }
        }
        return null;
    }

    private void follow(HullRide ride, Entity entity, Vec3 move, boolean onBlocks) {
        HullWorld.Body under = ride.mover.standing();
        double x = entity.getX() + move.x, y = entity.getY() + move.y, z = entity.getZ() + move.z;
        HullWorld.Body with = under;
        if (with == null) {
            double middle = y + entity.getBbHeight() * 0.5;
            for (HullWorld.Body body : world.all()) {
                if (body.insideCarryZone(x, middle, z)) {
                    with = body;
                    break;
                }
            }
        }
        if (with != null && !((HullCarrier) with.owner).carries(entity)) return;
        if (with != null) {
            if (ride.riding != with) ride.carried = Vec3.ZERO;
            ride.riding = with;
        } else if (ride.riding != null && (onBlocks || !ride.riding.around(x, y, z, 1.5))) {
            ride.leave(onBlocks);
        }
    }

    public static void afterMove(Entity entity) {
        HullRide ride = ((HullRide.Holder) entity).halo3mc$hullRide();
        if (ride != null) ride.restoreSpeed();
    }

    // ------------------------------------------------------------------ once per tick

    /** After every entity has ticked: move the hulls to where they are now, and their riders along. */
    public static void endTick(Level level) {
        Hulls hulls = of(level);
        if (hulls != null) hulls.tick();
    }

    private void tick() {
        for (Iterator<Map.Entry<Entity, HullWorld.Body[]>> it = placed.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Entity, HullWorld.Body[]> entry = it.next();
            Entity entity = entry.getKey();
            HullCarrier carrier = (HullCarrier) entity;
            HullWorld.Body[] bodies = entry.getValue();
            HullSpec spec = bodies[0].spec();
            if (entity.isRemoved() || entity.level() != level || !carrier.hullSolid()
                    || HullLibrary.get(carrier.hullId()) != spec) {
                it.remove();
                drop(bodies);
                continue;
            }
            for (int i = 0; i < bodies.length; i++) {
                if (bodies[i] == null) continue;
                pose(carrier, spec, i - 1, scratch);
                bodies[i].moveTo(scratch);
            }
        }
        long now = level.getGameTime();
        for (Iterator<HullRide> it = rides.iterator(); it.hasNext(); ) {
            HullRide ride = it.next();
            Entity entity = ride.entity;
            if (entity.isRemoved() || entity.level() != level || entity.isPassenger()
                    || now - ride.lastMove > FORGET_AFTER || now < ride.lastMove) {
                it.remove();
                ride.mover.close();
                ((HullRide.Holder) entity).halo3mc$hullRide(null);
                continue;
            }
            if (ride.riding != null) carry(ride, entity);
        }
        world.commitPoses();
        for (Map.Entry<Entity, HullWorld.Body[]> entry : placed.entrySet()) lift(entry.getKey(), entry.getValue()[0]);
    }

    private void carry(HullRide ride, Entity entity) {
        HullWorld.Body body = ride.riding;
        if (!body.moved) {
            ride.carried = Vec3.ZERO;
            return;
        }
        Vector3d local = body.pose.toLocal(new Vector3d(entity.getX(), entity.getY(), entity.getZ()));
        Vector3d to = body.next.toWorld(local);
        Vec3 move = new Vec3(to.x - entity.getX(), to.y - entity.getY(), to.z - entity.getZ());
        if (move.lengthSqr() > 64) {
            // The hull was teleported; nobody could have held on.
            ride.leave(true);
            return;
        }
        ride.carried = entity.noPhysics ? move
                : Entity.collideBoundingBox(entity, move, entity.getBoundingBox(), level, List.of());
        entity.setPos(entity.getX() + ride.carried.x, entity.getY() + ride.carried.y, entity.getZ() + ride.carried.z);
        float turn = body.next.yawSince(body.pose);
        if (Math.abs(turn) < 1.0e-4f) return;
        if (entity instanceof LivingEntity living) {
            living.yBodyRot += turn;
            living.yHeadRot += turn;
        }
        if (level.isClientSide() && entity instanceof Player player && player.isLocalPlayer()) {
            viewTurn += turn;
        } else {
            entity.setYRot(entity.getYRot() + turn);
        }
    }

    /** Turn waiting to be added to the local player's view, taken once per tick by the client. */
    public float takeViewTurn() {
        float turn = viewTurn;
        viewTurn = 0;
        return turn;
    }

    // ------------------------------------------------------------------ gravity lifts

    private void lift(Entity carrier, HullWorld.Body body) {
        if (!body.lifts().isEmpty() && ((HullCarrier) carrier).liftRunning()) lift(carrier, body.pose, body.lifts());
    }

    /** Lets something that is nothing but a lift or a cannon for people push whatever is in it. Once a tick. */
    public static void push(Entity carrier) {
        HullSpec spec = HullLibrary.get(((HullCarrier) carrier).hullId());
        if (spec == null || hasHull(((HullCarrier) carrier).hullId()) || !((HullCarrier) carrier).liftRunning()) return;
        List<HullSpec.Part> lifts = spec.lifts();
        if (lifts.isEmpty()) return;
        HullPose pose = new HullPose();
        ((HullCarrier) carrier).hullPose(spec, pose);
        lift(carrier, pose, lifts);
    }

    private static void lift(Entity carrier, HullPose pose, List<HullSpec.Part> lifts) {
        Level level = carrier.level();
        for (HullSpec.Part zone : lifts) {
            if (zone.lift() == null) continue;
            AABB around = worldBox(pose, zone.volume());
            for (Entity entity : level.getEntities(carrier, around, e -> e.isAlive() && !e.isPassenger() && !e.isSpectator()
                    && (!(e instanceof HullCarrier) || e instanceof HaloVehicleEntity))) {
                Vector3d at = pose.toLocal(new Vector3d(entity.getX(),
                        entity.getY() + entity.getBbHeight() * 0.5, entity.getZ()));
                if (!zone.volume().contains(at.x, at.y, at.z)) continue;
                if (entity instanceof HaloVehicleEntity machine) {
                    // The lift somebody throws down looks after vehicles by itself.
                    if (!zone.lift().ignoresVehicles() && !level.isClientSide() && !(carrier instanceof dev.halo3mc.combat.HaloGear)) {
                        machine.shove(lifted(pose, zone.lift(), machine, at).subtract(machine.getDeltaMovement()).scale(20.0));
                    }
                    continue;
                }
                if (entity instanceof LivingEntity ? zone.lift().ignoresPeople() : zone.lift().ignoresLoose()) continue;
                entity.resetFallDistance();
                boolean mine = level.isClientSide() ? entity instanceof Player player && player.isLocalPlayer()
                        : !(entity instanceof Player);
                if (mine) entity.setDeltaMovement(lifted(pose, zone.lift(), entity, at));
            }
        }
    }

    private static Vec3 lifted(HullPose pose, HullSpec.Lift lift, Entity entity, Vector3d local) {
        return lifted(pose, lift, entity.getDeltaMovement(), entity.getGravity(), local);
    }

    /**
     * What a lift makes of a velocity in one tick.
     *
     * @param gravity what the next tick will take from it again
     * @param local   where the middle of whatever moves is, as the lift sees it
     */
    public static Vec3 lifted(HullPose pose, HullSpec.Lift lift, Vec3 now, double gravity, Vector3d local) {
        Vector3f axis = pose.turn.transform(new Vector3f(lift.direction()));
        Vec3 v = lift.floats() ? now.add(0, gravity, 0) : now;
        double along = v.x * axis.x + v.y * axis.y + v.z * axis.z;
        double sideX = v.x - along * axis.x, sideY = v.y - along * axis.y, sideZ = v.z - along * axis.z;
        double speed = lift.speed() / 20.0, gain = lift.acceleration() / 400.0;
        if (along > speed) {
            along = Math.max(speed, along - Math.abs(gain));
        } else if (gain > 0) {
            along = Math.min(speed, along + gain);
        }

        // Away from the centre line, in world directions.
        Vector3f origin = new Vector3f(lift.origin()), direction = new Vector3f(lift.direction());
        Vector3d off = new Vector3d(local.x - origin.x, local.y - origin.y, local.z - origin.z);
        off.sub(new Vector3d(direction).mul(off.dot(direction.x, direction.y, direction.z)));
        double distance = off.length();
        if (distance > 0.05 && lift.centreSpeed() > 0) {
            pose.turn.transform(off.div(distance));
            // One that pushes outwards does so at full speed; one that pulls in slows down at the middle.
            double pull = lift.centreAcceleration() < 0 ? -lift.centreSpeed() / 20.0 : Math.min(lift.centreSpeed() / 20.0, distance * 0.35);
            double most = Math.max(Math.abs(lift.centreAcceleration()) / 400.0, 0.02);
            double dx = -off.x * pull - sideX, dy = -off.y * pull - sideY, dz = -off.z * pull - sideZ;
            double change = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double share = change > most ? most / change : 1;
            sideX += dx * share;
            sideY += dy * share;
            sideZ += dz * share;
        }
        return new Vec3(sideX + along * axis.x, sideY + along * axis.y, sideZ + along * axis.z);
    }

    private static AABB worldBox(HullPose pose, ConvexVolume v) {
        double loX = 1e9, loY = 1e9, loZ = 1e9, hiX = -1e9, hiY = -1e9, hiZ = -1e9;
        Vector3d p = new Vector3d();
        for (int i = 0; i < 8; i++) {
            p.set((i & 1) == 0 ? v.minX : v.maxX, (i & 2) == 0 ? v.minY : v.maxY, (i & 4) == 0 ? v.minZ : v.maxZ);
            pose.toWorld(p);
            loX = Math.min(loX, p.x); loY = Math.min(loY, p.y); loZ = Math.min(loZ, p.z);
            hiX = Math.max(hiX, p.x); hiY = Math.max(hiY, p.y); hiZ = Math.max(hiZ, p.z);
        }
        return new AABB(loX, loY, loZ, hiX, hiY, hiZ);
    }

    // ------------------------------------------------------------------ questions vanilla asks

    /** Whether hulls hold this entity up or surround it, so it is not "flying". */
    public static boolean supports(Entity entity) {
        Hulls hulls = of(entity.level());
        if (hulls == null) return false;
        AABB box = entity.getBoundingBox();
        return hulls.world.anyNear(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, 1.5);
    }

    /** Whether a hull is anywhere in the box, for edge checks while sneaking. */
    public static boolean fills(Entity entity, double x, double y, double z, double drop) {
        Hulls hulls = of(entity.level());
        if (hulls == null) return false;
        double half = entity.getBbWidth() * 0.5 - 1.0e-3;
        double feet = y + 0.1;
        for (int i = 0; i < 5; i++) {
            double px = i == 4 ? x : x + ((i & 1) == 0 ? -half : half);
            double pz = i == 4 ? z : z + ((i & 2) == 0 ? -half : half);
            if (hulls.world.clip(px, feet, pz, 0, -drop - 0.1, 0, null, null) >= 0) return true;
        }
        return false;
    }

    @Override
    public void close() {
        for (HullRide ride : rides) ((HullRide.Holder) ride.entity).halo3mc$hullRide(null);
        rides.clear();
        placed.clear();
        world.close();
    }
}
