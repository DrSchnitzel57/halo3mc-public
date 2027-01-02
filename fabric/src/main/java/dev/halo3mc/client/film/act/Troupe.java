package dev.halo3mc.client.film.act;

import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloMotions.Motion;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Everybody on a stage, from the first moment of a scene to its last. Nobody plays a recording: there is a place to stand on, something to look at, and somebody
 * who talks, and from those each of them stands, shifts his weight, breathes, walks, turns his head when he is spoken to and uses his hands when he speaks. It
 * goes by the time of the whole scene and not by that of a shot, so no cut can ever change what somebody was just doing.
 */
public final class Troupe {
    /** How high the ground is over the stage's own height; not a number where there is none. */
    @FunctionalInterface
    public interface Ground {
        float at(float x, float z);
    }

    /** What somebody looks at or points to. */
    public record Target(int who, Vector3f place, Vector3f way) {
        public static Target who(int who) {
            return new Target(who, null, null);
        }

        public static Target place(float x, float y, float z) {
            return new Target(-1, new Vector3f(x, y, z), null);
        }

        /** A way from his own eyes: to his right, up and ahead. */
        public static Target way(float x, float y, float z) {
            return new Target(-1, null, new Vector3f(x, y, z));
        }
    }

    /** From one place to another, or only from one way to face to another. Turns in degrees, as the stage has them: 0 ahead, 90 to the left. */
    public record Leg(double from, double to, Vector3f a, Vector3f b, float yawA, float yawB, boolean walks, boolean runs) {
    }

    public record Look(double at, Target to) {
    }

    /** @param hand -1 for whichever is free */
    public record Act(double at, Gesture what, Target to, int hand, float seconds, float much) {
    }

    public enum Stance { READY, EASE, AIM }

    public record Hold(double at, Stance how, Target to) {
    }

    /** A motion of ordinary play, such as sitting in a machine. @param motion null for none any more; @param once whether it stays at its end */
    public record Plays(double at, String motion, float rate, float from, boolean once) {
    }

    /** @param over how long it takes to get there */
    public record Value(double at, String name, float to, float over) {
    }

    /** Somebody says something. @param beats when in the scene he stresses a word */
    public record Speech(double from, double to, int who, int toWhom, double[] beats) {
    }

    /** What kind of a talker somebody is: how much he moves his hands, how large, how much his head, and how lively he stands. */
    public record Temper(float hands, float large, float nods, float life) {
        public static Temper of(String who) {
            return switch (who) {
                case "chief" -> new Temper(0.10f, 0.8f, 0.6f, 0.55f);
                case "arbiter", "orna" -> new Temper(0.25f, 0.9f, 0.7f, 0.65f);
                case "cortana" -> new Temper(0.85f, 1.0f, 1.0f, 1.0f);
                case "gorvane", "captain", "brute" -> new Temper(0.75f, 1.15f, 1.2f, 1.1f);
                case "yaptik", "flup", "grunt" -> new Temper(0.95f, 1.1f, 1.4f, 1.5f);
                default -> new Temper(0.65f, 1.0f, 1.0f, 1.0f);
            };
        }
    }

    /** One of them. */
    public static final class Part {
        public final int number;
        public final String name;
        final String graph;
        /** The class of what he carries, and what he has in his hands just now: that, or nothing. */
        final String held;
        private String now;
        /** When he takes it up (1) and puts it away (0); always his when there is nothing in it. */
        final List<double[]> arms = new ArrayList<>();
        final boolean hovers;
        final Temper temper;
        public final List<Leg> legs = new ArrayList<>();
        final List<Look> looks = new ArrayList<>();
        final List<Act> acts = new ArrayList<>();
        private final java.util.Map<Act, Integer> hands = new java.util.IdentityHashMap<>();
        final List<Hold> holds = new ArrayList<>();
        final List<Plays> plays = new ArrayList<>();
        /** From when to when he is there; always when there is nothing in it. */
        final List<double[]> there = new ArrayList<>();
        /** What a thing does that nobody steers: how it lies (up and over, degrees), how it goes on turning (round, up and over, each second) and drifting. */
        final Vector3f tilt = new Vector3f(), spin = new Vector3f(), drift = new Vector3f();
        /** How large he is against what he is otherwise: a hologram on its stand is a third. */
        float scale = 1.0f;
        /** How much more room his head needs in a picture than a bare one. */
        float crest = 1.0f;
        /** Whether the ground does not lift him, such as somebody who hangs over an edge. */
        boolean floats;
        /** Values of his own, such as how bright his lamps are. */
        public final List<Value> values = new ArrayList<>();

        /** Everything from here on is how he stands just now. */
        private HaloMotions motions;
        private HaloPose pose, other;
        /** How he stands at his ease; null for whoever cannot. */
        private HaloPose stance, bare;
        /** What he does with himself when he only stands, out of ordinary play; null for whoever has nothing of the kind. */
        private Ways ways;
        /** Which foot has just come down, 1 for the left, 2 for the right, 0 for none; and how far his stride was. */
        public int falls;
        private float strode;
        private boolean left;
        private double turnedAt;
        private HaloPose own, spare;
        /** How he held himself just before he was told to do something else, and since when he does that. */
        private HaloPose frozen, based;
        private Plays playing;
        private float acted;
        private double since = -9.0;
        public Matrix4f[] bones;
        public Flesh flesh;
        private final Vector3f at = new Vector3f();
        private float yaw, speed, gone, walking, turning;
        private float headYaw, headPitch, headYawBy, headPitchBy, chestYaw, chestYawBy, heads = 8.0f, follows = 0.25f, goal, up = Float.NaN, ease = Float.NaN;
        private final Vector3f eyes = new Vector3f();
        private boolean fresh = true;
        /** Whether he stands in the world by himself and only what is his own is added; and what he says there. */
        private boolean world;
        Speech hears;

        /** @param held the class of what he carries, or "unarmed"; @param hovers whether he has neither legs nor arms and hangs in the air */
        public Part(int number, String name, String graph, String held, boolean hovers, Temper temper) {
            this.number = number;
            this.name = name;
            this.graph = graph;
            this.held = now = held;
            this.hovers = hovers;
            this.temper = temper;
        }

        public boolean here(double t) {
            return there.isEmpty() || there.stream().anyMatch(s -> t >= s[0] && t < s[1]);
        }

        /** Whether he has in his hands what he carries. */
        public boolean armed(double t) {
            boolean has = true;
            for (double[] a : arms) {
                has = a[0] <= t ? a[1] > 0.5 : has;
            }
            return has && !held.equals("unarmed");
        }

        public Vector3f eyes() {
            return eyes;
        }

        /** Whether he stands the way somebody really stood once, and needs no life made up for him. */
        private boolean natural() {
            return ways != null && ways.stands(now);
        }

        /** His size against a grown man's. */
        public float size() {
            return flesh == null || !flesh.whole() ? scale : flesh.tall / 1.72f * scale;
        }

        public Vector3f stands() {
            return at;
        }

        public boolean walking() {
            return walking > 0.3f;
        }

        /** Blocks a second. */
        public float speed() {
            return speed;
        }

        /** Which way one sees his face: whoever has no neck turns all of himself. */
        Vector3f shows() {
            return hovers ? new Quaternionf().rotateY(Float.isNaN(headYaw) ? 0.0f : headYaw).transform(front()) : front();
        }

        /** Which way he faces, along the ground. */
        public Vector3f front() {
            float y = (float) Math.toRadians(yaw);
            return new Vector3f((float) -Math.sin(y), 0.0f, (float) -Math.cos(y));
        }
    }

    public final List<Part> parts;
    private final List<Speech> speeches;
    /** When everything begins to shake, how hard, and over how long that comes. */
    final List<double[]> shakes = new ArrayList<>();
    /** What somebody's face does, by his number; it is his before he stands anywhere. */
    private java.util.function.BiConsumer<Integer, HaloPose> face = (i, p) -> {
    };
    private double last = Double.NaN;
    /** How many have got their bodies. */
    private int bodies;

    int bodies() {
        return bodies;
    }

    public Troupe(List<Part> parts, List<Speech> speeches) {
        this.parts = parts;
        this.speeches = speeches;
    }

    public void faces(java.util.function.BiConsumer<Integer, HaloPose> how) {
        face = how;
    }

    /** How hard everything shakes at a moment; 1 is a blow that nobody stays on his feet in. */
    public float shaken(double t) {
        return Screenplay.shaken(shakes, t);
    }

    public boolean ready(int number) {
        return parts.get(number).bones != null;
    }

    public String graph(int number) {
        return parts.get(number).graph;
    }

    /** Gives one his body. */
    public void body(int number, HaloSkeleton skeleton, java.util.function.Function<String, HaloMotions> graphs) {
        Part p = parts.get(number);
        bodies++;
        last = Double.NaN;
        p.motions = p.graph.isEmpty() ? null : graphs.apply(p.graph);
        p.pose = new HaloPose(skeleton);
        p.other = new HaloPose(skeleton);
        p.bones = HaloPose.matrices(skeleton.size());
        p.frozen = new HaloPose(skeleton);
        p.based = new HaloPose(skeleton);
        p.flesh = new Flesh(skeleton);
        if (p.flesh.whole() && p.flesh.stands() && !p.hovers) {
            HaloPose gun = null;
            Motion idle = motion(p, "idle");
            if (idle != null) {
                gun = new HaloPose(skeleton).rest().play(idle, 0.0f);
                p.flesh.looksAhead(gun);
                gun = p.held.equals("unarmed") ? null : gun;
            }
            p.stance = p.flesh.stance(gun, dice(number, 77) < 0.5f, p.held.equals("hammer"));
            p.bare = gun == null ? p.stance : p.flesh.stance(null, dice(number, 77) < 0.5f, false);
            String own = p.motions == null ? "" : p.motions.path, source = Ways.source(own);
            HaloMotions moves = source.isEmpty() ? null : source.equals(own) ? p.motions : graphs.apply(source);
            p.ways = moves == null ? null : new Ways(own, moves, number * 17);
            p.own = new HaloPose(skeleton);
            p.spare = new HaloPose(skeleton);
        }
    }

    // ------------------------------------------------------------------ those who stand in the world by themselves, see InPlay

    /** Gives one of them his body. */
    void joins(Part p, HaloSkeleton skeleton, HaloMotions graph) {
        p.world = true;
        p.motions = graph;
        p.flesh = new Flesh(skeleton);
        Motion idle = p.flesh.whole() ? motion(p, "idle") : null;
        if (idle != null) {
            p.flesh.looksAhead(new HaloPose(skeleton).rest().play(idle, 0.0f));
        }
    }

    /** Adds to how he stands what he does by himself. @param bones where they are on the stage, and changed there; @param still whether he stands */
    void acts(Part p, Matrix4f[] bones, Vector3f at, float yaw, float scale, boolean still, double t, float dt) {
        p.bones = bones;
        p.at.set(at);
        p.yaw = yaw;
        p.scale = scale;
        p.walking = still ? 0.0f : 1.0f;
        p.eyes.set(p.flesh.eyes(bones));
        live(p, t, dt);
        p.fresh = false;
    }

    /** His fingers, where he does something with a hand. */
    void fingers(Part p, HaloPose pose, double t) {
        if (!p.acts.isEmpty()) {
            p.pose = pose;
            hands(p, t);
        }
    }

    /** How much his left hand is busy with it. */
    float left(Part p, double t) {
        float most = 0.0f;
        for (Act a : p.acts) {
            float w = share(a, t);
            most = w > most && (side(p, a) == Flesh.LEFT || a.what().both() && p.now.equals("unarmed")) ? w : most;
        }
        return most;
    }

    /** What a value of his is at a moment; not a number while nobody has said anything about it. */
    public static float value(Part p, String name, double t) {
        float now = Float.NaN;
        for (Value v : p.values) {
            if (v.name().equals(name) && v.at() <= t) {
                // Whoever has not leaned yet stands upright.
                now = Float.isNaN(now) && (name.equals("leans") || name.equals("tips")) ? 0.0f : now;
                now = Float.isNaN(now) || v.over() <= 0.0f ? v.to() : now + (v.to() - now) * smooth((t - v.at()) / v.over());
            }
        }
        return now;
    }

    // ------------------------------------------------------------------ chance that is the same every time

    static float dice(int a, int b) {
        int h = a * 0x9E3779B1 ^ b * 0x85EBCA77;
        h = (h ^ h >>> 15) * 0x2C1B3C6D;
        h = (h ^ h >>> 12) * 0x297A2D39;
        return ((h ^ h >>> 15) & 0xFFFFFF) / (float) 0x1000000;
    }

    /** Something that wanders between -1 and 1. */
    private static float drift(double t, int seed) {
        int i = (int) Math.floor(t);
        float u = (float) (t - i);
        u = u * u * (3.0f - 2.0f * u);
        return (dice(i, seed) * (1.0f - u) + dice(i + 1, seed) * u) * 2.0f - 1.0f;
    }

    private static float smooth(double u) {
        float x = (float) Math.clamp(u, 0.0, 1.0);
        return x * x * (3.0f - 2.0f * x);
    }

    // ------------------------------------------------------------------ the moment

    /** Has everybody as he is at a moment. @param t seconds into the scene; @param ground null where the stage is flat */
    public void at(double t, Ground ground) {
        float dt = (float) (t - last);
        boolean jump = !(dt >= 0.0f && dt < 0.5f);
        last = t;
        for (Part p : parts) {
            if (p.bones != null) {
                p.fresh |= jump;
                stand(p, t, jump ? 0.0f : dt, ground);
            }
        }
        for (Part p : parts) {
            if (p.bones != null) {
                live(p, t, jump ? 0.0f : dt);
                p.fresh = false;
            }
        }
    }

    /** Where he is, and on what legs. */
    private void stand(Part p, double t, float dt, Ground ground) {
        Leg leg = null;
        p.falls = 0;
        p.gone = 0.0f;
        for (Leg l : p.legs) {
            if (l.from() > t && leg != null) {
                break;
            }
            if (leg != null && leg.walks()) {
                p.gone += leg.a().distance(leg.b());
            }
            leg = l;
        }
        float walked = p.walking, round = p.turning, fast = p.speed;
        p.walking = p.turning = p.speed = 0.0f;
        if (leg != null) {
            double length = Math.max(leg.to() - leg.from(), 1.0e-3), since = t - leg.from();
            if (leg.walks()) {
                // He gets going, goes, and comes to rest.
                double soft = Math.min(0.45, length / 2.0), s = Math.clamp(since, 0.0, length);
                double way = s < soft ? s * s / (2.0 * soft) : s > length - soft ? length - soft - (length - s) * (length - s) / (2.0 * soft) : s - soft / 2.0;
                float u = (float) (way / (length - soft));
                p.at.set(leg.a()).lerp(leg.b(), u);
                float dist = leg.a().distance(leg.b());
                p.gone += dist * u;
                p.speed = dist / (float) (length - soft);
                float toward = way(leg.a(), leg.b());
                p.yaw = turned(turned(leg.yawA(), toward, smooth(since / 0.45)), leg.yawB(), smooth((since - length + 0.55) / 0.6));
                p.walking = smooth(since / 0.3) * smooth((length - since + 0.12) / 0.34);
            } else {
                p.at.set(leg.a()).lerp(leg.b(), smooth(since / length));
                p.yaw = turned(leg.yawA(), leg.yawB(), smooth(since / length));
                float much = Math.abs(wrap(leg.yawB() - leg.yawA()));
                p.turning = much < 4.0f ? 0.0f : smooth(since / 0.15) * smooth((length - since) / 0.2) * Math.min(1.0f, much / 30.0f);
            }
        }
        // Nobody stops between two pictures, whatever the script has him do next: he comes out of his last step.
        if (!p.fresh && !p.world) {
            p.walking = Math.clamp(p.walking, walked - dt * 4.2f, walked + dt * 5.5f);
            p.turning = Math.clamp(p.turning, round - dt * 5.0f, round + dt * 7.0f);
            p.speed = p.speed == 0.0f && p.walking > 0.0f ? fast : p.speed;
        }
        float floor = ground == null || p.hovers || p.floats || p.graph.isEmpty() ? 0.0f : ground.at(p.at.x, p.at.z);
        floor = Float.isNaN(floor) ? 0.0f : floor;
        p.up = p.fresh || Float.isNaN(p.up) || Math.abs(floor - p.up) > 2.0f ? floor : p.up + (floor - p.up) * Math.min(1.0f, dt * 7.0f);
        HaloPose pose = p.pose;
        p.now = p.armed(t) ? p.held : "unarmed";
        Plays own = null;
        for (Plays x : p.plays) {
            if (x.at() <= t) {
                own = x;
            }
        }
        boolean acts = own != null && own.motion() != null && p.motions != null && p.motions.named(own.motion()) != null;
        // A gun that nobody needs just now hangs before him.
        Hold hold = null;
        for (Hold h : p.holds) {
            hold = h.at() <= t ? h : hold;
        }
        boolean atEase = p.stance != null && (hold == null || hold.how() == Stance.EASE);
        float want = atEase ? 1.0f : 0.0f;
        p.ease = p.fresh || Float.isNaN(p.ease) ? want : p.ease + (want - p.ease) * Math.min(1.0f, dt * 5.0f);
        base(p, pose, own, t);
        if (own != p.playing) {
            // From whatever he was in the middle of into what he does now, and not from one picture to the next.
            p.since = p.fresh ? -9.0 : t;
            p.frozen.set(p.based);
            p.playing = own;
        }
        if (t >= p.since && t - p.since < 0.5) {
            pose.toward(p.frozen, 1.0f - smooth((t - p.since) / 0.5));
        }
        for (double[] a : p.arms) {
            double ago = t - a[0];
            if (ago >= 0.0 && ago < 0.6 && a[0] > 0.05) {
                // Out of an empty hand into one that holds a gun, or back.
                String has = p.now;
                p.now = has.equals("unarmed") ? p.held : "unarmed";
                base(p, p.other, own, t);
                p.now = has;
                pose.toward(p.other, 1.0f - smooth(ago / 0.6));
            }
        }
        p.based.set(pose);
        // Somebody told to kneel in the middle of a step finishes it.
        p.acted = p.fresh ? acts ? 1.0f : 0.0f : Math.clamp(p.acted + (acts ? dt : -dt) * 3.3f, 0.0f, 1.0f);
        float legs = 1.0f - smooth(p.acted);
        if (p.walking * legs > 0.0f) {
            Motion walk = motion(p, p.speed > 3.2f ? "move_front" : "walk_front");
            walk = walk == null ? motion(p, "move_front") : walk;
            if (walk != null) {
                float pace = walk.speed() > 0.3f ? walk.speed() : 1.7f;
                float foot = HaloPose.loop(walk, p.gone / pace);
                if (p.walking > 0.45f && !p.fresh) {
                    for (HaloMotions.Event e : walk.events) {
                        boolean left = e.mark() == HaloMotions.Mark.LEFT_FOOT;
                        if ((left || e.mark() == HaloMotions.Mark.RIGHT_FOOT) && (foot >= p.strode ? e.frame() > p.strode && e.frame() <= foot : e.frame() > p.strode || e.frame() <= foot)) {
                            p.falls = left ? 1 : 2;
                        }
                    }
                }
                p.strode = foot;
                p.other.rest().play(walk, foot);
                // He goes as everybody goes, but he carries himself as he does otherwise.
                float own_ = p.ease * (p.speed > 3.2f ? 0.3f : 1.0f), armed = p.now.equals("unarmed") ? 0.0f : 1.0f;
                p.flesh.mix(pose, p.other, p.walking * legs, p.walking * legs * (1.0f - 0.72f * own_), p.walking * legs * (1.0f - (0.35f + 0.60f * armed) * own_));
            }
        } else if (p.turning * legs > 0.0f && leg != null) {
            if (Math.abs(wrap(leg.yawB() - leg.yawA())) > 4.0f) {
                p.left = wrap(leg.yawB() - leg.yawA()) > 0.0f;
                p.turnedAt = leg.from();
            }
            Motion step = motion(p, p.left ? "turn_left" : "turn_right");
            if (step != null) {
                p.other.rest().play(step, HaloPose.loop(step, Math.max(0.0, t - p.turnedAt)));
                p.flesh.mix(pose, p.other, p.turning * legs * 0.8f, p.turning * legs * 0.15f, 0.0f);
            }
        }
        for (Act a : p.acts) {
            Motion m = made(p, a);
            float w = m == null ? 0.0f : share(a, t);
            if (w > 0.0f) {
                p.other.rest().play(m, along(a, m, t));
                p.flesh.mix(pose, p.other, 0.0f, 0.75f * w, w);
            }
        }
        hands(p, t);
        face.accept(p.number, pose);
        Matrix4f root = new Matrix4f().translation(p.at.x, p.at.y + p.up, p.at.z).rotateY((float) Math.toRadians(p.yaw));
        float leans = value(p, "leans", t), tips = value(p, "tips", t);
        root.rotateX(Float.isNaN(leans) ? 0.0f : (float) -Math.toRadians(leans)).rotateZ(Float.isNaN(tips) ? 0.0f : (float) Math.toRadians(tips));
        if (p.tilt.lengthSquared() + p.spin.lengthSquared() + p.drift.lengthSquared() > 0.0f) {
            root.translation(p.at.x + p.drift.x * (float) t, p.at.y + p.up + p.drift.y * (float) t, p.at.z + p.drift.z * (float) t)
                    .rotateYXZ((float) Math.toRadians(p.yaw + p.spin.x * t), (float) Math.toRadians(p.tilt.x + p.spin.y * t), (float) Math.toRadians(p.tilt.y + p.spin.z * t));
        }
        if (p.hovers) {
            root.translate(0.05f * drift(t * 0.5, p.number * 7 + 1), 0.06f * (float) Math.sin(t * 1.7 + p.number) + 0.03f * drift(t * 0.7, p.number * 7 + 2), 0.05f * drift(t * 0.45, p.number * 7 + 3));
        }
        if (p.scale != 1.0f) {
            root.scale(p.scale);
        }
        pose.place(root, p.bones);
        p.eyes.set(p.flesh.head >= 0 ? p.flesh.eyes(p.bones) : p.bones[0].getTranslation(new Vector3f()));
    }

    /** How he holds himself before he walks or does anything: some motion of ordinary play that he was told, or what he does when he only stands. */
    private static void base(Part p, HaloPose pose, Plays own, double t) {
        pose.rest();
        Motion m = own == null || own.motion() == null || p.motions == null ? null : p.motions.named(own.motion());
        if (m != null) {
            double frame = own.from() + (t - own.at()) * 30.0 * own.rate();
            pose.play(m, own.rate() == 0.0f ? own.from() : own.once() ? (float) Math.clamp(frame, 0.0, m.frames - 1.0) : HaloPose.loop(m, Math.max(0.0, frame / 30.0)));
            return;
        }
        Motion idle = motion(p, "idle");
        if (idle != null && p.ease < 0.999f) {
            pose.play(idle, HaloPose.loop(idle, t * (0.86 + 0.2 * dice(p.number, 3)) + 7.0 * dice(p.number, 1)));
        }
        HaloPose stance = p.now.equals("unarmed") ? p.bare : p.stance;
        if (p.natural()) {
            p.ways.at(p.own, p.spare, p.now, t);
            stance = p.own;
        }
        if (stance != null && p.ease >= 0.999f) {
            pose.set(stance);
        } else if (stance != null && p.ease > 0.001f) {
            pose.toward(stance, smooth(p.ease));
        }
    }

    private static Motion motion(Part p, String label) {
        if (p.motions == null) {
            return null;
        }
        Motion m = p.motions.find("combat", p.motions.nearest(p.now), "any", label);
        m = m == null ? p.motions.find("combat", "any", "any", label) : m;
        return m == null ? p.motions.find("any", "any", "any", label) : m;
    }

    /** Degrees from one way to another by the shorter way. */
    static float turned(float a, float b, float u) {
        return a + wrap(b - a) * u;
    }

    static float wrap(float d) {
        d %= 360.0f;
        return d > 180.0f ? d - 360.0f : d < -180.0f ? d + 360.0f : d;
    }

    /** The turn of somebody who goes from one place to another. */
    static float way(Vector3f a, Vector3f b) {
        return (float) Math.toDegrees(Math.atan2(a.x - b.x, a.z - b.z));
    }

    // ------------------------------------------------------------------ what he does there

    private float share(Act a, double t) {
        float whole = Math.min(1.0f, a.seconds() / 1.5f);
        return smooth((t - a.at()) / (0.58 * whole)) * smooth((a.at() + a.seconds() - t) / (0.80 * whole));
    }

    /** Which hand does it: the one that holds no gun, or the one on the side of what it is about. */
    private int side(Part p, Act a) {
        if (!p.now.equals("unarmed")) {
            return Flesh.LEFT;
        }
        if (a.hand() >= 0) {
            return a.hand();
        }
        if (a.to() != null) {
            // Nobody changes hands in the middle of it because the other one has moved.
            Integer known = p.hands.get(a);
            if (known != null) {
                return known;
            }
            Vector3f to = place(p, a.to()).sub(p.at), right = new Vector3f(p.front()).cross(0.0f, 1.0f, 0.0f);
            int hand = to.dot(right) > 0.0f ? Flesh.RIGHT : Flesh.LEFT;
            if (p.hands.size() > 64) {
                p.hands.clear(); // somebody who stands about in the world for hours
            }
            p.hands.put(a, hand);
            return hand;
        }
        return dice((int) (a.at() * 3.0), p.number) < 0.62f ? Flesh.RIGHT : Flesh.LEFT;
    }

    /** The move of ordinary play that a gesture is, or null. */
    private static Motion made(Part p, Act a) {
        return p.ways == null || p.world || a.hand() >= 0 ? null : p.ways.does(a.what().name(), p.now);
    }

    /** How far that has got: in its own time, and in its middle for as long as the script wants it longer. */
    private static float along(Act a, Motion m, double t) {
        double since = t - a.at(), half = m.frames / 60.0, left = a.seconds() - since;
        return (float) Math.clamp(a.seconds() <= half * 2.0 || since < half ? since * 30.0 : left < half ? m.frames - 1.0 - left * 30.0 : half * 30.0, 0.0, m.frames - 1.0);
    }

    private void hands(Part p, double t) {
        if (!p.flesh.whole()) {
            return;
        }
        for (Act a : p.acts) {
            float w = share(a, t);
            if (w > 0.0f && a.what().open() > 0.0f && made(p, a) == null) {
                int side = side(p, a);
                p.flesh.fingers(p.pose, side, w * Math.min(1.0f, a.what().open()), a.what().open() > 1.5f);
                if (a.what().both() && p.now.equals("unarmed")) {
                    p.flesh.fingers(p.pose, 1 - side, w * a.what().open(), false);
                }
            }
        }
    }

    private Vector3f place(Part p, Target to) {
        if (to.who() >= 0) {
            Part who = parts.get(to.who());
            return who.bones == null ? new Vector3f(who.at).add(0.0f, 1.7f, 0.0f) : new Vector3f(who.eyes);
        }
        if (to.place() != null) {
            return new Vector3f(to.place());
        }
        Vector3f front = p.front(), right = new Vector3f(front).cross(0.0f, 1.0f, 0.0f);
        return new Vector3f(p.eyes).add(right.mul(to.way().x * 8.0f)).add(0.0f, to.way().y * 8.0f, 0.0f).add(front.mul(to.way().z * 8.0f));
    }

    private Speech said(Part p, double t) {
        if (p.world) {
            return p.hears != null && p.hears.from() <= t ? p.hears : null;
        }
        Speech now = null;
        for (Speech s : speeches) {
            now = s.from() <= t ? s : now;
        }
        return now;
    }

    /** What he looks at of his own accord: whoever speaks, and whoever speaks at whoever listens, though not all the time. */
    private Target minds(Part p, double t) {
        // Nobody knows who will speak until he does.
        Speech s = said(p, t - 0.18 - 0.34 * dice(p.number, 11));
        if (s != null && s.who() < 0) {
            return null; // a voice from nowhere
        }
        if (s == null) {
            return speeches.isEmpty() || speeches.getFirst().who() < 0 || speeches.getFirst().who() == p.number ? null : Target.who(speeches.getFirst().who());
        }
        int who = s.who() == p.number ? s.toWhom() : s.who();
        return who < 0 || who == p.number ? null : Target.who(who);
    }

    private void live(Part p, double t, float dt) {
        Target to = null;
        boolean told = false;
        for (Look l : p.looks) {
            if (l.at() <= t) {
                to = l.to();
                told = to != null && !p.world;
            }
        }
        to = told || p.world ? to : minds(p, t);
        if (p.hovers || !p.flesh.whole()) {
            hover(p, t, dt, to);
            return;
        }
        Flesh f = p.flesh;
        Matrix4f[] at = p.bones;
        boolean plays = p.world || p.plays.stream().anyMatch(x -> x.at() <= t) && p.plays.stream().filter(x -> x.at() <= t).reduce((a, b) -> b).get().motion() != null;
        Vector3f front = p.front(), right = new Vector3f(front).cross(0.0f, 1.0f, 0.0f);
        float life = p.temper.life() * (p.natural() && !p.world ? 0.15f : 1.0f), size = p.size();
        Speech now = said(p, t);
        boolean speaks = now != null && now.who() == p.number && t < now.to();
        // He shifts his weight, and his feet stay where they are.
        if (f.stands() && !plays) {
            float still = 1.0f - Math.max(p.walking, p.turning);
            Vector3f[] feet = {f.foot(at, 0), f.foot(at, 1)};
            Quaternionf[] soles = {f.turned(at, 0), f.turned(at, 1)};
            float aside = 0.028f * size * life * still * drift(t * 0.21, p.number * 31 + 5), down = -0.006f * size * Math.abs(drift(t * 0.21, p.number * 31 + 5)) * still;
            f.shift(at, f.pelvis, right.x * aside + front.x * 0.010f * still * drift(t * 0.17, p.number * 31 + 6), down, right.z * aside + front.z * 0.010f * still * drift(t * 0.17, p.number * 31 + 6));
            for (int s = 0; s < 2 && still > 0.0f; s++) {
                f.step(at, s, feet[s], front);
                f.sole(at, s, soles[s]);
            }
        }
        // He breathes, and whoever speaks goes along with what he says.
        float breath = (float) Math.sin(t * 1.55 * (0.9 + 0.25 * dice(p.number, 21)) + p.number * 2.1) * 0.010f, press = 0.0f, nod = 0.0f;
        if (now != null) {
            for (double beat : now.beats()) {
                double u = (t - beat + 0.10) / 0.42;
                if (u > 0.0 && u < 1.0 && now.who() == p.number) {
                    float pulse = (float) Math.pow(Math.sin(Math.PI * u), 2.0);
                    nod -= 0.075f * p.temper.nods() * pulse * (0.6f + 0.7f * dice((int) (beat * 10.0), p.number));
                    press += 0.030f * p.temper.nods() * pulse;
                }
            }
            // Somebody who listens nods now and then when a sentence is over.
            double u = (t - now.to() + 0.1) / 0.9;
            if (now.toWhom() == p.number && u > 0.0 && u < 1.0 && dice((int) (now.to() * 10.0), p.number) < 0.4f * p.temper.nods()) {
                nod -= 0.10f * (float) (Math.sin(Math.PI * u) * Math.abs(Math.sin(Math.PI * 2.0 * u)));
            }
        }
        // His shoulders come after his head, and not all the way.
        if (p.fresh) {
            p.chestYaw = p.follows * p.headYaw;
            p.chestYawBy = 0.0f;
        } else {
            for (float left = dt; left > 0.0f; left -= 1.0f / 90.0f) {
                float s = Math.min(left, 1.0f / 90.0f), c = 5.0f;
                p.chestYawBy += (c * c * (p.follows * p.headYaw - p.chestYaw) - 2.0f * c * p.chestYawBy) * s;
                p.chestYaw += p.chestYawBy * s;
            }
        }
        f.lean(at, breath + press + (speaks ? 0.025f : 0.0f) + 0.012f * life * drift(t * 0.3, p.number * 31 + 8), 0.014f * life * drift(t * 0.24, p.number * 31 + 9),
                p.chestYaw + 0.040f * life * drift(t * 0.27, p.number * 31 + 10), front);
        for (int s = 0; s < 2; s++) {
            f.shrug(at, s, breath * 0.35f * size);
        }
        look(p, t, dt, to, told, nod, speaks);
        arms(p, t, dt);
    }

    private void look(Part p, double t, float dt, Target to, boolean told, float nod, boolean speaks) {
        Flesh f = p.flesh;
        Vector3f front = p.front(), from = f.eyes(p.bones), now = f.facing(p.bones);
        float yawNow = angle(front, now), pitchNow = (float) Math.asin(Math.clamp(now.y, -1.0f, 1.0f));
        float yaw = 0.0f, pitch = 0.0f;
        Vector3f want = null;
        if (to != null) {
            want = place(p, to);
            Vector3f way = new Vector3f(want).sub(from);
            if (way.lengthSquared() > 1.0e-4f) {
                way.normalize();
                yaw = Math.clamp(angle(front, way), -1.15f, 1.15f);
                pitch = (float) Math.asin(Math.clamp(way.y, -1.0f, 1.0f));
                // The eyes do most of it. A helmet that is turned to the ground looks as if its owner were sad.
                pitch = Math.clamp(pitch < 0.0f ? pitch * (way.y < -0.55f ? 0.8f : 0.45f) : pitch * 0.8f, -0.55f, 0.55f);
                // Nobody stares: whoever talks looks aside while he thinks, whoever listens less so.
                double beat = t * (speaks ? 0.36 : 0.19) + p.number * 0.37;
                float aside = told ? 0.0f : smooth((beat % 1.0 - 0.80) / 0.05) * smooth((1.0 - beat % 1.0) / 0.05);
                float much = 0.26f * p.temper.life() * (dice((int) beat, p.number + 40) * 2.0f - 1.0f);
                yaw += aside * much;
                pitch -= aside * 0.10f * dice((int) beat, p.number + 41);
                if (aside > 0.5f) {
                    want.add(new Vector3f(front).cross(0.0f, 1.0f, 0.0f).mul(-much * 4.0f * want.distance(from) * 0.25f)).add(0.0f, -0.1f, 0.0f);
                }
            }
        }
        if (p.fresh || dt <= 0.0f && Float.isNaN(p.headYaw)) {
            p.headYaw = yaw;
            p.headPitch = pitch;
            p.headYawBy = p.headPitchBy = 0.0f;
        } else {
            // A head has weight: it gets going, and it does not swing past. No two turns are as quick as each other, and the far ones take the shoulders along.
            if (Math.abs(yaw - p.goal) > 0.14f) {
                int which = (int) (t * 30.0);
                p.heads = (4.6f + 6.0f * dice(which, p.number + 50)) * (float) Math.sqrt(p.temper.life() * 0.5f + 0.5f);
                p.follows = Math.min(0.06f + 0.36f * dice(which, p.number + 51) * (0.5f + Math.abs(yaw)), 0.55f);
                p.goal = yaw;
            }
            float w = p.heads, left = dt;
            while (left > 0.0f) {
                float s = Math.min(left, 1.0f / 90.0f);
                p.headYawBy += (w * w * (yaw - p.headYaw) - 2.0f * w * p.headYawBy) * s;
                p.headPitchBy += (w * w * (pitch - p.headPitch) - 2.0f * w * p.headPitchBy) * s;
                p.headYaw += p.headYawBy * s;
                p.headPitch += p.headPitchBy * s;
                left -= s;
            }
        }
        float free = to == null ? 0.35f : 1.0f; // with nothing to look at his head stays as he carries it
        // It is never quite still, and least of all while he talks.
        float lives = p.temper.life() * (speaks ? 1.9f : 1.0f);
        f.head(p.bones, (p.headYaw - yawNow) * free + lives * (0.030f * drift(t * 0.62, p.number * 31 + 13) + 0.012f * drift(t * 1.7, p.number * 31 + 14)),
                (p.headPitch - pitchNow) * free + nod + lives * (0.020f * drift(t * 0.55, p.number * 31 + 15) + 0.008f * drift(t * 1.5, p.number * 31 + 16)),
                lives * 0.030f * drift(t * 0.45, p.number * 31 + 12), front);
        if (want != null) {
            f.gaze(p.bones, want);
        }
        p.eyes.set(f.eyes(p.bones));
    }

    /** How far one has to turn left from a way along the ground to get to another. */
    private static float angle(Vector3f from, Vector3f to) {
        return (float) Math.atan2(from.z * to.x - from.x * to.z, from.x * to.x + from.z * to.z);
    }

    private void arms(Part p, double t, float dt) {
        Flesh f = p.flesh;
        Matrix4f[] at = p.bones;
        Vector3f front = p.front(), right = new Vector3f(front).cross(0.0f, 1.0f, 0.0f);
        Hold hold = null;
        for (Hold h : p.holds) {
            hold = h.at() <= t ? h : hold;
        }
        boolean armed = !p.now.equals("unarmed");
        if (armed && hold != null && hold.how() == Stance.AIM && hold.to() != null) {
            Vector3f middle = f.shoulder(at, 0).add(f.shoulder(at, 1)).mul(0.5f), way = place(p, hold.to()).sub(middle).normalize();
            float in = smooth((t - hold.at()) / 0.4);
            rigid(f, at, new Quaternionf().rotateAxis(Math.clamp(angle(front, way), -0.7f, 0.7f) * in, 0.0f, 1.0f, 0.0f).rotateAxis((float) Math.asin(Math.clamp(way.y, -0.8f, 0.8f)) * in, right.x, right.y, right.z),
                    middle, new Vector3f(), right);
        }
        for (Act a : p.acts) {
            float w = share(a, t);
            if (w <= 0.0f) {
                continue;
            }
            if (made(p, a) != null) {
                points(p, a, w, front);
                continue;
            }
            int side = side(p, a);
            float u = (float) ((t - a.at()) / a.seconds());
            reach(p, a, side, u, w, front, right, t);
            if (a.what().both()) {
                if (!armed) {
                    reach(p, a, 1 - side, u, w, front, right, t);
                }
                if (a.what().name().equals("shrug")) {
                    f.shrug(at, 0, 0.045f * w * p.size());
                    f.shrug(at, 1, 0.045f * w * p.size());
                }
            }
        }
    }

    /** Somebody who points does so straight ahead; the arm that is out goes on to what it is about. */
    private void points(Part p, Act a, float w, Vector3f front) {
        Flesh f = p.flesh;
        if (a.to() == null || !a.what().name().equals("point")) {
            return;
        }
        int side = -1;
        float most = 0.55f;
        Vector3f way = new Vector3f(), right = new Vector3f(front).cross(0.0f, 1.0f, 0.0f);
        for (int s = 0; s < 2; s++) {
            Vector3f out = f.wrist(p.bones, s).sub(f.shoulder(p.bones, s));
            float far = out.dot(front) / (f.arm * p.scale);
            if (far > most) {
                most = far;
                side = s;
                way.set(out);
            }
        }
        if (side < 0) {
            return;
        }
        Vector3f shoulder = f.shoulder(p.bones, side), want = place(p, a.to()).sub(shoulder).normalize();
        float length = way.length(), off = angle(front, want);
        if (Math.abs(off) > 1.3f) {
            want = new Quaternionf().rotateY(Math.signum(off) * 1.3f).transform(new Vector3f(front)).add(0.0f, want.y, 0.0f).normalize();
        }
        Quaternionf by = new Quaternionf().slerp(new Quaternionf().rotationTo(way.normalize(), want), w * smooth((most - 0.55f) / 0.3));
        Vector3f fingers = by.transform(f.along(p.bones, side)), palm = by.transform(f.palm(p.bones, side));
        f.reach(p.bones, side, by.transform(way).mul(length).add(shoulder), right.mul(side == Flesh.LEFT ? -0.8f : 0.8f).add(0.0f, -1.0f, 0.0f));
        f.turn(p.bones, side, fingers, palm, 1.0f);
    }

    /** Both arms and what they hold, as one piece. */
    private static void rigid(Flesh f, Matrix4f[] at, Quaternionf by, Vector3f about, Vector3f and, Vector3f right) {
        Vector3f[] to = new Vector3f[2], fingers = new Vector3f[2], palms = new Vector3f[2];
        for (int s = 0; s < 2; s++) {
            to[s] = by.transform(f.wrist(at, s).sub(about)).add(about).add(and);
            fingers[s] = by.transform(f.along(at, s));
            palms[s] = by.transform(f.palm(at, s));
        }
        for (int s = 0; s < 2; s++) {
            Vector3f pole = new Vector3f(right).mul(s == Flesh.LEFT ? -0.8f : 0.8f).add(0.0f, -1.0f, 0.0f);
            f.reach(at, s, to[s], pole);
            f.turn(at, s, fingers[s], palms[s], 1.0f);
        }
    }

    private void reach(Part p, Act a, int side, float u, float w, Vector3f front, Vector3f right, double t) {
        Flesh f = p.flesh;
        float arm = f.arm * p.scale;
        Matrix4f[] at = p.bones;
        Vector3f place = new Vector3f(), fingers = new Vector3f(), palm = new Vector3f(), shoulder = f.shoulder(at, side);
        a.what().at(u, place, fingers, palm);
        float out = side == Flesh.LEFT ? -1.0f : 1.0f, much = a.much();
        Vector3f x = new Vector3f(right).mul(out), y = new Vector3f(0.0f, 1.0f, 0.0f), z = front, from = shoulder;
        if (a.what().from() == Gesture.From.TARGET) {
            Vector3f way = a.to() == null ? new Vector3f(front) : place(p, a.to()).sub(shoulder).normalize();
            // Nobody points behind himself.
            float off = angle(front, way), most = 1.45f;
            if (Math.abs(off) > most) {
                way = new Quaternionf().rotateY(Math.signum(off) * most).transform(new Vector3f(front)).add(0.0f, way.y, 0.0f).normalize();
            }
            z = way;
            x = new Vector3f(way).cross(y).normalize().mul(out);
            y = new Vector3f(x).cross(way).normalize().mul(out);
        } else if (a.what().from() == Gesture.From.HEAD) {
            from = Flesh.at(at, f.head).add(0.0f, 0.10f * p.size(), 0.0f);
            z = f.front(at, f.head);
            x = new Vector3f(z).cross(y).normalize().mul(out);
            much = 1.0f;
        } else {
            z = f.front(at, f.chest);
            x = new Vector3f(z).cross(y).normalize().mul(out);
        }
        // Somebody small in his ways keeps his hands nearer to where they hang.
        float grand = a.what().from() == Gesture.From.SHOULDER ? 0.72f + 0.28f * much : 1.0f;
        float life = 0.012f * (1.0f - Math.abs(2.0f * w - 1.0f));
        Vector3f to = new Vector3f(from).add(new Vector3f(x).mul((place.x * grand + life * drift(t * 1.3, p.number + 71)) * arm))
                .add(new Vector3f(y).mul((place.y - (1.0f - grand) * 0.35f + life * drift(t * 1.1, p.number + 72)) * arm)).add(new Vector3f(z).mul(place.z * grand * arm));
        if (a.what().name().equals("grip") && a.to() != null) {
            // Right up to it, whatever it is; somebody is taken by what he wears on his chest.
            to = place(p, a.to());
            if (a.to().who() >= 0 && parts.get(a.to().who()).flesh != null && parts.get(a.to().who()).flesh.whole()) {
                to.y -= 0.34f * parts.get(a.to().who()).size();
            }
            to.sub(new Vector3f(to).sub(shoulder).normalize().mul(0.10f * p.size()));
        }
        Vector3f was = f.wrist(at, side), way = new Vector3f(was).lerp(to, w);
        // Up from his side in a bow and not through his belt.
        way.add(new Vector3f(x).mul(0.16f * arm * (float) Math.sin(Math.PI * w))).add(new Vector3f(z).mul(0.08f * arm * (float) Math.sin(Math.PI * w)));
        Vector3f pole = new Vector3f(x).mul(0.75f).add(0.0f, -1.0f, 0.0f).add(new Vector3f(front).mul(-0.25f));
        f.reach(at, side, way, pole);
        f.turn(at, side, world(fingers, x, y, z), world(palm, x, y, z), w);
    }

    private static Vector3f world(Vector3f v, Vector3f x, Vector3f y, Vector3f z) {
        return new Vector3f(x).mul(v.x).add(new Vector3f(y).mul(v.y)).add(new Vector3f(z).mul(v.z));
    }

    /** Somebody without a neck turns all of himself. */
    private void hover(Part p, double t, float dt, Target to) {
        float yaw = 0.0f, pitch = 0.0f, nod = 0.0f;
        Vector3f front = p.front(), from = p.bones[0].getTranslation(new Vector3f());
        if (to != null && p.hovers) {
            Vector3f way = place(p, to).sub(from);
            if (way.lengthSquared() > 1.0e-4f) {
                way.normalize();
                yaw = angle(front, way);
                pitch = Math.clamp((float) Math.asin(Math.clamp(way.y, -1.0f, 1.0f)), -0.6f, 0.6f);
            }
        }
        Speech now = said(p, t);
        if (now != null && now.who() == p.number) {
            for (double beat : now.beats()) {
                double u = (t - beat + 0.1) / 0.4;
                nod += u > 0.0 && u < 1.0 ? (float) (Math.sin(Math.PI * u) * (dice((int) (beat * 10.0), 5) - 0.35f)) * 0.14f : 0.0f;
            }
        }
        if (p.hovers) {
            p.headYaw = p.fresh ? yaw : p.headYaw + (yaw - p.headYaw) * Math.min(1.0f, dt * 5.0f);
            p.headPitch = p.fresh ? pitch : p.headPitch + (pitch - p.headPitch) * Math.min(1.0f, dt * 5.0f);
            Vector3f right = new Vector3f(front).cross(0.0f, 1.0f, 0.0f);
            p.flesh.spin(p.bones, 0, new Quaternionf().rotateY(p.headYaw).rotateAxis(p.headPitch + nod, right.x, right.y, right.z).rotateAxis(0.10f * drift(t * 0.5, p.number + 90), front.x, front.y, front.z), from);
        }
        p.eyes.set(p.flesh.head >= 0 ? p.flesh.eyes(p.bones) : p.bones[0].getTranslation(new Vector3f()));
    }
}
