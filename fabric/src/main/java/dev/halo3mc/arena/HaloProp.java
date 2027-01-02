package dev.halo3mc.arena;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Blows;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Wounds;
import dev.halo3mc.physics.hull.HullCarrier;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.hull.HullPose;
import dev.halo3mc.physics.hull.HullSpec;
import dev.halo3mc.physics.hull.Hulls;
import java.util.Map;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A crate, a barrel, a fusion coil, a man cannon or whatever else Bungie put into a map: solid as its files say, pushing
 * whoever comes into its lift, and breaking or blowing up when it has had enough.
 */
public class HaloProp extends Entity implements Bodies.Framed, HullCarrier {
    // Track large stationary props at the playable point instead of a distant model pivot.
    private static final EntityDataAccessor<Vector3fc> OFFSET = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<String> WHAT = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Quaternionfc> TURN = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.QUATERNION);
    private static final EntityDataAccessor<String> BROKEN = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.STRING);
    /** Where a machine goes, 0 or 1, from where, and since which tick. */
    private static final EntityDataAccessor<Float> TO = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> FROM = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Long> SINCE = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.LONG);
    /** What one can do with it: "search" for supplies nobody took, or what a base is for; empty for nothing. */
    private static final EntityDataAccessor<String> USE = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.STRING);
    /** Whether nothing comes of pulling it any more, if it is a switch. */
    private static final EntityDataAccessor<Boolean> SPENT = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.BOOLEAN);
    /** Whether it has no power: a beam that is off, a shield that is down. */
    private static final EntityDataAccessor<Boolean> DEAD = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.BOOLEAN);
    /** A value of its own that a script has set: its name, what it goes to and how many ticks that takes. */
    private static final EntityDataAccessor<String> VALUE = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.STRING);
    /** How it goes about: {@code hang <entity> <marker there> <marker here>}, {@code fall <from> <to> <tick>}, {@code rise <from> <to> <tick> <ticks>}, or empty for not at all. */
    private static final EntityDataAccessor<String> GOING = SynchedEntityData.defineId(HaloProp.class, EntityDataSerializers.STRING);

    private Wounds wounds;
    private float health;
    /** How much more it takes from whoever shoots at it than its files say. */
    private float frail = 1.0f;
    private Frame frame;
    private boolean frameless;
    /** Which one of the map's things it is, for putting it back; -1 for one of its own. */
    private int place = -1;

    public HaloProp(EntityType<? extends HaloProp> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    /** Sets one down. @param what one of {@code objects.json} */
    public static HaloProp set(ServerLevel level, String what, Vec3 at, Quaternionf turn, int place) {
        return set(level, what, at, turn, place, null);
    }

    public static HaloProp set(ServerLevel level, String what, Vec3 at, Quaternionf turn, int place, Vec3 fixedOffset) {
        HaloProp prop = new HaloProp(dev.halo3mc.entity.HaloEntities.PROP, level);
        if (fixedOffset != null) prop.entityData.set(OFFSET, fixedOffset.toVector3f());
        prop.entityData.set(WHAT, what);
        prop.entityData.set(TURN, new Quaternionf(turn));
        prop.place = place;
        prop.setPos(at);
        prop.refit();
        level.addFreshEntity(prop);
        return prop;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(OFFSET, new Vector3f());
        b.define(WHAT, "");
        b.define(TURN, new Quaternionf());
        b.define(BROKEN, "");
        b.define(TO, 0.0f);
        b.define(FROM, 0.0f);
        b.define(SINCE, 0L);
        b.define(USE, "");
        b.define(SPENT, false);
        b.define(DEAD, false);
        b.define(VALUE, "");
        b.define(GOING, "");
    }

    /** Makes it look like something, turned some way. */
    protected void look(String what, Quaternionf turn) {
        entityData.set(WHAT, what);
        entityData.set(TURN, new Quaternionf(turn));
        refit();
    }

    /** What it is, by the kit's path. */
    public String what() {
        String all = look();
        int cut = all.indexOf('@');
        return cut < 0 ? all : all.substring(0, cut);
    }

    /** The same with the variant it wears, behind an {@code @}. */
    public String look() {
        return entityData.get(WHAT);
    }

    public boolean dead() {
        return entityData.get(DEAD);
    }

    public void dead(boolean dead) {
        entityData.set(DEAD, dead);
    }

    public String value() {
        return entityData.get(VALUE);
    }

    public void value(String name, float to, int ticks) {
        entityData.set(VALUE, name + " " + to + " " + ticks);
    }

    public Quaternionfc turn() {
        return hung != null ? hung : entityData.get(TURN);
    }

    public String use() {
        return entityData.get(USE);
    }

    public void use(String what) {
        entityData.set(USE, what);
    }

    public int place() {
        return place;
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key.equals(WHAT) || key.equals(TURN) || key.equals(OFFSET)) {
            refit();
        } else if (key.equals(GOING)) {
            going = entityData.get(GOING).isEmpty() ? null : entityData.get(GOING).split(" ", -1);
        }
    }

    private void refit() {
        setBoundingBox(makeBoundingBox(position()));
        Hulls.refresh(this);
    }

    /** The box around it as it stands. */
    @Override
    protected AABB makeBoundingBox(Vec3 at) {
        // Asked for before there is any data.
        HullSpec spec = entityData == null || what().isEmpty() ? null : HullLibrary.get(what());
        if (spec == null) {
            return new AABB(at.x - 0.4, at.y, at.z - 0.4, at.x + 0.4, at.y + 0.8, at.z + 0.4);
        }
        Vector3fc shift = offset();
        at = at.add(shift.x(), shift.y(), shift.z());
        AABB box = null;
        org.joml.Vector3f p = new org.joml.Vector3f();
        for (HullSpec.Part part : spec.parts()) {
            if (part.zone() != HullSpec.Zone.SOLID) {
                continue;
            }
            for (int i = 0; i < part.points().length; i += 3) {
                turn().transform(p.set(part.points()[i], part.points()[i + 1], part.points()[i + 2]));
                AABB dot = new AABB(at.x + p.x, at.y + p.y, at.z + p.z, at.x + p.x, at.y + p.y, at.z + p.z).inflate(part.round());
                box = box == null ? dot : box.minmax(dot);
            }
        }
        return box == null ? new AABB(at.x - 0.4, at.y, at.z - 0.4, at.x + 0.4, at.y + 0.8, at.z + 0.4) : box;
    }

    /** What has dug itself into the ground is lit by the air above it. */
    @Override
    public Vec3 getLightProbePosition(float part) {
        AABB box = getBoundingBox().move(moved(part));
        net.minecraft.core.BlockPos.MutableBlockPos at = net.minecraft.core.BlockPos.containing(box.getCenter()).mutable();
        for (int i = 0; i < 16 && level().getBlockState(at).getLightDampening() >= 15; i++) {
            at.move(0, 1, 0);
        }
        return Vec3.atCenterOf(at);
    }

    /** A tower, frigate or the smoke over a wreck is there to be seen from far away. */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        String id = what();
        if (id.contains("frigate")) {
            return distance < 640.0 * 640.0;
        }
        if (id.contains("pelican") || id.contains("phantom") || id.contains("forerunner_door")) {
            return distance < 360.0 * 360.0;
        }
        double size = HullLibrary.get(id) == null ? 4.0 : Math.max(1.0, getBoundingBox().getSize());
        double far = Math.min(320.0, size * 96.0 * getViewScale());
        return distance < far * far;
    }

    // ------------------------------------------------------------------ moving

    public Vector3fc offset() {
        return entityData.get(OFFSET);
    }

    /** Null for what stands still. */
    public Machine machine() {
        return what().isEmpty() || offset().lengthSquared() != 0 ? null : Machine.of(what());
    }

    /** How far a machine is on its way, 0 to 1. @param part of a tick */
    public float position(float part) {
        Machine m = machine();
        double time = level().getGameTime() + (double) part;
        if (m != null && m.way == Machine.Way.ROUND) {
            return m.runs(time / 20.0);
        }
        float from = entityData.get(FROM), to = entityData.get(TO);
        double gone = (time - entityData.get(SINCE)) / 20.0 / seconds();
        float at = to > from ? (float) Math.min(to, from + gone) : (float) Math.max(to, from - gone);
        dev.halo3mc.arms.Frame.Device d = device();
        return Machine.smooth(at, d == null ? 0.0f : d.ease() / seconds());
    }

    /** How far a machine has gone from where it was put. */
    public Vec3 moved(float part) {
        Machine m = machine();
        if (m == null || m.way == Machine.Way.ROUND) {
            return Vec3.ZERO;
        }
        HullPose at = new HullPose();
        m.stand(-1, position(part), new Quaternionf(turn()), 0.0, 0.0, 0.0, at);
        return new Vec3(at.x, at.y, at.z);
    }

    /** How long it takes from one end of its way to the other. */
    private float seconds() {
        Machine m = machine();
        dev.halo3mc.arms.Frame.Device d = m != null ? m.device : device();
        return d == null ? 0.05f : Math.max(0.05f, d.time());
    }

    /** Sends a gate the other way. */
    public void open(boolean open) {
        move(open ? 1.0f : 0.0f);
    }

    /** Has it neither open nor shut by itself. */
    private boolean told;

    /** Whether it opens for whoever comes near, or only when it is told to. */
    public void alone(boolean alone) {
        told = !alone;
    }

    /** Sends a machine to somewhere on its way, 0 to 1. */
    public void move(float where) {
        Machine m = machine();
        if (m == null && device() == null || m != null && m.way == Machine.Way.ROUND || entityData.get(TO) == where) {
            return;
        }
        float from = entityData.get(FROM), to = entityData.get(TO);
        double gone = (level().getGameTime() - entityData.get(SINCE)) / 20.0 / seconds();
        entityData.set(FROM, to > from ? (float) Math.min(to, from + gone) : (float) Math.max(to, from - gone));
        entityData.set(TO, where);
        entityData.set(SINCE, level().getGameTime());
    }

    public boolean open() {
        return entityData.get(TO) > 0.5f;
    }

    /** What the kit says of it as a machine or a switch, or null. */
    public dev.halo3mc.arms.Frame.Device device() {
        return offset().lengthSquared() == 0 && what().startsWith("map:") ? dev.halo3mc.arms.Frame.device(what().substring(4)) : null;
    }

    /** Whether it is one of Halo's switches: only those have words for whoever could pull them. */
    public boolean control() {
        dev.halo3mc.arms.Frame.Device d = device();
        return d != null && !d.says().isEmpty();
    }

    /** Whether there is a switch here that somebody could pull right now. */
    public boolean offers() {
        return control() && !entityData.get(SPENT);
    }

    public void spent(boolean spent) {
        entityData.set(SPENT, spent);
    }

    /** Somebody pulls the switch. */
    @Override
    public net.minecraft.world.InteractionResult interact(Player player, net.minecraft.world.InteractionHand hand, Vec3 at) {
        if (!use().isEmpty() && !player.isSpectator()) {
            if (player instanceof net.minecraft.server.level.ServerPlayer p) {
                dev.halo3mc.frontier.Bases.use(p, this);
            }
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        if (!control() || player.isSpectator()) {
            return super.interact(player, hand, at);
        }
        if (level() instanceof ServerLevel level) {
            dev.halo3mc.mission.Mission mission = dev.halo3mc.mission.Mission.of(level);
            if (mission != null) {
                return mission.pull(this) ? net.minecraft.world.InteractionResult.SUCCESS : net.minecraft.world.InteractionResult.PASS;
            }
            boolean any = false;
            java.util.List<HaloProp> gates = level.getEntitiesOfClass(HaloProp.class, getBoundingBox().inflate(120.0), p -> p.machine() != null && p.machine().way == Machine.Way.ASKED);
            for (HaloProp p : gates) {
                any |= p.open();
            }
            if (any && dev.halo3mc.match.Matches.of(level) != null) {
                return net.minecraft.world.InteractionResult.PASS; // open for good, as in Halo
            }
            for (HaloProp p : gates) {
                p.open(!any);
            }
            spent(!any);
            move(any ? 0.0f : 1.0f);
        }
        return net.minecraft.world.InteractionResult.SUCCESS;
    }

    // ------------------------------------------------------------------ standing there

    @Override
    public String hullId() {
        return what();
    }

    @Override
    public boolean hullSolid() {
        return !what().isEmpty() && !isRemoved() && !what().contains("/powerups/");
    }

    @Override
    public void hullPose(HullSpec spec, HullPose out) {
        Machine m = machine();
        if (m != null) {
            m.stand(-1, position(0.0f), new Quaternionf(turn()), getX(), getY(), getZ(), out);
            return;
        }
        out.x = getX() + offset().x();
        out.y = getY() + offset().y();
        out.z = getZ() + offset().z();
        out.turn.set(turn());
    }

    @Override
    public String[] hullLimbs() {
        Machine m = machine();
        return m == null ? new String[0] : m.limbs;
    }

    @Override
    public void limbPose(int limb, HullPose out) {
        machine().stand(limb, position(0.0f), new Quaternionf(turn()), getX(), getY(), getZ(), out);
    }

    @Override
    public void tick() {
        // Not what Minecraft does for everything that lives: it would look for water in every block of a whole ship, twenty times a second.
        firstTick = false;
        if (what().isEmpty()) {
            return;
        }
        if (going != null) {
            go();
        }
        Hulls.track(this);
        Hulls.push(this);
        Machine m = machine();
        if (m != null && m.way == Machine.Way.NEAR && !told && level() instanceof ServerLevel level && tickCount % 5 == 0) {
            float near = m.device.near();
            boolean any = !level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, AABB.ofSize(position(), near * 2, near * 2, near * 2),
                    e -> e.isAlive() && !e.isSpectator() && e.distanceToSqr(this) < near * near).isEmpty();
            if (any || level.getGameTime() - entityData.get(SINCE) > (m.seconds + m.device.stay() + 1.0f) * 20.0f) {
                open(any);
            }
        }
        if (level() instanceof ServerLevel level && what().contains("/powerups/")) {
            for (Player p : level.getEntitiesOfClass(Player.class, getBoundingBox().inflate(0.4), Player::isAlive)) {
                if (!p.isSpectator() && Powerups.take(level, p, what())) {
                    discard();
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------ hanging and falling

    private String[] going;
    /** How it is turned while it hangs, or null. */
    private Quaternionf hung;

    /** Hangs it on something, by a marker of that and one of its own; an empty name stands for the middle. */
    public void hang(Entity on, String there, String here) {
        entityData.set(GOING, "hang " + on.getId() + " " + there + " " + here);
        go();
    }

    public boolean hangs() {
        return going != null;
    }

    /** Lets go of it: it drops to the ground. */
    public void drop() {
        if (going == null || !going[0].equals("hang")) {
            return;
        }
        if (hung != null) {
            // Upright, as something with its weight at the bottom comes to stand.
            Vector3f ahead = hung.transform(new Vector3f(0.0f, 0.0f, -1.0f));
            entityData.set(TURN, new Quaternionf().rotationY((float) Math.atan2(-ahead.x, -ahead.z)));
            hung = null;
        }
        var ground = level().clip(new net.minecraft.world.level.ClipContext(position(), position().add(0.0, -300.0, 0.0),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.ANY, this));
        Frame its = Frame.of(look());
        double to = ground.getLocation().y - (its == null ? 0.0 : its.lowest);
        entityData.set(GOING, "fall " + getY() + " " + to + " " + level().getGameTime());
    }

    /** Goes up like a door that somebody has opened, and is gone when it is there. */
    public void rise(double blocks, int ticks) {
        entityData.set(GOING, "rise " + getY() + " " + (getY() + blocks) + " " + level().getGameTime() + " " + ticks);
    }

    /** One tick of that. Both sides know the way. */
    private void go() {
        if (going[0].equals("rise")) {
            double from = Double.parseDouble(going[1]), to = Double.parseDouble(going[2]);
            double done = Math.clamp((level().getGameTime() - Long.parseLong(going[3])) / Double.parseDouble(going[4]), 0.0, 1.0);
            setPos(getX(), from + (to - from) * done * done * (3.0 - 2.0 * done), getZ());
            if (done >= 1.0 && !level().isClientSide()) {
                discard();
            }
            return;
        }
        if (going[0].equals("fall")) {
            double from = Double.parseDouble(going[1]), to = Double.parseDouble(going[2]);
            double seconds = Math.max(0, level().getGameTime() - Long.parseLong(going[3])) / 20.0;
            double y = Math.max(to, from - Arms.GRAVITY * 0.5 * seconds * seconds);
            setPos(getX(), y, getZ());
            if (y <= to && !level().isClientSide()) {
                entityData.set(GOING, "");
                refit();
            }
            return;
        }
        Entity on = level().getEntity(Integer.parseInt(going[1]));
        if (on == null || on.isRemoved()) {
            if (level() instanceof ServerLevel) {
                drop();
            }
            return;
        }
        Matrix4f at = markerOf(on, going[2]);
        Frame mine = at == null || going[3].isEmpty() ? null : Frame.of(look());
        if (mine != null) {
            mine.place(new Matrix4f(), true, m -> null);
            Matrix4f own = mine.pieces.getFirst().marker(going[3], new Matrix4f());
            if (own != null) {
                at.mulAffine(own.invertAffine());
            }
        }
        if (at != null) {
            hung = at.getNormalizedRotation(new Quaternionf());
            setPos(on.getX() + at.m30(), on.getY() + at.m31(), on.getZ() + at.m32());
        }
    }

    /** Where a marker of it is, or null. */
    public Vec3 spot(String marker) {
        Matrix4f at = markerOf(this, marker);
        return at == null ? null : position().add(at.m30(), at.m31(), at.m32());
    }

    /** Where a marker of something is, counted from that; null when it has none of the name. */
    private static Matrix4f markerOf(Entity on, String name) {
        if (on instanceof HaloProp p && p.machine() != null) {
            return p.machine().marker(name, p.position(0.0f), new Matrix4f().rotation(p.turn()));
        }
        double[] origin = new double[3];
        Frame frame = on instanceof Bodies.Framed f ? f.frame(origin) : null;
        Matrix4f at = frame == null ? null : frame.pieces.getFirst().marker(name, new Matrix4f());
        return at == null ? null : at.translateLocal((float) (origin[0] - on.getX()), (float) (origin[1] - on.getY()), (float) (origin[2] - on.getZ()));
    }

    @Override
    public void onRemoval(RemovalReason reason) {
        super.onRemoval(reason);
        Hulls.refresh(this);
    }

    public Body body() {
        return Arms.get().body(what());
    }

    /** What it was last laid out for; most of them never move. */
    private final Quaternionf laid = new Quaternionf(0.0f, 0.0f, 0.0f, 0.0f);

    @Override
    public float reaches() {
        return frame == null ? -1.0f : frame.reach + offset().length() + 0.5f;
    }

    @Override
    public Frame frame(double[] origin) {
        if (frame == null && !frameless && !what().isEmpty()) {
            frame = Frame.of(look());
            frameless = frame == null;
        }
        origin[0] = getX() + offset().x();
        origin[1] = getY() + offset().y();
        origin[2] = getZ() + offset().z();
        Machine m = frame == null ? null : machine();
        if (m != null && body() != null && body().vitality > 0.0f) {
            // What has opened can be hit there, and not where it was while it was shut.
            frame.place(m.stands(position(0.0f), new Matrix4f().rotation(turn())), at -> null);
            laid.set(0.0f, 0.0f, 0.0f, 0.0f);
        } else if (frame != null && !laid.equals(turn())) {
            laid.set(turn());
            frame.place(new Matrix4f().rotation(laid), true, at -> null);
        }
        return frame;
    }

    @Override
    public boolean isPickable() {
        // A player inside a large anchored prop must still be able to interact with the deck.
        return offset().lengthSquared() == 0 && !isRemoved() && (control() || HullLibrary.get(what()) != null);
    }

    @Override
    public boolean isAttackable() {
        return true;
    }

    // ------------------------------------------------------------------ breaking

    @Override
    public float shieldLeft() {
        return 0.0f;
    }

    @Override
    public String regionState(String region) {
        return broken().getOrDefault(region, "whole");
    }

    public Map<String, String> broken() {
        return Wounds.read(entityData.get(BROKEN));
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (isRemoved() || amount <= 0.0f) {
            return false;
        }
        if (dev.halo3mc.frontier.Nests.burst(level, this)) {
            return true;
        }
        Body body = body();
        if (source.isCreativePlayer() && source.getDirectEntity() instanceof Player && !(source instanceof Blow)) {
            discard();
            return true;
        }
        if (body == null || body.vitality <= 0.0f || !(source instanceof Blow blow) || machine() != null && broken().containsValue("destroyed")) {
            return false;
        }
        if (wounds == null) {
            wounds = new Wounds(body, body.vitality);
            health = body.vitality;
        }
        Wounds.Harm harm = wounds.take(blow, 0.0f, frail);
        health -= harm.body;
        if (harm.kills || health <= 0.0f) {
            if (machine() != null) {
                // A machine stays where it is, and looks like what was done to it.
                broke(level, harm, blow.getEntity());
                return true;
            }
            spend(level, body, blow);
            return true;
        }
        broke(level, harm, blow.getEntity());
        return true;
    }

    private void broke(ServerLevel level, Wounds.Harm harm, Entity by) {
        boolean shut = shut();
        Wounds.play(Shots.of(level), this, harm, by);
        entityData.set(BROKEN, wounds.text());
        if (shut && !shut()) {
            MapThings.on(look(), position(), new Quaternionf(turn()), null).forEach(t -> MapStock.lay(level, t));
        }
    }

    /** Whether it holds guns nobody can get at yet. */
    boolean shut() {
        return what().endsWith("/resupply_capsule_unfired") && !regionState("capsule").equals("destroyed");
    }

    public void frail(float much) {
        frail = much;
    }

    /** Takes a share of one part off it, as a script may. */
    public void harm(String part, float share) {
        Body body = body();
        int number = body == null ? -1 : body.part(part);
        if (number < 0 || !(level() instanceof ServerLevel level)) {
            return;
        }
        if (wounds == null) {
            wounds = new Wounds(body, body.vitality);
            health = body.vitality;
        }
        broke(level, wounds.spend(number, wounds.full(number) * share), null);
    }

    /** It is over: whatever its files say happens then. */
    private void spend(ServerLevel level, Body body, Blow last) {
        // What blows up next to it must not set it off again.
        discard();
        Wounds.Harm harm = wounds.die(last, true);
        Wounds.play(Shots.of(level), this, harm, last.getEntity());
    }

    // ------------------------------------------------------------------ keeping it

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        entityData.set(OFFSET, new Vector3f(in.getFloatOr("dx", 0), in.getFloatOr("dy", 0), in.getFloatOr("dz", 0)));
        entityData.set(WHAT, in.getStringOr("what", ""));
        entityData.set(TURN, new Quaternionf(in.getFloatOr("qx", 0), in.getFloatOr("qy", 0), in.getFloatOr("qz", 0), in.getFloatOr("qw", 1)));
        entityData.set(BROKEN, in.getStringOr("broken", ""));
        place = in.getIntOr("place", -1);
        entityData.set(TO, in.getFloatOr("open", 0.0f));
        use(in.getStringOr("use", ""));
        entityData.set(FROM, entityData.get(TO));
        spent(open());
        refit();
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        if (offset().lengthSquared() != 0) {
            out.putFloat("dx", offset().x());
            out.putFloat("dy", offset().y());
            out.putFloat("dz", offset().z());
        }
        out.putString("what", what());
        out.putFloat("qx", turn().x());
        out.putFloat("qy", turn().y());
        out.putFloat("qz", turn().z());
        out.putFloat("qw", turn().w());
        if (!entityData.get(BROKEN).isEmpty()) {
            out.putString("broken", entityData.get(BROKEN));
        }
        out.putInt("place", place);
        out.putFloat("open", entityData.get(TO));
        out.putString("use", use());
    }
}
