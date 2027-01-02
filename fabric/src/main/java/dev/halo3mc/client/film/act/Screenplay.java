package dev.halo3mc.client.film.act;

import dev.halo3mc.client.film.Reel;
import dev.halo3mc.client.sound.Lips;
import dev.halo3mc.story.Script;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A scene as somebody writes one: who is there and where, what they say, where they go and what the camera shows. {@code halo3mc/films/<name>.film} holds one;
 * docs/CUTSCENES.md explains every word. All else is made up here and in {@link Troupe} and {@link Lens}: who looks at whom, what hands do meanwhile, who
 * turns round when he is spoken to, and, where nothing is said about it, the cuts.
 */
public final class Screenplay {
    private static final double BREATH = 0.30;

    /** What the script wants to happen at a moment, in the order in which it was written. */
    private record Event(double at, int order, int who, String[] words) {
    }

    private record Cut(double at, Lens lens) {
    }

    private final String name;
    private final Script.Scene script;
    private final List<Script.Line> lines;
    private final List<Troupe.Part> parts = new ArrayList<>();
    private final List<Reel.Actor> actors = new ArrayList<>();
    private final List<Troupe.Speech> speeches = new ArrayList<>();
    private final List<String> said = new ArrayList<>();
    private final List<Boolean> quiet = new ArrayList<>();
    private final Troupe troupe = new Troupe(parts, speeches);
    private final Map<String, Vector3f> marks = new HashMap<>();
    private final List<Event> events = new ArrayList<>();
    private final List<Cut> cuts = new ArrayList<>();
    private final Lens.Line line = new Lens.Line();
    private final Map<Double, List<Reel.Cue>> cues = new java.util.TreeMap<>(), sounds = new java.util.TreeMap<>();
    private final List<double[]> fades = new ArrayList<>();
    private final List<Object[]> lights = new ArrayList<>(), spaces = new ArrayList<>(), titles = new ArrayList<>(), effects = new ArrayList<>();
    private final Lamps lamps = new Lamps();
    private final int seed;
    private boolean auto;
    private double now, since, end;
    private String place = "";

    private Screenplay(String name, String talk, String text, java.util.function.Function<String, Reel.Scene> others) {
        this.name = name;
        seed = name.hashCode();
        List<String[]> all = text.lines().map(l -> l.replaceAll("(^|\\s)#.*", "").trim()).filter(l -> !l.isEmpty()).map(l -> l.split("\\s+")).toList();
        String scene = talk;
        for (String[] w : all) {
            scene = w[0].equals("talk") && scene.isEmpty() ? w[1] : scene;
        }
        script = scene.isEmpty() ? null : Script.scene(scene);
        lines = script == null ? List.of() : script.talks().getFirst();
        for (String[] w : all) {
            try {
                read(w);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(name + ": " + String.join(" ", w), e);
            }
        }
        end = Math.max(end, now);
        move();
        gestures();
        if (auto) {
            cut();
        }
    }

    /** @param talk the words to use instead of its own, or ""; @param others finds the place of a scene of Halo's */
    public static Reel read(String name, String talk, String text, java.util.function.Function<String, Reel.Scene> others) {
        String room = "";
        for (String l : text.split("\n")) {
            room = l.startsWith("room ") ? l.substring(5).trim().split("\\s+")[0] : room;
        }
        // "scene" begins another one, elsewhere or later; what stands before the first of them holds for all.
        String[] parts = text.split("(?m)^scene\\b.*$");
        List<Reel.Scene> scenes = new ArrayList<>();
        for (int i = parts.length > 1 ? 1 : 0; i < parts.length; i++) {
            scenes.add(new Screenplay(i < 2 ? name : name + "/" + i, scenes.isEmpty() ? talk : "", i == 0 ? parts[0] : parts[0] + "\n" + parts[i], others).scene(others));
        }
        return new Reel(name, room, scenes);
    }

    // ------------------------------------------------------------------ words

    private int who(String w) {
        for (Troupe.Part p : parts) {
            if (p.name.equals(w)) {
                return p.number;
            }
        }
        return -1;
    }

    private static float number(String w) {
        return Float.parseFloat(w);
    }

    private static boolean isNumber(String w) {
        return w.matches("-?[0-9]*\\.?[0-9]+");
    }

    private static Vector3f three(String[] w, int i) {
        return new Vector3f(number(w[i]), number(w[i + 1]), number(w[i + 2]));
    }

    /** What follows a word such as "push", or {@code or}. */
    private static float after(String[] w, String word, float or) {
        int i = Arrays.asList(w).indexOf(word);
        return i < 0 || i + 1 >= w.length || !isNumber(w[i + 1]) ? or : number(w[i + 1]);
    }

    private static String wordAfter(String[] w, String word) {
        int i = Arrays.asList(w).indexOf(word);
        return i < 0 || i + 1 >= w.length ? null : w[i + 1];
    }

    private static boolean has(String[] w, String word) {
        return Arrays.asList(w).contains(word);
    }

    /** Somebody, a mark, or a way such as "up". */
    private Troupe.Target target(String w) {
        int p = who(w);
        if (p >= 0) {
            return Troupe.Target.who(p);
        }
        Vector3f m = marks.get(w);
        if (m != null) {
            return Troupe.Target.place(m.x, m.y, m.z);
        }
        return switch (w) {
            case "ahead" -> Troupe.Target.way(0, 0, 1);
            case "down" -> Troupe.Target.way(0, -0.55f, 1);
            case "up" -> Troupe.Target.way(0, 0.55f, 1);
            case "left" -> Troupe.Target.way(-1, 0, 0.7f);
            case "right" -> Troupe.Target.way(1, 0, 0.7f);
            case "away" -> Troupe.Target.way(-0.8f, -0.1f, 1);
            default -> throw new IllegalArgumentException("nobody knows what " + w + " is");
        };
    }

    private void read(String[] w) {
        double at = now;
        if (w[0].matches("\\+[0-9.]+")) {
            at = now + number(w[0].substring(1));
            w = Arrays.copyOfRange(w, 1, w.length);
        } else if (w[0].matches("<-?[0-9.]+")) {
            at = Math.max(0.0, since + number(w[0].substring(1)));
            w = Arrays.copyOfRange(w, 1, w.length);
        }
        double t = at;
        switch (w[0]) {
            case "talk", "room" -> place = w[0].equals("room") && w.length > 1 ? String.join(" ", Arrays.copyOfRange(w, 2, w.length)) : place;
            case "cast", "prop" -> cast(w);
            case "mark" -> marks.put(w[1], w.length > 4 ? three(w, 2) : new Vector3f(number(w[2]), 1.6f, number(w[3])));
            case "auto" -> auto = true;
            case "wait" -> {
                since = now;
                now += number(w[1]);
            }
            case "say" -> say(w);
            case "cut" -> cuts.add(new Cut(at, lens(Arrays.copyOfRange(w, 1, w.length))));
            case "fade" -> fades.add(new double[] {at, w[1].equals("out") ? 1 : 0, number(w[2])});
            case "black" -> fades.add(new double[] {at, 1, 0});
            case "shake" -> troupe.shakes.add(new double[] {at, number(w[1]), w.length > 2 ? number(w[2]) : 0.1});
            case "sound", "stop" -> sounds.computeIfAbsent(t, k -> new ArrayList<>()).add(new Reel.Cue(0, (w[0].equals("stop") ? "-" : "") + w[1]));
            case "fx" -> effects.add(new Object[] {at, w[1], who(w[3]), w.length > 4 ? w[4] : ""});
            case "title" -> titles.add(new Object[] {at, String.join(" ", Arrays.copyOfRange(w, 1, w.length)).replace("\"", "")});
            case "light" -> light(at, w);
            case "lamp" -> lamp(at, w);
            case "space" -> spaces.add(new Object[] {at, w[1].equals("off") ? null : space(w)});
            default -> {
                // Several at once: "chief,arbiter look village".
                for (String one : w[0].split(",")) {
                    int p = who(one);
                    if (p < 0) {
                        throw new IllegalArgumentException("nobody is called " + one);
                    }
                    events.add(new Event(at, events.size(), p, Arrays.copyOfRange(w, 1, w.length)));
                }
            }
        }
        end = Math.max(end, at);
    }

    /** cast name id [holds gun] [graph path] [hovers] [as temper]; prop name id at x y z [turn yaw pitch roll] [spin ..] [drift ..] [graph path] */
    private void cast(String[] w) {
        String graph = wordAfter(w, "graph"), gun = wordAfter(w, "holds"), held = wordAfter(w, "like"), temper = wordAfter(w, "as");
        boolean prop = w[0].equals("prop"), hovers = has(w, "hovers");
        held = held != null ? held : gun == null ? "unarmed" : gun.contains("pistol") || gun.contains("magnum") || gun.contains("spiker") || gun.contains("mauler") ? "pistol"
                : gun.contains("sword") ? "sword" : gun.contains("hammer") ? "hammer" : gun.contains("rocket") || gun.contains("launcher") ? "missile" : "rifle";
        Troupe.Part p = new Troupe.Part(parts.size(), w[1], graph != null ? graph : prop ? "" : w[2].equals("arbiter") ? "objects/characters/elite/elite" : "?", held, hovers, Troupe.Temper.of(temper != null ? temper : w[1]));
        p.scale = after(w, "scale", 1.0f);
        p.crest = w[2].contains("chieftain") ? 1.30f : w[2].equals("arbiter") ? 1.10f : 1.0f;
        p.floats = has(w, "floats") || prop;
        int i = Arrays.asList(w).indexOf("at");
        Vector3f at = i < 0 ? new Vector3f() : three(w, i + 1);
        int turn = Arrays.asList(w).indexOf("turn");
        float yaw = turn < 0 ? 0.0f : number(w[turn + 1]);
        if (turn > 0 && turn + 3 < w.length && isNumber(w[turn + 2])) {
            p.tilt.set(number(w[turn + 2]), number(w[turn + 3]), 0.0f);
        }
        if (has(w, "spin")) {
            p.spin.set(three(w, Arrays.asList(w).indexOf("spin") + 1));
        }
        if (has(w, "drift")) {
            p.drift.set(three(w, Arrays.asList(w).indexOf("drift") + 1));
        }
        if (prop) {
            p.legs.add(new Troupe.Leg(0.0, 0.0, at, at, yaw, yaw, false, false));
        }
        if (has(w, "plays")) {
            events.add(new Event(0.0, events.size(), p.number, new String[] {"plays", wordAfter(w, "plays"), "rate", "" + after(w, "rate", 1.0f), "from", "" + after(w, "from", 0.0f), has(w, "once") ? "once" : "on"}));
        }
        parts.add(p);
        actors.add(new Reel.Actor(w[1], w[2], gun == null ? "" : gun, prop || hovers, (int) after(w, "paint", -1.0f)));
    }

    /** say [talk] n [to who] [rest s] [quiet] [over], or say a-b: the lines of its talk or of another, one after the other. "over" lets time stand, so that something can go on meanwhile. */
    private void say(String[] w) {
        List<Script.Line> lines = this.lines;
        if (!Character.isDigit(w[1].charAt(0))) {
            lines = Script.scene(w[1]).talks().getFirst();
            w = Arrays.copyOfRange(w, 1, w.length);
        }
        String[] range = w[1].split("-");
        int first = Integer.parseInt(range[0]), last = Integer.parseInt(range[range.length - 1]);
        for (int n = first; n <= last; n++) {
            Script.Line l = lines.get(n - 1);
            double from = now + after(w, "after", 0.12f), long_ = l.seconds();
            int speaker = who(l.who()), to = w.length > 3 && has(w, "to") ? who(wordAfter(w, "to")) : -1;
            boolean told = to >= 0;
            if (!told) {
                // An answer goes to whoever spoke last, be it only a voice; and the first word to whoever will answer it.
                Troupe.Speech before = speeches.isEmpty() ? null : speeches.getLast();
                if (before != null) {
                    to = before.who() == speaker ? before.toWhom() : before.who();
                } else {
                    for (int k = n; to < 0 && k < lines.size(); k++) {
                        to = lines.get(k).who().equals(l.who()) ? -1 : who(lines.get(k).who());
                    }
                }
            }
            Lips mouth = Lips.own(l.file());
            speeches.add(new Troupe.Speech(from, from + long_, speaker, to, beats(mouth, from, long_, speeches.size() * 37)));
            said.add(l.says());
            quiet.add(has(w, "quiet"));
            cues.computeIfAbsent(from, k -> new ArrayList<>()).add(new Reel.Cue(0, "story/" + l.file(), Script.name(l.who()) + ": " + l.says(), l.who(), mouth));
            since = from;
            end = Math.max(end, from + long_ + 0.35);
            if (!has(w, "over")) {
                now = from + long_ + l.rest() + BREATH + (n == last ? after(w, "rest", 0.0f) : 0.0f);
            }
        }
    }

    /** Where in a line the voice comes down on a word: where a mouth opens widest. */
    static double[] beats(Lips mouth, double from, double long_, int seed) {
        List<Double> out = new ArrayList<>();
        if (mouth == null) {
            for (double t = 0.35; t < long_ - 0.25; t += 0.95 + 0.7 * Troupe.dice((int) (t * 10), seed)) {
                out.add(from + t);
            }
            return out.stream().mapToDouble(Double::doubleValue).toArray();
        }
        int n = (int) (long_ * 20.0);
        float[] how = new float[Lips.SHAPES], open = new float[n + 1];
        float mean = 0.0f;
        for (int i = 0; i <= n; i++) {
            for (int k = -1; k <= 1; k++) {
                mouth.at(Math.max(0.0, (i + k) / 20.0), how);
                for (int s = 1; s < 16; s++) {
                    open[i] += how[s] / 3.0f;
                }
            }
            mean += open[i] / (n + 1);
        }
        double last = -9.0;
        for (int i = 2; i < n - 2; i++) {
            if (open[i] > mean * 1.25f && open[i] >= open[i - 1] && open[i] > open[i + 1] && i / 20.0 - last > 0.75) {
                last = i / 20.0;
                out.add(from + last);
            }
        }
        return out.stream().mapToDouble(Double::doubleValue).toArray();
    }

    private float dice(int n) {
        int h = (seed ^ n * 0x9E3779B1) * 0x85EBCA77;
        h = (h ^ h >>> 13) * 0xC2B2AE35;
        return ((h ^ h >>> 16) & 0xFFFFFF) / (float) 0x1000000;
    }

    // ------------------------------------------------------------------ the camera

    private Lens lens(String[] w) {
        Lens.Kind kind = Lens.Kind.valueOf(switch (w[0]) {
            case "insert" -> "HAND";
            case "group" -> "WIDE";
            default -> w[0].toUpperCase(java.util.Locale.ROOT);
        });
        List<Integer> who = new ArrayList<>();
        int i = 1;
        while (i < w.length && who(w[i]) >= 0) {
            who.add(who(w[i++]));
        }
        if (kind == Lens.Kind.WIDE && who.isEmpty()) {
            parts.stream().filter(p -> !p.graph.isEmpty()).forEach(p -> who.add(p.number));
        }
        if (who.isEmpty() && kind != Lens.Kind.AT) {
            kind = Lens.Kind.AT; // with nobody to look at, such as behind a title
            w = new String[] {"at", "0", "2", "6"};
            i = 1;
        }
        Lens lens = new Lens(kind, List.copyOf(who), troupe);
        if (kind == Lens.Kind.AT) {
            lens.place = three(w, i);
            if (w.length > i + 6 && w[i + 3].equals(">")) {
                lens.then = three(w, i + 4);
            }
        }
        String on = wordAfter(w, "on");
        lens.on = on == null ? null : isNumber(on) ? pointed(w) : target(on);
        lens.mm = after(w, "mm", lens.mm);
        lens.push = after(w, "push", lens.push);
        lens.orbit = after(w, "orbit", 0.0f);
        lens.crane = after(w, "crane", 0.0f);
        lens.roll = after(w, "roll", 0.0f);
        lens.hand = after(w, "hand", 0.0f);
        lens.height = after(w, "height", has(w, "low") ? -0.62f : has(w, "high") ? 0.75f : 0.0f);
        lens.away = after(w, "away", 1.0f);
        lens.cross = has(w, "cross");
        lens.still = has(w, "still");
        String from = wordAfter(w, "from");
        lens.from = from == null ? Float.NaN : switch (from) {
            case "front" -> 20.0f;
            case "behind" -> 168.0f;
            case "left" -> 90.0f;
            case "right" -> -90.0f;
            default -> number(from);
        };
        return lens;
    }

    private Troupe.Target pointed(String[] w) {
        Vector3f p = three(w, Arrays.asList(w).indexOf("on") + 1);
        return Troupe.Target.place(p.x, p.y, p.z);
    }

    /** light who|all [room k] {from x y z rgb r g b [soft s]}: from where it comes counts from the stage and not from the camera. */
    private void light(double at, String[] w) {
        List<Reel.Around> around = new ArrayList<>();
        for (int i = 2; i < w.length; i++) {
            if (w[i].equals("from")) {
                Vector3f way = three(w, i + 1).normalize(), colour = three(w, i + 5);
                float soft = i + 8 < w.length && w[i + 8].equals("soft") ? number(w[i + 9]) : 0.3f;
                around.add(new Reel.Around(0.0f, 0.0f, colour, soft, way));
            }
        }
        for (Troupe.Part p : parts) {
            if (w[1].equals("all") || Arrays.asList(w[1].split(",")).contains(p.name)) {
                lights.add(new Object[] {at, new Reel.Light(p.number, "", after(w, "room", 1.0f), around, List.of())});
            }
        }
    }

    /** space sun x y z ring x y z [> x y z over s] through x y z [open v] [alone]: the ring and the sun from outside. All ways are the stage's, and the ring is 256 across. */
    private static Reel.Out space(String[] w) {
        List<String> all = Arrays.asList(w);
        int r = all.indexOf("ring") + 1;
        Vector3f sun = three(w, all.indexOf("sun") + 1), ring = three(w, r), then = w.length > r + 6 && w[r + 3].equals(">") ? three(w, r + 4) : ring, through = three(w, all.indexOf("through") + 1);
        float open = after(w, "open", 1.0f), over = after(w, "over", 30.0f);
        boolean alone = has(w, "alone");
        return frame -> {
            float t = (float) (frame / Reel.RATE);
            return new dev.halo3mc.client.sky.HaloSky.Space(new Vector3f(sun), new Vector3f(ring).lerp(then, Math.min(t / over, 1.0f)), new Vector3f(through), 128.0f, 7.0f, 0.0006f * t, open, alone);
        };
    }

    /** lamp name at x y z | on who [dx dy dz] [to target] rgb r g b [reach r] [cone degrees] [flicker f], and later lamp name dims 0 [over s]. */
    private void lamp(double at, String[] w) {
        if (w[2].equals("dims")) {
            lamps.dims(at, w[1], number(w[3]), after(w, "over", 0.0f));
            return;
        }
        boolean worn = w[2].equals("on");
        int i = worn ? 4 : 3;
        Vector3f place = i + 2 < w.length && isNumber(w[i]) ? three(w, i) : new Vector3f();
        String to = wordAfter(w, "to");
        Troupe.Target target = null;
        if (to != null) {
            int k = Arrays.asList(w).indexOf("to") + 1;
            target = isNumber(to) ? Troupe.Target.place(number(w[k]), number(w[k + 1]), number(w[k + 2])) : target(to);
        }
        lamps.hang(at, w[1], worn ? who(w[3]) : -1, place, target, three(w, Arrays.asList(w).indexOf("rgb") + 1), after(w, "reach", 8.0f), after(w, "cone", 50.0f), after(w, "flicker", 0.0f));
    }

    // ------------------------------------------------------------------ where everybody goes

    private float facing(Vector3f from, Troupe.Target to, float yaw) {
        Vector3f there = to.who() >= 0 ? stands(to.who(), Double.MAX_VALUE) : to.place();
        if (there == null) {
            return yaw + (float) Math.toDegrees(Math.atan2(-to.way().x, to.way().z));
        }
        return Math.hypot(there.x - from.x, there.z - from.z) < 0.05 ? yaw : Troupe.way(from, there);
    }

    private Vector3f stands(int who, double t) {
        List<Troupe.Leg> legs = parts.get(who).legs;
        Vector3f at = new Vector3f();
        for (Troupe.Leg l : legs) {
            if (l.from() <= t) {
                at = l.to() <= t ? l.b() : new Vector3f(l.a()).lerp(l.b(), (float) ((t - l.from()) / Math.max(l.to() - l.from(), 1.0e-3)));
            }
        }
        return at;
    }

    /** Goes through what the script wants in the order of time, and everybody gets his ways. Whoever is spoken to from behind turns round by himself. */
    private void move() {
        List<Event> all = new ArrayList<>(events);
        for (int i = 0; i < speeches.size(); i++) {
            Troupe.Speech s = speeches.get(i);
            if (s.who() >= 0 && s.toWhom() >= 0) {
                all.add(new Event(s.from() - 0.1, 100000 + i, s.who(), new String[] {"minds", parts.get(s.toWhom()).name}));
                all.add(new Event(s.from() + 0.35 + 0.4 * dice(i * 3 + 1), 100000 + i, s.toWhom(), new String[] {"minds", parts.get(s.who()).name}));
            }
        }
        // First of all where they stand when it begins, and only then whom they face.
        all.sort(Comparator.comparingDouble(Event::at).thenComparingInt(e -> e.at() <= 0.0 && e.words()[0].equals("at") ? -1 : e.order()));
        for (Event e : all) {
            if (e.at() <= 0.0 && e.words()[0].equals("at")) {
                Vector3f at = spot(e.words(), 1);
                parts.get(e.who()).legs.clear();
                parts.get(e.who()).legs.add(new Troupe.Leg(0.0, 0.0, at, at, 0.0f, 0.0f, false, false));
            }
        }
        for (Troupe.Part p : parts) {
            if (p.legs.isEmpty()) {
                p.legs.add(new Troupe.Leg(0.0, 0.0, new Vector3f(), new Vector3f(), 0.0f, 0.0f, false, false));
            }
        }
        for (Event e : all) {
            does(parts.get(e.who()), e);
        }
    }

    /** x z or x y z, or beside a mark or somebody. */
    private Vector3f spot(String[] w, int i) {
        if (!isNumber(w[i])) {
            Vector3f m = marks.get(w[i]);
            if (m == null) {
                throw new IllegalArgumentException("no mark is called " + w[i]);
            }
            return new Vector3f(m.x, 0.0f, m.z);
        }
        return i + 2 < w.length && isNumber(w[i + 2]) ? three(w, i) : new Vector3f(number(w[i]), 0.0f, number(w[i + 1]));
    }

    private void does(Troupe.Part p, Event e) {
        String[] w = e.words();
        double t = e.at();
        Troupe.Leg last = p.legs.getLast();
        double free = Math.max(t, last.to());
        switch (w[0]) {
            case "at" -> {
                Vector3f at = spot(w, 1);
                String face = wordAfter(w, "facing");
                float yaw = face == null ? t <= 0.0 ? 0.0f : last.yawB() : isNumber(face) ? number(face) : facing(at, target(face), 0.0f);
                if (t <= 0.0) {
                    p.legs.clear();
                }
                p.legs.add(new Troupe.Leg(t, t, at, at, yaw, yaw, false, false));
            }
            case "walks", "runs" -> {
                // walks to x z | to mark | to who [leaves d] [pace v] [facing what]
                int i = w[1].equals("to") ? 2 : 1;
                int who = who(w[i]);
                Vector3f to = who < 0 ? spot(w, i) : stands(who, free);
                if (who >= 0) {
                    Vector3f back = new Vector3f(last.b()).sub(to);
                    to = new Vector3f(to).add(back.normalize().mul(after(w, "leaves", 1.5f)));
                }
                to.y = to.y == 0.0f ? last.b().y : to.y;
                float pace = after(w, "pace", w[0].equals("runs") ? 4.2f : 1.35f), dist = last.b().distance(to), way = Troupe.way(last.b(), to);
                if (dist < 0.05f) {
                    return;
                }
                String face = wordAfter(w, "facing");
                float yaw = face == null ? way : isNumber(face) ? number(face) : facing(to, target(face), way);
                double long_ = dist / pace + 0.45;
                p.legs.add(new Troupe.Leg(free, free + long_, last.b(), to, last.yawB(), yaw, true, w[0].equals("runs")));
                end = Math.max(end, t);
            }
            case "faces" -> {
                float yaw = isNumber(w[1]) ? number(w[1]) : facing(last.b(), target(w[1]), last.yawB());
                turn(p, free, yaw, after(w, "over", 0.0f));
            }
            // By himself: only when he would have to look over his shoulder, and not when he was told where to look.
            case "minds" -> {
                boolean told = p.looks.stream().filter(l -> l.at() <= t).reduce((a, b) -> b).map(l -> l.to() != null).orElse(false);
                if (p.graph.isEmpty() || p.hovers || told || last.to() > t || p.plays.stream().anyMatch(x -> x.at() <= t && x.motion() != null)
                        || events.stream().anyMatch(x -> x.who() == p.number && x.at() > t - 0.6 && x.at() < t + 1.2 && x.words()[0].matches("walks|runs|faces|at"))) {
                    return;
                }
                float yaw = facing(last.b(), target(w[1]), last.yawB()), off = Troupe.wrap(yaw - last.yawB());
                if (Math.abs(off) > 48.0f) {
                    turn(p, t, last.yawB() + off - Math.signum(off) * 16.0f, 0.0f);
                }
            }
            case "moves" -> {
                // A thing: moves x y z [turn yaw] over s
                float yaw = after(w, "turn", last.yawB());
                p.legs.add(new Troupe.Leg(t, t + after(w, "over", 1.0f), last.b(), three(w, 1), last.yawB(), yaw, false, false));
            }
            case "looks" -> p.looks.add(new Troupe.Look(t, w[1].equals("freely") ? null : w[1].equals("at") ? isNumber(w[2]) ? Troupe.Target.place(number(w[2]), number(w[3]), number(w[4])) : target(w[2]) : target(w[1])));
            case "does" -> {
                Gesture g = Gesture.named(w[1]);
                if (g == null) {
                    throw new IllegalArgumentException("no gesture is called " + w[1] + ", only " + Gesture.names());
                }
                String to = wordAfter(w, "to");
                p.acts.add(new Troupe.Act(t, g, to == null ? null : target(to), has(w, "left") ? Flesh.LEFT : has(w, "right") ? Flesh.RIGHT : -1, after(w, "for", g.seconds()), after(w, "much", p.temper.large())));
            }
            // Whatever his hands do just now is over.
            case "stops" -> p.acts.replaceAll(a -> a.at() < t && a.at() + a.seconds() > t + 0.3 ? new Troupe.Act(a.at(), a.what(), a.to(), a.hand(), (float) (t + 0.3 - a.at()), a.much()) : a);
            case "holds" -> p.holds.add(new Troupe.Hold(t, Troupe.Stance.valueOf(w[1].toUpperCase(java.util.Locale.ROOT)), w.length > 2 ? target(w[2]) : null));
            case "plays" -> p.plays.add(new Troupe.Plays(t, w[1].equals("nothing") ? null : w[1], after(w, "rate", 1.0f), after(w, "from", 0.0f), has(w, "once")));
            // takes: what he carries, which he did not have in his hands before; puts: away again
            case "takes", "puts" -> {
                if (p.arms.isEmpty() && w[0].equals("takes")) {
                    p.arms.add(new double[] {0.0, 0});
                }
                p.arms.add(new double[] {t, w[0].equals("takes") ? 1 : 0});
            }
            case "gone" -> {
                if (p.there.isEmpty()) {
                    p.there.add(new double[] {0.0, t});
                } else {
                    p.there.getLast()[1] = t;
                }
            }
            case "here" -> {
                if (p.there.isEmpty()) {
                    p.there.add(new double[] {-2.0, -1.0});
                }
                p.there.add(new double[] {t, Double.MAX_VALUE});
            }
            // leans ahead [aside] over s: all of him, about his feet; degrees
            case "leans" -> {
                p.values.add(new Troupe.Value(t, "leans", number(w[1]), after(w, "over", 0.0f)));
                if (w.length > 2 && isNumber(w[2])) {
                    p.values.add(new Troupe.Value(t, "tips", number(w[2]), after(w, "over", 0.0f)));
                }
            }
            case "shows" -> p.values.add(new Troupe.Value(t, w[1], number(w[2]), after(w, "over", 0.0f)));
            default -> throw new IllegalArgumentException("nobody knows how to " + w[0]);
        }
    }

    private void turn(Troupe.Part p, double t, float yaw, float over) {
        Troupe.Leg last = p.legs.getLast();
        float off = Troupe.wrap(yaw - last.yawB());
        if (Math.abs(off) > 2.0f) {
            p.legs.add(new Troupe.Leg(t, t + (over > 0.0f ? over : 0.42f + Math.abs(off) / 210.0f), last.b(), last.b(), last.yawB(), last.yawB() + off, false, false));
        }
    }

    // ------------------------------------------------------------------ hands, where nobody has said anything of them

    private void gestures() {
        for (int i = 0; i < speeches.size(); i++) {
            Troupe.Speech s = speeches.get(i);
            if (s.who() < 0 || quiet.get(i)) {
                continue;
            }
            Troupe.Part p = parts.get(s.who());
            p.acts.addAll(gestures(p, s, said.get(i), seed + i * 101, now -> p.acts.stream().noneMatch(a -> a.at() < now.at() + now.seconds() + 0.2 && a.at() + a.seconds() > now.at() - 0.2)
                    && p.legs.stream().noneMatch(l -> l.walks() && l.from() < now.at() + now.seconds() && l.to() > now.at()) && p.plays.stream().noneMatch(x -> x.motion() != null)));
        }
        parts.forEach(p -> p.acts.sort(Comparator.comparingDouble(Troupe.Act::at)));
    }

    /** What somebody does with his hands while he says something. @param free whether there is room for one of them */
    static List<Troupe.Act> gestures(Troupe.Part p, Troupe.Speech s, String words, int seed, java.util.function.Predicate<Troupe.Act> free) {
        List<Troupe.Act> out = new ArrayList<>();
        String says = words.toLowerCase(java.util.Locale.ROOT);
        double next = s.from() - 0.2;
        for (int b = 0; b < s.beats().length; b++) {
            double t = s.beats()[b] - 0.55;
            float roll = Troupe.dice(seed + b * 7, 1), what = Troupe.dice(seed + b * 7, 2);
            if (t < next || t > s.to() - 0.35 || roll > p.temper.hands() * (p.held.equals("unarmed") ? 0.72f : 0.5f)) {
                continue;
            }
            boolean ends = b >= s.beats().length - 2;
            String g = ends && says.endsWith("?") && what < 0.6f ? what < 0.2f ? "shrug" : "open" : says.matches(".*\\b(no|not|never|nobody|nothing|don't|won't|can't|isn't)\\b.*") && what < 0.28f ? "no"
                    : says.matches(".*\\b(you|your)\\b.*") && what < 0.45f && what > 0.3f ? "offer" : says.matches(".*\\b(i|my|me|i'm|i'd|i've)\\b.*") && what > 0.94f ? "heart"
                    : what < 0.62f ? "beat" : what < 0.84f ? "open" : what < 0.92f ? "sweep" : "count";
            Gesture is = Gesture.named(g);
            Troupe.Act act = new Troupe.Act(t, is, g.equals("offer") && s.toWhom() >= 0 ? Troupe.Target.who(s.toWhom()) : null, -1, (float) (is.seconds() * (0.9 + 0.3 * roll)),
                    p.temper.large() * (0.75f + 0.35f * Troupe.dice(seed + b * 7, 3)));
            if (free.test(act)) {
                out.add(act);
                next = act.at() + act.seconds() + 0.5 + 1.2 * Troupe.dice(seed + b * 7, 4);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ cuts, where nobody has said anything of them

    private void cut() {
        List<Cut> own = new ArrayList<>(cuts);
        int shown = -1, times = 0;
        double since = -9.0;
        for (int i = 0; i < speeches.size(); i++) {
            Troupe.Speech s = speeches.get(i);
            double at = Math.max(0.0, i == 0 ? 0.0 : s.from() - 0.16);
            // A word thrown in is heard over the face of whoever it is for; nobody cuts there and back within two seconds.
            if (i > 0 && i < speeches.size() - 1 && at - since < 2.1 && s.to() - s.from() < 1.5) {
                continue;
            }
            since = at;
            if (own.stream().anyMatch(c -> c.at() > at - 0.7 && c.at() < Math.max(at + 0.5, s.from() + 0.4))) {
                shown = -1;
                continue;
            }
            if (s.who() < 0) {
                // Of a voice one sees whoever hears it: he who will answer, or else he who spoke before.
                int hears = -1;
                for (int k = i + 1; k < speeches.size() && hears < 0; k++) {
                    hears = speeches.get(k).who();
                }
                for (int k = i - 1; k >= 0 && hears < 0; k--) {
                    hears = speeches.get(k).who();
                }
                if (hears >= 0 && (shown != hears || times % 2 == 1)) {
                    cuts.add(new Cut(at, lens(new String[] {times % 3 == 1 ? "medium" : "close", parts.get(hears).name})));
                    shown = hears;
                    times++;
                }
                continue;
            }
            Troupe.Part who = parts.get(s.who()), to = s.toWhom() < 0 ? null : parts.get(s.toWhom());
            boolean pair = to != null && !who.hovers && !to.hovers && !to.graph.isEmpty() && stands(who.number, s.from()).distance(stands(to.number, s.from())) < 4.5f;
            double long_ = s.to() - s.from();
            Lens lens;
            if (i == 0 && pair || to != null && times > 0 && times % 6 == 5) {
                lens = lens(new String[] {"two", to.name, who.name});
            } else if (shown == who.number || !pair) {
                lens = lens(new String[] {times % 2 == 0 ? "medium" : "close", who.name});
            } else if (i == speeches.size() - 1 || dice(i * 17) < 0.4f) {
                lens = lens(new String[] {"close", who.name});
            } else {
                lens = lens(new String[] {"over", to.name, who.name});
            }
            cuts.add(new Cut(at, lens));
            shown = who.number;
            times++;
            if (to != null && !to.graph.isEmpty() && long_ > 6.4 && own.stream().noneMatch(c -> c.at() > s.from() + 0.4 && c.at() < s.to())) {
                double half = s.from() + long_ * (0.42 + 0.14 * dice(i * 19));
                cuts.add(new Cut(half, lens(new String[] {"close", to.name})));
                if (s.to() - half > 3.6) {
                    cuts.add(new Cut(half + 2.2, lens(new String[] {"close", who.name})));
                }
                times++;
            }
        }
        cuts.sort(Comparator.comparingDouble(Cut::at));
    }

    // ------------------------------------------------------------------ all of it as the projector wants it

    private static <T> T at(List<Object[]> all, double t, T or) {
        T now = or;
        for (Object[] o : all) {
            if ((double) o[0] <= t + 1.0e-3) {
                @SuppressWarnings("unchecked")
                T v = (T) o[1];
                now = v;
            }
        }
        return now;
    }

    private Reel.Scene scene(java.util.function.Function<String, Reel.Scene> others) {
        cuts.sort(Comparator.comparingDouble(Cut::at));
        if (cuts.isEmpty() || cuts.getFirst().at() > 0.01) {
            cuts.addFirst(new Cut(0.0, lens(new String[] {"wide"})));
        }
        // Titles and what is out there begin with a shot of their own.
        for (List<Object[]> own : List.of(titles, spaces, lights)) {
            for (Object[] o : own) {
                double t = (double) o[0];
                if (cuts.stream().noneMatch(c -> Math.abs(c.at() - t) < 0.02)) {
                    Lens on = cuts.stream().filter(c -> c.at() <= t).reduce((a, b) -> b).orElseThrow().lens();
                    cuts.add(new Cut(t, on));
                    cuts.sort(Comparator.comparingDouble(Cut::at));
                }
            }
        }
        end = Math.max(end, now);
        // Every scene comes out of the dark and goes back into it, unless it says otherwise.
        if (fades.stream().noneMatch(f -> f[0] < 0.05)) {
            fades.add(new double[] {0.0, 0, 0.7});
        }
        if (fades.stream().noneMatch(f -> f[1] > 0.5 && f[0] > end - 4.0)) {
            fades.add(new double[] {end - 0.7, 1, 0.7});
        }
        // What fades in was dark before.
        if (fades.stream().filter(f -> f[0] < 0.05).allMatch(f -> f[1] < 0.5)) {
            fades.add(new double[] {-1.0e-3, 1, 0});
        }
        List<Reel.Shot> shots = new ArrayList<>();
        int before = 0, whole = (int) Math.round(end * Reel.RATE);
        for (int i = 0; i < cuts.size(); i++) {
            double from = cuts.get(i).at(), to = i + 1 < cuts.size() ? cuts.get(i + 1).at() : end;
            int first = (int) Math.round(from * Reel.RATE), next = i + 1 < cuts.size() ? (int) Math.round(to * Reel.RATE) : whole;
            if (next <= first) {
                continue;
            }
            Lens lens = cuts.get(i).lens();
            double began = from;
            for (int k = i; k > 0 && cuts.get(k - 1).lens() == lens; k--) {
                began = cuts.get(k - 1).at();
            }
            double until = to;
            for (int k = i + 1; k < cuts.size() && cuts.get(k).lens() == lens; k++) {
                until = k + 1 < cuts.size() ? cuts.get(k + 1).at() : end;
            }
            lens.lasts(until - began);
            List<Reel.Light> light = new ArrayList<>();
            for (Troupe.Part p : parts) {
                Reel.Light last = null;
                for (Object[] o : lights) {
                    last = (double) o[0] <= from + 1.0e-3 && ((Reel.Light) o[1]).on() == p.number ? (Reel.Light) o[1] : last;
                }
                if (last != null) {
                    light.add(last);
                }
            }
            Reel.Out out = at(spaces, from, null);
            String title = titles.stream().filter(o -> Math.abs((double) o[0] - from) < 0.02).map(o -> (String) o[1]).findFirst().orElse("");
            shots.add(new Reel.Shot(next - first, new Eyes(lens, from - began), List.of(), light, in(cues, first, next), in(sounds, first, next), effects(first, next), List.of(), fades(first, next),
                    out, title));
            before = next;
        }
        org.joml.Vector3d at = new org.joml.Vector3d();
        Quaternionf turn = new Quaternionf();
        if (!place.isEmpty()) {
            String[] w = place.split("\\s+");
            if (w[0].equals("at") && isNumber(w[1])) {
                at.set(Double.parseDouble(w[1]), Double.parseDouble(w[2]), Double.parseDouble(w[3]));
                turn.rotateY((float) Math.toRadians(after(w, "turn", 0.0f)));
            } else {
                Reel.Scene like = others.apply(w[w.length - 1]);
                at.set(like.at().x, like.at().y, like.at().z);
                turn.set(like.turn());
            }
        }
        return new Reel.Scene(name, new net.minecraft.world.phys.Vec3(at.x, at.y, at.z), turn, List.copyOf(actors), List.copyOf(shots), troupe, line, lamps);
    }

    private static List<Reel.Cue> in(Map<Double, List<Reel.Cue>> all, int first, int next) {
        List<Reel.Cue> out = new ArrayList<>();
        all.forEach((t, list) -> {
            int at = (int) Math.round(t * Reel.RATE);
            if (at >= first && at < next) {
                list.forEach(c -> out.add(new Reel.Cue(at - first, c.sound(), c.says(), c.who(), c.mouth())));
            }
        });
        return List.copyOf(out);
    }

    private List<Reel.Effect> effects(int first, int next) {
        return effects.stream().filter(o -> Math.round((double) o[0] * Reel.RATE) >= first && Math.round((double) o[0] * Reel.RATE) < next)
                .map(o -> new Reel.Effect((int) Math.round((double) o[0] * Reel.RATE) - first, (String) o[1], (int) o[2], (String) o[3])).toList();
    }

    private List<Reel.Fade> fades(int first, int next) {
        return fades.stream().sorted(Comparator.comparingDouble(f -> f[0])).filter(f -> Math.round(f[0] * Reel.RATE) >= first && Math.round(f[0] * Reel.RATE) < next)
                .map(f -> new Reel.Fade((int) Math.round(f[0] * Reel.RATE) - first, f[1] > 0.5, (int) Math.round(f[2] * Reel.RATE))).toList();
    }

    /** A shot's own clock for its camera, which may go on through several. */
    public record Eyes(Lens lens, double since) implements Reel.Eye {
        @Override
        public float at(double frame, Vector3f at, Quaternionf turn) {
            throw new IllegalStateException("it needs to know who stands where");
        }
    }

    /** How hard everything shakes at a moment of the scene. */
    static float shaken(List<double[]> shakes, double t) {
        float now = 0.0f;
        for (double[] s : shakes) {
            if (s[0] <= t) {
                now += (float) ((s[1] - now) * (s[2] <= 0.0 ? 1.0 : Math.min((t - s[0]) / s[2], 1.0)));
            }
        }
        return now;
    }
}
