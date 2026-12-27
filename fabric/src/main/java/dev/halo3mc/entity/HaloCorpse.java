package dev.halo3mc.entity;

import dev.halo3mc.HaloFloodBehaviour;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloMotions.Mark;
import dev.halo3mc.motion.HaloMotions.Motion;
import java.util.List;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Where one of Halo's creatures lies dead.
 *
 * <p>The server only knows the spot, for the Infection Forms that look for one: the body goes through the
 * start of its own death motion, then slides and falls like a sack. How every limb falls is each player's
 * own affair ({@link dev.halo3mc.physics.loose.Ragdoll}), which starts from what is told here.</p>
 */
public final class HaloCorpse extends Entity {
    /** How long the dead stay when nobody needs the room. */
    private static final int LASTS = 20 * 150;
    private static final int MOST = 48;
    /** How a body slides over the ground. */
    private static final double RUBS = 0.8;
    /** Somebody thrown faster than this has no time for acting. */
    private static final double THROWN = 4.5;

    private static final EntityDataAccessor<Integer> DATA_OF = SynchedEntityData.defineId(HaloCorpse.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> DATA_FACTION = SynchedEntityData.defineId(HaloCorpse.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_FALLS = SynchedEntityData.defineId(HaloCorpse.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Vector3fc> DATA_THROWN = SynchedEntityData.defineId(HaloCorpse.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3fc> DATA_STRUCK = SynchedEntityData.defineId(HaloCorpse.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Float> DATA_SCALE = SynchedEntityData.defineId(HaloCorpse.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<String> DATA_BROKEN = SynchedEntityData.defineId(HaloCorpse.class, EntityDataSerializers.STRING);

    private Motion falls;
    private float limp;

    public HaloCorpse(EntityType<? extends HaloCorpse> type, Level level) {
        super(type, level);
        blocksBuilding = false;
    }

    /** Leaves one behind. Those that burst, fly apart or are eaten leave none. */
    public static HaloCorpse of(ServerLevel level, HaloMobEntity mob, DamageSource source) {
        HaloFactions f = mob.faction();
        if (f.has(HaloFactions.Ability.CARRIER_EXPLOSION) || f == HaloFactions.FLOOD_INFECTION
                || f.has(HaloFactions.Ability.FLYING) && !f.id().equals("drone")) {
            return null;
        }
        return of(level, mob, f.id(), mob.weaponPath(), mob.brokenText(), mob.agony(), source);
    }

    /**
     * What is left of somebody with one of Halo's bodies.
     *
     * @param kind   his faction, or the body itself for a player
     * @param holds  the kit's path of what is in his hands
     * @param broken what is off, and his colours
     * @param agony  how badly he had just been hurt
     */
    public static HaloCorpse of(ServerLevel level, net.minecraft.world.entity.LivingEntity mob, String kind, String holds, String broken, float agony,
                                DamageSource source) {
        Arms.Body body = Bodies.of(mob);
        if (body == null || body.graph.isEmpty()) {
            return null;
        }
        HaloCorpse c = HaloEntities.CORPSE.create(level, EntitySpawnReason.EVENT);
        if (c == null) {
            return null;
        }
        c.setPos(mob.position());
        c.setYRot(mob.yBodyRot);
        c.yRotO = mob.yBodyRot;
        c.entityData.set(DATA_OF, mob.getId());
        c.entityData.set(DATA_FACTION, kind);
        c.entityData.set(DATA_SCALE, mob.getScale());
        c.entityData.set(DATA_BROKEN, broken);
        Vec3 speed = mob.getDeltaMovement().scale(20.0);
        if (mob.onGround()) {
            speed = new Vec3(speed.x, Math.max(0.0, speed.y), speed.z);
        }
        c.setDeltaMovement(speed.scale(0.05));
        c.entityData.set(DATA_THROWN, speed.toVector3f());
        if (source instanceof Blow b) {
            c.entityData.set(DATA_STRUCK, b.at.subtract(mob.position()).toVector3f());
        }
        HaloMotions graph = HaloMotions.get(body.graph);
        if (graph != null && mob.onGround() && mob.getVehicle() == null && speed.length() < THROWN) {
            Motion m = motion(graph, body, mob, holds, agony, source);
            if (m != null) {
                c.falls = m;
                c.entityData.set(DATA_FALLS, m.name);
            }
        }
        c.limp = limp(c.falls);
        room(level, c);
        return level.addFreshEntity(c) ? c : null;
    }

    /** How he goes down: by what hit him, where and from which side. */
    private static Motion motion(HaloMotions graph, Arms.Body body, net.minecraft.world.entity.LivingEntity mob, String holds, float agony,
                                 DamageSource source) {
        Arms.Weapon w = Arms.get().weapon(holds);
        String held = w == null || w.held.isEmpty() ? "unarmed" : graph.nearest(w.held);
        String kind = w == null || w.name.isEmpty() ? "any" : w.name;
        Vec3 way = source instanceof Blow b ? b.way : source == null || source.getSourcePosition() == null ? mob.getLookAngle().scale(-1.0)
                : mob.position().subtract(source.getSourcePosition());
        int from = HaloMotions.side(way.x, way.z, mob.yBodyRot);
        boolean head = source instanceof Blow b && b.toTheHead(body);
        // Bungie's soft deaths are for whoever was already on his last legs.
        boolean hard = head || agony > 0.45f;
        for (String label : hard ? new String[] {"h_kill", "s_kill"} : new String[] {"s_kill", "h_kill"}) {
            for (int part : head ? new int[] {2, 0} : new int[] {0}) {
                for (int side : new int[] {from, from == 0 ? 3 : 0, 0}) {
                    Motion m = graph.hurt("combat", held, kind, label, side, part);
                    if (m != null) {
                        return HaloMotions.variant(m, mob.getRandom().nextFloat());
                    }
                }
            }
        }
        return null;
    }

    /**
     * When a death motion hands over to gravity, in seconds. Some of Bungie's name the moment; the others are
     * left alone until he meets the ground, which may not be where the motion expects it.
     */
    public static float limp(Motion m) {
        if (m == null) {
            return 0.0f;
        }
        float hits = m.when(Mark.BODY_IMPACT, Math.min(0.55f, m.seconds() * 0.5f));
        return Math.max(0.05f, Math.min(m.when(Mark.KEY, hits), hits - 0.03f));
    }

    /** How long after that he still holds on. */
    public static float holds(Motion m) {
        return m == null ? 0.0f : Math.clamp(m.when(Mark.SECOND_KEY, limp(m) + 0.2f) - limp(m), 0.0f, 0.8f);
    }

    /** Makes room for the newest by taking the oldest away. */
    private static void room(ServerLevel level, HaloCorpse newest) {
        List<HaloCorpse> all = new java.util.ArrayList<>();
        level.getEntities(HaloEntities.CORPSE, c -> !c.isRemoved(), all);
        if (all.size() >= MOST) {
            all.sort(java.util.Comparator.comparingInt((HaloCorpse c) -> -c.tickCount));
            for (int i = 0; i <= all.size() - MOST; i++) {
                all.get(i).discard();
            }
        }
    }

    private boolean old;

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_OF, -1);
        builder.define(DATA_FACTION, "grunt");
        builder.define(DATA_FALLS, "");
        builder.define(DATA_THROWN, new Vector3f());
        builder.define(DATA_STRUCK, new Vector3f());
        builder.define(DATA_SCALE, 1.0f);
        builder.define(DATA_BROKEN, "");
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            return;
        }
        if (old || tickCount > LASTS || getY() < level().getMinY() - 40) {
            discard();
            return;
        }
        float now = tickCount * 0.05f;
        if (now < limp && falls != null) {
            Vec3 step = HaloMotions.step(falls, now - 0.05f, now, getYRot());
            move(MoverType.SELF, new Vec3(step.x, -0.08, step.z));
            return;
        }
        Vec3 v = getDeltaMovement();
        if (onGround() && v.horizontalDistanceSqr() < 1.0e-5 && tickCount % 10 != 0) {
            return;
        }
        boolean wet = isInWater();
        v = v.add(0.0, -Arms.GRAVITY / 400.0 * (wet ? 0.12 : 1.0), 0.0);
        move(MoverType.SELF, v);
        v = getDeltaMovement();
        if (!onGround()) {
            setDeltaMovement(v.scale(wet ? 0.85 : 0.99));
        } else if (now > limp + 0.4f) {
            // Until then his feet are still on the way up.
            double fast = v.horizontalDistance();
            double left = Math.max(0.0, fast - RUBS * Arms.GRAVITY / 400.0) / Math.max(1.0e-6, fast);
            setDeltaMovement(v.x * left, 0.0, v.z * left);
        } else {
            setDeltaMovement(v.x * 0.97, 0.0, v.z * 0.97);
        }
    }

    @Override
    public void push(double x, double y, double z) {
        setDeltaMovement(getDeltaMovement().add(x, y, z));
        if (tickCount == 0) {
            Vector3f speed = new Vector3f(entityData.get(DATA_THROWN)).add((float) x * 20.0f, (float) y * 20.0f, (float) z * 20.0f);
            entityData.set(DATA_THROWN, speed);
            if (speed.length() > THROWN) {
                falls = null;
                limp = 0.0f;
                entityData.set(DATA_FALLS, "");
            }
        }
    }

    /** The Combat Form an Infection Form can make of it, or null. */
    public HaloFactions floodReanimationForm() {
        return isRemoved() ? null : HaloFloodBehaviour.floodReanimationFormFor(faction());
    }

    // ------------------------------------------------------------------ for whoever shows it

    /** Whose body it was. */
    public int whose() {
        return entityData.get(DATA_OF);
    }

    public HaloFactions faction() {
        String id = entityData.get(DATA_FACTION);
        return HaloFactions.byId(HaloFactions.isKnown(id) ? id : "grunt");
    }

    /** What its body is called in the converted files. */
    public String model() {
        String id = entityData.get(DATA_FACTION);
        return HaloFactions.isKnown(id) ? HaloFactions.byId(id).modelId() : id;
    }

    /** The death motion it begins with; may be empty. */
    public String falls() {
        return entityData.get(DATA_FALLS);
    }

    /** How fast it was thrown, in blocks a second. */
    public Vector3fc thrown() {
        return entityData.get(DATA_THROWN);
    }

    /** Where the last blow landed, from its feet. */
    public Vector3fc struck() {
        return entityData.get(DATA_STRUCK);
    }

    public float size() {
        return Math.max(0.05f, entityData.get(DATA_SCALE));
    }

    public String broken() {
        return entityData.get(DATA_BROKEN);
    }

    // ------------------------------------------------------------------ nobody's business

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean ignoreExplosion(net.minecraft.world.level.Explosion explosion) {
        return true;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        // The dead are not kept with a world, so this is something of an older version (OldWorlds).
        old = true;
    }
}
