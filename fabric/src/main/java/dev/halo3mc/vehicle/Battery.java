package dev.halo3mc.vehicle;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Mounted;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.arms.Traverse;
import dev.halo3mc.mind.Minds;
import dev.halo3mc.mind.Trigger;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A gun of a big machine that nobody sits at, such as a Phantom's chin gun or the one on a Scarab's back. Halo puts a
 * gunner of its own at each: how far he sees, how long his bursts are and how well he aims is in that one's file.
 */
public final class Battery {
    /** What Halo calls him. */
    private static final String GUNNER = "mounted_gun";
    /** Nobody needs a gun that shoots further than anybody sees. */
    private static final double FURTHEST = 150.0;

    /** The marker the gun is mounted at. */
    public final String mount;
    /** Which of the machine's guns it is, for its muzzles. */
    private final int number;
    private final Mounted gun;
    private final Trigger finger;
    private final Traverse turning = new Traverse();
    private final Traverse.Motor motor;
    private final double reach;
    private final double near;
    private LivingEntity prey;
    private int choose;

    private Battery(String mount, int number, Mounted gun, Minds.Mind mind, Traverse.Motor motor, ServerLevel level) {
        this.mount = mount;
        this.number = number;
        this.gun = gun;
        this.motor = motor;
        finger = new Trigger(mind, gun.gun.def, level.getRandom());
        reach = finger.habits == null ? 60.0 : Math.min(FURTHEST, finger.habits.maximumFiringRange());
        near = finger.habits == null ? 0.0 : finger.habits.minimumFiringRange();
        gun.gun.bottomless = true;
    }

    /**
     * The gun on a machine's mount.
     *
     * @param weapon its kit path
     * @return null while the files lack it
     */
    public static Battery of(ServerLevel level, String machine, String mount, int number, int slot, String weapon) {
        Arms.Weapon def = Arms.get().weapon(weapon);
        return def == null ? null : new Battery(mount, number, new Mounted(def, level.getRandom(), slot, 0), Minds.get().mind(GUNNER),
                Traverse.Motor.of(Frame.mounted(machine, mount)), level);
    }

    /** Where it points, or null before it was ever aimed. */
    public Vec3 way() {
        return turning.way();
    }

    /**
     * One tick of it; returns how many shots left it.
     *
     * @param frame where the machine's parts are, from {@code origin}
     * @param rest  where it points while there is nobody to shoot at
     * @param foe   whom it may shoot
     * @param may   whether it is to shoot at all
     */
    public int tick(ServerLevel level, Entity machine, Frame frame, double[] origin, Vec3 rest, Predicate<LivingEntity> foe, boolean may) {
        Arms.Barrel barrel = gun.gun.def.barrels.getFirst();
        Vec3 muzzle = Mounted.Aim.muzzle(frame, origin, number, barrel, gun.fired);
        if (muzzle == null) {
            return 0;
        }
        if (--choose <= 0 || prey != null && !foe.test(prey)) {
            choose = 10;
            prey = may ? choose(level, muzzle, foe) : null;
        }
        if (turning.way() == null) {
            turning.set(rest);
        }
        boolean on = finger.way() == null || turning.way().dot(finger.way()) > 0.99;
        Vec3 at = prey == null ? null : prey.position().add(0.0, prey.getBbHeight() * 0.55, 0.0);
        boolean pull = finger.step(0.05f, HaloDifficulty.current(level.getDifficulty()), muzzle, prey, at, on && !gun.gun.hot);
        Vec3 want = prey == null || finger.way() == null ? rest : finger.way();
        Vec3 way = turning.turn(want, motor, 0.05f);
        Vec3 goes = prey == null ? way : finger.stray(way);
        int shots = gun.tick(level, machine, machine, pull && prey != null, new Mounted.Aim() {
            @Override
            public Vec3 from(Arms.Barrel b, int shot) {
                Vec3 out = Mounted.Aim.muzzle(frame, origin, number, b, shot);
                return out == null ? muzzle : out;
            }

            @Override
            public Vec3 way(Vec3 from) {
                return goes;
            }
        }, prey);
        if (shots > 0) {
            finger.shot();
        }
        return shots;
    }

    /**
     * The same in somebody's own hands: it turns to what he points at, as fast as it can, and fires where it points.
     *
     * @param at   what lies under his crosshair, or null
     * @param pull whether he holds its trigger
     * @param low  how far down it reaches, and {@code high} how far up, in degrees
     */
    public int hold(ServerLevel level, LivingEntity by, Entity machine, Frame frame, double[] origin, Vec3 rest, Vec3 at, boolean pull, float low, float high) {
        Arms.Barrel barrel = gun.gun.def.barrels.getFirst();
        Vec3 muzzle = Mounted.Aim.muzzle(frame, origin, number, barrel, gun.fired);
        if (muzzle == null) {
            return 0;
        }
        prey = null;
        finger.rest();
        if (turning.way() == null) {
            turning.set(rest);
        }
        Vec3 want = at == null || at.distanceToSqr(muzzle) < 4.0 ? rest : at.subtract(muzzle).normalize();
        double flat = Math.hypot(want.x, want.z), up = Math.clamp(Math.atan2(want.y, flat), Math.toRadians(low), Math.toRadians(high));
        want = flat < 1.0e-4 ? rest : new Vec3(want.x / flat * Math.cos(up), Math.sin(up), want.z / flat * Math.cos(up));
        Vec3 goes = turning.turn(want, motor, 0.05f);
        // It loads up while the trigger is held and goes off by itself: the finger lets go for a moment then.
        boolean pulls = pull && !went;
        int shots = gun.tick(level, by, machine, pulls, new Mounted.Aim() {
            @Override
            public Vec3 from(Arms.Barrel b, int shot) {
                Vec3 out = Mounted.Aim.muzzle(frame, origin, number, b, shot);
                return out == null ? muzzle : out;
            }

            @Override
            public Vec3 way(Vec3 from) {
                return goes;
            }
        }, null);
        went = shots > 0;
        return shots;
    }

    private boolean went;

    private LivingEntity choose(ServerLevel level, Vec3 from, Predicate<LivingEntity> foe) {
        LivingEntity best = null;
        double least = reach * reach;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(from, from).inflate(reach), LivingEntity::isAlive)) {
            double far = e.distanceToSqr(from) * (e == prey ? 0.6 : 1.0);
            if (far < least && far > near * near && foe.test(e) && Paths.clear(level, from, e.getEyePosition())) {
                least = far;
                best = e;
            }
        }
        return best;
    }
}
