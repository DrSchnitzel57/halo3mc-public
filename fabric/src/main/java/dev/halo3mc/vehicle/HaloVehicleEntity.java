package dev.halo3mc.vehicle;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.HaloNetworking;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Blows;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Mounted;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Traverse;
import dev.halo3mc.arms.Wounds;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mind.Trigger;
import dev.halo3mc.physics.hull.HullCarrier;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.hull.HullPose;
import dev.halo3mc.physics.hull.HullSpec;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.physics.vehicle.VehicleSim;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Everything Halo lets people drive, and its guns on stands. This says who sits in it and what he may do there, what it
 * shoots, what it can take and what comes of it. {@link Drive} moves it about on the server; each game shows it where
 * the server says it is, a tick later and smoothed over.
 *
 * <p>Nothing here may name anything of the client: a server loads this class too.</p>
 */
public class HaloVehicleEntity extends Entity implements HullCarrier, Bodies.Framed {
    /** What a player's own game does with a machine every tick: his hands on the wheel. */
    public interface ClientController {
        void tick(HaloVehicleEntity vehicle);
    }

    private static ClientController clientController;

    public static void setClientController(ClientController controller) {
        clientController = controller;
    }

    private static final EntityDataAccessor<Float> DATA_HEALTH = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.FLOAT);
    /** Which parts of it are broken and how badly. */
    private static final EntityDataAccessor<String> DATA_BROKEN = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> DATA_WRECK = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.BOOLEAN);
    /** Who sits where and what he is up to. */
    private static final EntityDataAccessor<String> DATA_CREW = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.STRING);
    /** What it hangs from: the other's number and the marker, or empty. */
    private static final EntityDataAccessor<String> DATA_HOOK = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> DATA_HORN = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_BOOSTING = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.BOOLEAN);
    /** Ticks its engine stays dead. */
    private static final EntityDataAccessor<Integer> DATA_STUN = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.INT);
    /** Whether it lies on its roof. */
    private static final EntityDataAccessor<Boolean> DATA_FLIPPED = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.BOOLEAN);
    /** One byte per gun, counting its shots, so everyone sees it kick. See {@link #gun}. */
    private static final EntityDataAccessor<Integer> DATA_SHOTS = SynchedEntityData.defineId(HaloVehicleEntity.class, EntityDataSerializers.INT);

    final String vehicleId;
    private final HaloCrew crew = new HaloCrew(this);
    private final Drive drive = new Drive(this);
    /** What it does to what it runs into, and what that does to it. */
    private final HaloCrash crash = new HaloCrash(this);

    public HaloVehicleEntity(EntityType<? extends HaloVehicleEntity> type, Level level) {
        this(type, level, "warthog");
    }

    public HaloVehicleEntity(EntityType<? extends HaloVehicleEntity> type, Level level, String vehicleId) {
        super(type, level);
        this.vehicleId = vehicleId;
        entityData.set(DATA_HEALTH, maxHealth());
    }

    public String vehicleId() {
        return vehicleId;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_HEALTH, 100f);
        builder.define(DATA_BROKEN, "");
        builder.define(DATA_WRECK, false);
        builder.define(DATA_CREW, "");
        builder.define(DATA_HOOK, "");
        builder.define(DATA_HORN, false);
        builder.define(DATA_BOOSTING, false);
        builder.define(DATA_STUN, 0);
        builder.define(DATA_FLIPPED, false);
        builder.define(DATA_SHOTS, 0);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> what) {
        super.onSyncedDataUpdated(what);
        if (DATA_CREW.equals(what) && level().isClientSide() && crew != null) {
            crew.heard(entityData.get(DATA_CREW));
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.putString("halo_vehicle", vehicleId);
        output.putFloat("halo_health", health());
        output.putString("halo_seats", crew.saved());
        output.putInt("halo_turret_ammo", carriedAmmo);
        output.putInt("halo_turret_reserve", carriedReserve);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        entityData.set(DATA_HEALTH, input.getFloatOr("halo_health", health()));
        crew.restore(input.getStringOr("halo_seats", ""));
        carriedAmmo = input.getIntOr("halo_turret_ammo", -1);
        carriedReserve = input.getIntOr("halo_turret_reserve", 0);
    }

    @Override
    public void onRemoval(RemovalReason reason) {
        super.onRemoval(reason);
        drive.close();
    }

    /** Whatever carries it puts it back itself. */
    @Override
    public boolean shouldBeSaved() {
        return !hooked() && super.shouldBeSaved();
    }

    @Override
    public boolean isPickable() {
        return !Machines.isHelm(vehicleId);
    }

    @Override
    public boolean canBeCollidedWith(Entity other) {
        return !isRemoved() && !Machines.isStaticTurret(vehicleId) && !Hulls.hasHull(vehicleId)
                && (other == null || !hasPassenger(other) && !other.isPassengerOfSameVehicle(this));
    }

    /** How far off it is drawn, blocks around it. */
    public double spread() {
        return "elephant".equals(vehicleId) ? 24.0 : 8.0;
    }

    /** Minecraft throws out whoever hangs in the air for long, unless what he sits in can fly. */
    @Override
    public boolean isFlyingVehicle() {
        return switch (VehicleSim.modeFor(vehicleId)) {
            case HOVER, FLIGHT, VTOL -> true;
            default -> false;
        };
    }

    // ------------------------------------------------------------------ aboard

    /** Who sits where. */
    public HaloCrew crew() {
        return crew;
    }

    void showCrew(String text) {
        entityData.set(DATA_CREW, text);
    }

    /** Seat index of a rider, or -1 when he is not aboard. */
    public int seatIndexOf(Entity rider) {
        return crew.seat(rider);
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        crew.joined(passenger);
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        crew.left(passenger);
        recentRider = passenger;
        recentUntil = tickCount + JUST_LEFT;
    }

    /** For this long whoever got out is not run over by it: he lands inside its own box. */
    private static final int JUST_LEFT = 30;
    private Entity recentRider;
    private int recentUntil;

    /** Whether somebody is aboard, or only just got out. */
    boolean isCrew(Entity entity) {
        return getPassengers().contains(entity) || recentRider == entity && tickCount < recentUntil;
    }

    @Override
    public boolean canAddPassenger(Entity passenger) {
        if (wrecked() || !crew.room(passenger)) {
            return false;
        }
        // Marines come along with whoever drives, but take nobody's wheel.
        return passenger instanceof Player || getControllingPassenger() instanceof Player
                && passenger instanceof HaloMobEntity mob && mob.team() == HaloFactions.Team.UNSC;
    }

    /** Set while a level keeps its seats for the players. */
    private boolean reserved;

    public void reserve(boolean now) {
        reserved = now;
    }

    /** Whether somebody may get in by himself at all. */
    public boolean admits(Entity who) {
        return (!reserved || !(who instanceof HaloMobEntity)) && (!Machines.isHelm(vehicleId) || carrier() instanceof Carrier c && c.admits(hookedAt(), who));
    }

    @Override
    public LivingEntity getControllingPassenger() {
        return !Machines.isStaticTurret(vehicleId) && crew.at(HaloVehicleSeats.SEAT_DRIVER) instanceof Player player ? player : null;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
        if (level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        return (isFlipped() ? flipVehicle(player) : crew.climb(player)) ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 at = crew.landing(passenger);
        return at != null ? at : super.getDismountLocationForPassenger(passenger);
    }

    @Override
    public Vec3 getPassengerRidingPosition(Entity passenger) {
        return seated(crew.seat(passenger));
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction move) {
        Vec3 at = seated(crew.seat(passenger));
        move.accept(passenger, at.x, at.y, at.z);
    }

    /** Where the feet of whoever sits there are. */
    private Vec3 seated(int number) {
        HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(vehicleId, number);
        Vec3 held = number < HaloCrew.GRAB || seat == null ? null : crew.place(seat.mount(), seat.marker(), null);
        if (held != null) {
            return held.subtract(0.0, 1.0, 0.0);
        }
        Vector3f at = seat == null ? new Vector3f(0.0f, 0.55f, 0.0f) : new Vector3f(seat.x(), seat.y(), seat.z());
        attitude().transform(at);
        return position().add(at.x, at.y, at.z);
    }

    /** Mount, dismount, horn and the rest of what a player asks for with a key. */
    public static void handleVehicleAction(ServerPlayer player, HaloNetworking.VehicleActionPayload payload) {
        HaloVehicleEntity named = player.level().getEntity(payload.entityId()) instanceof HaloVehicleEntity v ? v : null;
        HaloVehicleEntity his = player.getVehicle() instanceof HaloVehicleEntity v ? v : null;
        switch (payload.action()) {
            case "mount" -> {
                if (named != null && !player.isPassenger()) {
                    named.crew.climb(player);
                }
            }
            case "dismount" -> {
                if (his != null) {
                    his.crew.leave(player);
                }
            }
            case "trade" -> {
                if (player.level().getEntity(payload.entityId()) instanceof HaloMobEntity with) {
                    dev.halo3mc.combat.Trade.trade(player, with);
                }
            }
            case "horn", "hush" -> {
                if (his != null && Machines.hasHorn(his.vehicleId)) {
                    his.entityData.set(DATA_HORN, payload.action().equals("horn"));
                }
            }
            case "scope" -> {
                if (his != null && Machines.isHelm(his.vehicleId)) {
                    dev.halo3mc.story.Moments.does(player, "scarab_zoom");
                }
            }
            case "secondary" -> {
                if (his != null && his.crew.working(HaloVehicleSeats.SEAT_DRIVER) == player) {
                    his.pull(0, 1);
                }
            }
            case "scarab_swap" -> {
                if (his != null && his == named && Machines.isHelm(his.vehicleId)
                        && his.carrier() instanceof dev.halo3mc.scarab.HaloScarab scarab
                        && scarab.driver() == player) {
                    scarab.swapWeapon();
                }
            }
            case "strike" -> {
                if (his != null) {
                    his.crew.strike(player, "");
                }
            }
            case "tear" -> {
                if (his != null && his.crew.working(HaloVehicleSeats.SEAT_DRIVER) == player) {
                    his.tear(player.level(), player);
                }
            }
            default -> {
                if (his != null && payload.action().startsWith("plant:")) {
                    his.crew.strike(player, payload.action().substring(6));
                }
            }
        }
    }

    /** From how far off somebody can get in, in blocks. */
    public static final double MOUNT_RANGE = 5.0;

    // ------------------------------------------------------------------ driving

    /** What a player aboard does with his hands. */
    public static void heed(Player player, HaloNetworking.HelmPayload helm) {
        if (!(player.getVehicle() instanceof HaloVehicleEntity machine) || machine.getId() != helm.entityId()) {
            return;
        }
        int seat = machine.crew.seat(player);
        if (machine.crew.working(seat) != player || seat >= HaloCrew.GRAB) {
            return;
        }
        if (Machines.isHelm(machine.vehicleId)) {
            if (player instanceof ServerPlayer who && machine.carrier() instanceof Carrier c) {
                c.heed(machine.hookedAt(), who, helm);
            }
            return;
        }
        if (seat == HaloVehicleSeats.SEAT_DRIVER) {
            machine.drive.steer(player, helm.gas(), helm.turn(), helm.slide(), helm.brake(), helm.boost(), helm.yaw(), helm.pitch());
        }
        int gun = machine.gunOf(seat);
        if (!helm.aim().equals(Vec3.ZERO) && helm.aim().distanceToSqr(machine.position()) < 1000.0 * 1000.0) {
            machine.aimed[gun] = helm.aim();
            machine.aimedAt[gun] = player.level().getGameTime();
        }
        if (helm.firing() && Machines.mayFireTurret(machine.vehicleId, seat, machine.gunners())) {
            machine.pull(gun, 0);
        }
    }

    /**
     * One of Halo's creatures at the wheel.
     *
     * @param yaw where it wants to go, in degrees; the machine turns there by itself
     */
    public void pilot(HaloMobEntity who, float gas, float yaw, float strafe, boolean brake, boolean boost) {
        if (crew.working(HaloVehicleSeats.SEAT_DRIVER) == who) {
            drive.steer(who, gas, 0.0f, strafe, brake, boost, yaw, pitched);
        }
    }

    private float pitched;

    /** Points a flyer's nose, in degrees down. */
    public void look(float pitch) {
        pitched = pitch;
        drive.look(pitch);
    }

    /** Whether somebody has his hands on it. */
    public boolean steered() {
        return drive.held();
    }

    /** Whether its engines run. */
    public boolean running() {
        return crew.at(HaloVehicleSeats.SEAT_DRIVER) != null && isAlive();
    }

    /** Whether its doors and hatches are shut; most shut when somebody gets in to drive. */
    public boolean shut() {
        return crew.at(HaloVehicleSeats.SEAT_DRIVER) != null;
    }

    /** How strongly its gravity lift runs, 0 to 1. */
    public float lifting() {
        return 0.0f;
    }

    /** Whether somebody leans on its horn. */
    public boolean hooting() {
        return entityData.get(DATA_HORN);
    }

    public boolean boosting() {
        return entityData.get(DATA_BOOSTING);
    }

    /** Whether it lies on its roof. */
    public boolean isFlipped() {
        return entityData.get(DATA_FLIPPED);
    }

    /** Heaves it back onto its wheels. */
    public boolean flipVehicle(Player player) {
        if (!isFlipped()) {
            return false;
        }
        drive.upright();
        entityData.set(DATA_FLIPPED, false);
        return true;
    }

    /** Ticks its engine stays dead. */
    public int stunTicks() {
        return entityData.get(DATA_STUN);
    }

    public boolean stunned() {
        return stunTicks() > 0;
    }

    /** Its engine and guns go dead for as long as its own files say, with the sparks that belong to that. */
    public void shortOut(ServerLevel level, Entity by) {
        Arms.Body body = Bodies.of(this);
        var unit = body == null ? null : body.machine.in("unit");
        float seconds = unit == null ? 0f : unit.number("emp_disabled_time");
        if (seconds <= 0f || wrecked()) {
            return;
        }
        if (!stunned()) {
            Shots.of(level).wear(unit.path("emp_disabled_effect"), this, "", by);
        }
        applyStun(Math.round(seconds * 20f));
    }

    public void applyStun(int ticks) {
        entityData.set(DATA_STUN, Math.max(stunTicks(), ticks));
    }

    /** Changes its speed at once, blocks a second. */
    public void shove(Vec3 change) {
        if (level() instanceof ServerLevel level && drive.body(level) != null) {
            drive.sim().kick(change.x, change.y, change.z);
        }
    }

    /**
     * A blast goes off near it: it is thrown away from that and up, light ones onto their roofs.
     *
     * @param strength what the blast says it throws with, world units a second
     */
    public void blown(ServerLevel level, Vec3 from, float reach, float strength) {
        if (reach <= 0.0f || drive.body(level) == null) {
            return;
        }
        Vec3 middle = position().add(0.0, Math.max(0.5, getBbHeight() * 0.45), 0.0), out = middle.subtract(from);
        double far = out.length(), left = 1.0 - far / (reach * 1.45);
        if (left <= 0.0) {
            return;
        }
        VehicleSim body = drive.sim();
        Vec3 way = (far > 1.0e-4 ? out.scale(1.0 / far) : new Vec3(0.0, 1.0, 0.0)).add(0.0, 0.55, 0.0).normalize();
        Vec3 push = way.scale(Math.min((strength > 0.0f ? strength : 2.0f) * left * 19800.0 / Math.max(150.0f, body.mass()), 29.7));
        double offX = Math.clamp(-out.x, -2.0, 2.0), offY = Math.clamp(-out.y, -0.2, 0.2), offZ = Math.clamp(-out.z, -2.0, 2.0);
        boolean rolls = left > 0.5 && body.mass() < 5000.0f && Math.abs(offX) + Math.abs(offZ) > 0.35;
        // Even a rocket underneath tosses a car a few blocks up, not over the trees.
        double away = push.horizontalDistance(), share = away > 4.5 ? 4.5 / away : 1.0;
        double toss = Math.clamp(push.y * 4.0 / 3.0, rolls ? 7.2 : 4.5, 9.5);
        body.kickAt(push.x * share, toss, push.z * share, offX, offY - 0.65, offZ);
        if (rolls) {
            // The side nearest the blast goes up, whichever way the car is facing; it comes down on the edge of its roof.
            float facing = getYRot() * Mth.DEG_TO_RAD;
            double lifted = offZ * Mth.sin(facing) + offX * Mth.cos(facing);
            body.roll((lifted < 0.0 ? -1.0 : 1.0) * 2.2 * 12.7 / (2.0 * toss));
        }
    }

    /** Moves by its own rules rather than on wheels or air cushions; false for everything a driver steers. */
    protected boolean flies(ServerLevel level) {
        return false;
    }

    /** Puts one that {@link #flies} somewhere and tells everybody in sight; {@code speed} is blocks a tick. */
    protected void fly(ServerLevel level, Vec3 at, float yaw, float pitch, float roll, Vec3 speed) {
        setPos(at);
        setYRot(yaw);
        setDeltaMovement(speed);
        attitude.rotationY((180.0f - yaw) * Mth.DEG_TO_RAD).rotateZ(roll * Mth.DEG_TO_RAD).rotateX(-pitch * Mth.DEG_TO_RAD);
        leans = true;
        tell(0.0f);
    }

    // ------------------------------------------------------------------ hanging from something

    private Entity carrier;
    private final Matrix4f hook = new Matrix4f();

    /** Whether something else carries it about. */
    public boolean hooked() {
        return !entityData.get(DATA_HOOK).isEmpty();
    }

    /** What carries it, or null. */
    public Entity carrier() {
        String text = entityData.get(DATA_HOOK);
        if (text.isEmpty()) {
            return carrier = null;
        }
        int id = Integer.parseInt(text, 0, text.indexOf(' '), 10);
        if (carrier == null || carrier.getId() != id || carrier.isRemoved()) {
            carrier = level().getEntity(id);
        }
        return carrier;
    }

    /** The marker of {@link #carrier} it hangs at. */
    public String hookedAt() {
        String text = entityData.get(DATA_HOOK);
        return text.substring(text.indexOf(' ') + 1);
    }

    /** Hangs it from a marker of something, from now on. */
    public <C extends Entity & Carrier> void hook(C to, String marker) {
        drive.close();
        carrier = to;
        entityData.set(DATA_HOOK, to.getId() + " " + marker);
        hang();
    }

    /** Lets go of whatever holds it; it leaves with the speed it was carried at. */
    public void drop() {
        if (hooked()) {
            Vec3 speed = carrier() instanceof Carrier c ? c.pace() : Vec3.ZERO;
            entityData.set(DATA_HOOK, "");
            carrier = null;
            setDeltaMovement(speed);
            shove(speed.scale(20.0));
        }
    }

    /** Goes wherever its hook is now. False when it hangs from nothing. */
    private boolean hang() {
        if (!hooked()) {
            return false;
        }
        double[] origin = new double[3];
        Entity by = carrier();
        Matrix4f at = by instanceof Carrier c ? c.spot(hookedAt(), origin, hook) : null;
        if (at == null) {
            if (!level().isClientSide()) {
                drop();
            }
            return level().isClientSide();
        }
        Quaternionf turn = at.getNormalizedRotation(new Quaternionf());
        setPos(origin[0] + at.m30(), origin[1] + at.m31() - lift(), origin[2] + at.m32());
        Vector3f nose = turn.transform(new Vector3f(0.0f, 0.0f, -1.0f));
        setYRot((float) Math.toDegrees(Math.atan2(-nose.x, nose.z)));
        setDeltaMovement(((Carrier) by).pace());
        before.set(leans ? attitude : turn);
        attitude.set(turn);
        leans = true;
        return true;
    }

    // ------------------------------------------------------------------ where it is

    /** How it leans, and how it did a tick ago; the model's own turn in the world. */
    private final Quaternionf attitude = new Quaternionf();
    private final Quaternionf before = new Quaternionf();
    /** Whether that is known at all yet. */
    private boolean leans;
    private float wheels;
    /** The last word of the server, for as long as it has not been taken in. */
    private HaloNetworking.VehiclePosePayload heard;
    private final Track track = new Track();
    private final HaloPoseSmoother smoother = new HaloPoseSmoother();
    private long smoothedAt;

    /** How it is turned and how it leans; what is in front of the model is -Z. */
    public Quaternionf attitude() {
        return leans ? new Quaternionf(attitude) : new Quaternionf().rotationY((180.0f - getYRot()) * Mth.DEG_TO_RAD);
    }

    /** The same between two ticks, for whoever draws it. */
    public Quaternionf attitude(float partialTick) {
        return leans ? new Quaternionf(before).slerp(attitude, Math.clamp(partialTick, 0.0f, 1.0f)) : attitude();
    }

    /** How far its front wheels are turned, in degrees to the right. */
    public float wheelSteerDeg() {
        return wheels;
    }

    @Override
    public String hullId() {
        return vehicleId;
    }

    @Override
    public boolean hullSolid() {
        return !Machines.isStaticTurret(vehicleId);
    }

    @Override
    public void hullPose(HullSpec spec, HullPose out) {
        out.setYaw(getX(), getY() + spec.lift(), getZ(), getYRot());
        if (leans) {
            out.turn.set(attitude).normalize();
        }
    }

    /** How far its model's origin is above the ground it stands on. */
    public float lift() {
        HullSpec spec = HullLibrary.get(vehicleId);
        Frame f = spec != null ? null : frame != null ? frame : frameless ? null : (frame = Frame.of(vehicleId));
        return spec != null ? spec.lift() : f == null ? 0.0f : -f.lowest;
    }

    /** Tells whoever has it in sight where it is; {@code wheels} is how far they are turned. */
    private void tell(float wheels) {
        for (ServerPlayer viewer : PlayerLookup.tracking(this)) {
            tell(viewer, wheels);
        }
    }

    private void tell(ServerPlayer viewer, float wheels) {
        if (ServerPlayNetworking.canSend(viewer, HaloNetworking.VehiclePosePayload.TYPE)) {
            Vec3 speed = getDeltaMovement();
            ServerPlayNetworking.send(viewer, new HaloNetworking.VehiclePosePayload(getId(), level().getGameTime(), position(),
                    speed.toVector3f(), attitude(), wheels));
        }
    }

    @Override
    public void startSeenByPlayer(ServerPlayer viewer) {
        super.startSeenByPlayer(viewer);
        tell(viewer, wheels);
    }

    /** The server says where it is. */
    public void heard(HaloNetworking.VehiclePosePayload pose) {
        if (pose.turn().isFinite() && pose.turn().lengthSquared() > 0.5f && Double.isFinite(pose.at().lengthSqr() + pose.speed().lengthSquared())) {
            heard = pose;
            track.heard(pose.tick(), pose.at(), new Vec3(pose.speed()), pose.turn(), tickCount + 1); // the tick that takes it in
        }
    }

    /** One tick in a player's game: it goes where the server has it. */
    private void follow() {
        if (heard != null) {
            HaloNetworking.VehiclePosePayload now = heard;
            heard = null;
            setDeltaMovement(new Vec3(now.speed()));
            wheels = now.wheels();
        }
        if (track.step(tickCount)) {
            setPos(track.at);
            before.set(leans ? attitude : track.turn);
            attitude.set(track.turn);
            if (before.dot(attitude) < 0.0f) {
                attitude.mul(-1.0f);
            }
            leans = true;
            Vector3f nose = attitude.transform(new Vector3f(0.0f, 0.0f, -1.0f));
            setYRot((float) Math.toDegrees(Math.atan2(-nose.x, nose.z)));
        }
        hang();
        smoother.record(tickCount, getX(), getY(), getZ(), getYRot(), 0.0f);
        smoothedAt = System.nanoTime();
    }

    /** Where to draw it this frame, or null while nothing has been heard. */
    public HaloPoseSmoother.Sample shownAt(long tick, double partialTick) {
        if (!smoother.hasStream()) {
            return null;
        }
        double partial = Math.clamp(partialTick, 0.0, 1.0);
        // Ticks that have gone by without a word; half a one is nothing out of the ordinary.
        double late = Math.max(0.0, (System.nanoTime() - smoothedAt) / 50.0e6 - partial - 0.5);
        return smoother.sampleWithStall(tick, partial, late);
    }

    // ------------------------------------------------------------------ tick

    @Override
    public void tick() {
        super.tick();
        Hulls.track(this);
        measure();
        if (level() instanceof ServerLevel level) {
            tick(level);
        } else {
            if (clientController != null) {
                clientController.tick(this);
            }
            follow();
        }
    }

    private void tick(ServerLevel level) {
        if (stunned()) {
            entityData.set(DATA_STUN, stunTicks() - 1);
        }
        crew.tick(level);
        if (hooting() && !(crew.working(HaloVehicleSeats.SEAT_DRIVER) instanceof Player)) {
            entityData.set(DATA_HORN, false);
        }
        boolean stand = Machines.isStaticTurret(vehicleId);
        // Nobody fires the guns of something that hangs from a dropship; a gun on a stand is there to be fired.
        if (!tickHull(level) && (!hooked() || stand)) {
            tickGuns(level);
        }
        if (hang() || flies(level)) {
            drive.release();
        } else if (stand) {
            settle();
        } else {
            move(level);
        }
        // The server seats everybody at once: rams, shots and doors go by where they sit.
        for (Entity rider : getPassengers()) {
            positionRider(rider, Entity::setPos);
        }
    }

    private void move(ServerLevel level) {
        VehicleSim.Snapshot now = drive.tick(level);
        if (entityData.get(DATA_BOOSTING) != drive.boosting()) {
            entityData.set(DATA_BOOSTING, drive.boosting());
        }
        if (now != null) {
            // Settling to rest ends in movements nobody can see.
            if (Math.abs(now.x() - getX()) + Math.abs(now.y() - getY()) + Math.abs(now.z() - getZ()) > 5.0e-5
                    || Math.abs(Mth.wrapDegrees(now.yawDeg() - getYRot())) > 0.01f) {
                setPos(now.x(), now.y(), now.z());
                setYRot(now.yawDeg());
            }
            attitude.set(now.qx(), now.qy(), now.qz(), now.qw());
            leans = true;
            wheels = now.steerDeg();
            setDeltaMovement(now.vx() / 20.0, now.vy() / 20.0, now.vz() / 20.0);
            setOnGround(now.groundedCount() > 0);
            if (isFlipped() != now.flipped()) {
                entityData.set(DATA_FLIPPED, now.flipped());
            }
            if (drive.spills() && !getPassengers().isEmpty()) {
                ejectPassengers();
            }
            tell(wheels);
        } else if ((tickCount + getId()) % 40 == 0) {
            tell(wheels);
        }
        crash.tick(level, drive.sim());
    }

    /** A stand stands where it was put; once in a while it looks whether there is still ground under it. */
    private void settle() {
        if (onGround() && (tickCount + getId()) % 10 != 0) {
            return;
        }
        double falls = onGround() ? -0.04 : Math.max(getDeltaMovement().y - 0.08, -2.0);
        move(MoverType.SELF, new Vec3(0.0, falls, 0.0));
        setDeltaMovement(0.0, onGround() ? 0.0 : falls, 0.0);
        if (vehicleId.equals("shade") && getFirstPassenger() instanceof Player gunner) {
            setYRot(gunner.getYRot());
        }
    }

    private Vec3 was;
    private Vec3 moved = Vec3.ZERO;

    /** How far it really moved in the last tick; being put somewhere else is no movement. */
    Vec3 moved() {
        return moved;
    }

    private void measure() {
        Vec3 now = position();
        moved = was == null || now.subtract(was).horizontalDistance() > 2.0 ? Vec3.ZERO : now.subtract(was);
        was = now;
    }

    /** What somebody who jumps off it keeps of its speed, blocks a tick. */
    Vec3 travelling() {
        return new Vec3(moved.x, Math.max(0.0, getDeltaMovement().y), moved.z);
    }

    // ------------------------------------------------------------------ guns

    /** 1 while nobody mans the gun behind the driver, so that he may work it alone; else 2. */
    private int gunners() {
        return crew.at(HaloVehicleSeats.SEAT_GUNNER) == null ? 1 : 2;
    }

    /** Whether it is a gun that somebody strong enough tears off its stand. */
    public boolean tearable() {
        return Machines.isPortableTurret(vehicleId);
    }

    private int seatCount() {
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(vehicleId);
        return seats == null ? 1 : seats.length;
    }

    /** Whether somebody in a seat may shoot: with what is mounted there, or with what he holds. */
    public boolean mayFireSeat(int seat) {
        return Machines.mayFireTurret(vehicleId, seat, gunners()) || Machines.mayFireHeldWeapon(vehicleId, seat);
    }

    /** Where the gun mounted at a marker points when nobody sits at it but it moves all the same; else null. */
    public Vec3 pointedAt(String mount) {
        return null;
    }

    /** The number of a gun: {@code barrel} 0 or 1 of what the rider in {@code seat} (0 or 1) aims. */
    public static int gun(int seat, int barrel) {
        return Math.min(seat, 1) * 2 + barrel;
    }

    /** Shots fired so far by all four guns, a byte each. */
    public int shots() {
        return entityData.get(DATA_SHOTS);
    }

    /** Its bones as this side has them, for shots at it and from it. */
    private Frame frame;
    private boolean frameless;
    private final HullPose framePose = new HullPose();
    private final HullPose frameNow = new HullPose();
    private long framed = Long.MIN_VALUE;
    /** Where each of its guns was last pointed by somebody whose eyes do not show it. */
    private final Vec3[] pointed = new Vec3[2];
    /** Its guns as their motors have turned them. */
    private final Traverse[] turning = {new Traverse(), new Traverse()};
    private Traverse.Motor[] motors;

    private Traverse.Motor motor(int number) {
        if (motors == null) {
            motors = new Traverse.Motor[] {Traverse.Motor.NONE, Traverse.Motor.NONE};
            double[] origin = new double[3];
            Frame f = frame(origin);
            for (Frame.Piece p : f == null ? List.<Frame.Piece>of() : f.pieces) {
                if (!p.mount.isEmpty() && p.aims()) {
                    motors[gunOf(HaloVehicleSeats.aiming(vehicleId, p.mount))] = Traverse.Motor.of(p.body);
                }
            }
        }
        return motors[number];
    }

    @Override
    public float reaches() {
        return frame == null ? -1.0f : frame.reach + Math.abs(frame.lowest) + 4.0f;
    }

    @Override
    public Frame frame(double[] origin) {
        if (frame == null && !frameless) {
            frame = Frame.of(vehicleId);
            frameless = frame == null;
        }
        if (frame == null) {
            return null;
        }
        var spec = HullLibrary.get(vehicleId);
        if (spec != null) {
            hullPose(spec, frameNow);
        } else {
            frameNow.setYaw(getX(), getY() - frame.lowest, getZ(), getYRot());
            if (hooked()) {
                frameNow.turn.set(attitude);
            }
        }
        long now = level().getGameTime();
        if (now != framed || !frameNow.sameAs(framePose)) {
            framed = now;
            framePose.set(frameNow);
            frame.place(new Matrix4f().rotation(framePose.turn), shut(), this::pointing);
        }
        origin[0] = framePose.x;
        origin[1] = framePose.y;
        origin[2] = framePose.z;
        return frame;
    }

    /** Where the gun mounted at a marker is pointed; null when nobody is at it. */
    private Vec3 pointing(String mount) {
        Vec3 own = pointedAt(mount);
        if (own != null) {
            return own;
        }
        int seat = HaloVehicleSeats.aiming(vehicleId, mount);
        Entity by = crew.working(seat);
        Vec3 now = level().isClientSide() ? null : turning[gunOf(seat)].way();
        return now != null ? now : by instanceof Player || by != null && level().isClientSide() ? by.getLookAngle() : pointed[gunOf(seat)];
    }

    /** Where a shot leaves one of its guns. */
    private Vec3 muzzle(int number, Arms.Barrel barrel, int shot) {
        double[] origin = new double[3];
        Frame f = frame(origin);
        Vec3 at = f == null || barrel == null ? null : Mounted.Aim.muzzle(f, origin, number, barrel, shot);
        return at != null ? at : position().add(0, getBbHeight() * 0.7, 0);
    }

    /** What one of its guns turns around: its aim must not chase its own muzzle. */
    private Vec3 pivot(int number, Arms.Barrel barrel) {
        double[] origin = new double[3];
        Frame f = frame(origin);
        Vector3f at = f == null || barrel == null ? null : f.pivot(barrel.marker.isEmpty() ? "primary_trigger" : barrel.marker, number);
        return at != null ? new Vec3(origin[0] + at.x, origin[1] + at.y, origin[2] + at.z) : position().add(0, getBbHeight() * 0.7, 0);
    }

    /** Two guns at most, each with two triggers. */
    private final Mounted[] guns = new Mounted[4];
    private final boolean[] missing = new boolean[4];
    /** The last tick each trigger is held for. */
    private final long[] triggers = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
    /** How each of Halo's creatures at a gun handles it. */
    private final Trigger[] fingers = new Trigger[4];
    private final HaloMobEntity[] hands = new HaloMobEntity[4];
    /** What each player at a gun has under his crosshair, and since when that is known. */
    private final Vec3[] aimed = {Vec3.ZERO, Vec3.ZERO};
    private final long[] aimedAt = {Long.MIN_VALUE, Long.MIN_VALUE};

    private Mounted mounted(int number, int trigger) {
        int at = number * 2 + trigger;
        if (guns[at] == null && !missing[at]) {
            guns[at] = Mounted.on(vehicleId, number, trigger, getRandom());
            missing[at] = guns[at] == null;
        }
        return guns[at];
    }

    protected void shot(int seat, int barrel) {
        int at = gun(Math.max(0, seat), barrel) * 8;
        int all = shots();
        entityData.set(DATA_SHOTS, all & ~(0xFF << at) | ((all >>> at) + 1 & 0xFF) << at);
    }

    /** What the driver's gun is ({@code objects/...}), or "". */
    public String gunPath() {
        Mounted gun = mounted(0, 0);
        return gun == null ? "" : gun.gun.def.path;
    }

    /** What somebody in a seat fires ({@code objects/...}), or "". */
    public String gunPath(Entity by) {
        int seat = crew.seat(by);
        Mounted gun = seat < 0 || !Machines.mayFireTurret(vehicleId, seat, gunners()) ? null : mounted(gunOf(seat), 0);
        return gun == null ? "" : gun.gun.def.path;
    }

    /** Which of its guns a seat fires. */
    private int gunOf(int seat) {
        return seat > 0 && mounted(1, 0) != null ? 1 : 0;
    }

    private void pull(int number, int trigger) {
        triggers[number * 2 + trigger] = level().getGameTime() + 2; // a late message must not let go of the trigger
    }

    /** Who fires a gun: whoever sits at it. */
    private Entity gunner(int number) {
        for (int seat = 0; seat < seatCount(); seat++) {
            Entity by = gunOf(seat) == number && Machines.mayFireTurret(vehicleId, seat, gunners()) ? crew.working(seat) : null;
            if (by != null) {
                return by;
            }
        }
        return null;
    }

    private void tickGuns(ServerLevel level) {
        long now = level.getGameTime();
        for (int at = 0; at < guns.length; at++) {
            Entity gunner = gunner(at / 2);
            boolean pulled = triggers[at] >= now;
            if (gunner == null) {
                turning[at / 2].rest();
                if (!pulled && guns[at] == null) {
                    continue; // nobody at it, and it never fired
                }
            }
            Mounted gun = mounted(at / 2, at % 2);
            if (gun == null) {
                continue;
            }
            Arms.Barrel barrel = gun.gun.def.barrels.isEmpty() ? null : gun.gun.def.barrels.getFirst();
            Vec3 way = gunner == null ? ahead() : gunner.getLookAngle();
            Entity target = null;
            Vec3 mark = null;
            if (gunner instanceof HaloMobEntity mob) {
                if (hands[at] != mob) {
                    hands[at] = mob;
                    fingers[at] = new Trigger(mob.brain().mind, gun.gun.def, getRandom());
                }
                var foe = mob.brain().target;
                boolean sees = foe != null && foe.seen && at % 2 == 0;
                target = sees ? foe.who : null;
                Vec3 from = pivot(at / 2, barrel);
                Vec3 points = turning[at / 2].way();
                boolean on = points == null || fingers[at].way() == null || points.dot(fingers[at].way()) > 0.985;
                pulled = fingers[at].step(0.05f, mob.haloDifficulty(), from, target, sees ? foe.middle() : null, on && !gun.gun.hot);
                if (fingers[at].way() != null) {
                    way = fingers[at].way();
                    float yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
                    mob.setYRot(yaw);
                    mob.setYHeadRot(yaw);
                    mob.setXRot((float) -Math.toDegrees(Math.asin(Math.clamp(way.y, -1.0, 1.0))));
                }
            } else if (gunner instanceof Player && now - aimedAt[at / 2] <= 3) {
                mark = aimed[at / 2]; // what is under the crosshair, which looks past the gun from somewhere else
                if (pulled) {
                    target = dev.halo3mc.arms.Locks.on(gunner, gun.gun.def, gunner.getEyePosition(), mark.subtract(gunner.getEyePosition()).normalize());
                }
            }
            if (gunner != null) {
                Vec3 want = mark == null ? way : mark.subtract(pivot(at / 2, barrel)).normalize();
                Traverse turret = turning[at / 2];
                if (turret.way() == null && motor(at / 2).most() > 0.0f) {
                    turret.set(pointed[at / 2] != null ? pointed[at / 2] : Vec3.directionFromRotation(0.0f, getYRot()));
                }
                way = at % 2 == 0 ? turret.turn(want, motor(at / 2), 0.05f) : turret.way() == null ? want : turret.way();
                if (way.dot(want) < 0.9995) {
                    mark = null; // still turning: it shoots where it points
                } else if (mark != null) {
                    way = want;
                }
                pointed[at / 2] = way;
            }
            boolean carried = Machines.isPortableTurret(vehicleId) && carriedAmmo >= 0;
            if (carried) {
                gun.gun.bottomless = false;
                gun.gun.loaded = carriedAmmo;
                pulled &= carriedAmmo > 0;
            }
            Vec3 goes = gunner instanceof HaloMobEntity ? fingers[at].stray(way) : way;
            int shots = gun.tick(level, gunner != null ? gunner : this, this, pulled, aiming(at / 2, mark, goes), target);
            if (shots > 0 && gunner instanceof HaloMobEntity) {
                fingers[at].shot();
            }
            for (int i = 0; i < shots; i++) {
                shot(at / 2, at % 2);
                kick(way);
            }
            carriedAmmo = carried ? Math.max(0, carriedAmmo - shots) : carriedAmmo;
        }
    }

    /** A gun whose shots meet at a point, or go one way when there is none or it is right in front of them. */
    private Mounted.Aim aiming(int number, Vec3 at, Vec3 way) {
        return new Mounted.Aim() {
            @Override
            public Vec3 from(Arms.Barrel barrel, int shot) {
                return muzzle(number, barrel, shot);
            }

            @Override
            public Vec3 way(Vec3 from) {
                Vec3 to = at == null ? way : at.subtract(from);
                return to.lengthSqr() > 9.0 && to.normalize().dot(way) > 0.5 ? to.normalize() : way;
            }
        };
    }

    /** Where its nose points. */
    private Vec3 ahead() {
        return new Vec3(attitude().transform(new Vector3f(0.0f, 0.0f, -1.0f)));
    }

    /** A tank's cannon rocks the tank. */
    private void kick(Vec3 way) {
        if ("scorpion".equals(vehicleId) && drive.sim() != null) {
            drive.sim().kickAt(-way.x * 1.4, 0.35, -way.z * 1.4, way.x * 1.8, 1.4, way.z * 1.8);
        }
    }

    /** Whoever works a gun on a stand tears it off: the gun is his to carry, and what is left of the stand falls over. */
    private void tear(ServerLevel level, ServerPlayer who) {
        String id = Machines.torn(vehicleId);
        var item = id.isEmpty() ? null : HaloWeapons.weaponItem(id);
        if (item == null) {
            return;
        }
        ItemStack gun = new ItemStack(item);
        if (carriedAmmo >= 0) {
            gun.set(HaloComponents.WEAPON_STATE, new HaloComponents.WeaponState(carriedAmmo, carriedReserve, 0f, 0));
        }
        var bag = who.getInventory();
        int slot = bag.getItem(bag.getSelectedSlot()).isEmpty() ? bag.getSelectedSlot() : -1;
        for (int i = 0; slot < 0 && i < 9; i++) {
            slot = bag.getItem(i).isEmpty() ? i : slot;
        }
        if (slot < 0) {
            // Both hands are needed: what he held goes on his back, or falls.
            slot = bag.getSelectedSlot();
            ItemStack held = bag.getItem(slot);
            bag.setItem(slot, ItemStack.EMPTY);
            int room = bag.getFreeSlot();
            if (room >= 0 && room != slot) {
                bag.setItem(room, held);
            } else {
                who.spawnAtLocation(level, held);
            }
        }
        bag.setItem(slot, gun);
        if (slot != bag.getSelectedSlot()) {
            bag.setSelectedSlot(slot);
            who.connection.send(new ClientboundSetHeldSlotPacket(slot));
        }
        falls(level, who, true);
        who.stopRiding();
        discard();
    }

    /** Shows what comes of the stand, by its own file: a torn one leaves its legs, a shattered one lets go of its gun as well. */
    private void falls(ServerLevel level, Entity by, boolean torn) {
        Wounds w = wounds();
        for (Arms.Consequence c : w == null ? List.<Arms.Consequence>of() : w.body.sections.getFirst().then) {
            if (torn ? !c.onlyLabelled : c.onlyLabelled) {
                continue;
            }
            double[] origin = new double[3];
            Frame f = frame(origin);
            Matrix4f at = f == null ? null : f.pieces.getFirst().marker(c.marker, new Matrix4f());
            if (at != null) {
                Shots.of(level).leave(c.effect, by, at, origin, Vec3.ZERO);
                Shots.of(level).leave(c.exactEffect, by, at, origin, Vec3.ZERO);
            }
        }
    }

    /** Sets a carried support weapon down on its stand again, with the rounds it has left. */
    public static void deployTurret(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return;
        ItemStack held = player.getMainHandItem();
        EntityType<HaloVehicleEntity> type = held.getItem() instanceof HaloWeaponItem gun
                ? HaloEntities.vehicles().get(Machines.stand(gun.weaponId())) : null;
        HaloVehicleEntity turret = type == null ? null : type.create(level, EntitySpawnReason.COMMAND);
        if (turret == null) return;
        Vec3 look = Vec3.directionFromRotation(0.0f, player.getYRot());
        HaloComponents.WeaponState carried = held.getOrDefault(HaloComponents.WEAPON_STATE,
                ((HaloWeaponItem) held.getItem()).defaultState());
        turret.setCarriedAmmo(carried.ammo(), carried.reserve());
        turret.setPos(player.getX() + look.x, player.getY(), player.getZ() + look.z);
        turret.setYRot(player.getYRot());
        level.addFreshEntity(turret);
        Shots.of(level).heard("sound/characters/masterchief/mc_turret_land", turret.position());
        if (!player.getAbilities().instabuild) {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }

    /**
     * The rounds a gun on a stand has left, when somebody carried it here: setting it down and tearing it off again
     * must not fill it. One that was built where it stands never runs dry; that is -1.
     */
    private int carriedAmmo = -1;
    private int carriedReserve;

    public void setCarriedAmmo(int ammo, int reserve) {
        this.carriedAmmo = Math.max(0, ammo);
        this.carriedReserve = Math.max(0, reserve);
    }

    // ------------------------------------------------------------------ what it can take

    /** Health of the undamaged machine, on the same scale as {@link #health}. */
    public float maxHealth() {
        Arms.Body own = Arms.get().body(vehicleId);
        return Math.max(1.0f, (own != null && own.vitality > 0.0f ? own.vitality : 350.0f) * Arms.HEALTH);
    }

    public float health() {
        return entityData.get(DATA_HEALTH);
    }

    /** What is left of it, 0 to 1. */
    public float getHealthShare() {
        return health() / maxHealth();
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (wrecked() || amount <= 0f || isInvulnerableToBase(source) || Machines.isHelm(vehicleId)) {
            return false;
        }
        Shots shots = Shots.of(level);
        boolean gone = false;
        float reached = amount;
        if (source instanceof Blow blow && wounds() != null) {
            float scale = blow.points <= 0f ? 1f : amount / (blow.points * Arms.HEALTH);
            Wounds.Harm harm = wounds.take(blow, 0f, scale);
            reached = harm.body * Arms.HEALTH;
            gone = harm.kills;
            Wounds.play(shots, this, harm, blow.getEntity());
            entityData.set(DATA_BROKEN, wounds.text());
            if (blow.hurt.side.equals("emp")) {
                shortOut(level, blow.getEntity());
            }
            riders(level, blow, harm.body);
        }
        if (reached <= 0f && !gone) {
            return false;
        }
        sinceHurt = 0;
        entityData.set(DATA_HEALTH, gone ? 0f : Math.max(0f, health() - reached));
        if (health() <= 0f) {
            wreck(level, source);
        }
        return true;
    }

    /** Whoever sits in the open feels what hits the machine. */
    private void riders(ServerLevel level, Blow blow, float points) {
        float most = blow.hurt.ridersMost;
        float least = blow.hurt.ridersLeast;
        float share = blow.hurt.flags.contains("transfer_dmg_always_uses_min") || most <= 0f ? least : most;
        if (share <= 0f || points <= 0f || !wounds.body.flags.contains("passes_attached_damage_to_riders") && blow.direct) {
            return;
        }
        for (Entity rider : crew.seated()) {
            if (rider instanceof LivingEntity) {
                rider.hurtServer(level, new Blow(level, blow.getDirectEntity(), blow.getEntity(), blow.hurt, points * share,
                        Bodies.whole(rider), blow.at, blow.way, false), points * share * Arms.HEALTH);
            }
        }
    }

    /** It is done for: everyone out, and the hull burns out where it stops. */
    protected void wreck(ServerLevel level, DamageSource source) {
        if (Machines.isPortableTurret(vehicleId)) {
            falls(level, source.getEntity(), false);
            Vec3 at = position().add(0.0, 0.8, 0.0);
            var left = HaloGroundWeaponEntity.create(level, at.x, at.y, at.z, 
                    HaloGroundWeaponEntity.freshStack(Machines.torn(vehicleId)),
                    HaloGroundWeaponEntity.MODE_LOOT, "", getYRot());
            if (left != null) {
                level.addFreshEntity(left);
            }
            this.kill(level);
            return;
        }
        if (wounds() == null) {
            this.kill(level);
            return;
        }
        Wounds.Harm harm = wounds.die(source instanceof Blow last ? last : null, false);
        Wounds.play(Shots.of(level), this, harm, source.getEntity());
        entityData.set(DATA_BROKEN, wounds.text());
        entityData.set(DATA_WRECK, true);
        List<Entity> out = List.copyOf(getPassengers());
        ejectPassengers();
        for (Entity rider : out) {
            rider.push((getRandom().nextDouble() - 0.5) * 0.6, 0.5, (getRandom().nextDouble() - 0.5) * 0.6);
            if (rider instanceof LivingEntity living) {
                living.hurtServer(level, level.damageSources().source(DamageTypes.EXPLOSION, this,
                        source.getEntity()), living.getMaxHealth() * 4f);
            }
        }
        push(0.0, 0.35, 0.0);
        Hulls.refresh(this);
    }

    /** What Halo's own body of it has been through; null while that has not been converted. */
    private Wounds wounds;
    private String brokenText = "";
    private Map<String, String> broken = Map.of();
    private int sinceHurt;
    private int wreckAge;
    /** Ticks a wreck lies about. */
    private static final int WRECK_TICKS = 500;

    protected final Wounds wounds() {
        if (wounds == null) {
            Arms.Body body = Bodies.of(this);
            wounds = body == null || body.vitality <= 0f ? null : new Wounds(body, body.vitality);
        }
        return wounds;
    }

    /** Broken parts by region, for whoever draws it. */
    public Map<String, String> brokenRegions() {
        String now = entityData.get(DATA_BROKEN);
        if (!now.equals(brokenText)) {
            broken = Wounds.read(now);
            brokenText = now;
        }
        return broken;
    }

    @Override
    public String regionState(String region) {
        return brokenRegions().getOrDefault(region, "whole");
    }

    @Override
    public float shieldLeft() {
        return 0f;
    }

    @Override
    public boolean wrecked() {
        return entityData.get(DATA_WRECK);
    }

    /** Lets it mend a little when left alone, or fall apart for good. True when nothing else is to happen. */
    private boolean tickHull(ServerLevel level) {
        if (wrecked()) {
            if (++wreckAge > WRECK_TICKS) {
                discard();
            }
            return true;
        }
        Wounds w = wounds();
        if (w != null && tickCount % 5 == 0) {
            w.rest(0.25f);
            sinceHurt += 5;
            float most = maxHealth() * w.body.healShare;
            if (w.body.healSeconds > 0f && sinceHurt > w.body.healAfter * 20f && health() < most) {
                entityData.set(DATA_HEALTH, Math.min(most, health() + maxHealth() / w.body.healSeconds * 0.25f));
            }
        }
        return false;
    }
}
