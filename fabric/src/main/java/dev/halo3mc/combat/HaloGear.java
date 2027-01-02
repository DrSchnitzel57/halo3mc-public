package dev.halo3mc.combat;

import dev.halo3mc.HaloShields;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Blows;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Mounted;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.arms.Row;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Surfaces;
import dev.halo3mc.arms.Touches;
import dev.halo3mc.arms.Traverse;
import dev.halo3mc.arms.Wounds;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.physics.hull.HullCarrier;
import dev.halo3mc.physics.hull.HullPose;
import dev.halo3mc.physics.hull.HullSpec;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * A piece of equipment somebody let go of: Halo's own object with its own model, motions, effects, health and time to
 * live. It is tossed the way its files say, stands where it lands and does there what it is for until its time is up or
 * somebody shoots it to pieces.
 */
public final class HaloGear extends Entity implements Bodies.Framed, HullCarrier {
    private static final EntityDataAccessor<String> KIND = SynchedEntityData.defineId(HaloGear.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> DOWN = SynchedEntityData.defineId(HaloGear.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> SHIELD = SynchedEntityData.defineId(HaloGear.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<String> BROKEN = SynchedEntityData.defineId(HaloGear.class, EntityDataSerializers.STRING);
    /** Counts what it has shot, for whoever draws it. */
    private static final EntityDataAccessor<Integer> SHOTS = SynchedEntityData.defineId(HaloGear.class, EntityDataSerializers.INT);
    /** Whether whatever it does is happening to somebody right now. */
    private static final EntityDataAccessor<Boolean> BUSY = SynchedEntityData.defineId(HaloGear.class, EntityDataSerializers.BOOLEAN);

    /** How long its cover takes to unfold, ticks. */
    private static final int UNFOLDS = 10;
    /** How far off the ground a sentry hangs, blocks. */
    private static final double HANGS = 1.5;
    private static final double SEES = 36.0;

    private UUID owner;
    /** Ticks since it was made, and since it came to rest. */
    private int age;
    public int rested;
    private float health;
    private int sinceShield = 1000;
    private Wounds wounds;
    private boolean acted;
    private LivingEntity prey;
    private Mounted gun;
    private final Traverse turning = new Traverse();
    private int burst;

    public HaloGear(EntityType<? extends HaloGear> type, Level level) {
        super(type, level);
    }

    // ------------------------------------------------------------------ letting go of it

    /** Tosses one the way its files say. Returns null while they are not there. */
    public static HaloGear toss(ServerLevel level, LivingEntity who, String kind) {
        Body body = Arms.get().body("gear_" + kind);
        if (body == null) {
            return null;
        }
        Row spawn = Row.first(Arms.get().body("equipment_" + CARRIED.getOrDefault(kind, kind)), "gear", "spawner");
        Vec3 look = who.getLookAngle();
        Vec3 flat = look.multiply(1.0, 0.0, 1.0);
        flat = flat.lengthSqr() < 1.0e-6 ? Vec3.directionFromRotation(0.0f, who.getYRot()) : flat.normalize();
        double fast = (spawn == null ? 2.0 : spawn.number("spawn_velocity", 2.0f)) * Arms.BLOCKS;
        double out = (spawn == null ? 0.4 : spawn.number("spawn_radius", 0.4f)) * Arms.BLOCKS;
        HaloGear gear = new HaloGear(HaloEntities.GEAR, level);
        gear.entityData.set(KIND, kind);
        gear.entityData.set(SHIELD, body.shield);
        gear.health = Math.max(1.0f, body.vitality);
        gear.owner = who.getUUID();
        Vec3 from = who.getEyePosition().add(0.0, -0.45, 0.0);
        Vec3 at = from.add(flat.scale(out * 0.5));
        at = Paths.clear(level, from, from.add(flat.scale(out * 0.5 + 0.4))) ? at : from;
        gear.setPos(at.x, at.y, at.z);
        gear.setYRot(who.getYRot());
        gear.setDeltaMovement(look.scale(fast / 20.0).add(who.getKnownMovement().multiply(1.0, 0.0, 1.0)).add(0.0, 0.06, 0.0));
        if (kind.equals("auto_turret")) {
            gear.setPos(at.x, who.getY() + 0.8, at.z);
        }
        level.addFreshEntity(gear);
        return gear;
    }

    /** What the item is called by the kit where that differs from what it turns into. */
    private static final Map<String, String> CARRIED = Map.of("bubble_shield", "bubbleshield", "power_drainer", "powerdrain", "grav_lift", "gravlift");

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(KIND, "");
        b.define(DOWN, false);
        b.define(SHIELD, 0.0f);
        b.define(BROKEN, "");
        b.define(SHOTS, 0);
        b.define(BUSY, false);
    }

    public String kind() {
        return entityData.get(KIND);
    }

    /** Whether it stands where it belongs and does what it is for. */
    public boolean down() {
        return entityData.get(DOWN);
    }

    public boolean busy() {
        return entityData.get(BUSY);
    }

    public int shots() {
        return entityData.get(SHOTS);
    }

    public UUID owner() {
        return owner;
    }

    private Body body() {
        return Arms.get().body(hullId());
    }

    private Row mine() {
        return Row.first(body(), "gear", "proximity_mine");
    }

    /** Seconds from being let go until its time is up. */
    public float lasts() {
        Row mine = mine();
        float self = mine == null ? 0.0f : mine.number("self_destruct_time");
        return self > 0.0f ? self : kind().equals("auto_turret") ? 60.0f : 30.0f;
    }

    /** How far its middle is above what it stands on. */
    public double stands() {
        Body body = body();
        return body == null ? 0.1 : body.gear.number("stands", 0.08f) * Arms.BLOCKS;
    }

    private Entity whose() {
        return owner == null || !(level() instanceof ServerLevel s) ? null : s.getEntity(owner);
    }

    // ------------------------------------------------------------------ its body

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> what) {
        super.onSyncedDataUpdated(what);
        if (DOWN.equals(what) || KIND.equals(what)) {
            refreshDimensions();
        }
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        if (entityData == null || !down()) {
            return EntityDimensions.fixed(0.4f, 0.35f);
        }
        return switch (kind()) {
            case "bubble_shield" -> EntityDimensions.fixed(9.4f, 5.7f);
            case "deployable_cover" -> EntityDimensions.fixed(4.5f, 3.7f);
            case "auto_turret" -> EntityDimensions.fixed(0.9f, 0.9f);
            default -> EntityDimensions.fixed(0.7f, 0.7f);
        };
    }

    @Override
    public String hullId() {
        return "gear_" + kind();
    }

    @Override
    public boolean hullSolid() {
        return kind().equals("deployable_cover") && covers();
    }

    @Override
    public void hullPose(HullSpec spec, HullPose out) {
        out.setYaw(getX(), getY() + stands(), getZ(), getYRot());
    }

    /** Whether its shield is up. */
    public boolean covers() {
        return down() && rested >= UNFOLDS && shieldLeft() > 0.0f && !isRemoved();
    }

    @Override
    public float shieldLeft() {
        return entityData.get(SHIELD);
    }

    @Override
    public String regionState(String region) {
        if (kind().equals("deployable_cover") && region.equals("shield")) {
            return covers() ? "minor" : "drained";
        }
        return Wounds.read(entityData.get(BROKEN)).getOrDefault(region, "whole");
    }

    /** Whether shots from inside are kept in as well. */
    public boolean hollow() {
        return kind().equals("bubble_shield") && down();
    }

    private Frame frame;
    private boolean frameless;

    @Override
    public float reaches() {
        return frame == null ? -1.0f : frame.reach + (float) Math.abs(stands()) + 1.0f;
    }

    @Override
    public Frame frame(double[] origin) {
        if (frame == null && !frameless) {
            frame = Frame.of(hullId());
            frameless = frame == null;
        }
        origin[0] = getX();
        origin[1] = getY() + stands();
        origin[2] = getZ();
        if (frame != null) {
            frame.place(new Matrix4f().rotation(new Quaternionf().rotationY((float) Math.toRadians(180.0f - getYRot()))
                    .rotateX((float) Math.toRadians(-getXRot()))), true, m -> null);
        }
        return frame;
    }

    /** Whether one of these keeps apart what is at two points. */
    public static boolean between(Level level, Vec3 a, Vec3 b) {
        for (HaloGear g : level.getEntitiesOfClass(HaloGear.class, new AABB(a, b).inflate(1.0), g -> g.hollow() || g.covers())) {
            if (Bodies.meet(g, a, b, 0.0f) != null) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ as time goes by

    @Override
    public void tick() {
        super.tick();
        age++;
        if (!down()) {
            fall();
        } else {
            rested++;
            Hulls.track(this);
            if (kind().equals("deployable_cover") && (rested == UNFOLDS || !hullSolid())) {
                Hulls.refresh(this);
            }
            if (level() instanceof ServerLevel level) {
                work(level);
            } else if (kind().equals("grav_lift")) {
                lift(e -> e instanceof Player p && p.isLocalPlayer() || e.getControllingPassenger() instanceof Player q && q.isLocalPlayer());
            }
        }
        if (level() instanceof ServerLevel level && !isRemoved() && age >= lasts() * 20.0f) {
            spend(level, null);
        }
    }

    private void fall() {
        boolean floats = kind().equals("auto_turret");
        if (level().isClientSide()) {
            return;
        }
        setDeltaMovement(getDeltaMovement().add(0.0, floats ? 0.0 : -Arms.GRAVITY / 400.0, 0.0));
        double was = getDeltaMovement().horizontalDistanceSqr();
        move(MoverType.SELF, getDeltaMovement());
        if (floats) {
            setDeltaMovement(getDeltaMovement().scale(0.8));
            Vec3 floor = Vec3.ZERO;
            for (double d = 0.2; d < 4.0 && floor == Vec3.ZERO; d += 0.2) {
                if (!level().getBlockState(BlockPos.containing(getX(), getY() - d, getZ())).isAir()) {
                    floor = new Vec3(0.0, getY() - d, 0.0);
                }
            }
            if (floor != Vec3.ZERO) {
                setPos(getX(), getY() + (floor.y + HANGS - getY()) * 0.2, getZ());
            }
            if (age > 18) {
                land();
            }
            return;
        }
        if (horizontalCollision && was > 1.0e-4) {
            setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
        }
        if (onGround()) {
            setDeltaMovement(getDeltaMovement().multiply(0.35, 0.0, 0.35));
            if (getDeltaMovement().horizontalDistanceSqr() < 0.0025 || age > 60) {
                land();
            }
        } else if (age > 160) {
            land();
        }
        needsSync = true;
    }

    private void land() {
        setDeltaMovement(Vec3.ZERO);
        entityData.set(DOWN, true);
        refreshDimensions();
        needsSync = true;
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        Shots shots = Shots.of(level);
        Body body = body();
        Vec3 at = position().add(0.0, 0.05, 0.0);
        if (body != null) {
            shots.touched(body.surfaces, Touches.KNOCK_SMALL, Surfaces.of(level.getBlockState(BlockPos.containing(at.x, at.y - 0.2, at.z))), at,
                    new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, -1.0, 0.0));
            shots.heard(body.gear.path("activate_sound"), at.add(0.0, 0.4, 0.0));
        }
    }

    // ------------------------------------------------------------------ what each is for

    private void work(ServerLevel level) {
        Vec3 middle = position().add(0.0, stands(), 0.0);
        if (!acted) {
            acted = true;
            // What its own effect does to people around it; everybody who sees it plays the rest himself.
            Shots.of(level).act("objects/equipment/powerdrain/fx/active", kind().equals("power_drainer") ? this : null, middle, whose());
        }
        Body body = body();
        if (body != null && body.shield > 0.0f && shieldLeft() < body.shield && ++sinceShield > body.shieldAfter * 20.0f) {
            boolean was = shieldLeft() > 0.0f;
            entityData.set(SHIELD, Math.min(body.shield, shieldLeft() + body.shield / Math.max(0.05f, body.shieldSeconds * 20.0f)));
            if (!was) {
                Shots.of(level).wear(body.shieldBack, this, "", whose());
            }
        }
        switch (kind()) {
            case "bubble_shield" -> stop(level);
            case "regenerator" -> mend(level, middle);
            case "grav_lift" -> {
                boolean any = lift(e -> !(e instanceof Player));
                Shots.of(level).lift(shaft(), 0.12f);
                entityData.set(BUSY, any);
            }
            case "trip_mine" -> watch(level, middle);
            case "flare" -> dazzle(level, middle);
            case "radar_jammer" -> confuse(level);
            case "auto_turret" -> guard(level);
            default -> {
            }
        }
    }

    /** Minecraft's own arrows and the like stay on the side they came from. */
    private void stop(ServerLevel level) {
        for (Projectile p : level.getEntitiesOfClass(Projectile.class, getBoundingBox().inflate(2.0))) {
            Vec3 from = new Vec3(p.xo, p.yo, p.zo);
            if (from.distanceToSqr(p.position()) > 1.0e-6 && Bodies.meet(this, from, p.position(), 0.0f) != null) {
                p.discard();
            }
        }
    }

    private float zone(int number, float otherwise) {
        List<Row> zones = body() == null ? List.of() : body().gear.rows("zones");
        return (number < zones.size() ? zones.get(number).number("radius", otherwise) : otherwise) * Arms.BLOCKS;
    }

    private void mend(ServerLevel level, Vec3 middle) {
        float reach = zone(0, 2.2f);
        boolean any = false;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(middle, middle).inflate(reach), LivingEntity::isAlive)) {
            if (e.getBoundingBox().distanceToSqr(middle) > reach * reach) {
                continue;
            }
            any = true;
            if (e instanceof Player p) {
                HaloShields.mend(p.getUUID());
            } else if (e instanceof HaloMobEntity mob) {
                mob.mendShield();
            }
            if (rested % 10 == 0) {
                e.heal(1.0f);
            }
        }
        entityData.set(BUSY, any);
    }

    private AABB shaft() {
        Row zone = body() == null || body().gear.rows("zones").isEmpty() ? null : body().gear.rows("zones").getFirst();
        double wide = zone == null ? 1.2 : zone.number("radius", 0.4f) * Arms.BLOCKS;
        double top = zone == null ? 5.6 : (zone.pair("to", 2) + zone.number("radius", 0.4f)) * Arms.BLOCKS;
        return new AABB(getX() - wide, getY(), getZ() - wide, getX() + wide, getY() + top, getZ() + wide);
    }

    /** Throws up whatever steps in. Each side of the game does so for what it moves itself. */
    private boolean lift(java.util.function.Predicate<Entity> which) {
        Row kind = body() == null || body().gear.rows("zone_kinds").isEmpty() ? null : body().gear.rows("zone_kinds").getFirst();
        double gain = (kind == null ? 16.0 : kind.number("direction_acc", 16.0f)) * Arms.BLOCKS / 400.0;
        double most = (kind == null ? 4.0 : kind.number("direction_max_vel", 4.0f)) * Arms.BLOCKS / 20.0;
        boolean any = false;
        for (Entity e : level().getEntities(this, shaft(), e -> e.isAlive() && !e.isSpectator() && !(e instanceof HaloGear) && !e.isPassenger())) {
            any = true;
            if (!which.test(e)) {
                continue;
            }
            if (e instanceof HaloVehicleEntity v) {
                if (!level().isClientSide()) {
                    v.shove(new Vec3(0.0, Math.min(gain * 20.0, Math.max(0.0, most * 20.0 - v.getDeltaMovement().y * 20.0)), 0.0));
                }
                continue;
            }
            Vec3 v = e.getDeltaMovement();
            if (v.y < most) {
                e.setDeltaMovement(v.x, Math.min(most, Math.max(v.y, -0.2) + gain + Arms.GRAVITY / 400.0), v.z);
            }
            e.setOnGround(false);
            e.fallDistance = 0.0;
            e.needsSync = true;
        }
        return any;
    }

    private int alarmed;

    private void watch(ServerLevel level, Vec3 middle) {
        Row mine = mine();
        if (alarmed > 0) {
            if (--alarmed == 0) {
                spend(level, null);
            }
            return;
        }
        if (mine == null || age < mine.number("arm_time") * 20.0f) {
            return;
        }
        double fast = mine.number("trigger_velocity") * Arms.BLOCKS / 20.0;
        double near = zone(0, 0.75f);
        double far = zone(1, 1.75f);
        for (Entity e : level.getEntities(this, new AABB(middle, middle).inflate(far + 1.0), e -> e.isAlive() && !e.isSpectator()
                && (e instanceof LivingEntity || e instanceof HaloVehicleEntity) && !e.isPassenger())) {
            boolean machine = e instanceof HaloVehicleEntity;
            double reach = machine ? far : near;
            Vec3 speed = e instanceof Player p ? p.getKnownMovement() : new Vec3(e.getX() - e.xo, e.getY() - e.yo, e.getZ() - e.zo);
            if (e.getBoundingBox().distanceToSqr(middle) <= reach * reach && speed.lengthSqr() >= fast * fast) {
                alarmed = Math.max(1, Math.round(mine.number("trigger_time") * 20.0f));
                return;
            }
        }
    }

    private void dazzle(ServerLevel level, Vec3 middle) {
        if (rested % 5 != 0) {
            return;
        }
        double reach = 8.0 * Arms.BLOCKS;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(middle, middle).inflate(reach), LivingEntity::isAlive)) {
            if (e.position().distanceToSqr(middle) > reach * reach || !Paths.clear(level, middle.add(0.0, 0.5, 0.0), e.getEyePosition())) {
                continue;
            }
            if (e instanceof net.minecraft.world.entity.Mob mob) {
                mob.setTarget(null); // it sees nothing but the glare
            }
            if (e.hasEffect(MobEffects.INVISIBILITY)) {
                e.addEffect(new MobEffectInstance(MobEffects.GLOWING, 10, 0, false, false));
            }
        }
    }

    private void confuse(ServerLevel level) {
        if (rested % 20 != 0) {
            return;
        }
        for (HaloMobEntity mob : level.getEntitiesOfClass(HaloMobEntity.class, getBoundingBox().inflate(12.0))) {
            if (mob.getTarget() != null && mob.getTarget().getUUID().equals(owner)) {
                mob.setTarget(null);
            }
        }
    }

    // ------------------------------------------------------------------ the sentry

    /** Its own files give it a gun and a body; it turns after the nearest enemy it sees and burns him down. */
    private void guard(ServerLevel level) {
        if (gun == null) {
            gun = Mounted.on("gear_auto_turret", 0, 0, getRandom());
            if (gun == null) {
                return;
            }
        }
        Vec3 eye = position().add(0.0, 0.4, 0.0);
        if (rested % 6 == 0 || prey != null && !prey.isAlive()) {
            prey = null;
            double least = SEES * SEES;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(eye, eye).inflate(SEES), LivingEntity::isAlive)) {
                double far = e.distanceToSqr(this);
                if (far < least && enemy(e) && Paths.clear(level, eye, e.getEyePosition().subtract(0.0, 0.3, 0.0))) {
                    least = far;
                    prey = e;
                }
            }
        }
        Vec3 want = prey == null ? Vec3.directionFromRotation(0.0f, getYRot() + 1.5f)
                : prey.getEyePosition().subtract(0.0, 0.35, 0.0).subtract(eye).normalize();
        if (turning.way() == null) {
            turning.set(Vec3.directionFromRotation(getXRot(), getYRot()));
        }
        Vec3 way = turning.turn(want, new Traverse.Motor(3.0f, 14.0f), 0.05f);
        setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        setXRot((float) -Math.toDegrees(Math.asin(Math.clamp(way.y, -1.0, 1.0))));
        burst = burst <= -10 ? 24 : burst - 1;
        boolean fire = prey != null && way.dot(want) > 0.995 && burst > 0;
        Entity who = whose();
        int n = gun.tick(level, who == null ? this : who, this, fire, new Mounted.Aim() {
            @Override
            public Vec3 from(Arms.Barrel barrel, int shot) {
                return eye.add(way.scale(0.55));
            }

            @Override
            public Vec3 way(Vec3 from) {
                return way;
            }
        }, prey);
        if (n > 0) {
            entityData.set(SHOTS, shots() + n);
        }
    }

    private boolean enemy(LivingEntity e) {
        if (e.getUUID().equals(owner)) {
            return false;
        }
        Entity who = whose();
        if (e instanceof Player p) {
            return dev.halo3mc.match.Matches.foes(p, who) || who instanceof HaloMobEntity mob && mob.canAttack(p);
        }
        return who instanceof HaloMobEntity mob ? mob.canAttack(e) && mob.mayStrikeVictim(e) : HaloEquipment.turretHostileAuto(e);
    }

    // ------------------------------------------------------------------ the end of it

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (isRemoved() || amount <= 0.0f || body() == null) {
            return false;
        }
        if (!(source instanceof Blow blow)) {
            health -= amount / Arms.HEALTH;
            if (health <= 0.0f) {
                spend(level, null);
            }
            return true;
        }
        Wounds w = wounds();
        boolean up = shieldLeft() > 0.0f && blow.skin.material() != null && !blow.skin.name().startsWith("hard_metal");
        Wounds.Harm harm = w.take(blow, up ? shieldLeft() : 0.0f, 1.0f);
        Shots shots = Shots.of(level);
        if (harm.shield > 0.0f) {
            sinceShield = 0;
            entityData.set(SHIELD, harm.shieldBroke ? 0.0f : Math.max(0.0f, shieldLeft() - harm.shield));
            if (harm.shieldBroke) {
                shots.wear(body().shieldGone, this, "", blow.getEntity());
            }
        }
        health -= harm.body;
        if (harm.kills || health <= 0.0f) {
            spend(level, blow);
        }
        entityData.set(BROKEN, w.text());
        return true;
    }

    private Wounds wounds() {
        if (wounds == null) {
            wounds = new Wounds(body(), Math.max(1.0f, body().vitality));
        }
        return wounds;
    }

    /** It is over: whatever its files say happens then. */
    private void spend(ServerLevel level, Blow last) {
        if (isRemoved()) {
            return;
        }
        Shots shots = Shots.of(level);
        Entity by = last != null && last.getEntity() != null ? last.getEntity() : whose();
        Wounds.Harm harm = wounds().die(last, true);
        boolean blew = harm.then.stream().anyMatch(c -> !c.hurt.isEmpty());
        Wounds.play(shots, this, harm, by);
        Row mine = mine();
        String blast = mine == null ? "" : mine.path("explosion_damage_effect");
        if (!blew && !blast.isEmpty()) {
            shots.blast(by, Arms.get().hurts.get(blast), position().add(0.0, stands(), 0.0), this, 1.0f, e -> true);
        }
        discard();
    }

    @Override
    public void onRemoval(RemovalReason reason) {
        super.onRemoval(reason);
        Hulls.refresh(this);
    }

    // ------------------------------------------------------------------ an entity like any other

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith(Entity other) {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double far) {
        return far < 160.0 * 160.0;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        out.putString("Kind", kind());
        out.putInt("Age", age);
        out.putBoolean("Down", down());
        out.putFloat("Shield", shieldLeft());
        out.putFloat("Health", health);
        if (owner != null) {
            out.putString("Owner", owner.toString());
        }
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        entityData.set(KIND, in.getStringOr("Kind", ""));
        age = in.getIntOr("Age", 0);
        entityData.set(DOWN, in.getBooleanOr("Down", false));
        entityData.set(SHIELD, in.getFloatOr("Shield", 0.0f));
        health = in.getFloatOr("Health", 1.0f);
        rested = down() ? UNFOLDS : 0;
        try {
            String text = in.getStringOr("Owner", "");
            owner = text.isEmpty() ? null : UUID.fromString(text);
        } catch (IllegalArgumentException ignored) {
            owner = null;
        }
    }
}
