package dev.halo3mc.client.fx;

import dev.halo3mc.client.loose.Loose;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.client.fx.FxTags.Effect;
import dev.halo3mc.client.fx.FxTags.Event;
import dev.halo3mc.client.fx.FxTags.Part;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/** One effect being played: its events one after another, and what each of them has running. */
final class FxPlaying {
    /** A place one of its locations stands for, and where that was last frame. */
    static final class Spot {
        final FxPlace place;
        final FxSpot now = new FxSpot();
        final FxSpot last = new FxSpot();
        final float random = ThreadLocalRandom.current().nextFloat();
        final float correlation1 = ThreadLocalRandom.current().nextFloat();
        final float correlation2 = ThreadLocalRandom.current().nextFloat();
        private int look;
        boolean found;

        Spot(FxPlace place) {
            this.place = place;
        }

        void update(float dt, boolean upright, boolean swift) {
            boolean first = !found;
            last.set(now);
            if (place.find(now)) {
                found = true;
            }
            if (upright) {
                now.turn.identity();
            }
            if (first) {
                last.set(now);
            } else if (dt > 1e-5f) {
                now.velocity.set((float) (now.x - last.x), (float) (now.y - last.y), (float) (now.z - last.z)).div(dt);
                if (!swift && now.velocity.lengthSquared() > 250.0f * 250.0f) {
                    last.set(now);
                    now.velocity.zero();
                }
            }
            var level = Minecraft.getInstance().level;
            if (level != null && look-- <= 0) {
                look = 12;
                BlockPos pos = BlockPos.containing(now.x, now.y, now.z);
                now.blockLight = level.getBrightness(LightLayer.BLOCK, pos);
                now.skyLight = level.getBrightness(LightLayer.SKY, pos);
                if (now.blockLight == 0 && now.skyLight == 0 && !level.getBlockState(pos).isAir()) {
                    now.blockLight = level.getBrightness(LightLayer.BLOCK, pos.above());
                    now.skyLight = level.getBrightness(LightLayer.SKY, pos.above());
                }
            }
        }
    }

    private static final class Running {
        final Event def;
        final List<FxActor> actors = new ArrayList<>();
        float wait;
        float length;
        float age;
        boolean open;
        boolean over;

        Running(Event def) {
            this.def = def;
        }
    }

    final Effect def;
    final FxHost host;
    /** The event it starts over from, or -1. */
    private final int loop;
    float a = 1.0f;
    float b = 1.0f;
    private final Map<Integer, List<Spot>> spots = new HashMap<>();
    /** Places a little off those. */
    private final List<Spot> beside = new ArrayList<>();
    private final List<Running> running = new ArrayList<>();
    private int current = -1;
    private boolean stopping;
    private boolean instant;
    /** Worn by something: ribbons, beams and glows without a time of their own go on until it is taken off. */
    boolean worn;

    FxPlaying(Effect def, FxHost host) {
        this.def = def;
        this.host = host;
        loop = host.lasts() ? def.loop : -1;
        a = host.a();
        b = host.b();
        for (Event e : def.events) {
            running.add(new Running(e));
        }
        if ((def.flags & Effect.PARALLEL) != 0) {
            for (Running r : running) {
                open(r);
            }
        } else {
            next(0);
        }
    }

    /** Lets it finish what it has started, without looping. */
    void stop() {
        stopping = true;
    }

    boolean instant() {
        return instant;
    }

    float time() {
        return FxWorld.INSTANCE.time();
    }

    private static float between(float low, float high) {
        return low + (high - low) * ThreadLocalRandom.current().nextFloat();
    }

    private void open(Running r) {
        Event e = r.def;
        r.age = 0.0f;
        r.over = e.skip > 0.0f && ThreadLocalRandom.current().nextFloat() < e.skip;
        r.wait = between(e.delayLow, e.delayHigh);
        r.length = between(e.timeLow, e.timeHigh);
        r.open = false;
        for (FxActor actor : r.actors) {
            actor.again();
        }
    }

    private void next(int event) {
        current = event;
        if (event < running.size()) {
            open(running.get(event));
        }
    }

    /** Whether an event without an end of its own runs for as long as its owner does. */
    private boolean endless(int event) {
        return loop >= 0 && event >= loop && event == running.size() - 1 && running.get(event).length <= 0.0f;
    }

    @Override
    public String toString() {
        StringBuilder out = new StringBuilder(def.name).append(worn ? " worn" : "").append(stopping ? " stopping" : "")
                .append(host.alive() ? "" : " orphan").append(" on ").append(host.getClass().getSimpleName());
        for (Running r : running) {
            out.append(" [").append(r.open ? r.over ? "over" : "open" : "wait").append(' ').append(r.age).append('/').append(r.length)
                    .append(' ').append(r.actors.size()).append(']');
        }
        return out.toString();
    }

    /** @return false once nothing of it is left */
    boolean step(float dt) {
        a = host.a();
        b = host.b();
        if (!stopping && !host.alive()) {
            stopping = true;
            if ((def.flags & Effect.DIES_WITH_OWNER) != 0) {
                return false;
            }
        }
        for (List<Spot> list : spots.values()) {
            for (Spot s : list) {
                s.update(dt, (def.flags & Effect.WORLD_TURN) != 0, host.swift());
            }
        }
        for (Spot s : beside) {
            s.update(dt, false, host.swift());
        }
        boolean parallel = (def.flags & Effect.PARALLEL) != 0;
        boolean alive = false;
        for (int i = 0; i < running.size(); i++) {
            Running r = running.get(i);
            boolean live = parallel || i == current;
            boolean runs = false;
            float rest = dt;
            instant = false;
            if (live && !r.over) {
                if (r.wait > 0.0f) {
                    r.wait -= dt;
                    rest = -r.wait;
                    alive = true;
                }
                if (r.wait <= 0.0f) {
                    boolean endless = endless(i);
                    if (!r.open) {
                        r.open = true;
                        start(r);
                    }
                    runs = true;
                    r.age += Math.max(rest, 0.0f);
                    instant = r.length <= 0.0f && !endless;
                    if (endless ? stopping : r.age >= r.length || stopping && worn) {
                        r.over = true;
                    } else {
                        alive = true;
                    }
                }
            }
            float share = r.length > 0.0f ? Math.clamp(r.age / r.length, 0.0f, 1.0f) : 0.0f;
            boolean lasting = worn && !stopping && r.open && r.length <= 0.0f;
            for (int k = r.actors.size() - 1; k >= 0; k--) {
                FxActor actor = r.actors.get(k);
                if (!actor.step(Math.max(0.0f, r.open ? dt : 0.0f), share, runs || lasting && actor.lasts())) {
                    r.actors.remove(k);
                }
            }
            alive |= !r.actors.isEmpty();
            if (live && r.over && !parallel) {
                if (i + 1 < running.size()) {
                    next(i + 1);
                    alive = true;
                } else if (loop >= 0 && !stopping && host.alive()) {
                    next(Math.min(loop, running.size() - 1));
                    alive = true;
                } else {
                    current = running.size();
                }
            } else if (live && r.over && parallel && loop >= 0 && !stopping) {
                boolean all = running.stream().allMatch(o -> o.over);
                if (all) {
                    running.forEach(this::open);
                    alive = true;
                }
            }
        }
        return alive;
    }

    void gather(FxFrame frame) {
        for (Running r : running) {
            for (FxActor actor : r.actors) {
                actor.gather(frame);
            }
        }
    }

    // ------------------------------------------------------------------ starting things

    /** The spots a numbered location stands for. */
    private List<Spot> spots(int location) {
        List<Spot> known = spots.get(location);
        if (known == null) {
            known = new ArrayList<>();
            List<FxPlace> places = new ArrayList<>();
            host.places(location >= 0 && location < def.places.length ? def.places[location] : "", places);
            for (FxPlace place : places) {
                Spot spot = new Spot(place);
                spot.update(0.0f, (def.flags & Effect.WORLD_TURN) != 0, false);
                if (spot.found) {
                    known.add(spot);
                }
            }
            spots.put(location, known);
        }
        return known;
    }

    private void start(Running r) {
        if (!r.actors.isEmpty()) {
            return;
        }
        for (FxTags.System system : r.def.systems) {
            if (host.unseen()) {
                break;
            }
            FxTags.Look look = FxLibrary.look(system.particle.path());
            if (look == null || system.view == 1 && !host.inHand() || system.view == 2 && host.inHand()) {
                continue;
            }
            for (Spot spot : spots(system.at)) {
                for (FxTags.Emitter emitter : system.emitters) {
                    r.actors.add(new FxParticles(this, spot, system, emitter, look));
                }
            }
        }
        for (Part part : r.def.parts) {
            if (part.view() == 1 && !host.inHand() || part.view() == 2 && host.inHand()
                    || host.unseen() && part.ref() != null && !part.ref().kind().startsWith("sound")) {
                continue;
            }
            for (Spot spot : spots(part.at())) {
                begin(r, part, spot);
            }
        }
    }

    private void begin(Running r, Part part, Spot spot) {
        FxTags.Ref ref = part.ref();
        if (ref == null) {
            return;
        }
        Spot own = part.off().lengthSquared() == 0.0f && part.faceYaw() == 0.0f && part.facePitch() == 0.0f ? spot
                : new Spot(new Beside(spot, part));
        if (own != spot) {
            own.update(0.0f, false, false);
            beside.add(own);
        }
        switch (ref.kind()) {
            case "effect" -> FxWorld.INSTANCE.play(ref, new FxFollow(this, own));
            case "contrail_system" -> {
                FxTags.Trail[] all = FxLibrary.trails(ref.path());
                for (int i = 0; all != null && i < all.length; i++) {
                    r.actors.add(new FxTrail(this, own, all[i]));
                }
            }
            case "light_volume_system" -> {
                FxTags.Glow[] all = FxLibrary.glows(ref.path());
                for (int i = 0; all != null && i < all.length; i++) {
                    r.actors.add(new FxGlow(this, own, all[i]));
                }
            }
            case "beam_system" -> {
                FxTags.Beam[] all = FxLibrary.beams(ref.path());
                List<Spot> ends = part.to() > 0 && part.to() < def.places.length ? spots(part.to()) : List.of();
                for (int i = 0; all != null && i < all.length; i++) {
                    r.actors.add(new FxBeam(this, own, ends.isEmpty() ? null : ends.getFirst(), all[i]));
                }
            }
            case "light" -> {
                FxTags.Lamp lamp = FxLibrary.lamp(ref.path());
                if (lamp != null) {
                    r.actors.add(new FxLamp(this, own, lamp));
                }
            }
            case "lens_flare" -> {
                FxTags.Flare flare = FxLibrary.flare(ref.path());
                if (flare != null) {
                    r.actors.add(new FxFlare(this, own, flare));
                }
            }
            case "area_screen_effect" -> {
                FxTags.Screen[] all = FxLibrary.screens(ref.path());
                for (int i = 0; all != null && i < all.length; i++) {
                    r.actors.add(new FxScreen(this, own, all[i]));
                }
            }
            case "decal_system" -> {
                FxTags.Marks marks = FxLibrary.marks(ref.path());
                if (marks != null) {
                    FxMarks.INSTANCE.put(marks, own.now, (part.flags() & Part.FACES_DOWN) != 0,
                            part.speedHigh() > 0.0f ? part.speedHigh() : 0.5f * FxTags.BLOCKS);
                }
            }
            case "sound" -> {
                if (!host.quiet()) {
                    HaloSound.play(ref.path(), own.place, a, host.inHand(), java.lang.System.identityHashCode(this));
                }
            }
            case "sound_looping" -> {
                if (!host.quiet()) {
                    r.actors.add(new FxVoice(this, own, ref.path()));
                }
            }
            case "damage_effect" -> Loose.INSTANCE.blast(ref.path(), new Vec3(own.now.x, own.now.y, own.now.z));
            case "bloc" -> scrap(part, own);
            default -> {
                // Rewards are not effects.
            }
        }
    }

    /** Throws out something solid. */
    private void scrap(Part part, Spot own) {
        FxSpot s = own.now;
        ThreadLocalRandom roll = ThreadLocalRandom.current();
        float lean = part.cone() * (float) Math.sqrt(roll.nextFloat());
        float around = roll.nextFloat() * (float) Math.PI * 2.0f;
        Vector3f way = new Vector3f((float) (Math.sin(lean) * Math.cos(around)), (float) (Math.sin(lean) * Math.sin(around)), -(float) Math.cos(lean));
        way.rotateX(part.pitch()).rotateY(part.yaw());
        s.turn.transform(way).mul(part.speedLow() + (part.speedHigh() - part.speedLow()) * roll.nextFloat());
        float turns = part.spinLow() + (part.spinHigh() - part.spinLow()) * roll.nextFloat();
        Vector3f spin = new Vector3f(roll.nextFloat() - 0.5f, roll.nextFloat() - 0.5f, roll.nextFloat() - 0.5f);
        spin = spin.lengthSquared() < 1.0e-4f ? new Vector3f(0.0f, turns, 0.0f) : spin.normalize(turns);
        Loose.INSTANCE.scrap(part.ref().path(), new Vec3(s.x, s.y, s.z), new Matrix3f(s.turn), way, spin, java.lang.System.identityHashCode(host));
    }

    /** A little off one of the effect's places, or turned away from it. */
    private record Beside(Spot from, Part part) implements FxPlace {
        @Override
        public boolean find(FxSpot out) {
            FxSpot s = from.now;
            out.set(s);
            Vector3f off = s.turn.transform(new Vector3f(part.off()));
            out.at(s.x + off.x, s.y + off.y, s.z + off.z);
            out.turn.rotateY(part.faceYaw()).rotateX(part.facePitch());
            return true;
        }
    }

    /** An effect started by another one stays where that one's place is. */
    private record FxFollow(FxPlaying from, Spot spot) implements FxHost {
        @Override
        public void places(String name, List<FxPlace> into) {
            into.add(out -> {
                out.set(spot.now);
                return true;
            });
        }

        @Override
        public boolean alive() {
            return !from.stopping && from.host.alive();
        }

        @Override
        public boolean inHand() {
            return from.host.inHand();
        }

        @Override
        public boolean quiet() {
            return from.host.quiet();
        }

        @Override
        public boolean unseen() {
            return from.host.unseen();
        }

        @Override
        public boolean swift() {
            return from.host.swift();
        }

        @Override
        public boolean lasts() {
            return from.worn || from.loop >= 0;
        }

        @Override
        public float a() {
            return from.a;
        }

        @Override
        public float b() {
            return from.b;
        }
    }
}
