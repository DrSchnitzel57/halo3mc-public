package dev.halo3mc.client.fx;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Act;
import dev.halo3mc.arms.Arms.Firing;
import dev.halo3mc.arms.Arms.Material;
import dev.halo3mc.arms.Arms.Round;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Claims;
import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.arms.ShotEvents;
import dev.halo3mc.arms.Surfaces;
import dev.halo3mc.arms.Touches;
import dev.halo3mc.arms.Volley;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.client.motion.HaloThing;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.motion.HaloBones;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Every shot in the air as players see it. Each flies here by itself, the same way it does on the server, so it
 * moves as smoothly as the picture does; what the server says about it wins.
 */
public final class FxShots {
    public static final FxShots INSTANCE = new FxShots();
    /** How long something that is there at once is seen going there. */
    private static final float DASH = 1.0f / 30.0f;
    /** A shot seen striking somebody waits this long for the server to say the same. */
    private static final float PATIENCE = 0.3f;
    /** After so many blocks a shot is on the line it was aimed along rather than on that from the muzzle. */
    private static final double CONVERGED = 14.0;

    private final Map<Long, Shown> shots = new HashMap<>();
    /** Shots that went off here before the server said so, and when that is forgotten. */
    private final Map<Long, Float> gone = new HashMap<>();
    private ClientLevel level;
    private float time;

    private FxShots() {
    }

    private static long key(int owner, int number, int index) {
        return (long) owner << 40 ^ (long) (number & 0xFFFFFF) << 16 ^ index & 0xFFFF;
    }

    // ------------------------------------------------------------------ one of them

    private final class Shown implements FxHost, Flight.Watcher {
        final long key;
        final Volley volley;
        final Flight flight;
        /** Whether it was fired here. */
        final boolean own;
        final HaloObject object;
        final HaloInputs values = new HaloInputs();
        final HaloLook look;
        final HaloThing thing;
        final Flight.Space space;
        final Entity owner;
        /** The way it goes when it goes there at once. */
        final List<Vec3> line = new ArrayList<>();
        FxPlaying[] attached = new FxPlaying[0];
        Vec3 before;
        float due;
        /** From the line it was aimed along to the muzzle it is seen to leave. */
        Vec3 aside = Vec3.ZERO;
        final FxSpot spot = new FxSpot();
        float turned;
        Flight.Contact waits;
        float waited;
        final List<Integer> through = new ArrayList<>();
        float dashed;
        double nearest = Double.MAX_VALUE;
        boolean passed;
        boolean dead;

        Shown(long key, Volley volley, Flight flight, Entity owner, boolean own) {
            this.key = key;
            this.volley = volley;
            this.flight = flight;
            this.own = own;
            this.owner = owner;
            object = HaloModels.object(flight.round.path + ".projectile");
            look = object == null || object.modelPath == null || object.modelPath.isEmpty() ? null : HaloLook.of(object.key);
            thing = look == null ? null : new HaloThing(look.model, object);
            Paths all = Paths.of(level, owner);
            Paths walls = new Paths(level, owner, e -> false);
            space = new Flight.Space() {
                @Override
                public Flight.Contact meet(Flight f, Vec3 from, Vec3 to) {
                    if (waits != null) {
                        return walls.meet(f, from, to);
                    }
                    Flight.Contact c = all.meet(f, from, to);
                    if (c == null || c.entity() == null) {
                        return c;
                    }
                    if (!through.contains(c.entity().getId())) {
                        // The server decides who is hit; until then it stops short of him.
                        waits = c;
                        waited = 0.0f;
                    }
                    return walls.meet(f, from, to);
                }

                @Override
                public boolean wet(Vec3 at) {
                    return walls.wet(at);
                }
            };
            before = flight.at;
            if (volley.traced() && object != null) {
                attached = new FxPlaying[object.attachments.length];
            }
        }

        boolean instant() {
            return flight.round.instant();
        }

        /** Moves it on by the time of one picture. */
        void step(float dt) {
            if (instant()) {
                if (dashed >= DASH) {
                    dead = true;
                }
                dashed += Math.max(dt, 0.004f);
                place();
                return;
            }
            if (waits != null) {
                waited += dt;
                if (waited > PATIENCE) {
                    through.add(waits.entity().getId());
                    waits = null;
                } else {
                    place();
                    return;
                }
            }
            due += dt;
            while (due >= Flight.STEP && !flight.over && waits == null) {
                due -= Flight.STEP;
                before = flight.at;
                flight.step(space, this);
            }
            if (flight.over) {
                dead = true;
            }
            if (!flight.round.flags.contains("oriented_along_velocity") && flight.round.gravity > 0.0f && !flight.resting
                    && flight.stuckAt == null) {
                turned += dt * 11.0f;
            }
            place();
        }

        /** Where it is seen and the way it is turned. */
        void place() {
            Vec3 at;
            Vec3 way;
            if (instant()) {
                double whole = 0.0;
                for (int i = 1; i < line.size(); i++) {
                    whole += line.get(i).distanceTo(line.get(i - 1));
                }
                double left = whole * Math.min(1.0f, dashed / DASH);
                at = line.getLast();
                way = flight.heading;
                for (int i = 1; i < line.size(); i++) {
                    double part = line.get(i).distanceTo(line.get(i - 1));
                    if (left <= part) {
                        at = part < 1e-6 ? line.get(i) : line.get(i - 1).lerp(line.get(i), left / part);
                        way = line.get(i).subtract(line.get(i - 1));
                        break;
                    }
                    left -= part;
                }
            } else {
                float share = flight.stuckAt != null || flight.resting || waits != null ? 1.0f : Math.min(1.0f, due / Flight.STEP);
                at = waits != null ? waits.at() : before.lerp(flight.at, share);
                if (flight.stuck != null && flight.stuckAt != null) {
                    at = Bodies.held(flight.stuck, flight.stuckAt,
                            Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
                }
                way = flight.stuckAt != null || flight.speed.lengthSqr() < 1e-4 ? flight.heading : flight.speed;
                if (flight.contacts == 0) {
                    at = at.add(aside.scale(Math.max(0.0, 1.0 - flight.travelled / CONVERGED)));
                }
            }
            spot.at(at.x, at.y, at.z).facing((float) way.x, (float) way.y, (float) way.z);
            if (!own && !passed && !flight.round.flyby.isEmpty() && flight.stuckAt == null && !flight.resting) {
                double off = Minecraft.getInstance().gameRenderer.mainCamera().position().distanceTo(at);
                if (off > nearest && nearest < 7.0) {
                    passed = true;
                    HaloSound.play(flight.round.flyby, HaloSound.at(at.x, at.y, at.z), 1.0f, false, (int) key);
                }
                nearest = Math.min(nearest, off);
            }
        }

        // ---------------------------------------------------------------- effects it carries

        void carry() {
            if (object == null) {
                return;
            }
            Round r = flight.round;
            values.set("projectile_attach", flight.stuckAt != null ? 1.0f : 0.0f)
                    .set("range_remaining", r.reach <= 0.0f ? 1.0f : Math.clamp(1.0f - flight.travelled / r.reach, 0.0f, 1.0f))
                    .set("time_remaining", Float.isNaN(flight.left) || r.timerHigh <= 0.0f ? 1.0f
                            : Math.clamp(flight.left / r.timerHigh, 0.0f, 1.0f))
                    .set("acceleration_range", r.speedTo <= r.speedFrom ? 1.0f
                            : Math.clamp((flight.travelled - r.speedFrom) / (r.speedTo - r.speedFrom), 0.0f, 1.0f));
            for (int i = 0; i < attached.length; i++) {
                HaloObject.Attachment a = object.attachments[i];
                float value = a.primary().isEmpty() ? 1.0f : values.value(a.primary(), object, time);
                if (value > 0.0f && attached[i] == null) {
                    attached[i] = FxWorld.INSTANCE.hang(new FxTags.Ref(a.kind(), a.path()), new Carried(this, a));
                } else if (value <= 0.0f && attached[i] != null) {
                    attached[i].stop();
                    attached[i] = null;
                }
            }
        }

        void drop() {
            dead = true;
            for (int i = 0; i < attached.length; i++) {
                if (attached[i] != null) {
                    attached[i].stop();
                    attached[i] = null;
                }
            }
        }

        @Override
        public void places(String name, List<FxPlace> into) {
            String wanted = name.equals("root") || name.equals("child") || name.equals("replace") ? "" : name;
            if (look != null && !wanted.isEmpty()) {
                for (HaloBones.Marker m : look.model.markers) {
                    if (m.name().equals(wanted)) {
                        Matrix4f on = new Matrix4f(look.model.bind[m.node()]).mulAffine(m.onBone());
                        Vector3f off = on.getTranslation(new Vector3f());
                        org.joml.Matrix3f turn = on.get3x3(new org.joml.Matrix3f());
                        into.add(out -> {
                            Vector3f at = spot.turn.transform(new Vector3f(off));
                            out.at(spot.x + at.x, spot.y + at.y, spot.z + at.z);
                            out.turn.set(spot.turn).mul(turn);
                            return true;
                        });
                    }
                }
                if (!into.isEmpty()) {
                    return;
                }
            }
            if (wanted.equals("up") || wanted.equals("gravity")) {
                float y = wanted.equals("up") ? 1.0f : -1.0f;
                into.add(out -> {
                    out.at(spot.x, spot.y, spot.z).facing(0.0f, y, 0.0f);
                    return true;
                });
                return;
            }
            into.add(out -> {
                out.at(spot.x, spot.y, spot.z);
                out.turn.set(spot.turn);
                return true;
            });
        }

        @Override
        public boolean alive() {
            return !dead;
        }

        @Override
        public boolean swift() {
            return true;
        }

        // ---------------------------------------------------------------- what comes of it

        @Override
        public void met(Flight f, Flight.Contact c, Act act, Vec3 way) {
            if (act == Act.IMPACT && f.round.bursts() && !instant()) {
                return; // it goes off instead
            }
            strike(f.round, act.row, c.material(), c.at(), c.normal(), way, act == Act.ATTACH ? this : null);
            if (act == Act.IMPACT || act == Act.ATTACH || act == Act.PIERCE && c.entity() != null) {
                FxWorld.INSTANCE.play(f.round.hitEffect, new FxImpact(c.at(), c.normal(), way, 1.0f, 1.0f));
            }
        }

        @Override
        public void lit(Flight f) {
            if (!f.round.fuseEffect.isEmpty()) {
                FxWorld.INSTANCE.play(f.round.fuseEffect, this);
            }
        }

        @Override
        public void burst(Flight f, Vec3 normal) {
            if (gone.put(key, time + 4.0f) == null) {
                explode(f.round, f.at.add(normal.scale(0.05)), normal, f.heading);
            }
            dead = true;
        }
    }

    /** Something a shot always carries; its strength follows one of the shot's own values. */
    private record Carried(Shown on, HaloObject.Attachment what) implements FxHost {
        @Override
        public void places(String name, List<FxPlace> into) {
            String wanted = name.isEmpty() || name.equals("root") || name.equals("child") || name.equals("replace") || name.equals("marker")
                    ? what.marker() : name;
            on.places(wanted, into);
        }

        @Override
        public boolean alive() {
            return !on.dead;
        }

        @Override
        public boolean swift() {
            return true;
        }

        private float value(String name) {
            return name.isEmpty() ? 1.0f : Math.clamp(on.values.value(name, on.object, INSTANCE.time), 0.0f, 1.0f);
        }

        @Override
        public float a() {
            return value(what.primary());
        }

        @Override
        public float b() {
            return value(what.secondary());
        }
    }

    // ------------------------------------------------------------------ what blows leave behind

    /** What the ground is made of where something has just struck it. */
    static Material under(FxSpot at) {
        return under(new Vec3(at.x, at.y, at.z));
    }

    /** What is right below a point. */
    public static Material under(Vec3 at) {
        ClientLevel level = Minecraft.getInstance().level;
        if (!level.getFluidState(BlockPos.containing(at.x, at.y + 0.1, at.z)).isEmpty()) {
            return Arms.get().material("submerged_default_material");
        }
        for (double down : new double[] {0.04, 0.3, 0.8, 0.0}) {
            var state = level.getBlockState(BlockPos.containing(at.x, at.y - down, at.z));
            if (!state.isAir()) {
                return Surfaces.of(state);
            }
        }
        return Arms.get().material("hard_terrain_stone");
    }

    /** What a surface does when something happens to it. */
    public static void touch(String table, int row, Material material, FxHost host) {
        for (Touches.Ref r : Touches.get(table).on(row, material)) {
            FxWorld.INSTANCE.play(new FxTags.Ref(r.kind(), r.path()), host);
        }
    }

    private static void strike(Round round, int row, Material material, Vec3 at, Vec3 normal, Vec3 way, FxHost with) {
        touch(round.surfaces, row, material, with != null ? with : new FxImpact(at, normal, way, 1.0f, 1.0f));
    }

    private void explode(Round round, Vec3 at, Vec3 normal, Vec3 way) {
        boolean open = normal.lengthSqr() < 1e-8;
        String effect = open && !round.burstAirborne.isEmpty() || round.burstGround.isEmpty() ? round.burstAirborne : round.burstGround;
        FxWorld.INSTANCE.play(effect, new FxImpact(at, normal, way, 1.0f, 1.0f));
        dev.halo3mc.client.loose.Loose.INSTANCE.blast(round.burstHurt, at);
        // The ground under it is marked and thrown about.
        double reach = Math.max(0.4, round.surfaceReach);
        Vec3 down = open ? new Vec3(0.0, -1.0, 0.0) : normal.scale(-1.0);
        Flight.Contact ground = new Paths(level, null, e -> false).meet(new Flight(round, 0, at, down), at.subtract(down.scale(0.02)),
                at.add(down.scale(reach)));
        if (ground != null && !ground.liquid()) {
            strike(round, Act.IMPACT.row, ground.material(), ground.at(), ground.normal(), way, null);
        } else if (ground != null) {
            strike(round, Act.IMPACT.row, Surfaces.of(level.getBlockState(BlockPos.containing(ground.at().add(down.scale(0.05))))),
                    ground.at(), new Vec3(0.0, 1.0, 0.0), way, null);
        }
    }

    // ------------------------------------------------------------------ shots fired here

    /**
     * Shows what a player's own game has just fired.
     *
     * @param muzzle where the shots are seen to leave from
     * @return what they struck, for the server; nothing for shots that take their time
     */
    public Claims fire(Volley volley, Entity owner, Vec3 muzzle) {
        List<Claims.Claim> struck = new ArrayList<>();
        List<Flight> flights = volley.flights();
        level = Minecraft.getInstance().level;
        for (int i = 0; i < flights.size(); i++) {
            Shown s = add(volley, flights.get(i), i, owner, true);
            if (s.instant()) {
                int index = i;
                s.line.add(muzzle);
                s.flight.rush(Paths.of(level, owner), new Flight.Watcher() {
                    @Override
                    public void met(Flight f, Flight.Contact c, Act act, Vec3 before) {
                        s.met(f, c, act, before);
                        s.line.add(c.at());
                        if (c.entity() != null) {
                            struck.add(new Claims.Claim(index, c.entity().getId(), Bodies.hold(c.entity(), c.at()), c.normal(), c.skin(),
                                    c.region(), c.material().name));
                        }
                    }

                    @Override
                    public void burst(Flight f, Vec3 normal) {
                        s.burst(f, normal);
                    }
                });
                s.line.add(s.flight.at);
                s.dead = false;
            } else {
                s.aside = muzzle.subtract(s.flight.at);
            }
            s.place();
        }
        return new Claims(struck);
    }

    private Shown add(Volley volley, Flight flight, int index, Entity owner, boolean own) {
        long key = key(volley.owner(), volley.number(), index);
        if (index == 0) {
            dev.halo3mc.client.model.Camo.INSTANCE.shown(volley.owner(), volley.shows());
        }
        flight.owner = owner;
        flight.target = volley.target() < 0 ? null : level.getEntity(volley.target());
        flight.targetHeight = volley.targetHeight();
        Shown s = new Shown(key, volley, flight, owner, own);
        shots.put(key, s);
        return s;
    }

    /** Where the first shot of a volley is, for beams that reach from the gun to it. */
    public FxPlace end(Volley volley) {
        Shown s = shots.get(key(volley.owner(), volley.number(), 0));
        if (s == null) {
            return null;
        }
        return out -> {
            if (s.instant()) {
                Vec3 at = s.line.getLast();
                out.at(at.x, at.y, at.z);
            } else {
                out.at(s.spot.x, s.spot.y, s.spot.z);
            }
            out.turn.set(s.spot.turn);
            return true;
        };
    }

    // ------------------------------------------------------------------ what the server says

    /** What a player's own body and view make of being hit. */
    public interface Feeling {
        void felt(ShotEvents.Felt felt);
    }

    public void receive(ShotEvents told, Feeling feeling) {
        Minecraft mc = Minecraft.getInstance();
        level = mc.level;
        if (level == null) {
            return;
        }
        List<Volley> fired = new ArrayList<>();
        for (ShotEvents.Event event : told.events()) {
            switch (event) {
                case ShotEvents.Fired e -> {
                    fired.add(e.volley());
                    begin(e.volley());
                }
                case ShotEvents.Met e -> met(e);
                case ShotEvents.Lit e -> {
                    Shown s = shots.get(key(e.owner(), e.number(), e.index()));
                    if (s != null && Float.isNaN(s.flight.left) && !s.dead) {
                        s.flight.left = Math.max(s.flight.round.timerLow, 0.05f);
                        s.lit(s.flight);
                    }
                }
                case ShotEvents.Burst e -> burst(e);
                case ShotEvents.Shown e when e.effect().startsWith("sound:") -> FxWorld.INSTANCE.play(new FxTags.Ref("sound", e.effect().substring(6)),
                        new FxImpact(e.at(), new Vec3(0.0, 1.0, 0.0), Vec3.ZERO, 1.0f, 1.0f));
                case ShotEvents.Shown e when e.effect().startsWith("hurt:") -> dev.halo3mc.client.loose.Loose.INSTANCE.blast(e.effect().substring(5), e.at());
                case ShotEvents.Shown e -> FxWorld.INSTANCE.play(e.effect(), new FxImpact(e.at(), e.normal(), e.way(), 1.0f, 1.0f));
                case ShotEvents.Touched e -> touch(e.table(), e.row(), e.material(), new FxImpact(e.at(), e.normal(), e.way(), 1.0f, 1.0f));
                case ShotEvents.Worn e -> {
                    Entity on = level.getEntity(e.entity());
                    if (on != null) {
                        FxModels.play(on, e.effect(), e.marker(), 1.0f, 1.0f);
                    }
                }
                case ShotEvents.Felt e -> feeling.felt(e);
            }
        }
        // Only now is it known how far shots that arrive at once have gone.
        fired.forEach(this::report);
    }

    private void begin(Volley volley) {
        Entity owner = level.getEntity(volley.owner());
        List<Flight> flights = volley.flights();
        Vec3 muzzle = muzzle(volley, owner);
        for (int i = 0; i < flights.size(); i++) {
            Shown s = add(volley, flights.get(i), i, owner, false);
            if (s.instant()) {
                s.line.add(muzzle);
                s.line.add(volley.from().add(s.flight.heading.scale(Math.min(200.0, Math.max(8.0, volley.round().reach)))));
            } else {
                s.aside = muzzle.subtract(s.flight.at);
                if (s.aside.length() > 6.0) {
                    s.aside = Vec3.ZERO;
                }
            }
            s.place();
        }
    }

    /** Where a gun of somebody else is seen to end. */
    private static Vec3 muzzle(Volley v, Entity owner) {
        if (v.weapon() == null || owner == null) {
            return v.from();
        }
        String marker = v.weapon().barrels.get(v.barrel()).marker;
        marker = marker.isEmpty() ? "primary_trigger" : marker;
        String key = v.weapon().path + ".weapon";
        Vec3 at;
        if (v.slot() < 2) {
            at = v.slot() == 1 ? FxModels.marker(owner.getId(), key + "#2", marker) : null;
            at = at == null ? FxModels.marker(owner.getId(), key, marker) : at;
        } else {
            at = FxModels.nearest(machine(v, owner), marker, v.from());
        }
        return at == null || at.distanceTo(v.from()) > (v.slot() < 2 ? 5.0 : 16.0) ? v.from() : at;
    }

    /** What a gun is part of. Whoever fires it may stand somewhere else on that. */
    private static Entity machine(Volley v, Entity owner) {
        Entity machine = v.machine() < 0 ? null : Minecraft.getInstance().level.getEntity(v.machine());
        return machine != null ? machine : owner == null ? null : owner.getVehicle() != null ? owner.getVehicle() : owner;
    }

    /** The flash and noise of a gun somebody else fired. */
    private void report(Volley v) {
        Entity owner = level.getEntity(v.owner());
        if (v.weapon() == null) {
            return;
        }
        List<Firing> all = v.weapon().barrels.get(v.barrel()).firings;
        if (all.isEmpty() || all.getFirst().effect.isEmpty()) {
            return;
        }
        String effect = all.getFirst().effect;
        FxPlace end = end(v);
        String key = v.weapon().path + ".weapon";
        if (owner != null && v.slot() < 2 && (v.slot() == 1 && FxModels.play(v.owner(), key + "#2", effect, 1.0f, 1.0f, false, end)
                || FxModels.play(v.owner(), key, effect, 1.0f, 1.0f, false, end))) {
            return;
        }
        Entity machine = machine(v, owner);
        if (machine != null && v.slot() >= 2 && FxModels.play(machine, effect, v.from(), end)) {
            return;
        }
        FxImpact at = new FxImpact(v.from(), v.way(), v.way(), 1.0f, 1.0f);
        FxWorld.INSTANCE.play(effect, new FxHost() {
            @Override
            public void places(String name, List<FxPlace> into) {
                if (name.equals("child") && end != null) {
                    into.add(end);
                } else {
                    at.places(name, into);
                }
            }
        });
    }

    private void met(ShotEvents.Met e) {
        Shown s = shots.get(key(e.owner(), e.number(), e.index()));
        if (s == null || s.dead && !s.instant()) {
            return;
        }
        Entity on = e.entity() < 0 ? null : level.getEntity(e.entity());
        Material material = e.material() == null ? Arms.get().material("default_material") : e.material();
        Flight.Contact c = new Flight.Contact(0.0, e.at(), e.normal(), material, on, e.skin(), "",
                on == null ? BlockPos.containing(e.at().subtract(e.normal().scale(0.05))) : null,
                on == null && e.act() == Act.PIERCE && material.is("liquid"));
        if (s.instant()) {
            if (s.own) {
                return; // seen already
            }
            if (s.flight.contacts == 0) {
                s.line.subList(1, s.line.size()).clear();
            }
            s.flight.contacts = e.contact();
            s.line.add(e.at());
            s.met(s.flight, c, e.act(), e.before());
            return;
        }
        if (e.contact() <= s.flight.contacts && on == null) {
            return; // it did that here by itself
        }
        s.flight.contacts = Math.max(s.flight.contacts, e.contact() - 1);
        s.waits = null;
        s.flight.strike(c, e.act(), e.before(), s);
        s.before = s.flight.at;
        s.due = 0.0f;
        s.place();
        if (s.flight.over) {
            s.dead = true;
        }
    }

    private void burst(ShotEvents.Burst e) {
        long key = key(e.owner(), e.number(), e.index());
        Shown s = shots.get(key);
        boolean seen = gone.put(key, time + 4.0f) != null;
        if (s != null) {
            s.dead = true;
        }
        if (e.entity() == -2) {
            return; // used up by others that went off with it
        }
        if (e.combined()) {
            FxWorld.INSTANCE.play(e.round().combineEffect, new FxImpact(e.at(), e.normal(), e.normal().scale(-1.0), 1.0f, 1.0f));
        } else if (!seen) {
            explode(e.round(), e.at(), e.normal(), s == null ? e.normal().scale(-1.0) : s.flight.heading);
        }
    }

    // ------------------------------------------------------------------ every picture

    /** Moves them on; call once a picture before anything of it is drawn. */
    public void update(float dt) {
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            clear();
            level = now;
        }
        if (now == null) {
            return;
        }
        time += dt;
        for (Iterator<Shown> it = shots.values().iterator(); it.hasNext(); ) {
            Shown s = it.next();
            if (s.dead || s.flight.age > 60.0f) {
                s.drop();
                it.remove();
                continue;
            }
            s.step(dt);
        }
        if (!gone.isEmpty()) {
            gone.values().removeIf(until -> until < time);
        }
    }

    /** Draws those that are something to look at and keeps what they carry going. */
    public void draw(PoseStack poseStack, SubmitNodeCollector collector) {
        if (level == null) {
            return;
        }
        Vec3 eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
        for (Shown s : shots.values()) {
            s.carry();
            if (s.thing == null || s.instant()) {
                continue;
            }
            Matrix4f root = new Matrix4f().set(s.spot.turn);
            if (s.turned != 0.0f) {
                root.rotateX(s.turned).rotateY(s.turned * 0.31f);
            }
            root.setTranslation((float) (s.spot.x - eye.x), (float) (s.spot.y - eye.y), (float) (s.spot.z - eye.z));
            int light = light(BlockPos.containing(s.spot.x, s.spot.y + 0.1, s.spot.z));
            HaloModelDrawer.submit(s.look, poseStack, collector, light, s.thing.place(root, s.values),
                    HaloModelDrawer.Show.PLAIN.withInputs(s.values));
        }
    }

    private int light(BlockPos at) {
        return LightCoordsUtil.pack(level.getBrightness(LightLayer.BLOCK, at), level.getBrightness(LightLayer.SKY, at));
    }

    public void clear() {
        shots.values().forEach(Shown::drop);
        shots.clear();
        gone.clear();
    }

    /** How many are in the air, for the frame report. */
    public int flying() {
        return shots.size();
    }
}
