package dev.halo3mc.dropship;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Wounds;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.entity.HaloSides;
import dev.halo3mc.mind.Minds;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.vehicle.Battery;
import dev.halo3mc.vehicle.Carrier;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * A Phantom or a Pelican with a job to do: it comes in, holds still over the place it was sent to, lets off whoever
 * and whatever it brought the way Halo's own missions do it, covers them with its gun and leaves again. A Phantom can
 * be shot down: either of its engines gives out long before its hull does.
 */
public final class HaloDropship extends HaloVehicleEntity implements Carrier, dev.halo3mc.entity.Giant {
    /** What it is about. */
    public enum Stage { COMING, HOLDING, LEAVING, FALLING, GONE, TOLD }

    /** Halo's scripts wait this long, in ticks: over the spot before anything goes, for the doors, and between two men on the lift. */
    private static final int SETTLE = 20, DOORS = 30, NEXT = 10, LAST = 40, SHUT_AFTER = 80;
    private static final int FALLS = 30;
    private static final TicketType KEEP = Registry.register(BuiltInRegistries.TICKET_TYPE,
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "dropship"),
            new TicketType(60L, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION));
    private static final EntityDataAccessor<Integer> DATA_STAGE = SynchedEntityData.defineId(HaloDropship.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_OPEN = SynchedEntityData.defineId(HaloDropship.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_LIFT = SynchedEntityData.defineId(HaloDropship.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_GUN_YAW = SynchedEntityData.defineId(HaloDropship.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_GUN_PITCH = SynchedEntityData.defineId(HaloDropship.class, EntityDataSerializers.FLOAT);

    /** The places aboard in the order they fill up: a leader at every door first, the ramp's own end last. */
    private static final List<String> DOWN = List.of("phantom_pc_1", "phantom_pc_2", "phantom_pc_3", "phantom_pc_4");
    private static final List<String> LEDGES = ledges();
    private static final List<String> BENCHES = List.of("pelican_p_l01", "pelican_p_r01", "pelican_p_l02", "pelican_p_r02", "pelican_p_l03",
            "pelican_p_r03", "pelican_p_l04", "pelican_p_r04", "pelican_p_l05", "pelican_p_r05");

    private static List<String> ledges() {
        List<String> out = new ArrayList<>();
        for (String place : new String[] {"main", "small_1", "small_2", "small_3"}) {
            for (String door : new String[] {"lf", "rf", "lb", "rb"}) {
                out.add("phantom_p_" + door + "_" + place);
            }
        }
        return out;
    }

    /** Somewhere on its way; null {@code face} looks where it goes. */
    private record Leg(Vec3 to, boolean through, float share, Vec3 face) {
    }

    // Server only.
    private Flight flight;
    private final Deque<Leg> legs = new ArrayDeque<>();
    private Vec3 home = Vec3.ZERO;
    private HaloFactions.Team side = HaloFactions.Team.COVENANT;
    private int clock;
    private int lingers = 60;
    private int since;
    private Battery chin;
    private boolean armed;
    /** Whoever found no seat for the drop and follows down the lift: what they are, and what they carry. */
    private final Deque<Trooper> waiting = new ArrayDeque<>();
    private final List<HaloVehicleEntity> cargo = new ArrayList<>();
    private final List<HaloVehicleEntity> guns = new ArrayList<>();
    private final Map<Integer, Integer> leaves = new HashMap<>();
    private boolean disembarked;
    private float tumble;

    /** Has what it needs registered while that is still possible. */
    public static void init() {
        Halo3Mod.LOGGER.debug("Dropships keep {} loaded around them", KEEP);
    }

    public HaloDropship(EntityType<? extends HaloDropship> type, Level level, String id) {
        super(type, level, id);
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_STAGE, 0);
        builder.define(DATA_OPEN, false);
        builder.define(DATA_LIFT, false);
        builder.define(DATA_GUN_YAW, 0.0f);
        builder.define(DATA_GUN_PITCH, 0.0f);
    }

    public Stage stage() {
        return Stage.values()[Math.clamp(entityData.get(DATA_STAGE), 0, Stage.values().length - 1)];
    }

    private void go(Stage stage) {
        entityData.set(DATA_STAGE, stage.ordinal());
        clock = 0;
    }

    public boolean open() {
        return entityData.get(DATA_OPEN);
    }

    public HaloFactions.Team side() {
        return side;
    }

    /** Whether it is one that can be shot down; nobody ever saw a Pelican fall that was not meant to. */
    private boolean mortal() {
        Wounds w = wounds();
        return w != null && w.body.part("death") >= 0;
    }

    // ------------------------------------------------------------------ getting it ready

    /**
     * Gives it its orders.
     *
     * @param from   where it comes from, high up
     * @param over   where it holds still
     * @param away   where it goes afterwards
     * @param lingers how many ticks it stays to cover them once everybody is out
     */
    void send(HaloFactions.Team side, Vec3 from, Vec3 over, Vec3 away, int lingers) {
        this.side = side;
        this.lingers = lingers;
        flight = new Flight(Flight.Kind.of(Arms.get().body(vehicleId()), Minds.get().mind("mounted_gun").driving(
                "objects/vehicles/" + vehicleId() + "/" + vehicleId())));
        flight.at = from;
        Vec3 way = over.subtract(from);
        flight.yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
        flight.speed = way.multiply(1.0, 0.0, 1.0).normalize().scale(24.0);
        home = away;
        legs.clear();
        // In fast past a point short of the place, then down onto it.
        Vec3 back = way.multiply(1.0, 0.0, 1.0).normalize();
        legs.add(new Leg(over.subtract(back.scale(42.0)).add(0.0, Math.max(12.0, (from.y - over.y) * 0.35), 0.0), true, 1.3f, null));
        legs.add(new Leg(over, false, 1.0f, null));
        setPos(from);
        setYRot(flight.yaw);
        go(Stage.COMING);
        if (level() instanceof ServerLevel level) {
            // Nobody is out there to have the place loaded for it.
            level.getChunkSource().addTicketWithRadius(KEEP, chunkPosition(), 3);
        }
    }

    /** Marks one that a level's own scripts fly; it is still theirs when a world is opened again. */
    private static final String TOLD = "halo3mc_told";
    /** What it was told last. */
    private Leg told;

    /** One that stays where it is put until it is told to go somewhere; null when the game has none of that name. */
    public static HaloDropship place(ServerLevel level, String id, HaloFactions.Team side, Vec3 at, float yaw) {
        var type = dev.halo3mc.entity.HaloEntities.dropships().get(id);
        HaloDropship ship = type == null || !Dropships.ready(id) ? null : type.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (ship == null) {
            return null;
        }
        ship.addTag(TOLD);
        ship.setPos(at);
        ship.setYRot(yaw);
        ship.stand(side);
        return level.addFreshEntity(ship) ? ship : null;
    }

    private void stand(HaloFactions.Team side) {
        send(side, position().add(0.0, 0.0, 0.01), position(), position(), 0);
        flight.yaw = getYRot();
        flight.speed = Vec3.ZERO;
        legs.clear();
        hold = position();
        go(Stage.TOLD);
    }

    /**
     * Sends it to a place.
     *
     * @param through whether it flies on past it
     * @param share   of its usual speed
     * @param face    a place to keep its nose at, or null
     */
    public void fly(Vec3 to, boolean through, float share, Vec3 face) {
        if (stage() == Stage.TOLD) {
            told = new Leg(to, through, share, face);
            hold = to;
        }
    }

    /** Whether it has come so near to where it was sent, or flown past it. */
    public boolean there(double radius) {
        return stage() != Stage.TOLD || told == null || told.to.distanceTo(flight.at) <= Math.max(radius, told.through ? 4.0 : 1.6)
                || told.through && passed(flight.at.subtract(flight.speed.scale(0.05)), told.to);
    }

    public void doors(boolean open) {
        entityData.set(DATA_OPEN, open);
    }

    public void beam(boolean on) {
        entityData.set(DATA_LIFT, on);
    }

    /** Has a machine hang from it, or lets go of all that do. */
    public boolean carry(HaloVehicleEntity what) {
        return sling(what);
    }

    public void letGo() {
        cargo.forEach(HaloVehicleEntity::drop);
        cargo.clear();
    }

    /** Has it pass over a place on its way somewhere else. */
    void pass(HaloFactions.Team side, Vec3 from, Vec3 over, Vec3 away) {
        send(side, from, over, away, 0);
        legs.clear();
        legs.add(new Leg(over, true, 1.0f, null));
        legs.add(new Leg(away, true, 1.0f, null));
        go(Stage.LEAVING);
    }

    /** Puts somebody aboard: in a seat by the doors his body knows how to leave by, or on the lift. False when there is no room. */
    boolean board(HaloMobEntity who, boolean lift) {
        HaloMotions graph = HaloMotions.get(dev.halo3mc.arms.Bodies.of(who).graph);
        for (String label : lift ? DOWN : vehicleId().equals("pelican") ? BENCHES : LEDGES) {
            int seat = HaloVehicleSeats.named(vehicleId(), label);
            if (seat > 0 && crew().at(seat) == null && graph != null && graph.find(label, "any", "any", "exit") != null) {
                return crew().take(who, seat, HaloCrew.Act.SIT);
            }
        }
        return false;
    }

    /** One of those it brings. */
    public record Trooper(String who, String weapon) {
        HaloMobEntity make(ServerLevel level, Vec3 at) {
            HaloMobEntity mob = dev.halo3mc.combat.HaloWeapons.spawnFaction(level, who, at);
            if (mob != null && !weapon.isEmpty()) {
                mob.wield(weapon);
            }
            return mob;
        }
    }

    /** What everybody it brings is told, or null. */
    java.util.function.Consumer<HaloMobEntity> briefing;

    private HaloMobEntity make(ServerLevel level, Trooper who) {
        HaloMobEntity mob = who.make(level, position());
        if (mob != null && briefing != null) {
            briefing.accept(mob);
        }
        return mob;
    }

    /** Brings somebody along: by the doors while there is room at them, else down the lift. */
    void bring(ServerLevel level, Trooper who, boolean lift) {
        HaloMobEntity mob = make(level, who);
        if (mob == null) {
            return;
        }
        mob.setYRot(getYRot());
        if (!(lift ? board(mob, true) : board(mob, false) || board(mob, true))) {
            mob.discard();
            if (vehicleId().equals("phantom")) {
                waiting.add(who);
            }
        }
    }

    /** Hangs a machine from its cargo hooks. */
    boolean sling(HaloVehicleEntity what) {
        boolean big = switch (what.vehicleId()) {
            case "ghost", "chopper", "mongoose" -> false;
            default -> true;
        };
        String[] hooks = vehicleId().equals("pelican") ? new String[] {"pelican_sc_01"}
                : big ? new String[] {"large_cargo"} : new String[] {"small_cargo01", "small_cargo02"};
        for (String hook : hooks) {
            if (cargo.stream().noneMatch(v -> v.hookedAt().equals(hook) || v.hookedAt().equals("large_cargo"))) {
                what.hook(this, hook);
                cargo.add(what);
                return true;
            }
        }
        return false;
    }

    /** The guns in its doorways, for whoever is to man them. */
    void mount(HaloVehicleEntity gun, String marker) {
        gun.hook(this, marker);
        guns.add(gun);
    }

    // ------------------------------------------------------------------ flying

    @Override
    protected boolean flies(ServerLevel level) {
        if (flight == null && entityTags().contains(TOLD)) {
            stand(vehicleId().equals("pelican") ? HaloFactions.Team.UNSC : HaloFactions.Team.COVENANT);
        }
        if (flight == null) {
            discard(); // whatever it was sent for is long over
            return true;
        }
        level.getChunkSource().addTicketWithRadius(KEEP, chunkPosition(), 3);
        clock++;
        switch (stage()) {
            case COMING -> {
                Leg leg = legs.peekFirst();
                Vec3 before = flight.at;
                flight.tick(clear(level, leg), leg.through, leg.share, leg.face);
                double far = leg.to.distanceTo(flight.at);
                if (leg.through ? leg.to.subtract(flight.at).multiply(1, 0, 1).length() < 26.0 || passed(before, leg.to) : far < 1.6 && flight.speed.length() < 2.5) {
                    legs.removeFirst();
                    if (legs.isEmpty()) {
                        hold = leg.to;
                        go(Stage.HOLDING);
                    }
                }
            }
            case HOLDING -> {
                flight.tick(hold, false, 0.5f, null);
                unload(level);
            }
            case LEAVING -> {
                Leg leg = legs.peekFirst();
                if (leg == null) {
                    discardAll();
                    return true;
                }
                flight.tick(clear(level, leg), true, leg.share, null);
                if (leg.to.distanceTo(flight.at) < 30.0 || clock > 600) {
                    legs.removeFirst();
                    clock = 0;
                }
            }
            case TOLD -> flight.tick(hold, told != null && told.through, told == null ? 0.6f : told.share, told == null ? null : told.face);
            case FALLING -> {
                flight.fall(tumble);
                if (clock >= FALLS || onSomething(level)) {
                    burst(level);
                    return true;
                }
            }
            case GONE -> {
                // What it breaks into comes from its own markers, so it has to be there when that is shown.
                if (clock == 2) {
                    setInvisible(true);
                } else if (clock > 12) {
                    discard();
                }
                return true;
            }
        }
        fly(level, flight.at, flight.yaw, flight.pitch, flight.roll, flight.speed.scale(0.05));
        if (stage() != Stage.FALLING) {
            shoot(level);
        }
        return true;
    }

    private Vec3 hold = Vec3.ZERO;

    private boolean passed(Vec3 before, Vec3 mark) {
        Vec3 way = flight.at.subtract(before);
        return way.dot(mark.subtract(flight.at)) < 0.0 && mark.distanceTo(flight.at) < 60.0;
    }

    /** Where to steer for a leg so that nothing on the way is hit. */
    private Vec3 clear(ServerLevel level, Leg leg) {
        Vec3 to = leg.to;
        Vec3 way = to.subtract(flight.at).multiply(1, 0, 1);
        double far = way.length();
        if (far < 14.0) {
            return to;
        }
        Vec3 step = way.scale(1.0 / far);
        double top = Double.NEGATIVE_INFINITY;
        for (double ahead = 0.0; ahead <= Math.min(far, 64.0); ahead += 8.0) {
            for (int across = -1; across <= 1; across++) {
                int x = (int) Math.floor(flight.at.x + step.x * ahead - step.z * across * 7.0);
                int z = (int) Math.floor(flight.at.z + step.z * ahead + step.x * across * 7.0);
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null) {
                    top = Math.max(top, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + (ahead < far - 12.0 ? 9.0 : 0.0));
                }
            }
        }
        return top > to.y ? new Vec3(to.x, Math.max(to.y, top), to.z) : to;
    }

    @Override
    public Vec3 pace() {
        return flight == null ? getDeltaMovement() : flight.speed.scale(0.05);
    }

    @Override
    public Matrix4f spot(String marker, double[] origin, Matrix4f out) {
        Frame f = frame(origin);
        return f == null ? null : f.pieces.getFirst().marker(marker, out);
    }

    // ------------------------------------------------------------------ letting them off

    private boolean anybody(boolean lift) {
        for (Entity e : getPassengers()) {
            HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(vehicleId(), crew().seat(e));
            if (seat != null && seat.label().startsWith("phantom_pc") == lift) {
                return true;
            }
        }
        return false;
    }

    private void unload(ServerLevel level) {
        if (clock < SETTLE) {
            return;
        }
        if (clock == SETTLE) {
            for (HaloVehicleEntity v : cargo) {
                v.drop();
            }
            cargo.clear();
            if (anybody(false) || !guns.isEmpty()) {
                entityData.set(DATA_OPEN, true);
            }
        }
        boolean doors = clock >= SETTLE + (open() ? DOORS : 0);
        if (doors && !disembarked) {
            disembarked = true;
            // Everybody on a ledge is told to go at once; the motions themselves have them follow each other.
            for (Entity e : List.copyOf(getPassengers())) {
                HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(vehicleId(), crew().seat(e));
                if (seat != null && !seat.label().startsWith("phantom_pc")) {
                    leaves.put(e.getId(), clock);
                }
            }
        }
        if (disembarked && (anybody(true) || !waiting.isEmpty())) {
            entityData.set(DATA_LIFT, true);
            lift(level);
        }
        for (Iterator<Map.Entry<Integer, Integer>> all = leaves.entrySet().iterator(); all.hasNext(); ) {
            var e = all.next();
            if (e.getValue() <= clock) {
                all.remove();
                if (level.getEntity(e.getKey()) instanceof HaloMobEntity mob && mob.getVehicle() == this) {
                    crew().leave(mob);
                }
            }
        }
        boolean empty = getPassengers().stream().noneMatch(e -> e instanceof HaloMobEntity) && waiting.isEmpty();
        since = disembarked && empty ? since + 1 : 0;
        if (since == LAST) {
            entityData.set(DATA_LIFT, false);
        }
        if (since >= Math.max(SHUT_AFTER, lingers)) {
            entityData.set(DATA_OPEN, false);
        }
        if (since >= Math.max(SHUT_AFTER, lingers) + DOORS || clock > 20 * 60) {
            leave();
        }
    }

    private int nextDown;

    /** One after the other down the lift, four to a load. */
    private void lift(ServerLevel level) {
        if (clock < nextDown) {
            return;
        }
        for (Entity e : getPassengers()) {
            HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(vehicleId(), crew().seat(e));
            HaloCrew.Rider r = crew().of(e);
            if (seat != null && seat.label().startsWith("phantom_pc") && r != null && r.act == HaloCrew.Act.SIT) {
                crew().leave(e);
                nextDown = clock + (seat.label().endsWith("_3") ? LAST : NEXT);
                return;
            }
        }
        while (!waiting.isEmpty() && !anybody(true)) {
            for (int i = 0; i < 4 && !waiting.isEmpty(); i++) {
                HaloMobEntity mob = make(level, waiting.removeFirst());
                if (mob == null || !board(mob, true)) {
                    break;
                }
                mob.setYRot(getYRot());
            }
            nextDown = clock + LAST;
        }
    }

    /** Sends it off, whatever it still has aboard. */
    public void leave() {
        entityData.set(DATA_OPEN, false);
        entityData.set(DATA_LIFT, false);
        legs.clear();
        Vec3 way = home.subtract(position()).multiply(1, 0, 1).normalize();
        legs.add(new Leg(position().add(way.scale(50.0)).add(0.0, 22.0, 0.0), true, 1.0f, null));
        legs.add(new Leg(home, true, 1.4f, null));
        go(Stage.LEAVING);
    }

    private void discardAll() {
        List<HaloVehicleEntity> all = new ArrayList<>(guns);
        all.addAll(cargo);
        for (HaloVehicleEntity v : all) {
            if (v.carrier() == this) {
                v.getPassengers().forEach(Entity::discard);
                v.discard();
            }
        }
        List.copyOf(getPassengers()).forEach(e -> {
            if (e instanceof Player) {
                e.stopRiding();
            } else {
                e.discard();
            }
        });
        discard();
    }

    // ------------------------------------------------------------------ its gun

    /** Whether its own gun stays silent. */
    private boolean peaceful;

    public void peaceful(boolean is) {
        peaceful = is;
    }

    private void shoot(ServerLevel level) {
        if (peaceful) {
            return;
        }
        if (!armed) {
            armed = true;
            if (vehicleId().equals("phantom")) {
                chin = Battery.of(level, "phantom", "chin_gun", 0, 2, "objects/vehicles/phantom/plasma_turret/weapons/phantom_turret");
            }
        }
        double[] origin = new double[3];
        Frame f = chin == null || !wears("chin_gun") ? null : frame(origin);
        if (f == null) {
            return;
        }
        Vec3 ahead = Vec3.directionFromRotation(12.0f, getYRot());
        int shots = chin.tick(level, this, f, origin, ahead, e -> HaloSides.foe(side, e) && e.getVehicle() != this, stage() != Stage.LEAVING);
        for (int i = 0; i < shots; i++) {
            shot(0, 0);
        }
        Vec3 way = chin.way();
        if (way != null) {
            entityData.set(DATA_GUN_YAW, (float) Math.toDegrees(Math.atan2(-way.x, way.z)));
            entityData.set(DATA_GUN_PITCH, (float) -Math.toDegrees(Math.asin(Math.clamp(way.y, -1.0, 1.0))));
        }
    }

    @Override
    public Vec3 pointedAt(String mount) {
        return mount.equals("chin_gun") ? Vec3.directionFromRotation(entityData.get(DATA_GUN_PITCH), entityData.get(DATA_GUN_YAW)) : null;
    }

    // ------------------------------------------------------------------ being shot down

    @Override
    public boolean fights() {
        return mortal() && stage() != Stage.FALLING && stage() != Stage.GONE;
    }

    /** Whether it still has something to bring or somebody to cover. */
    public boolean fightsOn() {
        return stage() == Stage.COMING || stage() == Stage.HOLDING || stage() == Stage.TOLD;
    }

    /** Its engines, first of all. */
    @Override
    public java.util.List<Vec3> weak() {
        double[] origin = new double[3];
        java.util.List<Vec3> out = new java.util.ArrayList<>();
        for (Arms.Mark mark : wounds() == null ? java.util.List.<Arms.Mark>of() : wounds().body.marks) {
            Matrix4f m = mark.section() < 0 ? null : spot(mark.marker(), origin, new Matrix4f());
            if (m != null) {
                out.add(new Vec3(origin[0] + m.m30(), origin[1] + m.m31(), origin[2] + m.m32()));
            }
        }
        return out;
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        return mortal() && stage() != Stage.FALLING && stage() != Stage.GONE && super.hurtServer(level, source, amount);
    }

    @Override
    protected void wreck(ServerLevel level, DamageSource source) {
        if (stage() == Stage.FALLING || stage() == Stage.GONE) {
            return;
        }
        entityData.set(DATA_LIFT, false);
        tumble = getRandom().nextBoolean() ? 1.0f : -1.0f;
        for (Arms.Consequence c : wounds().body.sections.get(wounds().body.part("death")).then) {
            if (c.delay > 0.0f) {
                Shots.of(level).wear(c.delayEffect, this, c.delayMarker.isEmpty() ? c.marker : c.delayMarker, source.getEntity());
            }
        }
        for (HaloVehicleEntity v : cargo) {
            v.drop();
        }
        cargo.clear();
        killer = source.getEntity();
        go(Stage.FALLING);
    }

    private Entity killer;

    private boolean onSomething(ServerLevel level) {
        return clock > 4 && flight.at.y - 1.0 < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, blockPosition().getX(), blockPosition().getZ());
    }

    /** Nothing is left of it but pieces. It stays a moment longer, unseen, for them to come from. */
    private void burst(ServerLevel level) {
        fly(level, flight.at, flight.yaw, flight.pitch, flight.roll, flight.speed.scale(0.05));
        Shots shots = Shots.of(level);
        double[] origin = new double[3];
        for (Arms.Consequence c : wounds().body.sections.get(wounds().body.part("death")).then) {
            shots.wear(c.effect, this, c.marker, killer);
            shots.wear(c.exactEffect, this, c.marker, killer);
            Matrix4f m = c.marker.isEmpty() ? null : spot(c.marker, origin, new Matrix4f());
            if (m != null) {
                shots.burst(killer, Arms.get().hurts.get(c.hurt), new Vec3(origin[0] + m.m30(), origin[1] + m.m31(), origin[2] + m.m32()), this);
            }
        }
        for (HaloVehicleEntity gun : guns) {
            if (gun.carrier() == this) {
                gun.ejectPassengers();
                gun.discard();
            }
        }
        List<Entity> aboard = List.copyOf(getPassengers());
        ejectPassengers();
        for (Entity e : aboard) {
            if (e instanceof LivingEntity living) {
                living.hurtServer(level, damageSources().explosion(this, killer), living.getMaxHealth() * 5.0f);
            }
        }
        if (dev.halo3mc.HaloDestruction.allowed(level, this)) {
            dev.halo3mc.HaloDestruction.blast(level, position(), 4.0f, 3.0f, this);
        }
        go(Stage.GONE);
    }

    // ------------------------------------------------------------------ what everybody sees

    @Override
    public boolean running() {
        return stage() != Stage.FALLING && stage() != Stage.GONE;
    }

    @Override
    public boolean hullSolid() {
        return stage() != Stage.GONE;
    }


    @Override
    public boolean shut() {
        return !open();
    }

    @Override
    public boolean liftRunning() {
        return entityData.get(DATA_LIFT);
    }

    @Override
    public float lifting() {
        return liftRunning() ? 1.0f : 0.0f;
    }

    /** Only through an open door, and only somebody it did not come to shoot. */
    @Override
    public boolean admits(Entity who) {
        return who instanceof Player && open() && side == HaloFactions.Team.UNSC;
    }

    /** Only ever here for a job; one that was still at it when a world was closed does not come back. */
    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean canAddPassenger(Entity passenger) {
        return !wrecked();
    }

    @Override
    public boolean isFlyingVehicle() {
        return true;
    }

    @Override
    public double spread() {
        return 36.0;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 700.0 * 700.0;
    }

    @Override
    public void onRemoval(RemovalReason reason) {
        super.onRemoval(reason);
        Hulls.refresh(this);
    }
}
