package dev.halo3mc.vehicle;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.physics.jolt.HaloJoltWorlds;
import dev.halo3mc.physics.vehicle.TerrainGround;
import dev.halo3mc.physics.vehicle.VehicleSim;
import dev.halo3mc.physics.vehicle.VehicleSim.Controls;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * What moves a machine: the body the server pushes about for it, and whoever steers that. A driver's game only sends
 * what he does with his hands; where the machine goes is worked out here alone, and everybody is shown the same.
 */
final class Drive {
    /** For how many ticks the last word of a driver counts when nothing more is heard of him. */
    static final int SILENCE = 12;

    private final HaloVehicleEntity machine;
    private VehicleSim sim;
    private HaloJoltWorlds.LevelPhysics world;
    /** Where the body was last; whoever moves the machine otherwise takes the body along. */
    private Vec3 at = Vec3.ZERO;
    private long steps;
    private boolean failed;

    private Entity driver;
    private int heard = Integer.MIN_VALUE;
    private float gas, turn, slide;
    private boolean brake, boost;
    /** Which way he looks, in Minecraft's degrees. */
    private float yaw, pitch;
    /** Ticks it has been lying on its roof. */
    private int over;

    Drive(HaloVehicleEntity machine) {
        this.machine = machine;
    }

    // ------------------------------------------------------------------ whoever steers

    /**
     * @param turn   -1 to 1, right is positive; 0 leaves it to where he looks
     * @param slide  the same, for what goes sideways instead
     */
    void steer(Entity by, float gas, float turn, float slide, boolean brake, boolean boost, float yaw, float pitch) {
        driver = by;
        heard = machine.tickCount;
        this.gas = axis(gas);
        this.turn = axis(turn);
        this.slide = axis(slide);
        this.brake = brake;
        this.boost = boost && !brake && VehicleSim.boosts(machine.vehicleId) || boost && VehicleSim.modeFor(machine.vehicleId) == VehicleSim.Mode.VTOL;
        this.yaw = Float.isFinite(yaw) ? Mth.wrapDegrees(yaw) : machine.getYRot();
        look(pitch);
    }

    /** Points a flyer's nose, in degrees down. */
    void look(float pitch) {
        this.pitch = Float.isFinite(pitch) ? Math.clamp(pitch, -90.0f, 90.0f) : 0.0f;
    }

    private static float axis(float value) {
        return Float.isFinite(value) ? Math.clamp(value, -1.0f, 1.0f) : 0.0f;
    }

    /** Lets go of everything; the machine rolls on as fast as it was. */
    void release() {
        driver = null;
        gas = turn = slide = 0.0f;
        brake = boost = false;
    }

    boolean held() {
        return driver != null;
    }

    boolean boosting() {
        return boost && VehicleSim.modeFor(machine.vehicleId) != VehicleSim.Mode.VTOL;
    }

    // ------------------------------------------------------------------ the body

    VehicleSim sim() {
        return sim;
    }

    /** The body, made if there is none yet; null when this is nothing that drives. */
    VehicleSim body(ServerLevel level) {
        if (sim == null && !failed && VehicleSim.supports(machine.vehicleId)) {
            world = HaloJoltWorlds.forVehicle(level);
            world.around(level, machine.getX(), machine.getY(), machine.getZ());
            world.world.optimizeBroadPhase();
            sim = new VehicleSim(world.world, machine.vehicleId, new TerrainGround(world.chunks, () -> {
                var hulls = Hulls.of(level);
                return hulls == null ? null : hulls.world();
            }, () -> Terrain.known(level), machine), machine.getX(), machine.getY(), machine.getZ(), machine.getYRot());
            at = machine.position();
            steps = world.world.totalSubsteps();
            world.registerDynamic();
        }
        return sim;
    }

    private long lost = -1000L;

    void close() {
        if (sim != null) {
            try {
                sim.close();
            } finally {
                sim = null;
                HaloJoltWorlds.release(world);
                world = null;
            }
        }
    }

    /** Heaves it back onto its wheels. */
    void upright() {
        over = 0;
        if (sim != null) {
            sim.setUpright(machine.getYRot());
        }
    }

    /** One tick; null when there is nothing new to tell. */
    VehicleSim.Snapshot tick(ServerLevel level) {
        boolean dead = machine.wrecked() || machine.stunned();
        if (driver != null && (driver != machine.crew().working(0) || machine.tickCount - heard > SILENCE || dead || machine.isFlipped())) {
            release();
        }
        VehicleSim body = body(level);
        if (body == null) {
            return null;
        }
        try {
            boolean moved = machine.position().distanceToSqr(at) > 4.0;
            if (moved) {
                body.teleport(machine.getX(), machine.getY(), machine.getZ(), machine.getYRot());
            }
            boolean rests = body.asleep() && driver == null && !moved;
            if (!rests || (machine.tickCount + machine.getId()) % 4 == 0) {
                world.around(level, machine.getX(), machine.getY(), machine.getZ());
                body.setWater(water(level, machine.blockPosition()));
            }
            // Jolt turns left for positive numbers, a driver right.
            body.control(driver == null ? Controls.NONE : new Controls(gas, -turn, slide,
                    -Mth.wrapDegrees(yaw - machine.getYRot()) * Mth.DEG_TO_RAD, -pitch * Mth.DEG_TO_RAD, brake, boost, true, Math.abs(turn) <= 0.05f));
            if (world.world.totalSubsteps() == steps) {
                world.stepImmediate(level.getGameTime());
            }
            steps = world.world.totalSubsteps();
            if (rests && body.asleep()) {
                return null;
            }
            VehicleSim.Snapshot now = body.snapshot();
            float turned = now.qx() * now.qx() + now.qy() * now.qy() + now.qz() * now.qz() + now.qw() * now.qw();
            if (!Double.isFinite(now.x() + now.y() + now.z() + now.vx() + now.vy() + now.vz()) || !(turned > 0.5f && turned < 2.0f)) {
                // Something has pressed it into something else until no number was left. It is made anew where it was, unless that has just been tried.
                if (level.getGameTime() - lost < 200L) {
                    throw new IllegalStateException("it is nowhere");
                }
                lost = level.getGameTime();
                close();
                return null;
            }
            over = now.flipped() ? over + 1 : 0;
            at = new Vec3(now.x(), now.y(), now.z());
            if (Math.hypot(now.vx(), now.vz()) > 1.6) {
                // Leaves, bushes and fences do not stop it.
                world.chunks.crush(level, now.x(), now.y(), now.z(), body.reach(), (x, y, z) -> body.covers(x, y, z, 0.35f));
            }
            return now;
        } catch (RuntimeException e) {
            Halo3Mod.LOGGER.error("The {} at {} cannot be driven any more", machine.vehicleId, machine.blockPosition(), e);
            failed = true;
            close();
            return null;
        }
    }

    /** Whether it has been on its roof for long enough that everybody falls out. */
    boolean spills() {
        return over >= 6;
    }

    /** Height of the water under it or around it, which hovering machines skim across. */
    private static double water(ServerLevel level, BlockPos from) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int up = 1; up >= -3; up--) {
            var fluid = level.getFluidState(p.setWithOffset(from, 0, up, 0));
            if (!fluid.isEmpty()) {
                return p.getY() + fluid.getHeight(level, p);
            }
        }
        return Double.NaN;
    }
}
