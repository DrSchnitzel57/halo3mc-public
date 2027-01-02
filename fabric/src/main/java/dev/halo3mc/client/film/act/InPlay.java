package dev.halo3mc.client.film.act;

import dev.halo3mc.client.sound.Lips;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Those who stand about in the world, alive: they look at whoever speaks and at whoever comes by, they talk with their hands, and their mouths move. It is the
 * same that moves people in a cutscene, put on top of whatever they do in play. In a fight a body has other things to do, and only the mouth is left.
 */
public final class InPlay {
    /** Farther off than this nobody sees any of it, in blocks; and how near somebody has to come to be looked at, and to be spoken with. */
    private static final double SEEN = 26.0, NOTICED = 6.5, HEARD = 11.0, CHATS = 4.2;
    /** The world is large and these are small numbers: everything is counted from here, which moves along. */
    private static Vec3 origin = Vec3.ZERO;

    /** One of them. */
    private static final class Somebody {
        final int id;
        final Troupe.Part part;
        final String face;
        Vec3 feet = Vec3.ZERO;
        double seen = -99.0;
        /** What he says, or null, and until when; his mouth in it. */
        Lips mouth;
        double from = -99.0, to = -99.0;
        boolean loud;
        /** How much of all this there is, 0 in a fight. */
        float much;
        boolean calm = true, friend;
        /** When he last saw an enemy he had not seen before. */
        double startled = -99.0;
        int chat = -1;

        Somebody(int id, Troupe.Part part, String face) {
            this.id = id;
            this.part = part;
            this.face = face;
        }

        boolean speaks(double now) {
            return now >= from - 0.15 && now < to + 0.1;
        }
    }

    /** How somebody is just now. @param held the class of what he carries; @param facing in degrees as Minecraft has them; @param still whether he stands */
    public record State(int id, String who, String face, String held, boolean friend, boolean calm, boolean still, Vec3 feet, float scale, float raised, float facing) {
    }

    private static final Map<Integer, Somebody> ALL = new HashMap<>();
    private static final Troupe TROUPE = new Troupe(new ArrayList<>(), List.of());
    private static final float[] SHAPES = new float[Lips.SHAPES];

    private InPlay() {
    }

    public static void forget() {
        ALL.clear();
        TROUPE.parts.clear();
    }

    /**
     * Somebody says something.
     *
     * @param entity  who; @param mouth how his lips go, or null for any words; @param says what, as far as there are words for it
     */
    public static void says(int entity, Lips mouth, String says, double seconds, double now) {
        Somebody s = ALL.get(entity);
        if (s == null || s.part.flesh == null) {
            return;
        }
        s.mouth = mouth;
        s.from = now;
        s.to = now + seconds;
        s.loud = true;
        double[] beats = Screenplay.beats(mouth, now, seconds, entity);
        s.part.hears = new Troupe.Speech(now, s.to, s.part.number, -1, beats);
        if (s.calm) {
            s.part.acts.clear();
            s.part.acts.addAll(Screenplay.gestures(s.part, s.part.hears, says, entity * 31 + (int) (now * 3.0), a -> true));
        }
    }

    /** Moves his face, before his bones are where they belong. */
    public static void face(int id, HaloPose pose, double now) {
        Somebody s = ALL.get(id);
        if (s == null || s.face.isEmpty()) {
            return;
        }
        Lips.lids(pose, s.face, now, id);
        if (s.loud && s.speaks(now)) {
            if (s.mouth != null) {
                s.mouth.at(now - s.from, SHAPES);
            } else {
                mutters(now - s.from, s.to - s.from, id);
            }
            Lips.speaks(pose, s.face, SHAPES);
        }
        TROUPE.fingers(s.part, pose, now);
    }

    /** Some words or other. */
    private static void mutters(double t, double length, int id) {
        java.util.Arrays.fill(SHAPES, 0.0f);
        double beat = t * 5.2 + id * 0.7;
        int i = (int) beat;
        float open = (float) Math.pow(Math.sin((beat - i) * Math.PI), 1.3) * (float) Math.clamp(Math.min(t / 0.08, (length - t) / 0.15), 0.0, 1.0);
        SHAPES[1 + Math.floorMod(i * 7 + id, 6)] = open * (0.55f + 0.4f * Troupe.dice(i, id));
        SHAPES[7 + Math.floorMod(i * 5 + id, 8)] = (1.0f - open) * 0.35f;
    }

    /**
     * Puts it on top of how he stands.
     *
     * @param graph his motions, to know how he holds his head when he looks ahead; @param bones as he is now, from his feet, neither turned nor sized; changed here
     * @param me    the eyes of whoever plays
     * @return how much of his left hand it needs, 0 to 1
     */
    public static float acts(State now, HaloSkeleton skeleton, HaloMotions graph, Matrix4f[] bones, Vec3 me, double time) {
        if (me.distanceToSqr(now.feet()) > SEEN * SEEN) {
            return 0.0f;
        }
        if (origin.distanceToSqr(now.feet()) > 600.0 * 600.0) {
            origin = now.feet();
            forget();
        }
        Somebody s = ALL.get(now.id());
        if (s == null || !s.part.held.equals(now.held())) {
            s = meets(now, skeleton, graph, s);
        }
        Troupe.Part p = s.part;
        if (!p.flesh.whole()) {
            return 0.0f;
        }
        if (s.calm && !now.calm() && time - s.seen < 1.0) {
            s.startled = time;
            p.acts.clear();
            if (!now.friend() && !p.held.equals("unarmed") && Troupe.dice(now.id(), (int) time) < 0.35f && me.distanceTo(now.feet()) > 7.0) {
                p.acts.add(new Troupe.Act(time + 0.15, Gesture.named("point"), place(me), -1, 1.5f, 1.0f)); // there he is!
            }
        }
        s.feet = now.feet();
        s.calm = now.calm();
        s.friend = now.friend();
        boolean acts = now.calm() || time - s.startled < 1.7;
        float dt = (float) Math.clamp(time - s.seen, 0.0, 0.5);
        s.much = time - s.seen > 1.0 ? acts ? 1.0f : 0.0f : Math.clamp(s.much + (acts ? dt : -dt) * 3.0f, 0.0f, 1.0f);
        if (s.seen == time || s.much <= 0.0f && !s.speaks(time)) {
            s.seen = time;
            return s.much > 0.0f ? TROUPE.left(p, time) * s.much : 0.0f;
        }
        s.seen = time;
        minds(s, me, time);
        Matrix4f root = new Matrix4f().translation((float) (now.feet().x - origin.x), (float) (now.feet().y - origin.y), (float) (now.feet().z - origin.z)).scale(now.scale())
                .translate(0.0f, now.raised(), 0.0f), back = root.invertAffine(new Matrix4f());
        Matrix4f[] was = s.much < 0.999f ? HaloPose.matrices(bones.length) : null;
        for (int i = 0; i < bones.length; i++) {
            if (was != null) {
                was[i].set(bones[i]);
            }
            root.mulAffine(bones[i], bones[i]);
        }
        TROUPE.acts(p, bones, root.getTranslation(new Vector3f()), 180.0f - now.facing(), now.scale(), now.still(), time, dt);
        for (int i = 0; i < bones.length; i++) {
            back.mulAffine(bones[i], bones[i]);
            if (was != null) {
                was[i].lerp(bones[i], s.much, bones[i]);
            }
        }
        return TROUPE.left(p, time) * s.much;
    }

    private static Somebody meets(State now, HaloSkeleton skeleton, HaloMotions graph, Somebody before) {
        if (ALL.size() > 90) {
            ALL.values().stream().sorted(Comparator.comparingDouble(o -> o.seen)).limit(45).map(o -> o.id).toList().forEach(ALL::remove);
            List<Somebody> left = List.copyOf(ALL.values());
            forget(); // the numbers of all of them change
            left.forEach(o -> ALL.remove(o.id));
        }
        Troupe.Part p = new Troupe.Part(before == null ? TROUPE.parts.size() : before.part.number, now.who(), "", now.held(), false, Troupe.Temper.of(now.who()));
        if (before == null) {
            TROUPE.parts.add(p);
        } else {
            TROUPE.parts.set(p.number, p);
        }
        TROUPE.joins(p, skeleton, graph);
        Somebody s = new Somebody(now.id(), p, now.face());
        s.calm = now.calm();
        ALL.put(now.id(), s);
        return s;
    }

    private static Troupe.Target place(Vec3 at) {
        return Troupe.Target.place((float) (at.x - origin.x), (float) (at.y - origin.y), (float) (at.z - origin.z));
    }

    /** Whom he looks at: whoever speaks, whom he speaks with, whoever comes by, and now and then nobody. */
    private static void minds(Somebody s, Vec3 me, double now) {
        Troupe.Part p = s.part;
        p.looks.clear();
        double near = me.distanceTo(s.feet.add(0.0, 1.5, 0.0));
        Somebody speaks = null;
        for (Somebody o : ALL.values()) {
            if (o != s && o.speaks(now) && o.friend == s.friend && o.feet.distanceToSqr(s.feet) < HEARD * HEARD && now - o.from > 0.2 + 0.3 * Troupe.dice(s.id, 5)) {
                speaks = speaks == null || o.from > speaks.from ? o : speaks;
            }
        }
        Troupe.Target to = null;
        int slot = (int) Math.floor((now + s.id * 1.73) / 3.4);
        if (now - s.startled < 1.7) {
            to = place(me);
        } else if (s.speaks(now)) {
            to = s.chat >= 0 && ALL.get(s.chat) != null ? Troupe.Target.who(ALL.get(s.chat).part.number) : s.friend && near < 14.0 ? place(me) : null;
        } else if (speaks != null) {
            to = Troupe.Target.who(speaks.part.number);
        } else if (s.friend && near < NOTICED && ahead(s, me) && Troupe.dice(slot, s.id) < 0.62f) {
            to = place(me);
        } else {
            Somebody mate = mate(s, now);
            float what = Troupe.dice(slot, s.id + 9);
            if (mate != null && what < 0.45f) {
                to = Troupe.Target.who(mate.part.number);
            } else if (what < 0.85f) {
                // At nothing in particular, out there.
                to = new Troupe.Target(-1, null, new Vector3f((Troupe.dice(slot, s.id + 3) * 2.0f - 1.0f) * 0.9f, (Troupe.dice(slot, s.id + 4) - 0.55f) * 0.22f, 1.0f).normalize());
            }
            chats(s, mate, now);
        }
        if (to != null) {
            p.looks.add(new Troupe.Look(0.0, to));
        }
    }

    private static boolean ahead(Somebody s, Vec3 at) {
        Vector3f front = s.part.front();
        return (at.x - s.feet.x) * front.x + (at.z - s.feet.z) * front.z > -0.2;
    }

    /** Whoever stands near enough to talk to. */
    private static Somebody mate(Somebody s, double now) {
        Somebody best = null;
        for (Somebody o : ALL.values()) {
            if (o != s && o.friend == s.friend && o.calm && now - o.seen < 0.5 && o.feet.distanceToSqr(s.feet) < CHATS * CHATS && ahead(s, o.feet)
                    && (best == null || o.feet.distanceToSqr(s.feet) < best.feet.distanceToSqr(s.feet))) {
                best = o;
            }
        }
        return best;
    }

    /** Two who stand together have something to say to each other, which nobody else hears. */
    private static void chats(Somebody s, Somebody with, double now) {
        if (with == null || with.speaks(now) || now < s.to + 1.0 || now < with.to + 0.5 || !ahead(with, s.feet)) {
            return;
        }
        int slot = (int) Math.floor(now / 5.5);
        boolean turn = (Math.min(s.id, with.id) == s.id) == (slot % 2 == 0);
        if (!turn || Troupe.dice(slot, Math.min(s.id, with.id) + 17) > 0.5f) {
            return;
        }
        double seconds = 1.6 + 2.4 * Troupe.dice(slot, s.id + 23);
        s.mouth = null;
        s.from = now;
        s.to = now + seconds;
        s.loud = true;
        s.chat = with.id;
        s.part.hears = new Troupe.Speech(now, s.to, s.part.number, with.part.number, Screenplay.beats(null, now, seconds, s.id + slot));
        s.part.acts.clear();
        s.part.acts.addAll(Screenplay.gestures(s.part, s.part.hears, "", s.id * 31 + slot, a -> true));
    }
}
