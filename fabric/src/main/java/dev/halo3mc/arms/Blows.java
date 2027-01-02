package dev.halo3mc.arms;

import dev.halo3mc.HaloDestruction;
import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Arms.Skin;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.match.Matches;
import dev.halo3mc.physics.hull.HullCarrier;
import dev.halo3mc.physics.hull.HullSpec;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Lets Halo's blows land: on one thing, or on everything around. */
public final class Blows {
    private Blows() {
    }

    /**
     * One blow on one thing.
     *
     * @param what  what carried it: the shooter again, or something in between
     * @param who   whose doing it is
     * @param share how strong it is, 0 to 1 of the way from its least to its most
     * @param scale more or less than that, for pairs
     * @return whether it did anything
     */
    public static boolean strike(ServerLevel level, Entity what, Entity who, Hurt hurt, float share, float scale,
                                 Flight.Contact on, Vec3 way) {
        if (hurt == null || on.entity() == null) {
            return false;
        }
        Skin skin = Bodies.skin(on.entity(), on.skin());
        if (on.material() != null && Bodies.of(on.entity()) == null) {
            skin = new Skin(skin.name(), on.material(), skin.section());
        }
        Vec3 along = way.lengthSqr() < 1e-9 ? on.normal().scale(-1.0) : way.normalize();
        Blow blow = new Blow(level, what, who, hurt, hurt.points(share) * scale, skin, on.at(), along, true);
        boolean done = land(level, on, blow);
        push(on.entity(), along, hurt.shove, false);
        return done;
    }

    /** A blow with a gun, a fist or a blade. From behind it is over at once. */
    public static boolean swing(ServerLevel level, Entity who, Hurt hurt, Flight.Contact on, Vec3 way) {
        return swing(level, who, hurt, 1.0f, on, way);
    }

    private static boolean swing(ServerLevel level, Entity who, Hurt hurt, float scale, Flight.Contact on, Vec3 way) {
        Skin skin = Bodies.skin(on.entity(), on.skin());
        Vec3 along = way.normalize();
        Blow blow = new Blow(level, who, who, hurt, hurt.points(1.0f) * scale, skin, on.at(), along, true);
        blow.behind = (who instanceof Player || who instanceof dev.halo3mc.match.Rival) && hurt.side.equals("lethal_to_the_unsuspecting") && fromBehind(on.entity(), along);
        boolean done = land(level, on, blow);
        push(on.entity(), along, hurt.shove, true);
        return done;
    }

    /** One of Halo's own creatures lays hands on somebody: with its blade, its claws or the butt of its gun. */
    public static boolean claw(ServerLevel level, LivingEntity who, Entity victim) {
        Arms arms = Arms.get();
        Body body = Bodies.of(who);
        String id = who instanceof HaloMobEntity mob ? mob.weaponId() : "";
        Arms.Weapon held = id == null || id.isEmpty() ? Guns.of(who.getMainHandItem()) : arms.weapon(id);
        Vec3 way = victim.position().add(0.0, victim.getBbHeight() * 0.6, 0.0).subtract(who.getEyePosition()).normalize();
        Hurt hurt = held != null && held.blade() ? arms.hurts.get(held.swings[0].hurt()) : null;
        if (hurt == null && body != null) {
            hurt = arms.hurts.get(body.unit.path("melee_damage"));
        }
        float scale = 1.0f;
        if (hurt == null && who instanceof HaloMobEntity mob) {
            // Halo gives its smallest no fists of their own; the one it does give some hits like this. A Spartan's
            // blow, which is what their guns name, would be the end of anybody.
            hurt = arms.hurts.get("objects/characters/bugger/damage_effects/bugger_melee");
            scale = mob.faction() == dev.halo3mc.entity.HaloFactions.FLOOD_INFECTION ? 0.1f : 1.0f; // it feeds on whom it holds instead
        }
        if (hurt == null) {
            hurt = arms.hurts.get("objects/weapons/damage_effects/strike_melee");
        }
        if (hurt == null) {
            return false;
        }
        Vec3 at = victim.getBoundingBox().getCenter();
        Skin skin = Bodies.whole(victim);
        Body struck = Bodies.of(victim);
        return swing(level, who, hurt, scale, new Flight.Contact(0.0, at, way.scale(-1.0), struck != null && Bodies.shielded(victim, struck, skin)
                ? struck.shieldMaterial : skin.material(), victim, "", "", null, false), way);
    }

    /** Something small and nasty does what its own file says to whoever it hangs on to. */
    public static boolean bite(ServerLevel level, LivingEntity who, Entity victim, Hurt hurt, Vec3 way) {
        if (hurt == null) {
            return false;
        }
        Skin skin = Bodies.whole(victim);
        Body struck = Bodies.of(victim);
        return swing(level, who, hurt, 1.0f, new Flight.Contact(0.0, victim.getBoundingBox().getCenter(), way.scale(-1.0),
                struck != null && Bodies.shielded(victim, struck, skin) ? struck.shieldMaterial : skin.material(), victim, "", "", null, false), way);
    }

    /** Whether something looks away from where a blow comes from. */
    public static boolean fromBehind(Entity victim, Vec3 way) {
        if (!(victim instanceof LivingEntity)) {
            return false;
        }
        double angle = Math.toRadians(Bodies.facing(victim, 1.0f));
        double flat = Math.sqrt(way.x * way.x + way.z * way.z);
        return flat > 1e-3 && (-Math.sin(angle) * way.x + Math.cos(angle) * way.z) / flat > 0.55;
    }

    /** Hands a blow to whatever it struck, in Minecraft's own numbers. */
    private static boolean land(ServerLevel level, Flight.Contact on, Blow blow) {
        Entity victim = on.entity();
        if (blow.points <= 0.0f && !blow.hurt.flags.contains("infection_form_pop")) {
            return false;
        }
        float amount = Matches.even(level) ? Matches.scaled(level, blow.getEntity(), victim, blow.points * Arms.HEALTH)
                : HaloDifficulty.scaled(level, blow.getEntity(), victim, blow.points * Arms.HEALTH);
        if (amount <= 0.0f && blow.points > 0.0f) {
            return false;
        }
        if (blow.behind && victim instanceof LivingEntity living && !(victim instanceof Bodies.Wounded)) {
            float all = living.getHealth() + living.getAbsorptionAmount() + (victim instanceof Player p
                    && Bodies.of(p) != null ? dev.halo3mc.HaloShields.raw(p.getUUID()) * Arms.HEALTH : 0.0f);
            return victim.hurtServer(level, blow, living.getMaxHealth() <= 40.0f ? all * 4.0f + amount : amount * 3.0f);
        }
        if (victim instanceof Bodies.Wounded || victim instanceof Player && Bodies.of(victim) != null) {
            return victim.hurtServer(level, blow, amount);
        }
        amount *= Arms.get().share(blow.hurt, blow.skin.material());
        if (amount <= 0.0f) {
            return false;
        }
        if (victim instanceof LivingEntity living && blow.toTheHead(null)) {
            amount = living.getMaxHealth() <= 40.0f ? Math.max(amount, living.getHealth() * 4.0f) : amount * 3.0f;
        }
        return victim.hurtServer(level, blow, amount);
    }

    /** Throws something about. */
    public static void push(Entity e, Vec3 way, double speed, boolean lift) {
        if (speed <= 0.0 || e instanceof HaloVehicleEntity || e instanceof HaloScarab || e.isPassenger()) {
            return;
        }
        double resist = e instanceof LivingEntity l
                ? l.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE) : 0.0;
        double fast = speed / 20.0 * (1.0 - Math.min(1.0, resist)) * (lift && dev.halo3mc.combat.Skulls.on(e.level(), dev.halo3mc.combat.Skulls.Skull.COWBELL) ? 3.0 : 1.0);
        if (fast < 0.004) {
            return;
        }
        e.push(way.x * fast, lift ? Math.max(way.y * fast, fast * 0.45) : Math.max(0.0, way.y * fast), way.z * fast);
        e.syncVelocity = true;
    }

    /**
     * Everything around a point feels a blast.
     *
     * @param except what has had its share already
     * @param which  who can be hurt by it at all
     */
    public static void blast(ServerLevel level, Entity what, Entity who, Hurt hurt, Vec3 at, Entity except, float scale,
                             Predicate<Entity> which) {
        if (hurt == null || !hurt.wide()) {
            return;
        }
        float reach = Math.max(hurt.outer, hurt.spikeReach);
        Hulls hulls = Hulls.of(level);
        for (Entity e : level.getEntities((Entity) null, new AABB(at, at).inflate(reach + 0.5), e -> e != except
                && e.isAlive() && !e.isSpectator() && (e instanceof LivingEntity || e instanceof HaloVehicleEntity || e instanceof dev.halo3mc.combat.HaloGear)
                && !(e instanceof HaloScarab) && which.test(e))) {
            if (e == who && hurt.flags.contains("does_not_hurt_owner")) {
                continue;
            }
            boolean plated = e instanceof HullCarrier && hulls != null && hulls.bodyOf(e) != null;
            double far;
            if (plated) {
                double[] nearest = {Double.MAX_VALUE};
                hulls.near(e, at, reach, (part, d) -> nearest[0] = Math.min(nearest[0], Math.max(0.0, d)));
                far = nearest[0];
            } else if (e instanceof dev.halo3mc.combat.HaloGear) {
                far = Math.max(0.0, e.position().add(0.0, 0.3, 0.0).distanceTo(at) - 0.3);
            } else {
                AABB box = e.getBoundingBox();
                far = Math.sqrt(box.distanceToSqr(at));
            }
            if (far >= reach || !e.getBoundingBox().inflate(hurt.core).contains(at) && hidden(level, at, e)) {
                continue;
            }
            float points = hurt.pointsAt(far) * scale;
            Vec3 middle = e.position().add(0.0, e.getBbHeight() * 0.5, 0.0);
            Vec3 out = middle.subtract(at);
            out = out.lengthSqr() < 1e-4 ? new Vec3(0.0, 1.0, 0.0) : out.normalize();
            Blow blow = new Blow(level, what, who, hurt, points, Bodies.whole(e), at, out, false);
            land(level, new Flight.Contact(0.0, middle, out.scale(-1.0), blow.skin.material(), e, "", "", null, false), blow);
            float strength = hurt.outer <= hurt.inner ? 1.0f
                    : 1.0f - Math.clamp((float) ((far - hurt.inner) / (hurt.outer - hurt.inner)), 0.0f, 1.0f);
            if (e instanceof HaloVehicleEntity vehicle) {
                vehicle.blown(level, at, hurt.outer, hurt.shove / Arms.BLOCKS);
            } else {
                push(e, out, hurt.shove * (0.35 + 0.65 * strength), true);
            }
        }
        for (HaloScarab scarab : dev.halo3mc.scarab.Scarabs.in(level)) {
            if (scarab != except && which.test(scarab)) {
                scarab.blast(level, what, who, hurt, at, scale);
            }
        }
        float crater = Math.min(Math.max(hurt.inner, hurt.core), hurt.inner * 1.5f + 0.5f);
        if (!hurt.kind.startsWith("explosion") || hurt.category.equals("melee")) {
            return;
        }
        HaloDestruction.blast(level, at, crater, Math.clamp(hurt.most / 35.0f, 1.0f, 8.0f), who);
    }

    /** Whether walls keep a blast from reaching any part of something. */
    private static boolean hidden(ServerLevel level, Vec3 at, Entity e) {
        for (double share : new double[] {0.15, 0.5, 0.9}) {
            Vec3 to = e.position().add(0.0, e.getBbHeight() * share, 0.0);
            if (Paths.clear(level, at.add(to.subtract(at).normalize().scale(0.05)), to) && (e instanceof dev.halo3mc.combat.HaloGear
                    || !dev.halo3mc.combat.HaloGear.between(level, at.subtract(to.subtract(at).normalize().scale(0.06)), to))) {
                return false;
            }
        }
        return true;
    }

    /** What Halo's body of something is worth in all, in Halo points. */
    public static float vitality(LivingEntity e) {
        Body b = Bodies.of(e);
        return b == null ? e.getMaxHealth() / Arms.HEALTH : b.vitality;
    }
}
