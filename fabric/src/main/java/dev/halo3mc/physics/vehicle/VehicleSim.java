package dev.halo3mc.physics.vehicle;

import com.github.stephengold.joltjni.AaBox;
import com.github.stephengold.joltjni.BatchBodyInterface;
import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.BoxShapeSettings;
import com.github.stephengold.joltjni.MassProperties;
import com.github.stephengold.joltjni.Mat44;
import com.github.stephengold.joltjni.OffsetCenterOfMassShapeSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.Vec3;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import com.github.stephengold.joltjni.enumerate.EOverrideMassProperties;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.hull.HullShapes;
import dev.halo3mc.physics.hull.HullSpec;
import dev.halo3mc.physics.jolt.HaloJoltWorld;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One vehicle, driven the way Halo drives it: tyres and anti-gravity pads each hold up their share
 * and grip or slip on their own, the engine pushes through whatever is touching, and everything
 * else (fishtails, bank, jumps, roll-overs) follows from that. Runs inside {@link HaloJoltWorld} at
 * 60 steps a second; a vehicle nobody drives comes to rest and then costs nothing.
 */
public final class VehicleSim implements AutoCloseable {
    public enum Mode { WHEELED, CHOPPER, TANK, HOVER, FLIGHT, VTOL }

    /** Everything the game shows of the vehicle, once per tick. Positions are where it stands. */
    public record Snapshot(double x, double y, double z, float yawDeg, float pitchDeg, float rollDeg,
                           float qx, float qy, float qz, float qw, double vx, double vy, double vz,
                           float steerDeg, float wheelSpinRadPerTick, float[] wheelCompNorm,
                           int groundedCount, boolean flipped, float hoverCompression) {
    }

    /**
     * What the driver is doing. Left is positive for {@code steer}, right for {@code strafe}.
     *
     * @param follows it turns to where he looks, {@code aimYaw}, and {@code steer} does not count
     */
    public record Controls(float throttle, float steer, float strafe, float aimYaw, float aimPitch,
                           boolean brake, boolean boost, boolean driven, boolean follows) {
        public static final Controls NONE = new Controls(0, 0, 0, 0, 0, false, false, false, false);

        public Controls(float throttle, float steer, float strafe, float aimYaw, float aimPitch, boolean brake, boolean boost, boolean driven) {
            this(throttle, steer, strafe, aimYaw, aimPitch, brake, boost, driven, false);
        }
    }

    private static final float DT = HaloJoltWorld.FIXED_DT;
    private static final float G = -HaloJoltWorld.HALO3_GRAVITY_BPS2;
    /** Anything up to this high goes under the body; the tyres deal with it. */
    private static final float CLEARANCE = 1.08f;
    private static final float DROOP = 0.35f, BUMP = 0.42f;

    private final HaloJoltWorld world;
    private final BatchBodyInterface bodies;
    private final String id;
    private final VehicleSpec spec;
    private final Mode mode;
    private final Handling handling;
    private final VehicleGround ground;
    private final int bodyId;
    private final float lift;
    private final Runnable step = this::step;

    private final RVec3 rawAt = new RVec3();
    private final Quat rawTurn = new Quat();
    private final Vec3 rawSpeed = new Vec3(), rawSpin = new Vec3();
    private double x, y, z;
    private final Quaternionf turn = new Quaternionf();
    private final Vector3f v = new Vector3f(), w = new Vector3f();
    private final Vector3f ahead = new Vector3f(), right = new Vector3f(), up = new Vector3f();
    private final Vector3f force = new Vector3f(), torque = new Vector3f();
    private final VehicleGround.Hit hit = new VehicleGround.Hit();
    private final Vector3f arm = new Vector3f(), normal = new Vector3f(), along = new Vector3f(),
            across = new Vector3f(), rel = new Vector3f(), push = new Vector3f();

    private Controls controls = Controls.NONE;
    private double waterY = Double.NaN;
    private float steerAngle;
    private final boolean steady;
    private final float[] compression = new float[4];
    private int touching;
    private float touchingShare;
    private int stillFor;
    private boolean asleep;
    private boolean closed;

    /** The box around the body, about its centre of mass. */
    private final float[] low = new float[3], high = new float[3];

    /** Speeds in blocks per second, turn rates in radians per second. */
    private record Handling(float top, float reverse, float slide, float gain, float brake, float slideGain,
                            float slideBrake, float boostTop, float boostGain, float turnRate) {
    }

    public VehicleSim(HaloJoltWorld world, String id, VehicleGround ground, double atX, double atY, double atZ, float yaw) {
        this.world = world;
        this.bodies = world.bodies();
        this.id = id;
        this.spec = VehicleSpec.get(id);
        this.mode = modeFor(id);
        this.ground = ground;
        this.steady = mode == Mode.HOVER || mode == Mode.TANK;
        this.handling = handling(id, spec);
        HullSpec hull = HullLibrary.get(id);
        this.lift = hull == null ? 0 : hull.lift();
        this.leverage = leverage();

        ShapeRefC shape = shape(hull);
        BodyCreationSettings settings = new BodyCreationSettings(shape, new RVec3(), Quat.sIdentity(),
                EMotionType.Dynamic, HaloJoltWorld.LAYER_VEHICLE);
        MassProperties mass = new MassProperties();
        mass.setMass(spec.mass);
        mass.setInertia(Mat44.sScale(new Vec3(spec.inertia[0], spec.inertia[1], spec.inertia[2])));
        settings.setMassPropertiesOverride(mass);
        settings.setOverrideMassProperties(EOverrideMassProperties.MassAndInertiaProvided);
        settings.setLinearDamping(0f);
        settings.setAngularDamping(Math.max(0.05f, spec.angularDamping));
        settings.setFriction(0.08f); // panels slide; only tyres hold
        settings.setRestitution(0.05f);
        settings.setAllowSleeping(false);
        this.bodyId = bodies.createAndAddBody(settings, EActivation.Activate);
        AaBox around = shape.getLocalBounds();
        for (int i = 0; i < 3; i++) {
            low[i] = around.getMin().get(i);
            high[i] = around.getMax().get(i);
        }
        teleport(atX, atY, atZ, yaw);
        world.addPreSubstepCallback(step);
    }

    public static boolean supports(String id) {
        return switch (id) {
            case "warthog", "gauss_hog", "mongoose", "chopper", "scorpion", "elephant", "wraith", "ghost",
                 "prowler", "banshee", "hornet" -> true;
            default -> false;
        };
    }

    /** Whether it has a burst of speed in it. */
    public static boolean boosts(String id) {
        return id.equals("ghost") || id.equals("banshee") || id.equals("wraith") || id.equals("chopper");
    }

    /** Whether it goes sideways for a driver who asks for that, rather than turning. */
    public static boolean slides(String id) {
        return id.equals("ghost") || id.equals("banshee") || id.equals("wraith") || id.equals("hornet");
    }

    public static Mode modeFor(String id) {
        return switch (id) {
            case "scorpion", "elephant" -> Mode.TANK;
            case "wraith", "ghost", "prowler" -> Mode.HOVER;
            case "banshee" -> Mode.FLIGHT;
            case "hornet" -> Mode.VTOL;
            case "chopper" -> Mode.CHOPPER;
            default -> Mode.WHEELED;
        };
    }

    /**
     * Speeds the tags state outright are used as they are. Wheeled engines state torque curves
     * instead, whose result in the finished game is the top speed listed here.
     */
    private static Handling handling(String id, VehicleSpec s) {
        float top = s.control("maximum_forward_speed", 0), back = Math.abs(s.control("maximum_reverse_speed", 0));
        float gain = s.control("speed_acceleration", 0), brake = s.control("speed_deceleration", 0);
        float slide = s.control("maximum_left_slide", 0);
        float slideGain = s.control("slide_acceleration", 0), slideBrake = s.control("slide_deceleration", 0);
        return switch (id) {
            case "warthog", "gauss_hog" -> new Handling(24.4f, 10, 0, 17, 24, 0, 0, 24.4f, 17, 0);
            case "mongoose" -> new Handling(25.9f, 10, 0, 19, 24, 0, 0, 25.9f, 19, 0);
            case "chopper" -> new Handling(18.3f, 8, 0, 14, 18, 0, 0, 27.4f, 26, 1.75f);
            case "scorpion" -> new Handling(9.1f, 6, 0, 7, 12, 0, 0, 9.1f, 7, 1.0f);
            case "elephant" -> new Handling(6.1f, 4, 0, 7, 9, 0, 0, 6.1f, 7, 0.26f);
            case "ghost" -> new Handling(or(top, 15.2f), or(back, 7.6f), or(slide, 7.6f), or(gain, 18.3f),
                    or(brake, 24.4f), or(slideGain, 9.1f), or(slideBrake, 30.5f), 26, 42, 2.6f);
            case "wraith" -> new Handling(or(top, 12.2f), or(back, 4.6f), or(slide, 5.3f), or(gain, 6.9f),
                    or(brake, 5.3f), or(slideGain, 6.9f), or(slideBrake, 5.3f), 19.8f, 18, 1.15f);
            // The Prowler has no top speed of its own; its drag settles it here.
            case "prowler" -> new Handling(17.4f, 7.6f, 0, or(gain, 30), or(brake, 15), 0, 8, 17.4f, 30, 1.7f);
            case "banshee" -> new Handling(or(top, 15.2f), or(back, 10.7f), or(slide, 9.1f), or(gain, 45.7f), or(brake, 24),
                    or(slideGain, 51), or(slideBrake, 45), 27.4f, 48, 2.2f);
            case "hornet" -> new Handling(24.4f, 15, 15, or(s.control("maximum_forward_acceleration", 0), 27),
                    12, or(s.control("maximum_left_acceleration", 0), 18), 12, 24.4f, 27, 1.9f);
            default -> new Handling(15, 7, 0, 10, 15, 0, 0, 15, 10, 1.5f);
        };
    }

    private static float or(float authored, float fallback) {
        return authored > 0 ? authored : fallback;
    }

    // ------------------------------------------------------------------ body

    private ShapeRefC shape(HullSpec hull) {
        float floor = switch (mode) {
            case WHEELED, CHOPPER, TANK -> CLEARANCE - lift;
            case HOVER -> restingPadY() + CLEARANCE;
            default -> -100;
        };
        ShapeRefC shape = hull == null ? null : HullShapes.above(
                hull.parts(HullSpec.Zone.SOLID, HullSpec.Part::intact), floor, spec.centre);
        if (shape == null) {
            float half = id.equals("elephant") ? 4.5f : id.equals("scorpion") || id.equals("wraith") ? 2.2f : 0.9f;
            shape = new BoxShapeSettings(half, 0.4f, half * 1.7f, 0.05f).create().get();
        }
        Vec3 middle = shape.getCenterOfMass();
        // Weight sits where Bungie put it, not at the middle of the panels.
        return new OffsetCenterOfMassShapeSettings(
                new Vec3(-middle.getX(), -middle.getY(), -middle.getZ()), shape).create().get();
    }

    /** Height in model space of the ground below a hovering vehicle at rest. */
    private float restingPadY() {
        float strength = 0, stiffness = 0, height = 0;
        for (VehicleSpec.Pad pad : spec.pads) {
            strength += pad.strength;
            stiffness += pad.strength / pad.height;
            height += pad.strength / pad.height * (pad.at[1] + pad.offset);
        }
        // Sum of strength * (1 - gap / height) carries the weight exactly once.
        return stiffness <= 0 ? -lift : height / stiffness - Math.max(0, strength - 1) / stiffness;
    }

    /** Kilograms. */
    public float mass() {
        return spec.mass;
    }

    public Mode mode() {
        return mode;
    }

    public boolean asleep() {
        return asleep;
    }

    public void control(Controls next) {
        controls = next;
        toTurn = next.aimYaw;
        if (next.driven && !closed) wake();
    }

    public void setWater(double surfaceY) {
        waterY = surfaceY;
    }

    /**
     * How far the wheel is turned for somebody who looks {@code offset} radians to the left. Bungie's vehicles turn as
     * hard as they can until they face within a degree or three of where their driver looks; the last bit eases in.
     */
    public float steerTowards(float offset) {
        float cusp = spec.control("steering_control/overdampen_cusp_angle", 2.5f);
        float bend = spec.control("steering_control/overdampen_exponent", 1.4f);
        float share = Math.min(1, (float) Math.toDegrees(Math.abs(offset)) / cusp);
        return Math.copySign((float) Math.pow(share, bend), offset);
    }

    /** How far the wheel is turned now. */
    private float steer() {
        if (!controls.driven) return 0;
        if (!controls.follows) return controls.steer;
        // A driver lets go in time: he turns towards where it will point in a moment, not where it points now.
        float spin = w.dot(up);
        return steerTowards(toTurn - spin * lead);
    }

    /** What is left to turn to where the driver looks, and how soon this vehicle answers. */
    private float toTurn;
    private float lead = 0.1f;

    private void wake() {
        if (!asleep) return;
        asleep = false;
        stillFor = 0;
        bodies.activateBody(bodyId);
    }

    /** Pushes the whole vehicle, in blocks per second. */
    public void kick(double vx, double vy, double vz) {
        if (closed) return;
        wake();
        foreseen = false;
        bodies.addImpulse(bodyId, (float) (vx * spec.mass), (float) (vy * spec.mass), (float) (vz * spec.mass));
    }

    /** Pushes at a point beside the centre, so it also turns and tips. */
    public void kickAt(double vx, double vy, double vz, double offX, double offY, double offZ) {
        if (closed) return;
        wake();
        foreseen = false;
        bodies.getPosition(bodyId, rawAt);
        bodies.addImpulse(bodyId, (float) (vx * spec.mass), (float) (vy * spec.mass), (float) (vz * spec.mass),
                rawAt.xx() + offX, rawAt.yy() + offY, rawAt.zz() + offZ);
    }

    /** Sets it tumbling about its own long axis at this many radians per second. */
    public void roll(double rate) {
        if (closed) return;
        wake();
        read();
        double more = rate - w.dot(ahead);
        bodies.setAngularVelocity(bodyId, (float) (w.x + ahead.x * more), (float) (w.y + ahead.y * more),
                (float) (w.z + ahead.z * more));
    }

    public void teleport(double atX, double atY, double atZ, float yaw) {
        if (closed) return;
        Quat facing = HaloJoltWorld.yaw(yaw);
        turn.set(facing.getX(), facing.getY(), facing.getZ(), facing.getW());
        place(atX, atY, atZ, facing);
        bodies.setLinearVelocity(bodyId, 0f, 0f, 0f);
        bodies.setAngularVelocity(bodyId, 0f, 0f, 0f);
        asleep = false;
        stillFor = 0;
    }

    private void place(double atX, double atY, double atZ, Quat facing) {
        turn.transform(arm.set(spec.centre[0], spec.centre[1], spec.centre[2]));
        bodies.setPositionAndRotation(bodyId, new RVec3(atX + arm.x, atY + lift + arm.y, atZ + arm.z), facing,
                EActivation.Activate);
    }

    /** Heaves it back onto its wheels. */
    public void setUpright(float yaw) {
        Snapshot now = snapshot();
        teleport(now.x, now.y + 1.1, now.z, yaw);
        bodies.setLinearVelocity(bodyId, 0f, 1.5f, 0f);
    }

    private void read() {
        bodies.getPositionAndRotation(bodyId, rawAt, rawTurn);
        bodies.getLinearVelocity(bodyId, rawSpeed);
        bodies.getAngularVelocity(bodyId, rawSpin);
        x = rawAt.xx();
        y = rawAt.yy();
        z = rawAt.zz();
        turn.set(rawTurn.getX(), rawTurn.getY(), rawTurn.getZ(), rawTurn.getW());
        v.set(rawSpeed.getX(), rawSpeed.getY(), rawSpeed.getZ());
        w.set(rawSpin.getX(), rawSpin.getY(), rawSpin.getZ());
        turn.transform(ahead.set(0, 0, -1));
        turn.transform(right.set(1, 0, 0));
        turn.transform(up.set(0, 1, 0));
    }

    // ------------------------------------------------------------------ what it runs into

    /** A change of speed none of its own forces made, blocks a second. */
    public record Strike(float x, float y, float z) {
        public float size() {
            return (float) Math.sqrt(x * x + y * y + z * z);
        }
    }

    private final Vector3f expected = new Vector3f(), jolt = new Vector3f(), hardest = new Vector3f(), lately = new Vector3f();
    private boolean foreseen;

    /** Whatever moved it otherwise than its own forces and its weight would have since the last step was something in its way. */
    private void struck() {
        if (foreseen) {
            v.sub(expected, jolt);
            // One crash takes a few steps to stop it; they count together.
            lately.mul(0.75f).add(jolt);
            if (lately.lengthSquared() > hardest.lengthSquared()) hardest.set(lately);
        }
        foreseen = false;
    }

    /** The hardest knock since the last time somebody asked, or null when nothing worth a word happened. */
    public Strike takeStrike() {
        Strike out = hardest.lengthSquared() < 0.16f ? null : new Strike(hardest.x, hardest.y, hardest.z);
        hardest.zero();
        return out;
    }

    // ------------------------------------------------------------------ one sixtieth of a second

    private void step() {
        if (closed) return;
        if (asleep) {
            if (!bodies.isActive(bodyId)) return;
            asleep = false; // Something hit it, or the ground changed.
            stillFor = 0;
        }
        read();
        struck();
        toTurn -= w.dot(up) * DT;
        force.zero();
        torque.zero();
        touching = 0;
        touchingShare = 0;
        switch (mode) {
            case WHEELED -> wheels();
            case CHOPPER -> chopper();
            case TANK -> tank();
            case HOVER -> hover();
            case FLIGHT -> flight();
            case VTOL -> vtol();
        }
        bodies.addForce(bodyId, force.x, force.y, force.z);
        expected.set(force).mul(DT / spec.mass).add(v).add(0, -G * DT, 0);
        foreseen = true;
        bodies.addTorque(bodyId, torque.x, torque.y, torque.z);
        rest();
    }

    private void rest() {
        boolean still = !controls.driven && v.lengthSquared() < 0.006f && w.lengthSquared() < 0.006f;
        stillFor = still ? stillFor + 1 : 0;
        if (stillFor < 20) return;
        bodies.setLinearVelocity(bodyId, 0f, 0f, 0f);
        bodies.setAngularVelocity(bodyId, 0f, 0f, 0f);
        bodies.deactivateBody(bodyId);
        asleep = true;
    }

    /** Block steps are eased into gentler banks the faster it goes, or every kerb would be a jump. */
    private double ease() {
        return Math.clamp(6.5 / Math.max(1, Math.hypot(v.x, v.z)), 0.36, 0.8);
    }

    /** Speed the engine should be adding along the nose, in blocks per second squared. */
    private float engine(float speed) {
        float asked = flatEngine(speed);
        // Hills are no obstacle to a vehicle under power; coasting, they are.
        return controls.driven && Math.abs(controls.throttle) > 0.02f && asked * ahead.y > 0
                ? asked + G * ahead.y : asked;
    }

    private float flatEngine(float speed) {
        Controls c = controls;
        if (!c.driven) return Math.clamp(-speed / DT * 0.2f, -7f, 7f);
        if (c.brake && mode != Mode.WHEELED) return Math.clamp(-speed / DT * 0.3f, -handling.brake, handling.brake);
        if (c.boost && handling.boostTop > handling.top) {
            return pull(speed, handling.boostTop, handling.boostGain);
        }
        if (c.throttle > 0.02f) {
            return speed < -0.5f ? thrown ? handling.brake * 1.5f : handling.brake : pull(speed, handling.top * c.throttle, handling.gain);
        }
        if (c.throttle < -0.02f) {
            return speed > 0.5f ? -handling.brake : -pull(-speed, handling.reverse * -c.throttle, handling.gain * 0.8f);
        }
        return Math.clamp(-speed / DT * 0.2f, -7.5f, 7.5f);
    }

    /**
     * Engines are strong off the line and fade to nothing at top speed; anti-gravity drives and
     * tank treads push evenly all the way. Either gently slows a vehicle already past its top.
     */
    private float pull(float speed, float top, float gain) {
        if (speed >= top) return Math.max(-8f, (top - speed) * 1.5f);
        if (steady) return Math.min(gain, (top - speed) / DT);
        float share = Math.max(0, speed) / Math.max(0.1f, top);
        return Math.min(gain * (1 - share * share * share) + 0.4f, (top - speed) / DT);
    }

    /**
     * Holds up and grips one wheel. {@code engine} is this wheel's share of the engine's push in
     * newtons, {@code angle} how far it is turned to the left.
     */
    private void wheel(VehicleSpec.Wheel wheel, float share, float drive, float angle, double ease, int slot, float letGo) {
        arm.set(wheel.at[0] - spec.centre[0], wheel.at[1] - spec.centre[1], wheel.at[2] - spec.centre[2]);
        turn.transform(arm);
        double cx = x + arm.x, cy = y + arm.y, cz = z + arm.z;
        float rest = wheel.at[1] + lift;
        if (up.y > 0.25f) {
            ground.under(cx, cz, cy - rest + STEP_REACH, cy - rest - DROOP, ease, hit);
        } else {
            hit.clear();
        }
        float squash = hit.found ? (float) (rest - (cy - hit.y)) : -DROOP;
        if (slot >= 0) compression[slot] = Math.clamp((squash + DROOP) / (DROOP + BUMP), 0, 1);
        if (!hit.found) return;

        touching++;
        touchingShare += share;
        float carried = spec.mass * share;
        normal.set(hit.nx, hit.ny, hit.nz);
        // Velocity of this corner relative to whatever it stands on.
        w.cross(arm, rel).add(v).sub((float) hit.vx, (float) hit.vy, (float) hit.vz);
        float closing = -rel.dot(normal);
        float spring = 11.9f;
        float load = carried * (G + spring * spring * squash + 2 * 0.72f * spring * closing);
        // At the end of its way a spring meets rubber: hard enough that no landing puts the body on the ground.
        if (squash > BUMP * 0.6f) load += carried * (spring * spring * 7 * (squash - BUMP * 0.6f) + Math.max(0, closing) * 16);
        load = Math.clamp(load, 0, carried * G * 24);
        push.set(normal).mul(load);

        ahead.sub(push(normal, ahead.dot(normal), along), along).normalize();
        normal.cross(along, across).normalize(); // to the left
        if (angle != 0) {
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            float ax = along.x * cos + across.x * sin, ay = along.y * cos + across.y * sin, az = along.z * cos + across.z * sin;
            across.set(across.x * cos - along.x * sin, across.y * cos - along.y * sin, across.z * cos - along.z * sin);
            along.set(ax, ay, az);
        }
        // Treads skid round on the spot; what they hold against is the whole tank sliding off sideways.
        float rolling = rel.dot(along);
        float slipping = mode == Mode.TANK ? (v.x - (float) hit.vx) * across.x + (v.y - (float) hit.vy) * across.y + (v.z - (float) hit.vz) * across.z
                : rel.dot(across);
        float most = load * (mode == Mode.TANK ? 1.5f : spec.ground.friction * 0.62f); // treads bite
        // Tyres that let go early never hold quite as well as the others: it is the tail that goes first.
        float best = Math.clamp(0.62f + letGo * 0.02f, 0.5f, 1);
        float holds = Math.abs(slipping) <= letGo ? best : Math.max(letGo < 1 ? 0.22f : best * 0.55f, best * (1 - 0.45f * (Math.abs(slipping) - letGo) / letGo));
        float side = Math.clamp(-slipping * carried / DT * 0.22f, -most * holds, most * holds);
        float left = (float) Math.sqrt(Math.max(0, most * most - side * side));
        float forward = Math.clamp(drive, -left, left);
        if (!controls.driven && Math.abs(rolling) < 0.6f) forward = Math.clamp(-rolling * carried / DT * 0.22f, -left, left);

        // Tyres pull at the ground but the body leans less than a real car would: Halo's stay flat.
        float drop = arm.y - rest;
        push.add(along.x * forward + across.x * side, along.y * forward + across.y * side, along.z * forward + across.z * side);
        force.add(push);
        arm.y = drop * leverage;
        torque.add(arm.cross(push, rel));
    }

    private static final double STEP_REACH = 1.6;
    /** Share of its height at which tyres tip it: as much as leaves a narrow one on its wheels at full grip. */
    private final float leverage;

    private float leverage() {
        float track = 0.0f, high = 0.2f;
        for (VehicleSpec.Wheel wheel : spec.wheels) {
            track = Math.max(track, Math.abs(wheel.at[0] - spec.centre[0]));
            high = Math.max(high, spec.centre[1] + lift);
        }
        return track == 0 ? 0.4f : Math.clamp(0.7f * G * track / (spec.ground.friction * 0.62f * G * high), 0.08f, 0.4f);
    }

    private static Vector3f push(Vector3f direction, float amount, Vector3f out) {
        return out.set(direction).mul(amount);
    }

    private float totalShare() {
        float total = 0;
        for (VehicleSpec.Wheel wheel : spec.wheels) total += wheel.share;
        return Math.max(1.0e-3f, total);
    }

    /**
     * Where the front wheels point. Tyres pull hardest when they are a few degrees off the way they go, so that is where they
     * are held, however much the tail is out: that is what makes it slide round a corner instead of ploughing on.
     */
    private float wheelAngle(float steer, float speed) {
        float most = (float) Math.toRadians(spec.control("turning_control/maximum_left_turn", 55));
        // Going backwards the nose swings the other way.
        if (controls.follows && speed < -0.5f) steer = -steer;
        if (Math.abs(speed) < 4 || steer == 0) return steer * most;
        up.cross(ahead, across); // to the left
        float front = 0;
        for (VehicleSpec.Wheel wheel : spec.wheels) front = Math.max(front, spec.centre[2] - wheel.at[2]);
        float drifts = v.dot(across) + w.dot(up) * front;
        float goes = (float) Math.atan2(drifts, Math.abs(speed)) * Math.signum(speed);
        float bite = (float) Math.toRadians(BITE) + most * Math.max(0, 1 - Math.abs(speed) / 12);
        return Math.clamp(goes * Math.min(1, Math.abs(steer) * 2) + steer * bite, -most, most);
    }

    private static final float BITE = 11;

    private void wheels() {
        float speed = v.dot(ahead);
        boolean brake = controls.brake && controls.driven;
        float target = wheelAngle(steer(), speed);
        float rate = (float) Math.toRadians(spec.control("turning_control/turn_rate", 540)) * DT;
        steerAngle += Math.clamp(target - steerAngle, -rate, rate);
        float total = totalShare();
        float drive = engine(speed) * spec.mass;
        double ease = ease();
        for (int i = 0; i < spec.wheels.length; i++) {
            VehicleSpec.Wheel wheel = spec.wheels[i];
            float share = wheel.share / total, slip = wheel.slip, own = wheel.powered ? drive * share : 0;
            if (brake) {
                if (wheel.ebrake || spec.wheels[i].at[2] > 0) {
                    // Locked rear wheels: they drag, and the tail comes round.
                    own = Math.clamp(-speed / DT * 0.2f, -11f, 11f) * spec.mass * share;
                    slip = 0.5f;
                }
            }
            wheel(wheel, share, own, wheel.steers ? steerAngle : 0, ease, i < 4 ? i : -1, slip);
        }
        // Roll and pitch settle quickly; yaw is left to the tyres, as long as it does not end in a spin.
        settle(1.6f, 1.2f);
        if (touching > 0) catchSpin(brake);
        flies();
    }

    /** In the air it keeps the way it left the ground; all its driver's weight does is to bring it down on its wheels. */
    private void flies() {
        if (touching > 1 || !controls.driven || up.y < 0.1f) return;
        float fast = v.length();
        float nose = fast < 4 ? 0 : Math.clamp(v.y / fast * 0.6f, -0.14f, 0.3f);
        lean(nose, 0, 2.2f, 1.1f);
    }

    /** Halo's drivers slide as far as they like, but only the hand brake brings the tail all the way round. */
    private void catchSpin(boolean brake) {
        float spin = w.dot(up), most = thrown ? 4.2f : 2.4f;
        flat(right, across);
        flat(ahead, along);
        float side = v.dot(across), on = v.dot(along);
        float fast = (float) Math.hypot(side, on);
        float out = fast < 5 || on < 0 ? 0 : (float) Math.toDegrees(Math.asin(Math.clamp(side / fast, -1, 1)));
        // How quickly the way it goes turns, whatever its nose does.
        float bends = wasFast < 5 || fast < 5 ? 0 : (float) Math.asin(Math.clamp((wasZ * v.x - wasX * v.z) / (wasFast * fast), -1, 1)) / DT;
        bend += (Math.clamp(bends, -3, 3) - bend) * 0.15f;
        wasX = v.x;
        wasZ = v.z;
        wasFast = fast;
        // What the hand brake has thrown round goes all the way round.
        thrown = brake || thrown && fast > 5 && (on < 0 || Math.abs(out) > SLIDE);
        if (!thrown && fast >= 5 && on >= 0) {
            // The farther out the tail is, the less faster than its way the nose may turn: so it settles into a slide.
            float way = Math.signum(spin);
            most = Math.clamp(bend * way + (float) Math.toRadians(SLIDE - out * way) * SETTLES, 0, most);
        }
        float by = Math.abs(spin) > most ? (Math.copySign(most, spin) - spin) * 12 : 0;
        by *= spec.inertia[1];
        torque.add(up.x * by, up.y * by, up.z * by);
    }

    /** The way it went a step ago, and how quickly that turns to the left. */
    private float wasX, wasZ, wasFast, bend;
    /** How soon a slide is as far out as it gets, per second. */
    private static final float SETTLES = 4;

    private boolean thrown;

    /** How far out the tail comes, in degrees, without the hand brake. */
    private static final float SLIDE = 28;

    private void settle(float roll, float pitch) {
        if (touching == 0) return;
        float share = Math.min(1, touchingShare);
        float rolling = w.dot(ahead) * spec.inertia[2] * roll * share, pitching = w.dot(right) * spec.inertia[0] * pitch * share;
        torque.sub(ahead.x * rolling + right.x * pitching, ahead.y * rolling + right.y * pitching,
                ahead.z * rolling + right.z * pitching);
    }

    /** Turns the whole body towards a yaw rate, as hard as {@code grip} (0 to 1) lets it. */
    private void yaw(float rate, float snap, float grip) {
        float spin = w.dot(up);
        float turnBy = Math.clamp((rate - spin) * snap, -14, 14) * spec.inertia[1] * grip;
        torque.add(up.x * turnBy, up.y * turnBy, up.z * turnBy);
    }

    /** Leans towards a pitch and roll given as the height of the nose and of the right side. */
    private void lean(float nose, float rightSide, float stiffness, float damping) {
        float byPitch = (nose - ahead.y) * stiffness * spec.inertia[0] - w.dot(right) * damping * spec.inertia[0];
        // Turning about the nose, right-handed, drops the right side.
        float byRoll = (right.y - rightSide) * stiffness * spec.inertia[2] - w.dot(ahead) * damping * spec.inertia[2];
        torque.add(right.x * byPitch + ahead.x * byRoll, right.y * byPitch + ahead.y * byRoll,
                right.z * byPitch + ahead.z * byRoll);
    }

    private void tank() {
        float speed = v.dot(ahead);
        float total = totalShare();
        float drive = engine(speed) * spec.mass;
        double ease = ease();
        for (int i = 0; i < spec.wheels.length; i++) {
            float share = spec.wheels[i].share / total;
            wheel(spec.wheels[i], share, drive * share, 0, ease, i < 4 ? i : -1, 60);
        }
        if (touching > 0) {
            // Under way it turns wider than on the spot.
            float turnBy = steer() * handling.turnRate * (1 - 0.3f * Math.min(1, Math.abs(speed) / handling.top));
            if (controls.throttle < -0.02f && speed < 0) turnBy = -turnBy;
            yaw(turnBy, 9, Math.min(1, touchingShare));
            settle(4, 4);
        }
    }

    private void chopper() {
        float speed = v.dot(ahead);
        float drive = engine(speed) * spec.mass;
        double ease = ease();
        float target = steer();
        steerAngle += Math.clamp(target * 0.5f - steerAngle, -4 * DT, 4 * DT);
        float total = totalShare() * 1.21f; // the rest rides on the pads behind
        for (int i = 0; i < spec.wheels.length; i++) {
            float share = spec.wheels[i].share / total;
            wheel(spec.wheels[i], share, drive / spec.wheels.length, 0, ease, i < 4 ? i : -1, spec.wheels[i].slip);
        }
        pads(ease, 0.5f);
        flies();
        if (touching == 0) return;
        float slow = Math.clamp(1.25f - Math.abs(speed) / 45, 0.55f, 1);
        yaw(target * handling.turnRate * slow * (speed > -1 ? 1 : -1), 7, 1);
        lean(ahead.y, controls.driven ? target * 0.32f * Math.min(1, Math.abs(speed) / 10) : 0, 22, 6);
        grip(0.12f, 34);
    }

    /** Cancels sideways sliding of the whole body, up to a limit in blocks per second squared. */
    private void grip(float share, float most) {
        flat(right, across);
        float slide = v.dot(across);
        float by = Math.clamp(-slide / DT * share, -most, most) * spec.mass;
        force.add(across.x * by, 0, across.z * by);
    }

    private static Vector3f flat(Vector3f direction, Vector3f out) {
        out.set(direction.x, 0, direction.z);
        return out.lengthSquared() < 1.0e-6f ? out.set(0, 0, -1) : out.normalize();
    }

    /** Anti-gravity: each pad pushes harder the closer it gets. */
    private void pads(double ease, float weight) {
        for (int i = 0; i < spec.pads.length; i++) {
            VehicleSpec.Pad pad = spec.pads[i];
            arm.set(pad.at[0] - spec.centre[0], pad.at[1] + pad.offset - spec.centre[1], pad.at[2] - spec.centre[2]);
            turn.transform(arm);
            double cx = x + arm.x, cy = y + arm.y, cz = z + arm.z;
            if (up.y < 0.2f) break;
            ground.under(cx, cz, cy + 0.35, cy - pad.height, ease, hit);
            if (!Double.isNaN(waterY) && waterY < cy + 0.35 && waterY > cy - pad.height && (!hit.found || waterY > hit.y)) {
                hit.clear();
                hit.found = true;
                hit.y = waterY;
            }
            if (!hit.found) continue;
            touching++;
            touchingShare += 1f / spec.pads.length;
            float gap = (float) Math.clamp((cy - hit.y) / pad.height, -0.4, 1);
            float stiff = pad.strength * weight * spec.mass * G;
            float carried = spec.mass / spec.pads.length;
            w.cross(arm, rel).add(v).sub((float) hit.vx, (float) hit.vy, (float) hit.vz);
            normal.set(hit.nx, hit.ny, hit.nz);
            float closing = -rel.dot(normal);
            float damping = 2 * Math.clamp(pad.damp * 0.5f, 0.35f, 0.9f) * (float) Math.sqrt(stiff / pad.height * carried);
            float held = Math.clamp(stiff * (1 - gap) + damping * closing, 0, carried * G * 8);
            push.set(0, held, 0);
            force.add(push);
            torque.add(arm.cross(push, rel));
            if (i < 4) compression[i] = Math.clamp(1 - gap, 0, 1);
        }
    }

    private void hover() {
        double ease = ease();
        pads(ease, 1);
        float control = touching > 0 ? 1 : 0.3f;
        flat(ahead, along);
        flat(right, across);
        float speed = v.x * along.x + v.z * along.z, slide = v.x * across.x + v.z * across.z;
        Controls c = controls;
        float forward = engine(speed), sideways;
        float wanted = c.driven && !c.boost ? c.strafe * handling.slide : 0;
        boolean pushing = Math.abs(wanted) > 0.1f;
        float most = pushing ? Math.max(handling.slideGain, 9) : handling.slideBrake;
        if (!c.driven) most = 5;
        sideways = Math.clamp((wanted - slide) / DT * 0.3f, -most, most);
        force.add((along.x * forward + across.x * sideways) * spec.mass * control, 0,
                (along.z * forward + across.z * sideways) * spec.mass * control);
        float steer = steer();
        float turnBy = steer * handling.turnRate * (c.boost ? 0.6f : 1);
        yaw(turnBy, 8, control);
        if (touching > 0) {
            // Leans into the turn and lifts its nose under power, the way the riders pull it.
            float bank = c.driven ? (steer * Math.clamp(speed / 15, -1, 1) * 0.2f - c.strafe * 0.16f) * Math.max(0.35f, spec.bankLift) : 0;
            float nose = c.driven && c.boost ? 0.07f : 0;
            lean(nose == 0 ? ahead.y * 0.6f : nose, bank, 14, 3.2f);
        } else {
            lean(Math.clamp(ahead.y, -0.35f, 0.35f), 0, 5, 1.5f);
        }
    }

    private void flight() {
        Controls c = controls;
        if (!c.driven) {
            landUnmanned();
            return;
        }
        if (trick(c)) {
            return;
        }
        float speed = v.dot(ahead);
        float cruise = c.boost ? handling.boostTop : c.throttle > 0.02f ? handling.top * c.throttle
                : c.throttle < -0.02f ? handling.reverse * c.throttle : handling.top * 0.28f;
        float gain = c.boost ? handling.boostGain : speed > cruise ? handling.brake * 0.55f : handling.gain;
        float forward = Math.clamp((cruise - speed) * 3.5f, -gain, gain);
        float slide = c.boost ? 0 : c.strafe * handling.slide;
        float sideways = Math.clamp((slide - v.dot(right)) * 4, -handling.slideBrake, handling.slideBrake);
        float sinking = Math.clamp(-v.dot(up) * 4, -40, 40);
        // Wings hold it while it moves; slowed right down it settles towards the ground.
        float held = G * Math.clamp(0.86f + Math.abs(speed) / 40, 0.86f, 1);
        force.add((ahead.x * forward + right.x * sideways + up.x * sinking) * spec.mass,
                (ahead.y * forward + right.y * sideways + up.y * sinking + held) * spec.mass,
                (ahead.z * forward + right.z * sideways + up.z * sinking) * spec.mass);
        float turnBy = Math.clamp(c.aimYaw * 3.4f, -handling.turnRate, handling.turnRate) * (c.boost ? 0.7f : 1);
        yaw(turnBy, 9, 1);
        float nose = (float) Math.sin(Math.clamp(c.aimPitch, -1.35f, 1.35f));
        lean(nose, Math.clamp(turnBy * 0.36f - c.strafe * 0.35f, -0.75f, 0.75f), 26, 8);
    }

    /** Upside down and no faster than this, it is not going anywhere any more. */
    private static final float LIES = 6;

    /** What it is doing for show: 1 rolls to the right and -1 to the left, 2 goes over backwards; 0 is nothing. */
    private int trick;
    private float trickFor;
    private float trickRest;
    private boolean asked;
    private final Vector3f entered = new Vector3f();

    /** What a Banshee is doing for show; see {@link #trick}. */
    public int trick() {
        return trick;
    }

    /**
     * A Banshee rolls out of the way of whatever comes at it, and goes over backwards. How long that takes and how soon it
     * can do so again are its own numbers; it goes on the way it went meanwhile.
     */
    private boolean trick(Controls c) {
        trickRest = Math.max(0, trickRest - DT);
        boolean fresh = c.brake && !asked;
        asked = c.brake;
        if (trick == 0 && fresh && trickRest == 0 && up.y > 0.3f && (Math.abs(c.strafe) > 0.5f || c.throttle < -0.5f)) {
            trick = Math.abs(c.strafe) > 0.5f ? c.strafe > 0 ? 1 : -1 : 2;
            trickFor = 0;
            trickRest = spec.control("maximum_trick_frequency", 2.2f);
            flat(ahead, along).mul(Math.max(8, Math.abs(v.dot(ahead))), entered);
        }
        if (trick == 0) {
            return false;
        }
        boolean over = trick == 2;
        float lasts = spec.control(over ? "loop_trick_duration" : "roll_trick_duration", 1.8f) * (over ? 1 : 0.6f);
        trickFor += DT;
        float share = trickFor / lasts;
        if (share >= 1) {
            trick = 0;
            return false;
        }
        // Once round, quickest in the middle.
        float rate = (float) (Math.PI * Math.PI / lasts * Math.sin(Math.PI * share));
        across.set(-entered.z, 0, entered.x).normalize();
        Vector3f about = over ? right : ahead;
        float turns = over || trick > 0 ? rate : -rate;
        torque.add((about.x * turns - w.x) * spec.inertia[1] * 14, (about.y * turns - w.y) * spec.inertia[1] * 14, (about.z * turns - w.z) * spec.inertia[1] * 14);
        // It slides aside while it rolls, and climbs while it goes over.
        float aside = over ? 0 : trick * handling.slide * 1.6f;
        float rise = over ? 6 * (float) Math.sin(Math.PI * share) : 0, on = over ? 1 - 0.7f * (float) Math.sin(Math.PI * share) : 1;
        rel.set(entered).mul(on).add(across.x * aside, rise, across.z * aside).sub(v).mul(5);
        if (rel.length() > 70) rel.normalize(70);
        force.add(rel.x * spec.mass, (rel.y + G) * spec.mass, rel.z * spec.mass);
        return true;
    }

    private void vtol() {
        Controls c = controls;
        if (!c.driven) {
            landUnmanned();
            return;
        }
        flat(ahead, along);
        flat(right, across);
        float speed = v.x * along.x + v.z * along.z, slide = v.x * across.x + v.z * across.z;
        float wanted = c.throttle >= 0 ? c.throttle * handling.top : c.throttle * handling.reverse;
        float forward = Math.clamp((wanted - speed) * 1.8f, -handling.gain * 0.55f, handling.gain * 0.55f);
        float sideways = Math.clamp((c.strafe * handling.slide - slide) * 1.8f, -handling.slideGain * 0.7f, handling.slideGain * 0.7f);
        float climb = (c.brake ? 10.5f : 0) - (c.boost ? 10.5f : 0);
        float rise = Math.clamp((climb - v.y) * 3, -18, 22) + G;
        force.add((along.x * forward + across.x * sideways) * spec.mass, rise * spec.mass,
                (along.z * forward + across.z * sideways) * spec.mass);
        float turnBy = Math.clamp(c.aimYaw * 3, -handling.turnRate, handling.turnRate);
        yaw(turnBy, 7, 1);
        // The rotors tip the way they push.
        lean(Math.clamp(-forward / 60, -0.24f, 0.24f), Math.clamp(-sideways / 48 + turnBy * 0.07f, -0.28f, 0.28f), 16, 6);
    }

    private void landUnmanned() {
        float held = 0.35f;
        force.add(-v.x * spec.mass * 0.5f, held * G * spec.mass - Math.min(0, v.y) * spec.mass * 0.35f, -v.z * spec.mass * 0.5f);
        if (up.y > 0) lean(0, 0, 9, 4);
    }

    // ------------------------------------------------------------------ what the game sees

    /** Whether a place is inside the body or no further than {@code more} from it. Good for where it was at the last {@link #snapshot}. */
    public boolean covers(double px, double py, double pz, float more) {
        turn.transformInverse(arm.set((float) (px - x), (float) (py - y), (float) (pz - z)));
        return arm.x > low[0] - more && arm.y > low[1] - more && arm.z > low[2] - more
                && arm.x < high[0] + more && arm.y < high[1] + more && arm.z < high[2] + more;
    }

    /** How far anything of the body is from where it stands. */
    public float reach() {
        float far = 0;
        for (int i = 0; i < 3; i++) far += (float) Math.pow(Math.max(-low[i], high[i]) + Math.abs(spec.centre[i]), 2);
        return (float) Math.sqrt(far);
    }

    public Snapshot snapshot() {
        read();
        turn.transform(arm.set(spec.centre[0], spec.centre[1], spec.centre[2]));
        float yaw = (float) Math.toDegrees(Math.atan2(-ahead.x, ahead.z));
        float pitch = (float) Math.toDegrees(Math.asin(Math.clamp(-ahead.y, -1, 1)));
        float roll = (float) Math.toDegrees(Math.asin(Math.clamp(-right.y, -1, 1)));
        float speed = v.dot(ahead);
        float radius = spec.wheels.length == 0 ? 0.6f : Math.max(0.25f, spec.wheels[0].at[1] + lift);
        float spin = Math.abs(speed) < 0.04f || asleep ? 0 : speed / 20 / radius;
        float squash = 0;
        for (float c : compression) squash += c / 4;
        return new Snapshot(x - arm.x, y - arm.y - lift, z - arm.z, yaw, pitch, roll,
                turn.x, turn.y, turn.z, turn.w, asleep ? 0 : v.x, asleep ? 0 : v.y, asleep ? 0 : v.z,
                (float) Math.toDegrees(-steerAngle), spin, compression.clone(), touching, up.y < -0.25f && trick == 0 && v.lengthSquared() < LIES * LIES, squash);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (world.isClosed()) return;
        world.removePreSubstepCallback(step);
        world.removeAndDestroyBody(bodyId);
    }
}
