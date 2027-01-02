package dev.halo3mc.scarab;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Blows;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Wounds;
import dev.halo3mc.HaloNetworking;
import dev.halo3mc.entity.Giant;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.mark.Marks;
import dev.halo3mc.net.Playback;
import dev.halo3mc.physics.hull.HullCarrier;
import dev.halo3mc.physics.hull.HullPose;
import dev.halo3mc.physics.hull.HullSpec;
import dev.halo3mc.physics.hull.HullWorld;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * A Covenant Scarab. The server decides where every foot stands ({@link ScarabWalk}) and what it fights
 * ({@link ScarabMind}); its {@link ScarabStance} goes out every tick and both sides pose the same bones from
 * it, so its decks are solid where they are seen to be.
 *
 * <p>Hurting it works as in Halo: every piece of the hull belongs to a section with its own strength. A leg
 * shot to pieces makes it buckle and lie down for a while; the engine behind the shield at the back is what
 * kills it.
 */
public final class HaloScarab extends Entity implements HullCarrier, Bodies.Framed, dev.halo3mc.vehicle.Carrier, Giant {
    /** What it is doing. */
    public enum Stage { ARRIVING, WALKING, BUCKLING, DOWN, RISING, DYING, WRECK }

    /** The parts that matter in a fight, by the names its own file gives them. */
    public enum Section {
        LEFT_FRONT_LEG("lf_leg"), RIGHT_FRONT_LEG("rf_leg"), LEFT_BACK_LEG("lb_leg"), RIGHT_BACK_LEG("rb_leg"),
        LEFT_DOOR("hatch_l"), RIGHT_DOOR("hatch_r"), REAR_SHIELD("rear_shield"), ENGINE("engine");

        final String part;

        Section(String part) {
            this.part = part;
        }

        boolean leg() {
            return ordinal() < 4;
        }
    }

    /** Where the shield in front of the engine hangs, inside. */
    public static final String INNER = "engine_inner_shield_top";
    private static final String INSIDE = Bodies.MOUNTED + INNER + "/";
    private static final EntityDataAccessor<Integer> STAGE = SynchedEntityData.defineId(HaloScarab.class, EntityDataSerializers.INT);
    /** Eight sections, four bits each: 15 whole, 0 gone. */
    private static final EntityDataAccessor<Integer> HEALTH = SynchedEntityData.defineId(HaloScarab.class, EntityDataSerializers.INT);

    /** Which regions are broken, as {@link Wounds#text} has it: the machine's own, then its inner shield's. */
    private static final EntityDataAccessor<String> BROKEN = SynchedEntityData.defineId(HaloScarab.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> BROKEN_INSIDE = SynchedEntityData.defineId(HaloScarab.class, EntityDataSerializers.STRING);

    /** Whose it is: the Covenant's, or somebody's who took it from them. */
    private static final EntityDataAccessor<Boolean> TAKEN = SynchedEntityData.defineId(HaloScarab.class, EntityDataSerializers.BOOLEAN);
    /** How many of its crew are still alive aboard. */
    private static final EntityDataAccessor<Integer> CREWED = SynchedEntityData.defineId(HaloScarab.class, EntityDataSerializers.INT);
    /** Main cannon selected by default. The top turret is automatic only in that mode. */
    private static final EntityDataAccessor<Boolean> AUTO_TURRET = SynchedEntityData.defineId(HaloScarab.class, EntityDataSerializers.BOOLEAN);

    private static final float FRAMES_PER_TICK = 1.5f;
    /** The drop is shown from here on, still far up in the sky, and handed to the walk once it stands. */
    private static final float DROP_FROM = 55.0f;
    private static final float DROP_TO = 432.0f;
    /** From the giant's buckle settings: seconds down and up again, and how long it lies there on easy, normal, heroic and legendary. */
    private static final float LOWER_SECONDS = 8.0f, RAISE_SECONDS = 6.0f;
    private static final float[] REST_SECONDS = {90.0f, 60.0f, 30.0f, 15.0f};
    private static final int FALL_TICKS = 50, BLOW_UP_TICKS = 300, WRECK_TICKS = 20 * 60 * 12;
    /** How far a buckled hull's underside is below the ground its feet stand on, before the ground holds it up. */
    private static final float SUNK = 2.6f, DEAD_SUNK = 5.0f;
    private static final TicketType KEEP = Registry.register(BuiltInRegistries.TICKET_TYPE,
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "scarab"),
            new TicketType(100L, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION));

    private final ScarabRig rig = ScarabRig.get();
    final ScarabStance stance = new ScarabStance();
    private final ScarabPose pose = rig == null ? null : new ScarabPose(rig);
    private boolean posed;

    // Server only.
    private ScarabWalk walk;
    private ScarabMind mind;
    private int stageTicks;
    private float fall = DROP_FROM;
    private boolean impacted;
    private final Wounds wounds;
    /** The shield panels in front of the engine, which are a thing of their own. */
    private final Wounds inner;
    private float innerShield;
    private float lieLift, liePitch, lieRoll;

    /** A foot that has come down. */
    private record Step(int when, Vec3 foot) {
    }

    private final java.util.ArrayDeque<Step> steps = new java.util.ArrayDeque<>();
    final List<UUID> crew = new ArrayList<>();
    /** The guns on its decks, while they stand there. */
    final List<dev.halo3mc.vehicle.HaloVehicleEntity> guns = new ArrayList<>();
    private String[] mounts;
    private boolean quiet;
    private float ledForward, ledRight;
    /** What a saved one goes back to once its ground is loaded. */
    private Stage restore;
    private int restoreTicks;
    private float restoreYaw;
    private dev.halo3mc.physics.jolt.HaloJoltScarabSim obstacle;

    // Client only.
    private final Playback<ScarabStance> playback = new Playback<>(ScarabStance::new, ScarabStance::mix);
    public final ScarabStance before = new ScarabStance();
    private boolean shown;

    public HaloScarab(EntityType<? extends HaloScarab> type, Level level) {
        super(type, level);
        setNoGravity(true);
        Arms.Body body = rig == null ? null : Arms.get().body("scarab");
        Arms.Body panels = rig == null ? null : Frame.mounted("scarab", INNER);
        wounds = body == null ? null : new Wounds(body, body.vitality);
        inner = panels == null ? null : new Wounds(panels, panels.vitality);
        innerShield = panels == null ? 0.0f : panels.shield;
    }

    public static void init() {
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            // The crew never shoots each other off the deck.
            Entity from = source.getEntity();
            if (from == null || from == victim || !(victim.level() instanceof ServerLevel level)) {
                return true;
            }
            for (HaloScarab scarab : Scarabs.in(level)) {
                if (scarab.crew.contains(victim.getUUID()) && (from == scarab || scarab.crew.contains(from.getUUID()))) {
                    return false;
                }
            }
            return true;
        });
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(STAGE, Stage.WALKING.ordinal());
        builder.define(HEALTH, -1);
        builder.define(BROKEN, "");
        builder.define(BROKEN_INSIDE, "");
        builder.define(TAKEN, false);
        builder.define(CREWED, 0);
        builder.define(AUTO_TURRET, true);
    }

    public Stage stage() {
        return Stage.values()[Math.clamp(entityData.get(STAGE), 0, Stage.values().length - 1)];
    }

    private void go(Stage stage) {
        entityData.set(STAGE, stage.ordinal());
        stageTicks = 0;
    }

    /** What is left of a section, 0..1. */
    public float left(Section section) {
        return (entityData.get(HEALTH) >>> section.ordinal() * 4 & 15) / 15.0f;
    }

    private void showHealth() {
        if (wounds == null) {
            return;
        }
        int packed = 0;
        for (Section s : Section.values()) {
            float share = wounds.share(wounds.body.part(s.part));
            packed |= (share <= 0.0f ? 0 : Math.max(1, Math.round(share * 15.0f))) << s.ordinal() * 4;
        }
        entityData.set(HEALTH, packed);
        entityData.set(BROKEN, wounds.text());
        if (inner != null) {
            entityData.set(BROKEN_INSIDE, inner.text());
        }
    }

    private String brokenText = "", brokenInsideText = "";
    private java.util.Map<String, String> broken = java.util.Map.of(), brokenInside = java.util.Map.of();

    /** Region to how broken it is, for drawing the right pieces. */
    public java.util.Map<String, String> brokenRegions() {
        String now = entityData.get(BROKEN);
        if (!now.equals(brokenText)) {
            brokenText = now;
            broken = Wounds.read(now);
        }
        return broken;
    }

    @Override
    public String regionState(String region) {
        if (region.startsWith(INSIDE)) {
            String now = entityData.get(BROKEN_INSIDE);
            if (!now.equals(brokenInsideText)) {
                brokenInsideText = now;
                brokenInside = Wounds.read(now);
            }
            return brokenInside.getOrDefault(region.substring(INSIDE.length()), "whole");
        }
        return brokenRegions().getOrDefault(region, "whole");
    }

    @Override
    public float shieldLeft() {
        return 0.0f;
    }

    private Frame frame;
    private long framed = Long.MIN_VALUE;

    @Override
    public float reaches() {
        return frame == null ? -1.0f : frame.reach + 24.0f; // its body swings far about where it counts as being
    }

    @Override
    public Frame frame(double[] origin) {
        if (pose == null || frame == null && (frame = Frame.of("scarab")) == null) {
            return null;
        }
        if (!posed || framed != level().getGameTime()) {
            pose();
            framed = level().getGameTime();
            frame.place(pose.bones, mount -> !mount.equals("gun") ? null
                    : Vec3.directionFromRotation(-stance.gunPitch, stance.yaw + stance.gunYaw));
        }
        origin[0] = stance.x;
        origin[1] = stance.y;
        origin[2] = stance.z;
        return frame;
    }

    @Override
    public Matrix4f spot(String marker, double[] origin, Matrix4f out) {
        if (pose == null) {
            return null;
        }
        pose();
        origin[0] = stance.x;
        origin[1] = stance.y;
        origin[2] = stance.z;
        return pose.marker(marker, out);
    }

    private Vec3 travelled = Vec3.ZERO;

    @Override
    public Vec3 pace() {
        return travelled;
    }

    // ------------------------------------------------------------------ placing it

    /** Sends it down from orbit onto this spot. */
    void arrive(Vec3 ground, float yaw) {
        go(Stage.ARRIVING);
        fall = DROP_FROM;
        impacted = false;
        setPos(ground);
        setYRot(yaw);
        stance.x = ground.x;
        stance.y = ground.y;
        stance.z = ground.z;
        stance.yaw = yaw;
        stance.drop = 1.0f;
        stance.fall = fall;
        stance.planted = 0.0f;
        posed = false;
    }

    /** Stands it here at once. */
    void stand(double x, double z, float yaw) {
        walk().stand(x, z, yaw);
        go(Stage.WALKING);
        walk.write(stance);
        stance.drop = 0.0f;
        stance.planted = 1.0f;
        setPos(stance.x, stance.y, stance.z);
        setYRot(yaw);
        posed = false;
    }

    ScarabWalk walk() {
        if (walk == null) {
            ServerLevel level = (ServerLevel) level();
            walk = new ScarabWalk(rig, (x, z) -> ScarabGround.footing(level, x, z, getY()));
        }
        return walk;
    }

    // ------------------------------------------------------------------ every tick

    @Override
    public void tick() {
        super.tick();
        if (rig == null) {
            if (!level().isClientSide()) {
                discard();
            }
            return;
        }
        if (level() instanceof ServerLevel level) {
            serverTick(level);
        } else {
            before.set(stance);
            boolean first = !shown;
            if (playback.advance(stance)) {
                shown = true;
                posed = false;
                if (first) {
                    before.set(stance);
                }
                setPos(stance.x, stance.y, stance.z);
                setYRot(stance.yaw);
            }
        }
        Hulls.track(this);
    }

    private void serverTick(ServerLevel level) {
        Scarabs.keep(this);
        if (!taken() || driver() != null || level.hasNearbyAlivePlayer(getX(), getY(), getZ(), 200.0)) {
            level.getChunkSource().addTicketWithRadius(KEEP, chunkPosition(), 3); // a parked one is left to sleep
        }
        if (!restored(level)) {
            return;
        }
        stageTicks++;
        stance.idle = (stance.idle + FRAMES_PER_TICK) % ScarabRig.IDLE_FRAMES;
        switch (stage()) {
            case ARRIVING -> arriving(level);
            case WALKING -> walking(level);
            case BUCKLING, DOWN, RISING -> buckled(level);
            case DYING -> dying(level);
            case WRECK -> {
                if (stageTicks > WRECK_TICKS) {
                    discard();
                    return;
                }
            }
        }
        if (stage() != Stage.ARRIVING) {
            stance.drop = Math.max(0.0f, stance.drop - 0.05f);
        }
        heal(level);
        mends(level);
        arm(level);
        travelled = new Vec3(stance.x - getX(), stance.y - getY(), stance.z - getZ());
        setPos(stance.x, stance.y, stance.z);
        setYRot(stance.yaw);
        posed = false;
        var payload = new HaloNetworking.ScarabStancePayload(getId(), level.getGameTime(), stance);
        for (ServerPlayer player : PlayerLookup.tracking(this)) {
            ServerPlayNetworking.send(player, payload);
        }
        obstruct(level);
        point(level);
    }

    /** Halo points whoever is aboard to the engine, and off again once it has been hit. */
    private void point(ServerLevel level) {
        Stage now = stage();
        if (quiet || taken() || now == Stage.ARRIVING || now == Stage.WRECK) {
            return;
        }
        Marks.Mark core = null;
        for (ServerPlayer player : level.players()) {
            if (now != Stage.DYING && player.distanceToSqr(this) < 80.0 * 80.0 && !player.isSpectator() && aboard(player)) {
                core = core == null ? Marks.Mark.on("scarab_core", this, INNER, 0.9f, Marks.Icon.PLACE, Marks.Tone.NORMAL, "") : core;
                Marks.show(player, core);
            }
        }
    }

    /** Fills the client's playback with what just came in. */
    public void receive(long tick, java.util.function.Consumer<ScarabStance> reader) {
        ScarabStance slot = playback.next(tick);
        if (slot != null) {
            reader.accept(slot);
        }
    }

    private void arriving(ServerLevel level) {
        fall += FRAMES_PER_TICK;
        stance.fall = fall;
        if (!impacted && fall >= rig.dropImpact) {
            impacted = true;
            impact(level);
        }
        if (!impacted) {
            return;
        }
        // The feet come down on whatever the crater left them.
        stance.planted = Math.min(1.0f, stance.planted + 0.34f);
        float keep = stance.planted;
        stance.planted = 0.0f;
        pose.solve(stance);
        stance.planted = keep;
        double[] feet = new double[12];
        Matrix4f m = new Matrix4f();
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            pose.sole(i, m);
            double x = stance.x + m.m30(), z = stance.z + m.m32();
            double ground = Math.clamp(ScarabGround.footing(level, x, z, stance.y), stance.y - 6.0, stance.y + 6.0);
            float lifted = Math.max(0.0f, m.m31() - rig.dropFloor[i]);
            stance.feet[i * 3] = m.m30();
            stance.feet[i * 3 + 1] = (float) (ground - stance.y) + lifted;
            stance.feet[i * 3 + 2] = m.m32();
            stance.toes[i] = 0.0f;
            feet[i * 3] = x;
            feet[i * 3 + 1] = ground;
            feet[i * 3 + 2] = z;
        }
        if (fall >= DROP_TO) {
            walk().takeOver(stance.x, stance.y, stance.z, stance.yaw, feet);
            go(Stage.WALKING);
            if (!taken()) {
                Scarabs.man(level, this);
            }
        }
    }

    private void impact(ServerLevel level) {
        Vec3 at = new Vec3(stance.x, stance.y, stance.z);
        ScarabGround.crater(level, this, at, stance.yaw);
        Shots.of(level).rock("fx/cinematics/100pb_scarab_orbital/scarab_impact", this, at);
        AABB zone = new AABB(at, at).inflate(26.0, 14.0, 26.0);
        for (LivingEntity near : level.getEntitiesOfClass(LivingEntity.class, zone, e -> e.isAlive() && !e.isSpectator())) {
            Vec3 away = near.position().subtract(at);
            double flat = Math.max(0.1, Math.hypot(away.x, away.z));
            if (flat < 9.0) {
                near.hurtServer(level, damageSources().fallingBlock(this), 400.0f);
            }
            double push = Mth.clampedLerp((flat - 9.0) / 17.0, 1.5, 0.25);
            near.push(away.x / flat * push, 0.35 + push * 0.3, away.z / flat * push);
            near.syncVelocity = true;
        }
    }

    /** Sets up the guns that belong on its decks; those that were torn off or shot to pieces stay away. */
    private void arm(ServerLevel level) {
        if (mounts == null) {
            Frame f = frame(new double[3]);
            mounts = f == null ? new String[0] : f.stands.keySet().toArray(new String[0]);
        }
        if (stage() != Stage.WRECK && mounts.length > 0) {
            for (String mount : mounts) {
                var gun = dev.halo3mc.dropship.Dropships.machine(level, "plasma_turret", position(), getYRot());
                if (gun != null) {
                    gun.hook(this, mount);
                    guns.add(gun);
                }
            }
            mounts = new String[0];
        }
        guns.removeIf(g -> g.isRemoved() || g.carrier() != this);
        boolean stands = stage() != Stage.WRECK && stage() != Stage.ARRIVING && stage() != Stage.DYING;
        if (stands && (helm == null || helm.isRemoved() || helm.carrier() != this)) {
            helm = dev.halo3mc.entity.HaloEntities.SCARAB_HELM.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
            if (helm != null) {
                helm.setPos(position());
                level.addFreshEntity(helm);
                helm.hook(this, ScarabPose.HELM);
            }
        } else if (!stands && helm != null) {
            helm.ejectPassengers();
            helm.discard();
            helm = null;
        }
        if (tickCount % 10 == 0 && stands) {
            count(level);
        }
    }

    // ------------------------------------------------------------------ in somebody else's hands

    /** The place before its screens, for whoever drives it. */
    private HaloVehicleEntity helm;
    /** What he last asked for, and when. */
    private HaloNetworking.HelmPayload asked;
    private int askedAt = Integer.MIN_VALUE;
    /** What its legs do not climb and do not step down, blocks a hull's length ahead, and from where on they slow. */
    private static final double STEEP = 32.0, HILLY = 15.0;
    /** The last of its crew are pointed out to whoever is aboard, or he would look for them for ever. */
    private static final int LAST = 4;

    /** Whether somebody took it from the Covenant. */
    public boolean taken() {
        return entityData.get(TAKEN);
    }

    /** How many of its crew are still in the way of that. */
    public int crewed() {
        return entityData.get(CREWED);
    }

    /** Makes it somebody's own, as if he had fought for it; nobody's in particular when it comes empty. */
    public void take(ServerPlayer by) {
        if (taken()) {
            return;
        }
        entityData.set(TAKEN, true);
        quiet = wars = false;
        mind = null;
        stance.beam = 0.0f;
        if (by != null && level() instanceof ServerLevel level) {
            dev.halo3mc.story.Saga.notes(level.getServer(), "scarab");
            for (ServerPlayer p : level.players()) {
                if (p == by || p.distanceToSqr(this) < 120.0 * 120.0) {
                    dev.halo3mc.frontier.FrontierNet.happens(p, "scarab_taken", null);
                }
            }
        }
    }

    /** The top turret is automatic while the main cannon is selected. */
    public boolean autoTurret() {
        return entityData.get(AUTO_TURRET);
    }

    /** Swap the weapon under pilot control. */
    public void swapWeapon() {
        entityData.set(AUTO_TURRET, !autoTurret());
    }

    /** Whoever drives it now, or null. */
    public ServerPlayer driver() {
        return helm != null && helm.crew().working(0) instanceof ServerPlayer p ? p : null;
    }

    @Override
    public boolean admits(String marker, Entity who) {
        Stage now = stage();
        return who instanceof net.minecraft.world.entity.player.Player && now != Stage.ARRIVING && now != Stage.DYING && now != Stage.WRECK && (taken() || crewed() == 0);
    }

    @Override
    public void heed(String marker, ServerPlayer who, HaloNetworking.HelmPayload helm) {
        take(who);
        asked = helm;
        askedAt = tickCount;
    }

    private void count(ServerLevel level) {
        List<LivingEntity> left = new ArrayList<>();
        for (UUID id : crew) {
            if (level.getEntity(id) instanceof LivingEntity e && e.isAlive()
                    && (Hulls.aboard(e, this) || e.getVehicle() instanceof HaloVehicleEntity v && v.carrier() == this)) {
                left.add(e);
            }
        }
        entityData.set(CREWED, taken() ? 0 : left.size());
        if (taken() || left.isEmpty() || left.size() > LAST) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(this) < 80.0 * 80.0 && !player.isSpectator() && aboard(player)) {
                for (int i = 0; i < left.size(); i++) {
                    Marks.show(player, Marks.Mark.on("scarab_crew" + i, left.get(i), "", 1.2f, Marks.Icon.PLACE, Marks.Tone.ENEMY, ""));
                }
            }
        }
    }

    /** One tick of it in the hands of whoever took it; with nobody at the screens it stands and waits. */
    private void driven(ServerLevel level) {
        ServerPlayer who = driver();
        boolean held = who != null && asked != null && tickCount - askedAt < 25; // a slow line is no reason to let go
        float forward = held ? asked.gas() : 0.0f, right = held ? asked.turn() : 0.0f;
        if (forward != 0.0f) {
            double most = walk().uphill(Math.signum(forward), 34);
            forward *= most > STEEP ? 0.0f : (float) Math.clamp(1.6 - most / HILLY, 0.4, 1.0);
        }
        if (held && asked.brake() != asked.boost()) {
            walk().stature = Math.clamp(walk().stature + (asked.brake() ? 0.2 : -0.2), -6.0, 9.0);
        }
        step(level, forward, right);
        mind.fight(level, who, held && !asked.aim().equals(Vec3.ZERO) ? asked.aim() : null, held && asked.firing());
    }

    private void walking(ServerLevel level) {
        if (taken()) {
            if (mind == null) {
                mind = new ScarabMind(this);
            }
            driven(level);
            return;
        }
        if (quiet) {
            step(level, ledForward, ledRight);
            return;
        }
        if (mind == null) {
            mind = new ScarabMind(this);
        }
        mind.tick(level);
        step(level, mind.forward, mind.right);
    }

    /** One tick of legs. */
    private void step(ServerLevel level, float forward, float right) {
        ScarabWalk walk = walk();
        walk.tick(forward, right);
        walk.write(stance);
        stance.planted = 1.0f;
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            if ((walk.landed >> i & 1) == 0) {
                continue;
            }
            // Everyone sees it a moment later than it is here.
            steps.add(new Step(tickCount + 2, new Vec3(walk.footX(i), walk.footY(i), walk.footZ(i))));
        }
        while (!steps.isEmpty() && steps.getFirst().when <= tickCount) {
            Vec3 foot = steps.removeFirst().foot;
            ScarabGround.crush(level, this, foot, 2.4, 5.0, 60);
            Shots.of(level).rock("objects/giants/scarab/fx/footsteps/step_impact", this, foot);
            for (LivingEntity under : level.getEntitiesOfClass(LivingEntity.class,
                    new AABB(foot, foot).inflate(2.3, 0.0, 2.3).expandTowards(0, 2.5, 0), LivingEntity::isAlive)) {
                if (!aboard(under)) {
                    under.hurtServer(level, damageSources().fallingBlock(this), 300.0f);
                }
            }
        }
        if (stance.march > 0.3f && tickCount % 3 == 0) {
            // Whatever the hull walks into and cannot hold it up comes down.
            for (int n = 0; n < 3; n++) {
                Vec3 at = place((random.nextFloat() - 0.5f) * 20.0f, 9.0f + random.nextFloat() * 20.0f, (random.nextFloat() - 0.5f) * 44.0f);
                ScarabGround.crush(level, this, at, 2.0, 4.0, 24);
            }
        }
        if (stance.march > 0.05f) {
            // Nothing of a wood it walks through is left in the way of anybody who stands on it.
            for (ServerPlayer who : level.players()) {
                if (who.distanceToSqr(this) < 50.0 * 50.0 && !who.isSpectator() && aboard(who)) {
                    ScarabGround.crush(level, this, who.position(), 2.5, 4.0, 60);
                }
            }
        }
    }

    // ------------------------------------------------------------------ going down

    private void buckle(ServerLevel level) {
        if (stage() != Stage.WALKING) {
            return;
        }
        go(Stage.BUCKLING);
        lie(level, SUNK);
        stance.beam = 0.0f;
    }

    /** Works out how the hull will come to rest on the ground under it. */
    private void lie(ServerLevel level, float sunk) {
        double[][] at = new double[15][];
        double sumY = 0, zz = 0, zy = 0, xx = 0, xy = 0;
        int n = 0;
        for (int fore = -2; fore <= 2; fore++) {
            for (int side = -1; side <= 1; side++) {
                double mz = fore * 7.0, mx = side * 5.5;
                Vec3 p = place((float) mx, 0.0f, (float) mz);
                double h = ScarabGround.footing(level, p.x, p.z, stance.y) - stance.y;
                at[n++] = new double[] {mx, h, mz};
                sumY += h;
                zz += mz * mz;
                zy += mz * h;
                xx += mx * mx;
                xy += mx * h;
            }
        }
        double mean = sumY / n, riseZ = zy / zz, riseX = xy / xx;
        // Forward is -z: ground that rises towards the back tips the nose down.
        liePitch = (float) Math.clamp(-Math.atan(riseZ), -0.436, 0.436);
        lieRoll = (float) Math.clamp(Math.atan(riseX), -0.436, 0.436);
        double over = 0;
        for (double[] p : at) {
            over = Math.max(over, p[1] - (mean - Math.tan(liePitch) * p[2] + Math.tan(lieRoll) * p[0]));
        }
        lieLift = (float) Math.clamp(mean + Math.min(over, 2.5) + sunk, -6.0, 9.0);
    }

    private void buckled(ServerLevel level) {
        // Feet that are in the air come down first.
        ScarabWalk walk = walk();
        walk.halt();
        step(level, 0.0f, 0.0f);
        float down = switch (stage()) {
            case BUCKLING -> (float) Math.pow(Math.min(1.0f, stageTicks / (LOWER_SECONDS * 20.0f)), 1.5);
            case RISING -> 0.5f + 0.5f * Mth.cos(Math.min(1.0f, stageTicks / (RAISE_SECONDS * 20.0f)) * Mth.PI);
            default -> 1.0f;
        };
        lower(down);
        stance.wobble = Math.max(stage() == Stage.BUCKLING ? 1.0f - 0.8f * down * down : 0.2f * down, 0.0f);
        switch (stage()) {
            case BUCKLING -> {
                if (stageTicks >= LOWER_SECONDS * 20.0f) {
                    go(Stage.DOWN);
                    Shots.of(level).show("objects/giants/scarab/fx/footsteps/jump_land_impact", this, position(), new Vec3(0, 1, 0), Vec3.ZERO);
                }
            }
            case DOWN -> {
                if (!parked && stageTicks >= rest(level) * 20.0f) {
                    go(Stage.RISING);
                    for (Section s : Section.values()) {
                        if (s.leg()) {
                            wounds.set(wounds.body.part(s.part), 1.0f);
                        }
                    }
                    showHealth();
                }
            }
            case RISING -> {
                if (stageTicks >= RAISE_SECONDS * 20.0f) {
                    stance.buckle = stance.lift = stance.pitch = stance.roll = stance.wobble = 0.0f;
                    go(Stage.WALKING);
                }
            }
            default -> { }
        }
    }

    /** Lies there until somebody lets it get up. */
    private boolean parked;

    public boolean parked() {
        return parked;
    }

    /** Has it lie down here at once and stay that way, its crew about it; or lets it get up again. */
    public void parks(boolean is) {
        if (is && !parked && level() instanceof ServerLevel level) {
            stance.beam = 0.0f;
            lie(level, SUNK);
            lower(1.0f);
            go(Stage.DOWN);
        }
        parked = is;
    }

    /** Puts a crew aboard one that minds its own business. */
    public void mans() {
        if (level() instanceof ServerLevel level) {
            boolean was = quiet;
            quiet = false;
            Scarabs.man(level, this);
            quiet = was;
        }
    }

    /** Stands somebody on a floor of it, counted as it was built: right, up from the ground, back. @return whether there is one */
    public boolean stands(Entity who, float right, float up, float back) {
        if (!(level() instanceof ServerLevel level) || Hulls.of(level) == null) {
            return false;
        }
        Vec3 from = place(right, up + 1.5f, back);
        HullWorld.Hit floor = Hulls.of(level).world().hit(from.x, from.y, from.z, 0, -5, 0, b -> b.owner() == this);
        if (floor == null || floor.at() <= 0.0 || floor.ny() < 0.6f) {
            return false;
        }
        who.stopRiding();
        who.teleportTo(from.x, from.y - 5 * floor.at() + 0.05, from.z);
        return true;
    }

    private static float rest(ServerLevel level) {
        return REST_SECONDS[switch (dev.halo3mc.HaloDifficulty.current(level.getDifficulty())) {
            case LEGENDARY -> 3;
            case HEROIC -> 2;
            case NORMAL -> 1;
            default -> 0;
        }];
    }

    private void lower(float down) {
        stance.buckle = down;
        stance.lift = lieLift * down;
        stance.pitch = liePitch * down;
        stance.roll = lieRoll * down;
    }

    private void die(ServerLevel level) {
        if (stage() == Stage.DYING || stage() == Stage.WRECK) {
            return;
        }
        if (stance.buckle < 0.05f) {
            lie(level, DEAD_SUNK);
        }
        go(Stage.DYING);
        stance.beam = 0.0f;
        Shots.of(level).wear("objects/giants/scarab/fx/destruction/init_explosion", this, "fx_engine_core", this);
        for (Arms.Consequence c : wounds.body.sections.get(wounds.body.part("death")).then) {
            if (c.delay > 1.0f) {
                Shots.of(level).wear(c.delayEffect, this, c.delayMarker, this); // it tears itself apart until it goes up
            }
        }
    }

    private void dying(ServerLevel level) {
        walk().halt();
        step(level, 0.0f, 0.0f);
        // It sinks under a quarter of its own weight, the way the tag has it.
        float down = Math.min(1.0f, stageTicks / (float) FALL_TICKS);
        down *= down;
        stance.dead = down;
        if (stance.buckle < 1.0f) {
            lower(Math.max(stance.buckle, down));
        }
        stance.wobble = 0.35f + 0.65f * stageTicks / BLOW_UP_TICKS;
        if (stageTicks >= BLOW_UP_TICKS) {
            blowUp(level);
        }
    }

    /** Fifteen seconds after its engine went, everything does. */
    private void blowUp(ServerLevel level) {
        Shots shots = Shots.of(level);
        double[] origin = new double[3];
        for (Arms.Consequence c : wounds.body.sections.get(wounds.body.part("death")).then) {
            if (c.delay > 1.0f) {
                shots.wear(c.effect, this, c.marker, this);
                shots.wear(c.exactEffect, this, c.marker, this);
            }
        }
        // Whoever is still aboard goes with it.
        for (LivingEntity on : level.getEntitiesOfClass(LivingEntity.class, new AABB(position(), position()).inflate(40.0, 45.0, 40.0),
                e -> e.isAlive() && aboard(e))) {
            on.hurtServer(level, damageSources().explosion(this, null), on.getMaxHealth() * 20.0f);
        }
        shots.burst(this, Arms.get().hurts.get("objects/giants/scarab/damage_effects/scarab_death_explosion"), place(0.0f, 8.0f, 4.0f), this);
        dev.halo3mc.HaloDestruction.blast(level, place(0.0f, 1.0f, -10.0f), 7.0f, 5.0f, this);
        dev.halo3mc.HaloDestruction.blast(level, place(0.0f, 1.0f, 10.0f), 7.0f, 5.0f, this);
        for (var gun : List.copyOf(guns)) {
            gun.ejectPassengers();
            gun.hurtServer(level, damageSources().explosion(this, null), gun.maxHealth() * 10.0f);
        }
        wounds.die(null, false);
        showHealth();
        stance.wobble = 0.0f;
        go(Stage.WRECK);
        crew.clear();
        Hulls.refresh(this);
    }

    // ------------------------------------------------------------------ being hurt

    private void heal(ServerLevel level) {
        if (stage() == Stage.WALKING && tickCount % 5 == 0) {
            wounds.rest(0.25f);
            showHealth();
        }
    }

    private boolean hurts(Entity from) {
        return stage() != Stage.ARRIVING && stage() != Stage.DYING && stage() != Stage.WRECK && from != this
                && (from == null || !crew.contains(from.getUUID()) && from != driver());
    }

    /** Those who fight along wear its legs down, but bringing it down is left to the players. This number is ours, not Halo's. */
    private static final float HELPERS = 0.3f;

    private static float share(Entity from) {
        return from instanceof dev.halo3mc.entity.HaloMobEntity ? HELPERS : 1.0f;
    }

    /** When something last did it harm, in ticks of its own; and how long one of ours is left alone before it mends, and how long all of a leg takes then. */
    private int harmed = -100_000;
    private static final int LEFT_ALONE = 20 * 20;
    private static final float MENDS = 90.0f;

    /**
     * What gets through to one that somebody has taken: rockets, tanks, mortars, beams and other Scarabs. In Halo everything wears a leg down
     * a little, which nobody has to live with for longer than one fight; here a night of small teeth took one down. The owner's rule.
     */
    static boolean heavy(Arms.Hurt hurt) {
        if (hurt.category.equals("melee") || hurt.category.equals("grenade") || hurt.category.equals("falling") || hurt.path.contains("/grenade/") || hurt.path.contains("needler") || hurt.path.contains("/characters/")) {
            return false;
        }
        return hurt.path.contains("/giants/") || hurt.path.contains("spartan_laser") || hurt.path.contains("gauss") || hurt.category.equals("high_explosive") || hurt.category.equals("mounted_weapon")
                || hurt.wide() && Math.max(hurt.most, hurt.mostHigh) >= 90.0f;
    }

    /** One of ours that is left alone mends by itself, and at a base of ours at once. */
    private void mends(ServerLevel level) {
        if (!taken() || tickCount % 20 != 0 || stage() != Stage.WALKING || tickCount - harmed < LEFT_ALONE) {
            return;
        }
        boolean home = dev.halo3mc.frontier.Frontier.of(level).nearest(position(), 60.0, dev.halo3mc.frontier.Site::ours) != null;
        boolean better = false;
        for (Section s : Section.values()) {
            int part = wounds.body.part(s.part);
            float left = s.leg() ? wounds.share(part) : 1.0f;
            if (left < 1.0f) {
                wounds.set(part, home ? 1.0f : Math.min(1.0f, left + 1.0f / MENDS));
                better = true;
            }
        }
        if (better) {
            showHealth();
        }
    }

    /** Takes a blow where it landed: a leg, a door, the shield over the engine or the engine itself. */
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (!(source instanceof Blow blow) || !(amount > 0.0f) || !Float.isFinite(amount) || !hurts(source.getEntity())) {
            return false;
        }
        if (taken() && !heavy(blow.hurt)) {
            return false;
        }
        harmed = tickCount;
        float scale = (blow.points <= 0.0f ? 1.0f : amount / (blow.points * Arms.HEALTH)) * share(source.getEntity());
        if (blow.skin.name().startsWith(INSIDE)) {
            return strain(level, blow, scale);
        }
        return feel(level, wounds.take(blow, 0.0f, scale), source.getEntity());
    }

    /** The panels in front of the engine: a shield that never comes back, then the frame that makes it. */
    private boolean strain(ServerLevel level, Blow blow, float scale) {
        if (inner == null || !wears(INNER)) {
            return false;
        }
        String skin = blow.skin.name().substring(INSIDE.length());
        Blow on = new Blow(level, blow.getDirectEntity(), blow.getEntity(), blow.hurt, blow.points, inner.skin(skin), blow.at, blow.way, blow.direct);
        Wounds.Harm harm = inner.take(on, innerShield, scale);
        innerShield -= harm.shield;
        Shots shots = Shots.of(level);
        if (harm.shieldBroke) {
            innerShield = 0.0f;
            inner.state("shield", "destroyed");
            shots.wear(inner.body.shieldGone, this, INNER, blow.getEntity());
        }
        Wounds.play(shots, this, harm, blow.getEntity());
        if (harm.kills || harm.shatters || inner.share(0) <= 0.0f) {
            wounds.lose(INNER);
        }
        showHealth();
        return harm.shield > 0.0f || harm.body > 0.0f || !harm.then.isEmpty();
    }

    /** So many points off one part, whatever they come from. */
    boolean hurt(ServerLevel level, DamageSource source, float amount, Section section) {
        return amount > 0.0f && hurts(source.getEntity())
                && feel(level, wounds.spend(wounds.body.part(section.part), amount / Arms.HEALTH), source.getEntity());
    }

    /** Ruins a part of it at once; false when it has none of that name. */
    public boolean ruin(ServerLevel level, String part) {
        for (Section section : Section.values()) {
            if (section.name().equalsIgnoreCase(part)) {
                return hurt(level, level.damageSources().generic(), 1.0e6f, section);
            }
        }
        return false;
    }

    /** Lets come of a blow what its file says: pieces fly off, it roars, buckles or is done for. */
    private boolean feel(ServerLevel level, Wounds.Harm harm, Entity from) {
        Wounds.play(Shots.of(level), this, harm, from);
        showHealth();
        if (from instanceof LivingEntity who && mind != null) {
            mind.provoked(who);
        }
        boolean over = false;
        boolean falls = false;
        for (Arms.Consequence c : harm.then) {
            over |= c.flags.contains("kills_object");
            falls |= c.flags.contains("buckles_giants");
        }
        if (over) {
            die(level);
        } else if (falls) {
            buckle(level);
        }
        return true;
    }

    /** A blast is felt by the places its file names for that, and by the engine only where nothing is in between. */
    public void blast(ServerLevel level, Entity what, Entity who, Arms.Hurt hurt, Vec3 centre, float scale) {
        float reach = Math.max(hurt.outer, hurt.spikeReach);
        double[] origin = new double[3];
        Frame f = hurts(who) && position().distanceTo(centre) < reach + 80.0 ? frame(origin) : null;
        if (f == null || taken() && !heavy(hurt)) {
            return;
        }
        harmed = tickCount;
        scale *= share(who);
        double[] nearest = new double[wounds.body.sections.size()];
        java.util.Arrays.fill(nearest, Double.MAX_VALUE);
        int engine = wounds.body.part(Section.ENGINE.part);
        Matrix4f m = new Matrix4f();
        for (Arms.Mark mark : wounds.body.marks) {
            if (mark.section() < 0 || mark.section() >= nearest.length || f.pieces.getFirst().marker(mark.marker(), m) == null) {
                continue;
            }
            Vec3 at = new Vec3(origin[0] + m.m30(), origin[1] + m.m31(), origin[2] + m.m32());
            double far = Math.max(0.0, at.distanceTo(centre) - mark.size());
            if (far >= reach || far >= nearest[mark.section()]) {
                continue;
            }
            if (mark.section() == engine) {
                Flight.Contact between = Bodies.meet(this, centre, at, 0.0f);
                if (between != null && between.skin().startsWith(INSIDE)) {
                    strain(level, new Blow(level, what, who, hurt, hurt.pointsAt((float) far), Bodies.skin(this, between.skin()),
                            centre, at.subtract(centre).normalize(), false), scale);
                    continue;
                }
                if (between != null && wounds.skin(between.skin()).section() != engine) {
                    continue;
                }
            }
            nearest[mark.section()] = far;
        }
        for (int i = 0; i < nearest.length; i++) {
            if (nearest[i] < reach && stage() != Stage.DYING) {
                Blow blow = new Blow(level, what, who, hurt, hurt.pointsAt((float) nearest[i]), wounds.body.of(i), centre, Vec3.ZERO, false);
                feel(level, wounds.take(blow, 0.0f, scale), who);
            }
        }
    }

    // ------------------------------------------------------------------ being aimed at

    @Override
    public HaloFactions.Team side() {
        return taken() ? HaloFactions.Team.UNSC : HaloFactions.Team.COVENANT;
    }

    /** Lying down it is nothing to shoot at from below, only something to get into. */
    @Override
    public boolean fights() {
        return !quiet && (!taken() || driver() != null) && (stage() == Stage.WALKING || stage() == Stage.BUCKLING);
    }

    private List<Vec3> weak = List.of();
    private long weakAt = Long.MIN_VALUE;

    /** Its legs, while they stand. */
    @Override
    public List<Vec3> weak() {
        long now = level().getGameTime();
        double[] origin = new double[3];
        Frame f = weakAt == now ? null : frame(origin);
        if (f != null) {
            weakAt = now;
            List<Vec3> out = new ArrayList<>();
            Matrix4f m = new Matrix4f();
            for (Section s : Section.values()) {
                int part = wounds.body.part(s.part);
                if (!s.leg() || wounds.share(part) <= 0.0f) {
                    continue;
                }
                for (Arms.Mark mark : wounds.body.marks) {
                    if (mark.section() == part && f.pieces.getFirst().marker(mark.marker(), m) != null) {
                        out.add(new Vec3(origin[0] + m.m30(), origin[1] + m.m31(), origin[2] + m.m32()));
                    }
                }
            }
            weak = out;
        }
        return weak;
    }

    // ------------------------------------------------------------------ places on it

    private void pose() {
        if (!posed) {
            pose.solve(stance);
            posed = true;
        }
    }

    /** Which way its big gun points. */
    public Vec3 aims() {
        return Vec3.directionFromRotation(-stance.headPitch, stance.yaw + stance.headYaw);
    }

    /** What its big gun does: nothing at 0, gathering strength up to 1, burning above that. */
    public float beam() {
        return stance.beam;
    }

    /** A marker on the machine, in the world; the middle of the hull when there is none of that name. */
    public Vec3 marker(String name) {
        Matrix4f m = new Matrix4f();
        if (pose == null) {
            return position();
        }
        pose();
        return pose.marker(name, m) == null ? place(0.0f, 14.0f, 0.0f)
                : new Vec3(stance.x + m.m30(), stance.y + m.m31(), stance.z + m.m32());
    }

    /** A place given on the machine as it was built: right, up from the ground, back. */
    public Vec3 place(float right, float up, float back) {
        HullPose at = new HullPose();
        hullPose(null, at);
        var v = at.toWorld(new org.joml.Vector3d(right, up, back));
        return new Vec3(v.x, v.y, v.z);
    }

    /** Whether something stands on it, hangs on to it or is inside it. */
    public boolean aboard(Entity entity) {
        return crew.contains(entity.getUUID()) || Hulls.aboard(entity, this);
    }

    /** What to draw between two ticks. */
    public ScarabStance shown(float partial, ScarabStance out) {
        return out.mix(before, stance, partial);
    }

    @Override
    public String hullId() {
        return "scarab";
    }

    @Override
    public boolean hullSolid() {
        return rig != null && (!level().isClientSide() || shown);
    }

    @Override
    public boolean wrecked() {
        return stage() == Stage.WRECK;
    }

    @Override
    public void hullPose(HullSpec spec, HullPose out) {
        pose();
        pose.hull(stance, -1, out);
    }

    @Override
    public String[] hullLimbs() {
        return ScarabRig.LIMBS;
    }

    @Override
    public void limbPose(int limb, HullPose out) {
        pose();
        pose.hull(stance, rig.limb[limb], out);
    }

    /** Keeps vehicles, bodies and debris out of the hull. */
    private void obstruct(ServerLevel level) {
        if (obstacle != null && !obstacle.update(this)) {
            obstacle.close();
            obstacle = null;
        }
        if (obstacle == null) {
            obstacle = dev.halo3mc.physics.jolt.HaloJoltScarabSim.of(level, this);
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        super.remove(reason);
        Scarabs.forget(this);
        if (reason.shouldDestroy()) {
            guns.forEach(Entity::discard);
        }
        if (helm != null) {
            helm.discard();
            helm = null;
        }
        if (obstacle != null) {
            obstacle.close();
            obstacle = null;
        }
    }

    // ------------------------------------------------------------------ plumbing

    /** Keeps it from walking or shooting; for tests and for building scenes. */
    public void setQuiet(boolean quiet) {
        this.quiet = quiet;
    }

    /** Has one that stood about go to war. */
    public boolean wake() {
        if (!quiet || !(level() instanceof ServerLevel level)) {
            return false;
        }
        quiet = false;
        Scarabs.man(level, this);
        return true;
    }

    /** Walks a quiet one by hand: shares of full speed forward and to the right. */
    public void lead(float forward, float right) {
        ledForward = forward;
        ledRight = right;
    }

    private boolean wars;

    /** Whether a whole battle is being fought over it, with help for both sides. */
    public boolean wars() {
        return wars;
    }

    public void wars(boolean on) {
        wars = on;
    }

    public boolean quiet() {
        return quiet;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 1000.0 * 1000.0;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.putInt("stage", stage().ordinal());
        output.putInt("stage_ticks", stageTicks);
        output.putFloat("fall", fall);
        output.putBoolean("impacted", impacted);
        output.putFloat("yaw", stance.yaw);
        output.putFloat("buckle", stance.buckle);
        output.putBoolean("quiet", quiet);
        output.putBoolean("parked", parked);
        output.putBoolean("taken", taken());
        output.putBoolean("wars", wars);
        if (wounds != null) {
            for (Section s : Section.values()) {
                output.putFloat("strength_" + s.part, wounds.share(wounds.body.part(s.part)));
            }
            output.putString("broken", wounds.text());
            output.putFloat("inner_shield", innerShield);
            output.putString("guns", mounts != null && mounts.length > 0 ? String.join(" ", mounts)
                    : guns.stream().map(dev.halo3mc.vehicle.HaloVehicleEntity::hookedAt).collect(java.util.stream.Collectors.joining(" ")));
        }
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        parked = input.getBooleanOr("parked", false);
        Stage stage = Stage.values()[Math.clamp(input.getIntOr("stage", 1), 0, Stage.values().length - 1)];
        if (wounds != null) {
            for (Section s : Section.values()) {
                wounds.set(wounds.body.part(s.part), Math.clamp(input.getFloatOr("strength_" + s.part, 1.0f), 0.0f, 1.0f));
            }
            wounds.recall(input.getStringOr("broken", ""));
            innerShield = input.getFloatOr("inner_shield", innerShield);
            input.getString("guns").ifPresent(g -> mounts = g.isBlank() ? new String[0] : g.split(" "));
            if (inner != null && innerShield <= 0.0f) {
                inner.state("shield", "destroyed");
            }
        }
        quiet = input.getBooleanOr("quiet", false);
        entityData.set(TAKEN, input.getBooleanOr("taken", false));
        wars = input.getBooleanOr("wars", false);
        if (rig == null || !(level() instanceof ServerLevel)) {
            return;
        }
        float yaw = input.getFloatOr("yaw", getYRot());
        if (stage == Stage.ARRIVING) {
            arrive(position(), yaw);
            fall = input.getFloatOr("fall", DROP_FROM);
            impacted = input.getBooleanOr("impacted", false);
        } else {
            restore = stage;
            restoreTicks = input.getIntOr("stage_ticks", 0);
            restoreYaw = yaw;
        }
        showHealth();
    }

    /** Stands up again once the ground it was saved on is there. */
    boolean restored(ServerLevel level) {
        if (restore == null) {
            return true;
        }
        if (Double.isNaN(ScarabGround.height(level, getX(), getZ()))) {
            return false;
        }
        Stage stage = restore;
        restore = null;
        stand(getX(), getZ(), restoreYaw);
        if (stage != Stage.WALKING) {
            lie(level, stage == Stage.WRECK || stage == Stage.DYING ? DEAD_SUNK : SUNK);
            lower(1.0f);
            stance.dead = stage == Stage.WRECK ? 1.0f : 0.0f;
            go(stage == Stage.BUCKLING ? Stage.DOWN : stage);
            stageTicks = restoreTicks;
        }
        return true;
    }
}
