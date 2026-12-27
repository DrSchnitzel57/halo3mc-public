package dev.halo3mc.physics;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.combat.HaloWeaponItem;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * How a Spartan runs, stops, jumps and falls: Halo 3's own speeds from its rules, in its own way. On the ground he
 * gathers and loses speed at a fixed rate; in the air he keeps what he has and can only lean on it. Sprinting,
 * potions, ice, soul sand and the rest of Minecraft still count, on top.
 *
 * <p>Water, ladders, elytra, creative flight and everything ridden are Minecraft's.</p>
 */
public final class HaloChiefMovement {
    /** Off for comparing with vanilla. */
    public static final boolean ENABLED = !Boolean.getBoolean("halo3mc.disableChiefMovement");
    private static final double TICK = 0.05;
    /** What vanilla's sneaking leaves of the keys, and the walking speed all its bonuses multiply. */
    private static final double SNEAKING = 0.3;
    private static final double WALKING = 0.1;
    private static final double JUMPING = 0.42;
    /** What vanilla pulls everybody down with; whatever makes that more or less does so for a Spartan. */
    private static final double WEIGHT = 0.08;
    /** Friction of ordinary ground. */
    private static final double FIRM = 0.6;

    /** Speeds in blocks a tick, gains in blocks a tick each tick. */
    public record Pace(double forward, double back, double side, double gain, double sneakForward, double sneakBack, double sneakSide,
                       double sneakGain, double airGain, double jump, double gravity) {
        /** From Halo's units a second. */
        static Pace of(double forward, double back, double side, double gain, double sneakForward, double sneakBack, double sneakSide,
                       double sneakGain, double airGain, double jump) {
            double v = Arms.BLOCKS * TICK;
            double a = v * TICK;
            return new Pace(forward * v, back * v, side * v, gain * a, sneakForward * v, sneakBack * v, sneakSide * v, sneakGain * a,
                    airGain * a, jump * v, Arms.GRAVITY * TICK * TICK);
        }

        /** What Halo 3's files say, for when they are not there. */
        static final Pace USUAL = of(2.25, 2.0, 2.0, 9.6, 0.9, 0.65, 0.6, 4.8, 1.05, 3.08);
    }

    private static Arms from;
    private static Pace pace = Pace.USUAL;

    private HaloChiefMovement() {
    }

    public static Pace pace() {
        Arms arms = Arms.get();
        if (arms != from) {
            from = arms;
            var r = arms.rules.in("moving");
            Arms.Body body = arms.body("player_spartan");
            float jump = body == null ? 0.0f : body.unit.number("jump_velocity");
            pace = r.number("run_forward") <= 0.0f ? Pace.USUAL : Pace.of(r.number("run_forward"), r.number("run_backward"),
                    r.number("run_sideways"), r.number("run_acceleration"), r.number("sneak_forward"), r.number("sneak_backward"),
                    r.number("sneak_sideways"), r.number("sneak_acceleration"), r.number("airborne_acceleration"),
                    jump <= 0.0f ? 3.08 : jump);
        }
        return pace;
    }

    /** Whether he moves Halo's way right now. */
    public static boolean appliesTo(Player player) {
        return ENABLED && player != null && HaloSpartanMode.isOn(player) && !player.isSpectator() && !player.getAbilities().flying
                && !player.isPassenger() && !player.isInWater() && !player.isInLava() && !player.onClimbable() && !player.isFallFlying()
                && !player.isAutoSpinAttack() && !player.hasEffect(MobEffects.LEVITATION) && !player.hasEffect(MobEffects.SLOW_FALLING);
    }

    /**
     * His velocity along the ground a tick later.
     *
     * @param ahead   the forward key, -1 to 1
     * @param left    the sideways keys, left being 1
     * @param haste   how much faster than usual he is, from sprinting, potions and what he carries
     * @param slip    friction of what he stands on, 0.6 for ordinary ground
     */
    public static Vec3 along(Pace p, Vec3 now, double yaw, double ahead, double left, boolean ground, boolean sneaking, double haste,
                             double slowAhead, double slowAside, double slip) {
        double length = Math.hypot(ahead, left);
        if (length > 1.0) {
            ahead /= length;
            left /= length;
            length = 1.0;
        }
        double sin = Math.sin(Math.toRadians(yaw));
        double cos = Math.cos(Math.toRadians(yaw));
        if (ground) {
            double f = ahead * (ahead > 0.0 ? sneaking ? p.sneakForward : p.forward : sneaking ? p.sneakBack : p.back) * haste * slowAhead;
            double s = left * (sneaking ? p.sneakSide : p.side) * haste * slowAside;
            double x = s * cos - f * sin - now.x;
            double z = f * cos + s * sin - now.z;
            double change = Math.hypot(x, z);
            double grip = Math.min(1.0, FIRM * FIRM * FIRM / (slip * slip * slip));
            double most = (sneaking ? p.sneakGain : p.gain) * Math.max(1.0, haste) * grip;
            double part = change <= most ? 1.0 : most / change;
            return new Vec3(now.x + x * part, now.y, now.z + z * part);
        }
        if (length < 1.0e-4) {
            return now;
        }
        double x = now.x + (left * cos - ahead * sin) * p.airGain;
        double z = now.z + (ahead * cos + left * sin) * p.airGain;
        double before = Math.hypot(now.x, now.z);
        double after = Math.hypot(x, z);
        double most = Math.max(before, p.forward * haste);
        double part = after <= most ? 1.0 : most / after;
        return new Vec3(x * part, now.y, z * part);
    }

    /** Whoever moves along something just now, for each side. */
    private static final Player[] PASSING = new Player[2];
    /** How squarely one has to walk at a block to climb it, as the sine of the angle to its side. */
    private static final double SQUARELY = 0.5;

    /** How high he can step up, for a move that is going on now: whoever only brushes against a block slides along it. */
    public static float stride(Player player, float usual) {
        return PASSING[player.level().isClientSide() ? 0 : 1] == player ? Math.min(usual, 0.6f) : usual;
    }

    private static boolean passes(Player player, Vec3 v) {
        double fast = Math.hypot(v.x, v.z);
        if (fast < 1.0e-3) {
            return false;
        }
        Vec3 got = Entity.collideBoundingBox(player, new Vec3(v.x, 0.0, v.z), player.getBoundingBox(), player.level(), java.util.List.of());
        boolean x = Math.abs(got.x - v.x) > 1.0e-6, z = Math.abs(got.z - v.z) > 1.0e-6;
        return x != z && Math.abs(x ? v.x : v.z) < fast * SQUARELY;
    }

    /** One tick of walking or falling, in place of vanilla's. */
    public static void travel(Player player, Vec3 keys) {
        Pace p = pace();
        boolean ground = player.onGround();
        double slip = FIRM;
        if (ground) {
            slip = player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement()).getBlock().getFriction();
        }
        boolean sneaking = player.isCrouching() || player.isVisuallyCrawling();
        double sneak = sneaking ? player.getAttributeValue(Attributes.SNEAKING_SPEED) : 1.0;
        double haste = player.getAttributeValue(Attributes.MOVEMENT_SPEED) / WALKING * (sneaking ? sneak / SNEAKING : 1.0);
        double ahead = keys.z / 0.98 / Math.max(0.05, sneak);
        double left = keys.x / 0.98 / Math.max(0.05, sneak);
        double slowAhead = 1.0;
        double slowAside = 1.0;
        if (player.getMainHandItem().getItem() instanceof HaloWeaponItem w && w.gun() != null) {
            slowAhead -= w.gun().slowsForward;
            slowAside -= w.gun().slowsSideways;
        }
        Vec3 v = along(p, player.getDeltaMovement(), player.getYRot(), ahead, left, ground, sneaking, haste, slowAhead, slowAside, slip);
        boolean standing = ground && v.y <= 0.0;
        // Halfway between the speed at the start of this tick and at its end, which is as far as he really falls in it.
        double gravity = p.gravity * player.getAttributeValue(Attributes.GRAVITY) / WEIGHT;
        double down = standing ? -0.0784 : v.y - gravity * 0.5;
        player.setDeltaMovement(v.x, down, v.z);
        int side = player.level().isClientSide() ? 0 : 1;
        PASSING[side] = ground && passes(player, v) ? player : null;
        player.move(MoverType.SELF, player.getDeltaMovement());
        PASSING[side] = null;
        Vec3 after = player.getDeltaMovement();
        double next = standing || after.y != down ? after.y - gravity : v.y - gravity;
        if (player.level().isClientSide() && !player.level().hasChunkAt(player.blockPosition())) {
            next = 0.0;
        }
        player.setDeltaMovement(after.x, Math.max(next, -3.5), after.z);
    }

    /** What to make of vanilla's jump, which counts everything that helps or hinders one. */
    public static float jump(float vanilla) {
        return (float) (vanilla * pace().jump / JUMPING);
    }
}
