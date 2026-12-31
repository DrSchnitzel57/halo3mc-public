package dev.halo3mc.arms;

import dev.halo3mc.HaloDestruction;
import dev.halo3mc.arms.Arms.Act;
import dev.halo3mc.arms.Arms.Barrel;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Arms.Round;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.combat.HaloEquipment;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Every shot, thrown grenade and blast in one world, where it counts: on the server. */
public final class Shots implements Flight.Watcher {
    /** Players farther off than this hear nothing of a shot. */
    private static final double HEARD = 320.0;
    private static final Map<ServerLevel, Shots> WORLDS = new WeakHashMap<>();

    /** One shot on its way and whose it is. */
    private static final class Live {
        final Flight flight;
        final Volley volley;
        final int index;
        final Entity owner;
        final float scale;
        final Flight.Space space;
        final Predicate<Entity> which;
        /** Whether whoever fired it has seen it already. */
        final boolean seen;
        /** Seconds until it goes off together with the others stuck in the same body. */
        float combining = Float.NaN;

        Live(Flight flight, Volley volley, int index, Entity owner, float scale, Flight.Space space, Predicate<Entity> which, boolean seen) {
            this.flight = flight;
            this.volley = volley;
            this.index = index;
            this.owner = owner;
            this.scale = scale;
            this.space = space;
            this.which = which;
            this.seen = seen;
        }
    }

    private final ServerLevel level;
    private final List<Live> live = new ArrayList<>();
    private final List<Live> fresh = new ArrayList<>();
    private final List<ShotEvents.Event> events = new ArrayList<>();
    /** Events somebody must not be told about, because it was their own doing: event to player number. */
    private final Map<ShotEvents.Event, Integer> known = new java.util.IdentityHashMap<>();
    private final Map<ServerPlayer, List<ShotEvents.Event>> personal = new HashMap<>();
    private final List<Consumer<ShotEvents.Event>> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Map<Entity, Past> pasts = new java.util.WeakHashMap<>();
    private Live current;
    private int count;

    private Shots(ServerLevel level) {
        this.level = level;
    }

    public static Shots of(ServerLevel level) {
        return WORLDS.computeIfAbsent(level, Shots::new);
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerLevel level : server.getAllLevels()) {
                Shots shots = WORLDS.get(level);
                if (shots != null) {
                    shots.tick();
                }
            }
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> WORLDS.remove(level));
    }

    // ------------------------------------------------------------------ firing

    /**
     * A gun of something other than a player fires; the numbers that say how come from the gun itself.
     *
     * @param machine what the gun is part of, which its shots pass through, or null
     */
    public Volley fire(Entity owner, Entity machine, Weapon weapon, int barrel, int slot, Vec3 from, Vec3 way, float worked, float ago, Entity target) {
        return fire(owner, machine, weapon, barrel, slot, from, way, worked, ago, target, 1.0f);
    }

    /** @param harm its damage against what the files say */
    Volley fire(Entity owner, Entity machine, Weapon weapon, int barrel, int slot, Vec3 from, Vec3 way, float worked, float ago, Entity target,
                float harm) {
        Barrel b = weapon.barrels.get(barrel);
        Round round = Arms.get().rounds.get(b.round);
        if (round == null) {
            return null;
        }
        float pace = 1.0f;
        if (owner instanceof HaloMobEntity) {
            boolean worst = dev.halo3mc.HaloDifficulty.current(level.getDifficulty()) == dev.halo3mc.HaloDifficulty.LEGENDARY;
            pace = Math.max(0.05f, worst ? round.botSpeedLegendary : round.botSpeed);
        }
        Volley v = new Volley(weapon, barrel, round, owner.getId(), --count, slot, from, way.normalize(), b.stray.angle(worked),
                b.stray.least(), level.getRandom().nextInt(), pace, target == null ? -1 : target.getId(),
                target == null ? 0.0f : Bodies.middle(target), machine == null ? -1 : machine.getId());
        send(v, owner, machine, harm, null, false, ago);
        return v;
    }

    /** Something is thrown, dropped or falls out of a broken machine: a shot without a gun. */
    public Volley launch(Entity owner, Round round, Vec3 from, Vec3 way, double speed) {
        float pace = (float) (round.startSpeed <= 0.0f ? speed : speed / round.startSpeed);
        Volley v = new Volley(null, 0, round, owner == null ? -1 : owner.getId(), --count, 0, from, way.normalize(), 0.0f, 0.0f,
                level.getRandom().nextInt(), pace, -1, 0.0f);
        send(v, owner, null, 1.0f, null, false, 0.0f);
        return v;
    }

    /**
     * Sends a volley on its way.
     *
     * @param machine what the gun is part of, or null
     * @param scale  damage against what the files say
     * @param claims what a player's own game saw it strike, or null to work that out here
     * @param seen   whether whoever fired it shows it already
     * @param ago    seconds since it really left
     */
    void send(Volley v, Entity owner, Entity machine, float scale, Claims claims, boolean seen, float ago) {
        if (owner instanceof Player p) {
            HaloEquipment.show(p, v.shows());
        }
        ShotEvents.Event fired = new ShotEvents.Fired(v);
        events.add(fired);
        if (seen) {
            known.put(fired, v.owner());
        }
        Entity ridden = owner == null ? null : owner.getRootVehicle();
        Predicate<Entity> friends = friends(owner);
        Predicate<Entity> which = e -> e != machine && Bodies.strikes(e) && friends.test(e);
        Predicate<Entity> outside = e -> e != owner && e != ridden && which.test(e) && !Paths.within(owner, e) && (owner == null || !owner.isPassengerOfSameVehicle(e));
        Entity target = v.target() < 0 ? null : level.getEntity(v.target());
        List<Flight> flights = v.flights();
        for (int i = 0; i < flights.size(); i++) {
            Flight f = flights.get(i);
            f.owner = owner;
            f.target = target;
            f.targetHeight = v.targetHeight();
            Flight.Space space = claims != null && v.round().instant() ? claims.of(this, f, i, outside)
                    : new Paths(level, owner, outside);
            Live l = new Live(f, v, i, owner, scale, space, which, seen);
            if (v.round().instant()) {
                run(l, () -> f.rush(space, this));
            } else {
                fresh.add(l);
                for (float t = ago; t > 0.0f && !f.over; t -= Flight.STEP) {
                    run(l, () -> f.step(space, this));
                }
            }
        }
    }

    /** Halo's own do not shoot each other in the back; everybody else may. */
    private static Predicate<Entity> friends(Entity owner) {
        return owner instanceof HaloMobEntity mob
                ? e -> !(e instanceof HaloMobEntity other) || mob.hostileTo(other) || mob.getTarget() == other : e -> true;
    }

    private void run(Live l, Runnable what) {
        Live before = current;
        current = l;
        try {
            what.run();
        } finally {
            current = before;
        }
    }

    // ------------------------------------------------------------------ going on

    /** Keeps in mind where everybody is that can be shot at. */
    private void remember() {
        for (Entity e : level.getAllEntities()) {
            if (e instanceof LivingEntity || e instanceof dev.halo3mc.physics.hull.HullCarrier) {
                pasts.computeIfAbsent(e, k -> new Past()).add(e.position());
            }
        }
    }

    /** Where a spot of somebody was when a shot came closest to it, within the last second. */
    Vec3 closest(Entity e, Vec3 at, Vec3 from, Vec3 to) {
        Past past = pasts.get(e);
        return past == null ? at : past.closest(e.position(), at, from, to);
    }

    private void tick() {
        remember();
        live.addAll(fresh);
        fresh.clear();
        for (Iterator<Live> it = live.iterator(); it.hasNext(); ) {
            Live l = it.next();
            if (!Float.isNaN(l.combining)) {
                l.combining -= 0.05f;
                if (l.combining <= 0.0f) {
                    combine(l);
                }
            }
            if (l.flight.owner != null && l.flight.owner.isRemoved() && l.flight.age > 30.0f || l.flight.age > 120.0f) {
                l.flight.over = true;
            }
            run(l, () -> {
                for (int i = 0; i < Flight.STEPS && !l.flight.over; i++) {
                    l.flight.step(l.space, this);
                }
            });
            if (l.flight.over) {
                it.remove();
            }
        }
        for (Doing d : List.copyOf(doings)) {
            go(d, d.age, d.age + 0.05f);
            d.age += 0.05f;
        }
        doings.removeIf(Doing::over);
        flush();
    }

    // ------------------------------------------------------------------ effects that do things

    /** An effect that hurts or throws out shots while it plays. */
    private static final class Doing {
        final List<Arms.Deed> deeds;
        final Entity owner;
        /** What it goes with, and with which it ends. */
        final Flight on;
        final Entity with;
        final Vec3 kept;
        final Vec3 normal;
        final Vec3 way;
        final float scale;
        final Predicate<Entity> which;
        Vec3 at;
        float age;

        Doing(List<Arms.Deed> deeds, Entity owner, Flight on, Entity with, Vec3 at, Vec3 normal, Vec3 way, float scale,
              Predicate<Entity> which) {
            this.deeds = deeds;
            this.owner = owner;
            this.on = on;
            this.with = with;
            this.at = at;
            this.normal = normal;
            this.way = way;
            this.scale = scale;
            this.which = which;
            kept = with == null ? null : Bodies.hold(with, at);
        }

        boolean over() {
            float last = 0.0f;
            for (Arms.Deed d : deeds) {
                last = Math.max(last, d.from() + d.length());
            }
            return age > last || on != null && on.over || with != null && with.isRemoved();
        }

        /** One of Halo's names for a direction. */
        Vec3 facing(String name) {
            Vec3 out = normal.lengthSqr() < 1e-8 ? new Vec3(0.0, 1.0, 0.0) : normal.normalize();
            Vec3 going = way.lengthSqr() < 1e-8 ? out.scale(-1.0) : way.normalize();
            return switch (name) {
                case "up" -> new Vec3(0.0, 1.0, 0.0);
                case "gravity" -> new Vec3(0.0, -1.0, 0.0);
                case "forward" -> going;
                case "backward" -> going.scale(-1.0);
                case "reflection" -> going.subtract(out.scale(2.0 * going.dot(out)));
                default -> out;
            };
        }
    }

    private final List<Doing> doings = new ArrayList<>();
    private int depth;

    /** Halo runs damage that lasts this many times a second. */
    private static final float PER_SECOND = 30.0f;

    private void begin(String effect, Entity owner, Flight on, Entity with, Vec3 at, Vec3 normal, Vec3 way, float scale,
                       Predicate<Entity> which) {
        List<Arms.Deed> deeds = Arms.get().deeds.get(effect);
        if (deeds != null && doings.size() < 400) {
            Doing d = new Doing(deeds, owner, on, with, at, normal, way, scale, which);
            doings.add(d);
            if (depth < 4) {
                depth++;
                go(d, 0.0f, 1e-4f);
                depth--;
            }
            d.age = 1e-4f;
        }
    }

    /** Does whatever an effect does between two moments. */
    private void go(Doing d, float from, float to) {
        if (d.on != null) {
            d.at = d.on.at;
        } else if (d.with != null) {
            d.at = Bodies.held(d.with, d.kept, 1.0f);
        }
        Arms arms = Arms.get();
        for (int i = 0; i < d.deeds.size(); i++) {
            Arms.Deed deed = d.deeds.get(i);
            boolean starts = deed.from() >= from && deed.from() < to;
            if (!deed.hurt().isEmpty()) {
                boolean lasts = deed.length() > 0.0f && from < deed.from() + deed.length() && to > deed.from();
                if (starts || lasts) {
                    float often = deed.length() > 0.0f ? PER_SECOND * (to - from) : 1.0f;
                    Hurt hurt = arms.hurts.get(deed.hurt());
                    if (hurt != null && hurt.most > 0.0f) {
                        blast(d.owner, hurt, d.at, null, d.scale * often, d.which);
                    }
                }
            } else if (starts) {
                Round round = arms.rounds.get(deed.round());
                if (round == null) {
                    continue;
                }
                var random = level.getRandom();
                Vec3 way = d.facing(deed.at());
                float[] r = deed.rings();
                if (r.length == 4 && r[3] > 0.0f) {
                    double part = Math.pow((i / (int) r[0] % (int) r[1] + random.nextFloat()) / r[1], r[2]);
                    way = Flight.astray(way, r[3] * part, 1.0f, (i % (int) r[0] + random.nextFloat()) / r[0]);
                } else if (deed.cone() > 0.0f) {
                    way = Flight.astray(way, deed.cone() * random.nextFloat(), 1.0f, random.nextFloat());
                }
                double fast = deed.slow() + (deed.fast() - deed.slow()) * random.nextFloat();
                launch(d.owner, round, d.at.add(d.normal.scale(0.12)), way, fast <= 0.0 ? 0.01 : fast);
            }
        }
    }

    /** Plays one of Halo's effects for everyone near and lets it do whatever it does. */
    public void show(String effect, Entity owner, Vec3 at, Vec3 normal, Vec3 way) {
        show(effect, owner, at, normal, way, false);
    }

    /**
     * Plays one at a marker of something that will not be there any more, turned the way the marker is.
     *
     * @param spot   the marker, counted from {@code origin}
     * @param going  how fast it was moving, or zero
     */
    public void leave(String effect, Entity owner, org.joml.Matrix4f spot, double[] origin, Vec3 going) {
        var ahead = spot.transformDirection(new org.joml.Vector3f(0.0f, 0.0f, -1.0f)).normalize();
        show(effect, owner, new Vec3(origin[0] + spot.m30(), origin[1] + spot.m31(), origin[2] + spot.m32()), new Vec3(ahead), going, false);
    }

    /** @param seen whether whoever caused it plays it already */
    void show(String effect, Entity owner, Vec3 at, Vec3 normal, Vec3 way, boolean seen) {
        if (effect.isEmpty()) {
            return;
        }
        ShotEvents.Event event = new ShotEvents.Shown(effect, at, normal, way);
        events.add(event);
        if (seen && owner != null) {
            known.put(event, owner.getId());
        }
        begin(effect, owner, null, null, at, normal, way, 1.0f, e -> true);
    }

    /** Lets an effect do what it does around something, without showing it. */
    public void act(String effect, Entity on, Vec3 at, Entity owner) {
        if (on != null && !effect.isEmpty()) {
            begin(effect, owner, null, on, at, new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, 1.0, 0.0), 1.0f, e -> true);
        }
    }

    /** One of Halo's sounds at a place, for everybody near. */
    public void heard(String sound, Vec3 at) {
        if (!sound.isEmpty()) {
            events.add(new ShotEvents.Shown("sound:" + sound, at, Vec3.ZERO, Vec3.ZERO));
        }
    }

    /** A blast nobody's shot brought: it hurts whom it reaches, throws about what lies loose and shakes whoever is near. */
    public void burst(Entity who, Hurt hurt, Vec3 at, Entity except) {
        if (hurt != null) {
            blast(who, hurt, at, except, 1.0f, e -> true);
            events.add(new ShotEvents.Shown("hurt:" + hurt.path, at, Vec3.ZERO, Vec3.ZERO));
        }
    }

    /** Something ran into, slid along or stepped on a surface: everybody near sees and hears what comes of that. */
    public void touched(String table, int row, Arms.Material material, Vec3 at, Vec3 normal, Vec3 way) {
        if (!table.isEmpty() && material != null && !Touches.get(table).on(row, material).isEmpty()) {
            events.add(new ShotEvents.Touched(table, row, material, at, normal, way));
        }
    }

    /** Lets an effect do what it does without showing it: whoever sees it does that at the right moment by himself. */
    public void rock(String effect, Entity owner, Vec3 at) {
        begin(effect, owner, null, null, at, new Vec3(0.0, 1.0, 0.0), Vec3.ZERO, 1.0f, e -> true);
    }

    /** The same for one that stays with a marker of something. */
    public void wear(String effect, Entity on, String marker, Entity owner) {
        if (effect.isEmpty()) {
            return;
        }
        Vec3 at = on.position().add(0.0, on.getBbHeight() * 0.5, 0.0);
        events.add(new ShotEvents.Worn(effect, on.getId(), marker, at));
        begin(effect, owner, null, on, at, new Vec3(0.0, 1.0, 0.0), on.getLookAngle(), 1.0f, e -> true);
    }

    /** Something carries whatever is loose in a space upwards. */
    public void lift(net.minecraft.world.phys.AABB space, float push) {
        for (Live l : live) {
            Flight f = l.flight;
            if (f.stuck == null && f.round.gravity > 0.0f && space.contains(f.at)) {
                f.speed = new Vec3(f.speed.x * 0.85, Math.min(f.speed.y + push * 20.0, 11.0), f.speed.z * 0.85);
                f.resting = false;
                f.stuckAt = null;
            }
        }
    }

    /** A gravity hammer comes down: everything near is thrown off, shots included. */
    public void hammer(Entity who, Vec3 at, Vec3 way) {
        show(who instanceof Player ? "objects/weapons/melee/gravity_hammer/fx/gravity_hammer_impact"
                : "objects/weapons/melee/gravity_hammer/fx/gravity_hammer_impact_brute", who, at, new Vec3(0.0, 1.0, 0.0), way);
        for (Live l : live) {
            Flight f = l.flight;
            if (l.owner != who && f.stuck == null && f.at.distanceTo(at) < 4.0) {
                Vec3 off = f.at.subtract(who.getEyePosition()).normalize();
                f.speed = off.scale(Math.max(8.0, f.speed.length()));
                f.target = null;
            }
        }
    }

    private void flush() {
        if (!events.isEmpty()) {
            listeners.forEach(events::forEach);
            for (ServerPlayer player : level.players()) {
                List<ShotEvents.Event> near = new ArrayList<>();
                for (ShotEvents.Event e : events) {
                    Integer whose = known.get(e);
                    if ((whose == null || whose != player.getId()) && e.where().distanceToSqr(player.position()) < HEARD * HEARD) {
                        near.add(e);
                    }
                }
                if (personal.containsKey(player)) {
                    near.addAll(personal.remove(player));
                }
                tell(player, near);
            }
            events.clear();
            known.clear();
        }
        personal.forEach(Shots::tell);
        personal.clear();
    }

    private static void tell(ServerPlayer player, List<ShotEvents.Event> events) {
        if (!events.isEmpty() && ServerPlayNetworking.canSend(player, ShotEvents.TYPE)) {
            ServerPlayNetworking.send(player, new ShotEvents(events));
        }
    }

    /** Tells one player something, together with whatever else happened this tick. */
    public void tell(ServerPlayer player, ShotEvents.Event event) {
        personal.computeIfAbsent(player, p -> new ArrayList<>()).add(event);
    }

    /** Tells everyone near. */
    public void tell(ShotEvents.Event event) {
        events.add(event);
    }

    // ------------------------------------------------------------------ what comes of them

    @Override
    public void met(Flight f, Flight.Contact c, Act act, Vec3 before) {
        Live l = current;
        ShotEvents.Event event = new ShotEvents.Met(l.volley.owner(), l.volley.number(), l.index, f.contacts, act, c.at(), c.normal(),
                before, c.material(), c.entity() == null ? -1 : c.entity().getId(), c.skin());
        events.add(event);
        if (l.seen && (l.volley.round().instant() || c.entity() == null)) {
            known.put(event, l.volley.owner());
        }
        if (act != Act.IMPACT || !f.round.bursts()) {
            touch(l, act.row, c.material(), c.entity(), c.normal(), before, act == Act.ATTACH ? f : null);
        }
        Hurt hurt = Arms.get().hurts.get(f.round.impactHurt);
        if (c.entity() != null) {
            if (act != Act.BOUNCE) {
                Blows.strike(level, l.owner == null ? c.entity() : l.owner, l.owner, hurt, f.strength(), l.scale, c, before);
            }
            if (act == Act.ATTACH && f.round.bursts() && c.entity() instanceof HaloMobEntity mob && mob.isAlive() && f.round.combines <= 0) {
                mob.brain().stuck(l.owner instanceof LivingEntity thrower ? thrower : null);
                if (l.owner instanceof net.minecraft.server.level.ServerPlayer p) {
                    dev.halo3mc.story.Moments.stuck(p);
                }
            }
            if (act == Act.ATTACH && f.round.combines > 0) {
                count(l, c.entity());
            }
        } else if (c.block() != null && !c.liquid()) {
            float points = hurt == null ? 0.0f : hurt.points(f.strength()) * l.scale;
            boolean fragile = c.material().is("brittle_glass");
            boolean hard = c.material().name.startsWith("hard_");
            // Rifles wear dirt and planks away slowly; stone and metal only give way to what stops vehicles.
            float share = fragile ? 1.0f : !hard ? 0.012f : points >= 40.0f ? 0.02f : 0.0f;
            if (points * share > 0.0f && (act != Act.PIERCE || fragile)) {
                HaloDestruction.chip(level, c.block(), points * Arms.HEALTH * share, l.owner);
            }
        }
    }

    /** Lets the effects a shot leaves on a surface do what they do. What they look like is up to whoever sees them. */
    private void touch(Live l, int row, Arms.Material material, Entity on, Vec3 normal, Vec3 way, Flight with) {
        for (Touches.Ref r : Touches.get(l.flight.round.surfaces).on(row, material)) {
            if (r.kind().equals("effect")) {
                begin(r.path(), l.owner, with, with == null ? null : on, l.flight.at, normal, way, l.scale, l.which);
            }
        }
    }

    /** Whether what goes off right now hangs on somebody. */
    public boolean stuckTo(Entity who) {
        return current != null && current.flight.stuck == who;
    }

    @Override
    public void lit(Flight f) {
        events.add(new ShotEvents.Lit(current.volley.owner(), current.volley.number(), current.index, f.at));
    }

    @Override
    public void burst(Flight f, Vec3 normal) {
        Live l = current;
        Vec3 at = f.at.add(normal.scale(0.05));
        events.add(new ShotEvents.Burst(l.volley.owner(), l.volley.number(), l.index, f.round, at, normal,
                f.stuck == null ? -1 : f.stuck.getId(), false));
        Arms arms = Arms.get();
        Hurt inside = arms.hurts.get(f.round.attachedHurt);
        Entity stuck = f.stuck;
        if (stuck != null && inside != null) {
            Blows.strike(level, l.owner == null ? stuck : l.owner, l.owner, inside, 1.0f, l.scale, inside(stuck, at, normal), normal.scale(-1.0));
        }
        blast(l.owner, arms.hurts.get(f.round.burstHurt), at, inside == null ? null : stuck, l.scale, l.which);
        String effect = normal.lengthSqr() > 0.0 || f.round.burstAirborne.isEmpty() ? f.round.burstGround : f.round.burstAirborne;
        begin(effect, l.owner, null, null, at, normal, f.heading, l.scale, l.which);
    }

    private static Flight.Contact inside(Entity e, Vec3 at, Vec3 normal) {
        return new Flight.Contact(0.0, at, normal, Bodies.whole(e).material(), e, "", "", null, false);
    }

    /** A blast by itself: something blows up that nobody shot from a gun. */
    public void blast(Entity who, Hurt hurt, Vec3 at, Entity except, float scale, Predicate<Entity> which) {
        if (hurt == null) {
            return;
        }
        Blows.blast(level, who, who, hurt, at, except, scale, which);
        dev.halo3mc.mind.Field.of(level).noise(who, at, 0.7f);
        if (hurt.empReach > 0.0f) {
            for (var machine : level.getEntitiesOfClass(dev.halo3mc.vehicle.HaloVehicleEntity.class,
                    new net.minecraft.world.phys.AABB(at, at).inflate(hurt.empReach + 3.0), e -> which.test(e)
                            && e.getBoundingBox().distanceToSqr(at) <= hurt.empReach * hurt.empReach)) {
                machine.shortOut(level, who);
            }
        }
        // Loose grenades are thrown about by it.
        for (Live l : live) {
            Flight f = l.flight;
            double far = f.at.distanceTo(at);
            if (f.stuck != null || f.round.gravity <= 0.0f || far > hurt.outer || far < 1e-3 || f == (current == null ? null : current.flight)) {
                continue;
            }
            f.speed = f.speed.add(f.at.subtract(at).scale(hurt.shove * (1.0 - far / hurt.outer) / far)).add(0.0, 1.5, 0.0);
            f.resting = false;
            f.stuckAt = null;
        }
    }

    /** Needles that find enough others in the same body go off together. */
    private void count(Live newest, Entity in) {
        List<Live> together = stuckIn(newest, in);
        together.add(newest);
        if (together.size() >= newest.flight.round.combines && together.stream().allMatch(l -> Float.isNaN(l.combining))) {
            newest.combining = newest.flight.round.combineSeconds;
        }
    }

    private List<Live> stuckIn(Live like, Entity in) {
        List<Live> out = new ArrayList<>();
        for (List<Live> all : List.of(live, fresh)) {
            for (Live l : all) {
                if (l != like && !l.flight.over && l.flight.stuck == in && l.flight.round == like.flight.round) {
                    out.add(l);
                }
            }
        }
        return out;
    }

    private void combine(Live l) {
        l.combining = Float.NaN;
        Flight f = l.flight;
        Entity in = f.stuck;
        if (f.over || in == null) {
            return;
        }
        for (Live other : stuckIn(l, in)) {
            other.flight.over = true;
            events.add(new ShotEvents.Burst(other.volley.owner(), other.volley.number(), other.index, f.round, other.flight.at, Vec3.ZERO,
                    -2, false));
        }
        f.over = true;
        Vec3 normal = f.floor;
        events.add(new ShotEvents.Burst(l.volley.owner(), l.volley.number(), l.index, f.round, f.at, normal, in.getId(), true));
        Arms arms = Arms.get();
        Hurt inside = arms.hurts.get(f.round.combineAttachedHurt);
        run(l, () -> {
            if (inside != null) {
                Blows.strike(level, l.owner == null ? in : l.owner, l.owner, inside, 1.0f, l.scale, inside(in, f.at, normal), normal.scale(-1.0));
            }
            blast(l.owner, arms.hurts.get(f.round.combineHurt), f.at, in, l.scale, l.which);
        });
    }

    /** Every shot, grenade and needle still going. */
    public List<Flight> going() {
        List<Flight> out = new ArrayList<>();
        live.forEach(l -> out.add(l.flight));
        fresh.forEach(l -> out.add(l.flight));
        return out;
    }

    /** Takes shots out of the world without a trace: when a battle is cleared away. */
    public void vanish(Predicate<Flight> which) {
        going().stream().filter(which).forEach(f -> f.over = true);
    }

    /** Has somebody hear of everything that happens to shots here, as players near them would. */
    public void listen(Consumer<ShotEvents.Event> who) {
        listeners.add(who);
    }

    public void ignore(Consumer<ShotEvents.Event> who) {
        listeners.remove(who);
    }

    public ServerLevel level() {
        return level;
    }
}
