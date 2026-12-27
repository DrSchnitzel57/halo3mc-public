package dev.halo3mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.motion.HaloBody;
import dev.halo3mc.client.motion.HaloMachine;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.hull.HullSpec;
import dev.halo3mc.physics.vehicle.VehicleSim;
import dev.halo3mc.vehicle.HaloPoseSmoother;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Traverse;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.Machines;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One vehicle on screen: its hull, the guns mounted on it, and everything they do by themselves.
 *
 * <p>The game decides where the hull is and who sits in it. From that this works out what a passenger or a
 * bystander sees: wheels that roll as far as the hull travelled and hang down to the ground under each of
 * them, guns on their mounts, hatches, treads, fans, dials and dents.
 */
public final class HaloRide {
    /** A gun and who points it. */
    private final class Gun {
        final HaloAssembly.Part part;
        final int seat;
        final Traverse turning = new Traverse();
        final Traverse.Motor motor;
        float yaw;
        float pitch;

        Gun(HaloAssembly.Part part, int seat) {
            this.part = part;
            this.seat = seat;
            motor = Traverse.Motor.of(part.mount == null || part.mount.isEmpty() ? null : Frame.mounted(id, part.mount));
        }
    }

    public final String id;
    public final HaloAssembly body;
    final BigLight light = new BigLight();
    private final List<Gun> guns = new ArrayList<>();
    /** Where the vehicle stands as drawn this frame. */
    public double x;
    public double y;
    public double z;
    /** The hull's own turn, and the model's place relative to where it stands. */
    public final Quaternionf turn = new Quaternionf();
    public final Matrix4f root = new Matrix4f();
    /** Speed in its own frame: right, up, back; blocks a second. */
    public final Vector3f drift = new Vector3f();
    /** Push its riders feel: left, up, forward; -1..1. */
    public final Vector3f push = new Vector3f();

    private final HaloMachine hull;
    private final float lift;
    private final float wheelRadius;
    private double clock = Double.NaN;
    private final Vector3f velocity = new Vector3f();
    private final Vector3f pull = new Vector3f();
    private final Vector3f pushSpeed = new Vector3f();
    private double leftTread;
    private double rightTread;
    private float power;
    private float gears;
    private float barrel;
    private float barrelRate;
    private float cooling;
    private int shots = -1;
    private java.util.Map<String, String> gone = java.util.Map.of();
    private final Matrix4f spot = new Matrix4f();
    private final double[] hookFrom = new double[3];
    private final Matrix4f inverse = new Matrix4f();
    private final Vector3f at = new Vector3f();
    private final Vector3f way = new Vector3f();

    private HaloRide(String id, HaloAssembly body) {
        this.id = id;
        this.body = body;
        hull = body.hull.machine;
        HullSpec spec = HullLibrary.get(id);
        lift = spec != null ? spec.lift() : -body.hull.look().bounds()[1];
        for (HaloAssembly.Part part : body.parts) {
            if (part.machine.aims()) {
                guns.add(new Gun(part, part == body.hull ? HaloVehicleSeats.SEAT_DRIVER : HaloVehicleSeats.aiming(id, part.mount)));
            }
        }
        float radius = 0.0f;
        for (int bone : hull.wheels()) {
            radius = Math.max(radius, new Matrix4f(hull.model.inverseBind[bone]).invertAffine().m31() + lift);
        }
        wheelRadius = radius > 0.05f ? radius : 0.5f;
    }

    /** @return null while the resource packs lack the vehicle */
    public static HaloRide of(String id) {
        HaloAssembly body = HaloAssembly.of(id);
        return body == null ? null : new HaloRide(id, body);
    }

    // ------------------------------------------------------------------ every frame

    /** Poses the vehicle for this moment. Calling it again for the same frame changes nothing. */
    public void update(HaloVehicleEntity entity, float partialTick) {
        double now = entity.tickCount + (double) partialTick;
        if (now == clock) {
            return;
        }
        float dt = Double.isNaN(clock) ? 0.0f : (float) Math.clamp((now - clock) / 20.0, 0.0, 0.25);
        boolean first = Double.isNaN(clock);
        clock = now;
        double wasX = x;
        double wasY = y;
        double wasZ = z;
        locate(entity, partialTick);
        travel(entity, (float) (x - wasX), (float) (y - wasY), (float) (z - wasZ), dt, first);
        crew(entity, partialTick, dt);
        fire(entity, dt);
        engine(entity, dt);
        if (!hull.springs.isEmpty()) {
            springs(entity, dt, first);
        }
        for (HaloAssembly.Part part : body.parts) {
            part.machine.push.set(push);
        }
        body.update(dt);
        body.place(root);
        gone = entity.brokenRegions();
        body.wear(gone);
    }

    private void locate(HaloVehicleEntity entity, float partialTick) {
        if (entity.hooked() && Hooks.spot(entity.carrier(), entity.hookedAt(), partialTick, hookFrom, spot) != null) {
            // Drawn from whatever carries it as that is drawn, so the two never part.
            spot.getNormalizedRotation(turn);
            x = hookFrom[0] + spot.m30();
            y = hookFrom[1] + spot.m31() - lift;
            z = hookFrom[2] + spot.m32();
            root.translation(0.0f, lift, 0.0f).rotate(turn);
            return;
        }
        HaloPoseSmoother.Sample smooth = entity.shownAt(entity.tickCount, partialTick);
        if (smooth != null) {
            x = smooth.x();
            y = smooth.y();
            z = smooth.z();
        } else {
            x = Mth.lerp(partialTick, entity.xOld, entity.getX());
            y = Mth.lerp(partialTick, entity.yOld, entity.getY());
            z = Mth.lerp(partialTick, entity.zOld, entity.getZ());
        }
        turn.set(entity.attitude(partialTick)).normalize();
        root.translation(0.0f, lift, 0.0f).rotate(turn);
    }

    /** Works out speed, the push on the riders, and how far the wheels have rolled. */
    private void travel(HaloVehicleEntity entity, float dx, float dy, float dz, float dt, boolean first) {
        float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (first || dt <= 0.0f || distance > 8.0f) {
            if (first) {
                velocity.zero();
            }
            return;
        }
        float ahead = turn.transformInverse(way.set(dx, dy, dz)).z * -1.0f;
        hull.rolled += ahead / (2.0 * Math.PI * wheelRadius);
        hull.rolledRear = hull.rolled;

        // Ticks come twenty to the second, frames whenever they like: speed is what is left once that is smoothed.
        float follow = 1.0f - (float) Math.exp(-dt / 0.08);
        Vector3f before = at.set(velocity);
        velocity.lerp(way.set(dx, dy, dz).div(dt), follow);
        Vector3f gain = way.set(velocity).sub(before).div(dt);
        turn.transformInverse(gain);
        pull.lerp(at.set(-gain.x, gain.y, -gain.z).div(24.0f), 1.0f - (float) Math.exp(-dt / 0.09));
        // Bodies and belts swing after the push and settle a moment later.
        for (float left = dt; left > 0.0f; left -= 1.0f / 120.0f) {
            float h = Math.min(left, 1.0f / 120.0f);
            pushSpeed.add(at.set(pull).sub(push).mul(260.0f * h));
            pushSpeed.mul(1.0f - 17.0f * h);
            push.add(at.set(pushSpeed).mul(h));
        }
        push.x = Math.clamp(push.x, -1.2f, 1.2f);
        push.y = Math.clamp(push.y, -1.2f, 1.2f);
        push.z = Math.clamp(push.z, -1.2f, 1.2f);
        turn.transformInverse(drift.set(velocity));

        float spin = (float) Math.toRadians(Mth.wrapDegrees(entity.getYRot() - entity.yRotO)) * 20.0f * dt;
        double side = spin * 2.6; // turning right runs the left tread ahead of the right one
        double length = "elephant".equals(id) ? 3.02 : 1.84;
        leftTread += (ahead + side) / length;
        rightTread += (ahead - side) / length;
    }

    /** Doors, steering and the guns, from whoever sits where. */
    private void crew(HaloVehicleEntity entity, float partialTick, float dt) {
        HaloCrew riders = entity.crew();
        boolean driven = entity.running();
        boolean manned = riders.at(HaloVehicleSeats.SEAT_GUNNER) != null;
        for (HaloAssembly.Part part : body.parts) {
            HaloMachine m = part.machine;
            m.crewed = "mongoose".equals(id) ? !manned : entity.shut() && entity.isAlive(); // its rack folds away for the passenger
            m.values.set("driver_seat_occupied", driven ? 1.0f : 0.0f).set("gunner_seat_occupied",
                    manned || part == body.hull && Machines.isStaticTurret(id) && driven ? 1.0f : 0.0f);
        }
        for (Gun gun : guns) {
            Entity by = riders.working(gun.seat);
            Vec3 own = gun.part.mount == null ? null : entity.pointedAt(gun.part.mount);
            if (own != null) {
                aim(gun, own, false, dt); // the server has already had its motor turn it
            } else if (by != null) {
                aim(gun, by.getViewVector(partialTick), true, dt);
            } else {
                gun.turning.rest();
            }
            float turned = Math.abs(gun.yaw - gun.part.machine.aimYaw) / Math.max(dt, 1e-3f);
            HaloInputs v = gun.part.machine.values;
            float heard = v.value("horizontal_aiming_change");
            v.set("horizontal_aiming_change", heard + (Math.clamp(turned / 2.0f, 0.0f, 1.0f) - heard) * Math.min(1.0f, dt * 12.0f));
            gun.part.machine.aimYaw = gun.yaw;
            gun.part.machine.aimPitch = gun.pitch;
        }
        float steer = hull.rolls() && VehicleSim.modeFor(id) == VehicleSim.Mode.WHEELED ? -entity.wheelSteerDeg() / 28.0f
                : -Mth.wrapDegrees(entity.getYRot() - entity.yRotO) / 5.0f;
        hull.steer += (Math.clamp(steer, -1.0f, 1.0f) - hull.steer) * (1.0f - (float) Math.exp(-dt * 14.0f));
        hull.speed = Math.clamp(Math.abs(drift.z) / top(), 0.0f, 1.0f);
        float forward = Math.clamp(push.z * 1.5f - drift.z / 40.0f, -1.0f, 1.0f);
        hull.liftLeft = Math.clamp(forward - hull.steer * 0.5f, -1.0f, 1.0f);
        hull.liftRight = Math.clamp(forward + hull.steer * 0.5f, -1.0f, 1.0f);
    }

    /** Turns a gun toward what its gunner looks at, as fast as the gun can. */
    private void aim(Gun gun, Vec3 at, boolean slowly, float dt) {
        Vector3f look = way.set(at.toVector3f());
        boolean driven = slowly && gun.motor.most() > 0.0f;
        if (driven) {
            Matrix4f base = gun.part == body.hull ? inverse.rotation(turn) : hull.marker(gun.part.mount, spot);
            if (base != null) {
                if (gun.turning.way() == null) {
                    // It starts from where the last one left it.
                    Vector3f was = new Vector3f((float) (-Math.sin(gun.yaw) * Math.cos(gun.pitch)), (float) Math.sin(gun.pitch),
                            (float) (-Math.cos(gun.yaw) * Math.cos(gun.pitch)));
                    base.transformDirection(was).normalize();
                    gun.turning.set(new Vec3(was));
                }
                look.set(gun.turning.turn(new Vec3(look).normalize(), gun.motor, dt).toVector3f());
            }
        }
        if (gun.part == body.hull) {
            turn.transformInverse(look);
        } else if (hull.marker(gun.part.mount, spot) != null) {
            spot.invertAffine(inverse).transformDirection(look);
        }
        float yaw = (float) Math.atan2(-look.x, -look.z);
        float pitch = (float) Math.asin(Math.clamp(look.y, -1.0f, 1.0f));
        float follow = driven ? 1.0f : 1.0f - (float) Math.exp(-dt * 24.0f);
        float whole = (float) (2.0 * Math.PI);
        float away = yaw - gun.yaw;
        gun.yaw += (away - Math.round(away / whole) * whole) * follow;
        gun.yaw -= Math.round(gun.yaw / whole) * whole;
        gun.pitch += (pitch - gun.pitch) * follow;
    }

    /** Recoil and spinning barrels. The game counts every gun's shots; a new one is a kick. */
    private void fire(HaloVehicleEntity entity, float dt) {
        int count = entity.shots();
        if (shots < 0) {
            shots = count;
        }
        if (count != shots) {
            for (HaloAssembly.Part part : body.parts) {
                int seat = part == body.hull ? HaloVehicleSeats.SEAT_DRIVER : HaloVehicleSeats.aiming(id, part.mount);
                for (int barrelNumber = 0; barrelNumber < 2; barrelNumber++) {
                    int byteAt = HaloVehicleEntity.gun(seat, barrelNumber) * 8;
                    if ((count >>> byteAt & 0xFF) != (shots >>> byteAt & 0xFF)) {
                        part.machine.fire(barrelNumber);
                        part.machine.values.set("weapon_illumination", 1.0f).set("illumination", 1.0f);
                        cooling = 0.35f;
                    }
                }
            }
            shots = count;
        }
        cooling = Math.max(0.0f, cooling - dt);
        boolean spinning = cooling > 0.0f;
        // One second to spin up, four to run down, as the gun's own tag has it.
        barrelRate = Math.clamp(barrelRate + (spinning ? dt * 2.0f : -dt / 3.0f), 0.0f, 1.0f);
        barrel += barrelRate * 5.0f * dt;
        barrel -= (float) Math.floor(barrel);
        for (HaloAssembly.Part part : body.parts) {
            HaloInputs v = part.machine.values;
            v.set("barrel_spin", barrel).set("barrel_spin_rate", barrelRate);
            v.set("weapon_illumination", Math.max(0.0f, v.value("weapon_illumination") - dt / 2.0f));
            v.set("illumination", Math.max(0.0f, v.value("illumination") - dt / 0.15f));
        }
    }

    /** The values Halo's dials, lamps and treads read. */
    private dev.halo3mc.client.sound.HaloSound.Going horn;

    private void horn(HaloVehicleEntity entity) {
        String path = Machines.horn(id);
        boolean on = !path.isEmpty() && entity.hooting() && entity.isAlive();
        if (on && horn == null) {
            horn = dev.halo3mc.client.sound.HaloSound.loop(path, out -> {
                out.at(entity.getX(), entity.getY() + 1.0, entity.getZ());
                return !entity.isRemoved();
            }, 1.0f, false, entity.getId());
        } else if (!on && horn != null) {
            horn.stop();
            horn = null;
        }
    }

    private void engine(HaloVehicleEntity entity, float dt) {
        horn(entity);
        boolean on = hull.values.value("driver_seat_occupied") > 0.0f;
        float effort = !on ? 0.0f : Math.clamp(0.12f + 0.75f * hull.speed + 0.35f * Math.abs(push.z), 0.0f, 1.0f);
        power += (effort - power) * (1.0f - (float) Math.exp(-dt * 4.0f));
        gears += power * dt * 0.8f;
        gears -= (float) Math.floor(gears);
        boolean boost = entity.boosting();
        float braking = on && drift.z < -1.0f && push.z < -0.08f ? 1.0f : 0.0f;
        float gait = Math.clamp(Math.abs(drift.z) / 24.0f, 0.0f, 1.0f);
        for (HaloAssembly.Part part : body.parts) {
            HaloInputs v = part.machine.values;
            float seat = v.value("seat_power");
            seat = Math.clamp(seat + (on ? dt / 0.6f : -dt / 1.5f), 0.0f, 1.0f);
            v.set("seat_power", seat).set("driver_seat_power", seat).set("gunner_seat_power", seat);
            v.set("engine_power", power).set("engine_rpm", on ? 0.2f + 0.8f * power : 0.0f);
            v.set("engine_power_left", power).set("engine_power_right", power);
            v.set("gear_position", gears).set("floating", (float) (clock / 80.0 % 1.0));
            v.set("speed_forward", Math.clamp(-drift.z / 24.0f, 0.0f, 1.0f)).set("speed_absolute", gait);
            v.set("back_left_tire_velocity", gait).set("back_right_tire_velocity", gait);
            float rolled = (float) (hull.rolled - Math.floor(hull.rolled));
            v.set("back_left_tire_position", rolled).set("back_right_tire_position", rolled);
            v.set("left_tread_position", (float) (leftTread - Math.floor(leftTread)));
            v.set("right_tread_position", (float) (rightTread - Math.floor(rightTread)));
            float lifts = v.value("phantom_power");
            lifts = Math.clamp(lifts + (entity.lifting() > 0.0f ? dt / 0.6f : -dt / 0.8f), 0.0f, 1.0f);
            v.set("phantom_power", lifts).set("phantom_on", entity.lifting() > 0.0f ? 1.0f : 0.0f);
            v.set("turn_absolute", Math.abs(hull.steer)).set("thrust", Math.clamp(-drift.z / top(), 0.0f, 1.0f));
            v.set("hover", on ? 1.0f - Math.clamp(-drift.z / top(), 0.0f, 0.8f) : 0.0f);
            v.set("boost", boost ? 1.0f : 0.0f).set("mean_antigrav", on ? 0.6f : 0.35f);
            // Wing tips leave trails when it is thrown about; treads grind when they turn.
            float hard = Math.clamp((Math.abs(push.x) + Math.abs(push.y)) * 1.4f - 0.25f, 0.0f, 1.0f) * gait;
            v.set("wingtip_contrail", hard).set("wingtip_contrail_new", hard);
            v.set("tread_grind", Math.clamp((float) (Math.abs(drift.z) / top() + Math.abs(hull.steer) * 0.4f), 0.0f, 1.0f));
            v.set("jump", braking).set("taillights", on ? 0.25f + 0.75f * braking : 0.0f);
            v.set("body_vitality", Math.clamp(entity.health() / entity.maxHealth(), 0.0f, 1.0f));
            v.set("alive", !entity.isAlive() ? 0.0f : 1.0f);
        }
    }

    private float top() {
        return switch (id) {
            case "phantom", "pelican" -> 24.4f;
            case "scorpion" -> 9.0f;
            case "elephant" -> 6.0f;
            case "wraith" -> 12.0f;
            case "ghost", "banshee" -> 26.0f;
            default -> 24.0f;
        };
    }

    // ------------------------------------------------------------------ wheels on the ground

    /** Lets every wheel down until it stands on what is under it. */
    private void springs(HaloVehicleEntity entity, float dt, boolean first) {
        hull.place(root); // markers of last frame's pose; the ones asked for never move by themselves
        turn.transform(way.set(0.0f, 1.0f, 0.0f));
        float upright = way.y;
        turn.transform(way.set(0.0f, 0.0f, -1.0f));
        float sin = way.x;
        float cos = way.z;
        float flat = (float) Math.sqrt(sin * sin + cos * cos);
        float radius = hull.rolls() ? wheelRadius : 0.0f;
        for (int i = 0; i < hull.springs.size(); i++) {
            HaloMotions.Suspension s = hull.springs.get(i);
            float want = 0.0f;
            if (upright > 0.35f && hull.marker(s.marker(), spot) != null) {
                double wx = x + spot.m30();
                double wy = y + spot.m31();
                double wz = z + spot.m32();
                double reach = Math.max(s.hang(), s.press()) + 0.1;
                double top = Double.NEGATIVE_INFINITY;
                if (radius > 0.0f && flat > 0.5f) {
                    // A tyre is round: a kerb ahead of the axle lifts it before the axle gets there.
                    for (int k = -3; k <= 3; k++) {
                        double off = k * 0.3 * radius;
                        double ground = HaloGround.under(entity.level(), wx + sin / flat * off, wy + 0.6, wz + cos / flat * off,
                                reach + 0.6);
                        top = Math.max(top, ground + Math.sqrt(radius * radius - off * off) - radius);
                    }
                } else {
                    top = HaloGround.under(entity.level(), wx, wy + 0.6, wz, reach + 0.6);
                }
                double depth = (wy - top) / upright;
                want = (float) Math.clamp((s.hang() - depth) / (s.hang() - s.press()), 0.0, 1.0);
            }
            float rate = want > hull.pressed[i] ? 30.0f : 14.0f;
            hull.pressed[i] = first ? want : hull.pressed[i] + (want - hull.pressed[i]) * (1.0f - (float) Math.exp(-dt * rate));
        }
    }

    // ------------------------------------------------------------------ riders

    /**
     * Where a seat is: hips at its middle, looking along negative z, relative to {@link #x}, y, z.
     *
     * @return null when the vehicle has no such seat
     */
    public Matrix4f seat(int number, Matrix4f out) {
        HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(id, number);
        if (seat == null) {
            return null;
        }
        HaloAssembly.Part part = body.at(seat.mount());
        Matrix4f found = part == null ? null : part.machine.marker(seat.marker(), out);
        if (found != null) {
            return found;
        }
        return out.set(root).translate(seat.x(), seat.y() - lift, seat.z());
    }

    /** Gives a rider's hands and feet the wheel, the handles and the pedals. */
    public void hold(HaloBody rider) {
        for (HaloAssembly.Part part : body.parts) {
            rider.hold(part.machine.model, part.machine.bones, rider.reaching());
        }
    }

    // ------------------------------------------------------------------ drawing

    /** @param poseStack stands where the vehicle stands, not turned */
    public void draw(PoseStack poseStack, SubmitNodeCollector collector, int light) {
        body.draw(poseStack, collector, light, part -> part.mount.isEmpty() || !"gone".equals(gone.get(dev.halo3mc.arms.Bodies.MOUNTED + part.mount)));
    }
}
