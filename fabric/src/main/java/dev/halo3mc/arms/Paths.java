package dev.halo3mc.arms;

import dev.halo3mc.arena.HaloBlock;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.arms.Arms.Material;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.Machines;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** What there is to hit in a world: its blocks and water, and everyone in it. */
public final class Paths implements Flight.Space {
    /** Creatures are looked up for stretches this long. */
    private static final double STRETCH = 40.0;

    private final Level level;
    private final Entity owner;
    private final Predicate<Entity> which;

    public Paths(Level level, Entity owner, Predicate<Entity> which) {
        this.level = level;
        this.owner = owner;
        this.which = which;
    }

    /** What one shot can hit when nothing else is said: anyone but whoever fired it and what they ride in. */
    public static Paths of(Level level, Entity owner) {
        Entity ridden = owner == null ? null : owner.getRootVehicle();
        // Whoever drives a Scarab shoots with it, not at it.
        Entity driven = ridden instanceof HaloVehicleEntity v && Machines.isHelm(v.vehicleId()) ? v.carrier() : null;
        return new Paths(level, owner, e -> e != owner && e != ridden && e != driven && Bodies.strikes(e) && !within(owner, e)
                && (owner == null || !owner.isPassengerOfSameVehicle(e)));
    }

    /** Whether somebody stands right in another player, as friends do who were just brought to one place: he shoots out of him, not at him. */
    static boolean within(Entity owner, Entity e) {
        return e instanceof net.minecraft.world.entity.player.Player && owner != null && e.getBoundingBox().contains(owner.getEyePosition());
    }

    @Override
    public boolean wet(Vec3 at) {
        BlockPos pos = BlockPos.containing(at);
        FluidState f = level.isLoaded(pos) ? level.getFluidState(pos) : null;
        return f != null && !f.isEmpty() && at.y < pos.getY() + f.getHeight(level, pos);
    }

    @Override
    public Flight.Contact meet(Flight flight, Vec3 from, Vec3 to) {
        Flight.Contact block = blocks(flight, from, to);
        Vec3 end = block == null ? to : block.at();
        double all = from.distanceTo(to);
        double length = from.distanceTo(end);
        int stretches = Math.max(1, (int) Math.ceil(length / STRETCH));
        for (int i = 0; i < stretches; i++) {
            Vec3 a = from.lerp(end, i / (double) stretches);
            Vec3 b = from.lerp(end, (i + 1) / (double) stretches);
            float width = flight == null ? 0.0f : flight.round.width;
            List<Entity> near = level.getEntities(owner, new AABB(a, b).inflate(2.0 + width),
                    e -> which.test(e) && (flight == null || !flight.passes(e)));
            Flight.Contact c = Bodies.first(level, near, a, b, width,
                    e -> which.test(e) && (flight == null || !flight.passes(e)));
            if (c != null) {
                return all < 1e-9 ? c : new Flight.Contact(c.at().distanceTo(from) / all, c.at(), c.normal(), c.material(), c.entity(),
                        c.skin(), c.region(), null, false);
            }
        }
        return block;
    }

    private Flight.Contact blocks(Flight flight, Vec3 from, Vec3 to) {
        boolean swimming = wet(from);
        double all = from.distanceTo(to);
        if (all < 1e-9) {
            return null;
        }
        Terrain ground = Terrain.known(level);
        Terrain.Meeting face = ground == null ? null : ground.meet(from, to, false);
        if (face != null && flight != null && flight.passes(face.block(), false)) {
            face = null;
        }
        Vec3 end = face == null ? to : face.at();
        Flight.Contact block = blocks(flight, from, end, all, swimming);
        return block != null || face == null ? block : new Flight.Contact(face.share(), face.at(), face.normal(),
                Arms.get().material(face.material()), null, "", "", face.block(), false);
    }

    private Flight.Contact blocks(Flight flight, Vec3 from, Vec3 to, double all, boolean swimming) {
        return blocks(flight, from, to, all, swimming, 0);
    }

    private Flight.Contact blocks(Flight flight, Vec3 from, Vec3 to, double all, boolean swimming, int leafBudget) {
        long[] chunk = {Long.MIN_VALUE};
        int[] leaves = {leafBudget};
        return BlockGetter.traverseBlocks(from, to, this, (paths, pos) -> {
            long here = SectionPos.asLong(pos.getX() >> 4, 0, pos.getZ() >> 4);
            if (here != chunk[0]) {
                if (!level.isLoaded(pos) && !level.isOutsideBuildHeight(pos)) {
                    return new Flight.Contact(2.0, to, Vec3.ZERO, null, null, "", "", null, false);
                }
                chunk[0] = here;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                return null;
            }
            if (leaves[0] > 0 && state.is(net.minecraft.tags.BlockTags.LEAVES)) {
                leaves[0]--;
                return null;
            }
            Flight.Contact found = null;
            if (state.getBlock() instanceof HaloBlock halo && (flight == null || !flight.passes(pos, false))) {
                Terrain.Meeting m = Terrain.meet(halo, HaloBlock.form(state), pos, from, to);
                if (m != null) {
                    found = new Flight.Contact(m.at().distanceTo(from) / all, m.at(), m.normal(), Arms.get().material(m.material()), null, "", "",
                            pos.immutable(), false);
                }
            } else if (flight == null || !flight.passes(pos, false)) {
                VoxelShape shape = state.getCollisionShape(level, pos);
                BlockHitResult hit = shape.isEmpty() ? null : shape.clip(from, to, pos);
                if (hit != null) {
                    Vec3 normal = hit.isInside() ? from.subtract(to).normalize() : hit.getDirection().getUnitVec3();
                    found = new Flight.Contact(hit.getLocation().distanceTo(from) / all, hit.getLocation(), normal,
                            Surfaces.of(state), null, "", "", pos.immutable(), false);
                }
            }
            FluidState fluid = state.getFluidState();
            if (!swimming && !fluid.isEmpty() && (flight == null || !flight.passes(pos, true))) {
                BlockHitResult hit = fluid.getShape(level, pos).clip(from, to, pos);
                if (hit != null && !hit.isInside()) {
                    double share = hit.getLocation().distanceTo(from) / all;
                    if (found == null || share < found.share()) {
                        Material material = Surfaces.of(fluid);
                        found = new Flight.Contact(share, hit.getLocation(), hit.getDirection().getUnitVec3(), material, null, "", "",
                                pos.immutable(), true);
                    }
                }
            }
            return found;
        }, paths -> null) instanceof Flight.Contact c && c.share() <= 1.0 ? c : null;
    }

    /** How much of the way from one point to another is free, 0 to 1. */
    public static double free(Level level, Vec3 from, Vec3 to) {
        Flight.Contact c = new Paths(level, null, e -> false).blocks(null, from, to);
        return c == null ? 1.0 : Math.max(0.0, c.share());
    }

    /** Whether nothing solid lies between two points. */
    public static boolean clear(Level level, Vec3 from, Vec3 to) {
        return new Paths(level, null, e -> false).blocks(null, from, to) == null && !dev.halo3mc.physics.hull.Hulls.between(level, from, to);
    }

    /** Line of sight for AI perception: thin foliage (up to two leaf blocks) does not completely blind guards. */
    public static boolean clearSight(Level level, Vec3 from, Vec3 to) {
        double all = from.distanceTo(to);
        if (all < 1e-9) {
            return true;
        }
        Terrain ground = Terrain.known(level);
        if (ground != null && ground.meet(from, to, false) != null) {
            return false;
        }
        Paths p = new Paths(level, null, e -> false);
        return p.blocks(null, from, to, all, p.wet(from), 2) == null && !dev.halo3mc.physics.hull.Hulls.between(level, from, to);
    }
}
