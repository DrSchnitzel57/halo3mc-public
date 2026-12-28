package dev.halo3mc.mind;

import dev.halo3mc.arms.Paths;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.Machines;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Somebody at the wheel. Wheels and treads go round what is in their way and keep moving round their enemy;
 * what is made for ramming rams; what flies comes in, fires, and pulls away. How hard he steers and how far
 * ahead he looks is what his file says about the machine.
 */
final class Wheel {
    /** What a machine is best at. */
    private enum Way { CIRCLE, RAM, STAND, DIVE, HOVER }

    private final Brain b;
    private final HaloMobEntity mob;
    private final HaloVehicleEntity machine;
    private final Minds.Driving file;
    private final Way way;
    private final RandomSource random;
    private Vec3 to;
    /** Where the way goes on that somebody has already looked out for him, or null. */
    private Vec3 trail;
    private boolean halts;
    private int turn = 1;
    private int next;
    private int reversing;
    private int stuck;
    private Vec3 was = Vec3.ZERO;
    private int wasAt;
    private int stalls;
    private int still;
    private int frees;
    private float airYaw;
    private float airPitch;
    private boolean away;
    private boolean boosts;
    private float yaw;
    private float pitch;
    private float gas;
    private boolean brake;

    private Wheel(Brain b, HaloVehicleEntity machine, Minds.Driving file) {
        this.b = b;
        this.mob = b.mob;
        this.machine = machine;
        this.file = file;
        random = b.random;
        way = switch (machine.vehicleId()) {
            case "banshee" -> Way.DIVE;
            case "hornet" -> Way.HOVER;
            case "chopper", "ghost" -> Way.RAM;
            case "wraith", "scorpion", "elephant" -> Way.STAND;
            default -> Way.CIRCLE;
        };
        turn = random.nextBoolean() ? 1 : -1;
        yaw = machine.getYRot();
    }

    /** How somebody drives a kind of machine; null when his file has nothing about it. */
    static Minds.Driving file(Minds.Mind mind, String id) {
        return mind.driving("objects/vehicles/" + switch (id) {
            case "gauss_hog" -> "warthog/warthog";
            case "prowler" -> "mauler/mauler";
            case "chopper" -> "brute_chopper/brute_chopper";
            default -> id + "/" + id;
        });
    }

    /** The wheel in his hands, or null when he only rides along. */
    static Wheel of(Brain b) {
        if (!(b.mob.getVehicle() instanceof HaloVehicleEntity v) || v.crew().at(0) != b.mob || Machines.isStaticTurret(v.vehicleId())) {
            return null;
        }
        Minds.Driving file = file(b.mind, v.vehicleId());
        return file == null ? null : new Wheel(b, v, file);
    }

    void let() {
        machine.pilot(mob, 0.0f, machine.getYRot(), 0.0f, false, false);
    }

    void think() {
        Vec3 here = machine.position();
        if (machine.isFlipped()) {
            mob.stopRiding();
            return;
        }
        trail = null;
        foot();
        Brain.Known foe = b.target;
        if (foe == null) {
            Vec3 post = mob.ordered() != null ? mob.ordered() : mob.follows() != null ? mob.follows().position() : null;
            to = post != null && post.distanceTo(here) > 14.0 ? post : null;
            boosts = false;
            return;
        }
        double far = Legs.flat(foe.at, here);
        Minds.Weapon gun = machineGun();
        Minds.Span range = gun == null ? new Minds.Span(10.0f, 24.0f) : gun.range(b.attitude);
        switch (way) {
            case CIRCLE -> circle(foe, far, Math.max(9.0, range.low()), Math.clamp(range.high(), 14.0f, 30.0f));
            case RAM -> {
                float consider = file.aiChargeConsiderDistance() > 0.0f ? file.aiChargeConsiderDistance() : 40.0f;
                if (away) {
                    if (b.now() >= next || far > Math.min(40.0, consider)) {
                        away = false;
                        next = b.now() + 60 + random.nextInt(60);
                    }
                } else if (far < consider && foe.seen && b.now() >= next && (random.nextInt(8) == 0 || far < 14.0)) {
                    Vec3 ahead = foe.at.add(foe.moved == null ? Vec3.ZERO : foe.moved.scale(20.0 * Math.max(0.3f, file.aiChargeLookAheadTime()) * 0.5));
                    to = ahead;
                    boosts = far > file.aiChargeTightAngleDistance() * 0.5 && facing(ahead) < 0.3;
                    if (far < 4.5 || Math.abs(facing(ahead)) > 1.9 && far < 12.0) {
                        away = true; // past him
                        Vec3 on = here.add(machine.getForward().multiply(1.0, 0.0, 1.0).normalize().scale(26.0));
                        to = on;
                        next = b.now() + 60;
                    }
                } else {
                    circle(foe, far, 9.0, 22.0);
                }
            }
            case STAND -> {
                double least = file.aiCoverMinDistance() > 0.0f ? file.aiCoverMinDistance() : 14.0;
                if (far > Math.max(range.high(), 30.0) || !foe.seen && far > 12.0) {
                    to = foe.at;
                    boosts = false;
                } else if (far < Math.min(least, 16.0)) {
                    to = here.add(here.subtract(foe.at).multiply(1.0, 0.0, 1.0).normalize().scale(18.0));
                    boosts = true;
                } else if (b.now() >= next) {
                    next = b.now() + 100 + random.nextInt(100);
                    to = random.nextInt(3) == 0 ? null : side(foe.at, here, 10.0 * turn);
                    boosts = false;
                    turn = -turn;
                }
            }
            case DIVE -> dive(foe, far);
            case HOVER -> {
                Vec3 off = here.subtract(foe.at).multiply(1.0, 0.0, 1.0).normalize().yRot(0.5f * turn);
                to = foe.at.add(off.scale(24.0)).add(0.0, 13.0, 0.0);
                if (b.now() >= next) {
                    next = b.now() + 100 + random.nextInt(80);
                    turn = random.nextBoolean() ? 1 : -1;
                }
            }
        }
        if (way != Way.DIVE && way != Way.HOVER && !boosts && machine.getHealthShare() < file.aiCoverDamageThreshold() && b.sinceHurt() < 20) {
            boosts = far > file.aiCoverMinBoostDistance();
        }
    }

    private Minds.Weapon machineGun() {
        String gun = machine.gunPath();
        return gun.isEmpty() ? null : b.mind.weapon(gun);
    }

    private void circle(Brain.Known foe, double far, double low, double high) {
        Vec3 here = machine.position();
        if (far > high * 1.3) {
            to = foe.at;
            boosts = far > high * 2.0;
            return;
        }
        if (b.now() >= next && random.nextInt(40) == 0) {
            next = b.now() + 100;
            turn = -turn;
        }
        double mid = (low + high) * 0.5;
        Vec3 out = here.subtract(foe.at).multiply(1.0, 0.0, 1.0).normalize();
        to = foe.at.add(out.yRot(0.6f * turn).scale(mid));
        boosts = false;
    }

    private static Vec3 side(Vec3 foe, Vec3 here, double by) {
        Vec3 out = here.subtract(foe).multiply(1.0, 0.0, 1.0).normalize();
        return here.add(-out.z * by, 0.0, out.x * by);
    }

    /** Comes in from above, fires, and pulls away again. */
    private void dive(Brain.Known foe, double far) {
        Vec3 here = machine.position();
        if (away) {
            if (far > 60.0 || b.now() >= next) {
                away = false;
            }
            boosts = true;
        } else {
            to = foe.at.add(0.0, 1.5, 0.0);
            boosts = far > 70.0;
            if (far < 16.0 || here.y < foe.at.y + 5.0) {
                away = true;
                next = b.now() + 100 + random.nextInt(40);
                Vec3 on = machine.getForward().multiply(1.0, 0.0, 1.0).normalize().yRot((random.nextFloat() - 0.5f) * 1.2f);
                to = here.add(on.scale(80.0)).add(0.0, 26.0, 0.0);
            }
        }
    }

    /** How far it is to turn, in radians. */
    private double facing(Vec3 at) {
        Vec3 off = at.subtract(machine.position());
        float want = (float) Math.toDegrees(Math.atan2(-off.x, off.z));
        return Math.toRadians(Mth.wrapDegrees(want - machine.getYRot()));
    }

    /** Follows a way: goes straight for a place that nothing stands before. Null to look out for himself again. */
    void follow(Vec3 where, boolean stops, boolean fast) {
        trail = where;
        halts = stops;
        if (where != null) {
            to = where;
            boosts = fast;
            foot();
        }
    }

    /** Goes for a place far off, round whatever is in his way. */
    void heads(Vec3 where, boolean fast) {
        trail = null;
        to = where;
        boosts = fast;
        foot();
    }

    /** Stays where he is. */
    void park() {
        trail = null;
        to = null;
        boosts = false;
    }

    HaloVehicleEntity machine() {
        return machine;
    }

    boolean flies() {
        return way == Way.DIVE || way == Way.HOVER;
    }

    /** Not a step further in two seconds of full throttle: back out of it. */
    private void foot() {
        Vec3 here = machine.position();
        if (b.now() - wasAt >= 40) {
            stuck = gas > 0.3f && reversing == 0 && here.distanceToSqr(was) < 1.0 ? stuck + 1 : 0;
            was = here;
            wasAt = b.now();
            if (stuck >= 1) {
                reversing = 30;
                turn = -turn;
                stuck = 0;
                next = 0;
                stalls++;
            }
        }
    }

    /** How often he has got stuck so far. */
    int stalls() {
        return stalls;
    }

    void tick() {
        if (machine.isRemoved() || machine.crew().at(0) != mob) {
            return;
        }
        Vec3 here = machine.position();
        if (to == null) {
            machine.pilot(mob, 0.0f, yaw, 0.0f, true, false);
            return;
        }
        if (way == Way.DIVE || way == Way.HOVER) {
            fly(here);
            return;
        }
        if (reversing > 0) {
            reversing--;
            machine.pilot(mob, -1.0f, machine.getYRot() + 40.0f * turn, 0.0f, false, false);
            return;
        }
        Vec3 off = to.subtract(here);
        double far = Math.hypot(off.x, off.z);
        float want = (float) Math.toDegrees(Math.atan2(-off.x, off.z));
        if (trail != null) {
            yaw = want;
        } else if (b.now() % 3 == 0) {
            want = clear(here, want, (float) Math.clamp(far, 4.0, Math.max(9.0, file.aiAvoidanceDistance() * 0.6)));
            yaw = want;
        }
        double left = Math.abs(Math.toRadians(Mth.wrapDegrees(yaw - machine.getYRot())));
        gas = Math.max(0.35f, file.aiThrottleMaximum() > 0.0f ? file.aiThrottleMaximum() : 1.0f);
        if (left > 1.0) {
            gas *= 0.55f;
        }
        if (trail != null && !halts) {
            // Slower where the way bends, as fast as it goes where it does not.
            gas = left > 0.5 && machine.getDeltaMovement().horizontalDistance() > 0.5 ? 0.0f : gas;
        } else if (far < Math.max(3.0, file.aiDestinationRadius() * 1.5) && !away && way != Way.RAM) {
            gas = 0.0f;
        }
        brake = gas == 0.0f;
        machine.pilot(mob, gas, yaw, 0.0f, brake, boosts && left < 0.5);
    }

    private void fly(Vec3 here) {
        Vec3 off = to.subtract(here);
        double flat = Math.hypot(off.x, off.z);
        float want = (float) Math.toDegrees(Math.atan2(-off.x, off.z));
        float up = (float) -Math.toDegrees(Math.atan2(off.y, Math.max(1.0, flat)));
        double fast = machine.getDeltaMovement().length() * 20.0;
        still = fast < 1.5 ? still + 1 : 0;
        if (still > 20 && way == Way.DIVE && b.now() >= frees) {
            // Its nose is against something: backs off, turns to where there is most room, then goes.
            airs(here, want, up, true);
            frees = b.now() + 70;
            still = 0;
            stalls++;
        } else if (b.now() >= frees && b.now() % 4 == 0) {
            airs(here, want, up, false);
        }
        if (b.now() < frees) {
            boolean back = frees - b.now() > 40;
            yaw = back ? machine.getYRot() : airYaw;
            pitch = back ? 0.0f : airPitch;
            machine.look(pitch);
            machine.pilot(mob, back ? -1.0f : 1.0f, yaw, 0.0f, false, false);
            return;
        }
        want = airYaw;
        up = airPitch;
        yaw = Mth.rotLerp(0.25f, yaw, want);
        pitch = Mth.lerp(0.2f, pitch, Math.clamp(up, -60.0f, 50.0f));
        if (way == Way.HOVER) {
            Brain.Known foe = b.target;
            float look = foe == null ? want : (float) Math.toDegrees(Math.atan2(-(foe.at.x - here.x), foe.at.z - here.z));
            double a = Math.toRadians(want - look);
            boolean near = flat < 4.0;
            machine.pilot(mob, near ? 0.0f : (float) Math.cos(a), look, near ? 0.0f : (float) -Math.sin(a), off.y > 1.5, off.y < -1.5);
            return;
        }
        machine.look(pitch);
        machine.pilot(mob, 1.0f, yaw, 0.0f, false, boosts);
    }

    /**
     * Looks about for the way with the most air in it that still leads more or less there.
     *
     * @param any whether every direction is as good as another
     */
    private void airs(Vec3 here, float want, float up, boolean any) {
        double look = 14.0 + machine.getDeltaMovement().length() * 20.0;
        double most = -1.0;
        float bestYaw = want, bestUp = up;
        for (int i = 0; i < 13; i++) {
            float off = (i + 1) / 2 * 28.0f * (i % 2 == 0 ? turn : -turn);
            for (float tilt : any ? new float[] {0.0f, -40.0f, 30.0f} : new float[] {up, up - 30.0f}) {
                tilt = Math.clamp(tilt, -60.0f, 45.0f);
                double free = air(here, want + off, tilt, look);
                double worth = any ? free - Math.abs(off) / 1800.0 : free * (1.1 + Math.cos(Math.toRadians(off))) - (tilt == up ? 0.0 : 0.05)
                        - Math.abs(Mth.wrapDegrees(want + off - airYaw)) / 1400.0;
                if (worth > most) {
                    most = worth;
                    bestYaw = want + off;
                    bestUp = tilt;
                }
                if (i == 0 && free >= 1.0 && !any) {
                    airYaw = bestYaw;
                    airPitch = bestUp;
                    return;
                }
            }
        }
        airYaw = bestYaw;
        airPitch = bestUp;
    }

    /** How much of a way is nothing but air, for the whole breadth of the machine. */
    private double air(Vec3 here, float yaw, float pitch, double far) {
        Vec3 way = Vec3.directionFromRotation(pitch, yaw);
        Vec3 side = Vec3.directionFromRotation(0.0f, yaw + 90.0f).scale(machine.getBbWidth() * 0.6);
        double least = 1.0;
        for (int s = -1; s <= 1 && least > 0.0; s++) {
            Vec3 from = here.add(side.scale(s)).add(0.0, 0.8, 0.0);
            least = Math.min(least, Paths.free(b.level(), from, from.add(way.scale(far))));
        }
        return least;
    }

    /** The way there that has nothing in it, as close to the wanted one as can be. */
    private float clear(Vec3 here, float want, float far) {
        for (int i = 0; i < 9; i++) {
            float off = (i + 1) / 2 * 24.0f * (i % 2 == 0 ? turn : -turn);
            Vec3 way = Vec3.directionFromRotation(0.0f, want + off);
            if (open(here, way, far)) {
                return want + off;
            }
        }
        return want;
    }

    private boolean open(Vec3 here, Vec3 way, float far) {
        double half = machine.getBbWidth() * 0.45;
        Vec3 side = new Vec3(-way.z, 0.0, way.x).scale(half);
        double knee = 1.4;
        for (int s = -1; s <= 1; s++) {
            Vec3 from = here.add(side.scale(s)).add(0.0, knee, 0.0);
            if (!Paths.clear(b.level(), from, from.add(way.scale(far)))) {
                return false;
            }
        }
        // And there has to be ground.
        Vec3 at = here.add(way.scale(Math.min(far, 7.0)));
        return Spots.ground(b.level(), mob, at.x, at.y, at.z, 3, machine.isFlyingVehicle() ? 8 : 5) != null;
    }
}
