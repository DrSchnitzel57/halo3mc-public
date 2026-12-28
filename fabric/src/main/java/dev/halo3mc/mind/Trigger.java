package dev.halo3mc.mind;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Grenades;
import dev.halo3mc.mind.Minds.Pattern;
import dev.halo3mc.mind.Minds.Span;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * One fighter's finger on one trigger, by the firing patterns of his own file.
 *
 * <p>A burst starts beside its target and sweeps across it; between two bursts he takes a breath. The longer
 * he has fired at somebody, the closer his hand comes from the clumsy pattern to the deadly one. How close it
 * gets depends on the difficulty.</p>
 */
public class Trigger {
    /** For weapons his file says nothing about. */
    private static final Pattern PLAIN = new Pattern(0.0f, 0.75f, 0.5f, 0.6f, 0.35f, new Span(0.6f, 1.2f), 0.35f, new Span(0.4f, 1.1f),
            new Span(1.0f, 2.0f), 0.0f, 1.0f, 0.015f, 0.05f);

    public final Arms.Weapon def;
    /** What his file says about the weapon; null when it says nothing. */
    public final Minds.Weapon habits;
    private final List<Pattern> patterns;
    protected final RandomSource random;

    private Entity at;
    private float held;
    private float burst;
    private float length;
    private float pause;
    private float sinceShot = 10.0f;
    private float special;
    private float sinceSpecial;
    private Vec3 off = Vec3.ZERO;
    private Vec3 drift = Vec3.ZERO;
    private Vec3 began = Vec3.ZERO;
    private Pattern now = PLAIN;
    protected Vec3 way;

    public Trigger(Minds.Mind mind, Arms.Weapon def, RandomSource random) {
        this.def = def;
        this.random = random;
        habits = mind.weapon(def.path);
        List<Pattern> own = mind.firing(def.path);
        patterns = own.isEmpty() ? List.of(PLAIN) : own;
    }

    /** From 0 to 1: how good his hand is by now. */
    public float skill(HaloDifficulty tier) {
        if (habits == null) {
            return tier == HaloDifficulty.LEGENDARY ? 1.0f : tier == HaloDifficulty.HEROIC ? 0.6f : 0.25f;
        }
        Span bounds = switch (tier) {
            case LEGENDARY -> habits.legendaryAccuracyBounds();
            case HEROIC -> habits.heroicAccuracyBounds();
            default -> habits.normalAccuracyBounds();
        };
        float time = switch (tier) {
            case LEGENDARY -> habits.legendaryAccuracyTime();
            case HEROIC -> habits.heroicAccuracyTime();
            default -> habits.normalAccuracyTime();
        };
        return bounds.at(time <= 0.0f ? 1.0f : held / time);
    }

    public Pattern pattern(HaloDifficulty tier) {
        return patterns.size() == 1 ? patterns.getFirst() : patterns.get(0).mix(patterns.get(1), skill(tier));
    }

    public boolean bursting() {
        return burst > 0.0f;
    }

    /** Where he points; null when there is nobody. */
    public Vec3 way() {
        return way;
    }

    /** Share of its damage the weapon does in his hands. */
    public float harm() {
        return now.weaponDamageModifier() > 0.0f ? now.weaponDamageModifier() : 1.0f;
    }

    /** Which way one shot really goes. */
    public Vec3 stray(Vec3 way) {
        float error = Math.min(now.projectileError(), now.maximumErrorAngle() > 0.0f ? now.maximumErrorAngle() : 1.0f);
        return error <= 0.0f ? way : Flight.astray(way, error, random.nextFloat(), random.nextFloat());
    }

    /** A shot left the barrel. */
    public void shot() {
        sinceShot = 0.0f;
    }

    /** Takes his finger off. */
    public void rest() {
        burst = 0.0f;
        special = 0.0f;
        way = null;
        at = null;
        held = 0.0f;
    }

    /**
     * Some time passes.
     *
     * @param may   whether he is free to fire
     * @param point where he takes his target to be: somewhere on its body, or where he last saw it
     * @return whether the trigger is down
     */
    public boolean step(float dt, HaloDifficulty tier, Vec3 from, Entity target, Vec3 point, boolean may) {
        Minds.Level level = Minds.get().level(tier);
        sinceShot += dt;
        sinceSpecial += dt;
        if (target == null) {
            rest();
            return false;
        }
        if (target != at) {
            at = target;
            held = 0.0f;
            burst = 0.0f;
            float wait = habits == null ? 0.2f + random.nextFloat() : habits.firstBurstDelayTime().roll(random);
            pause = Math.max(0.05f, wait * (level.newTargetDelay() > 0.0f ? level.newTargetDelay() : 1.0f));
        }
        now = pattern(tier);
        if (special > 0.0f) {
            special -= dt;
            way = point(from, target, point, tier);
            return special > 0.0f;
        }
        if (burst > 0.0f) {
            burst -= dt;
            held += dt;
            way = point(from, target, point, tier);
            if (burst <= 0.0f || !may) {
                burst = 0.0f;
                pause = Math.max(0.05f, now.burstSeparation().roll(random) * (level.burstSeparation() > 0.0f ? level.burstSeparation() : 1.0f));
                return false;
            }
            return now.rateOfFire() <= 0.0f || sinceShot + dt * 0.5f >= 1.0f / now.rateOfFire();
        }
        pause -= dt;
        way = point(from, target, point, tier);
        if (!may || pause > 0.0f) {
            return false;
        }
        if (overcharges(level, target)) {
            return true;
        }
        begin(from, point);
        way = point(from, target, point, tier);
        return true;
    }

    private void begin(Vec3 from, Vec3 point) {
        length = Math.max(0.051f, now.burstDuration().roll(random));
        burst = length;
        began = point;
        off = Vec3.ZERO;
        drift = Vec3.ZERO;
        float radius = now.burstOriginRadius();
        if (radius <= 0.0f || def.barrels.isEmpty()) {
            return;
        }
        Vec3 ahead = point.subtract(from).normalize();
        Vec3 side = ahead.cross(new Vec3(0.0, 1.0, 0.0)).normalize();
        Vec3 up = side.cross(ahead);
        double turn = (random.nextBoolean() ? 0.0 : Math.PI) + (random.nextFloat() * 2.0f - 1.0f) * now.burstOriginAngle();
        off = side.scale(Math.cos(turn) * radius).add(up.scale(Math.sin(turn) * radius));
        double back = turn + Math.PI + (random.nextFloat() * 2.0f - 1.0f) * now.burstReturnAngle();
        double fast = now.burstReturnLength().roll(random) / length;
        if (now.burstAngularVelocity() > 0.0f) {
            fast = Math.min(fast, now.burstAngularVelocity() * point.distanceTo(from));
        }
        drift = side.scale(Math.cos(back) * fast).add(up.scale(Math.sin(back) * fast));
    }

    /** A plasma pistol held until it glows. */
    private boolean overcharges(Minds.Level level, Entity target) {
        if (habits == null || !habits.specialFireMode().equals("overcharge") || habits.specialFireSituation().equals("never")
                || def.triggers.isEmpty() || def.triggers.getFirst().pull != Arms.Pull.CHARGE) {
            return false;
        }
        if (sinceSpecial < habits.specialFireDelay() * Math.max(1.0f, level.specialFireDelay())
                || random.nextFloat() >= Math.max(habits.specialFireChance(), level.overchargeChance())) {
            return false;
        }
        sinceSpecial = 0.0f;
        special = def.triggers.getFirst().chargeSeconds + 0.3f;
        pause = now.burstSeparation().roll(random);
        return true;
    }

    /** Where to point, ahead of somebody who runs, and up in the air for what falls on its way. */
    private Vec3 point(Vec3 from, Entity target, Vec3 point, HaloDifficulty tier) {
        float gone = length - burst;
        Vec3 goal = burst > 0.0f ? began.lerp(point, Math.clamp(now.targetTracking(), 0.0f, 1.0f)).add(off).add(drift.scale(gone)) : point;
        if (habits != null && habits.is("aim_at_feet") && target instanceof LivingEntity one) {
            goal = goal.subtract(0.0, Math.max(0.0, Bodies.middle(one) - 0.2), 0.0);
        }
        Arms.Round round = def.barrels.isEmpty() ? null : Arms.get().rounds.get(def.barrels.getFirst().round);
        if (round != null && !round.instant()) {
            double fast = Math.max(5.0, round.overall(goal.distanceTo(from)) * (tier == HaloDifficulty.LEGENDARY ? round.botSpeedLegendary : round.botSpeed));
            Vec3 moved = target instanceof Player p ? p.getKnownMovement() : target.getDeltaMovement();
            double seconds = Math.min(2.0, goal.distanceTo(from) / fast);
            goal = goal.add(moved.multiply(1.0, target.onGround() ? 0.0 : 0.5, 1.0).scale(20.0 * seconds * now.targetLeading()));
            if (round.gravity > 0.0f) {
                return Grenades.arc(from, goal, fast, round.gravity);
            }
        }
        Vec3 line = goal.subtract(from);
        return line.lengthSqr() < 1.0e-6 ? target.getLookAngle() : line.normalize();
    }
}
