package dev.halo3mc.client.match;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.film.Film;
import dev.halo3mc.client.film.act.Screenplay;
import dev.halo3mc.client.story.LiveCamera;
import dev.halo3mc.match.MatchView;
import dev.halo3mc.match.MatchView.Chair;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Before a match one sees with whom one goes in, and after it who has won: a few seconds of a scene each, acted like those of the story. */
public final class Curtain implements LiveCamera {
    /** Seconds it takes; the count before a match leaves no more. */
    private static final double BEFORE = 4.3, AFTER = 6.4, LEAST = 2.6;
    private static Curtain on;
    /** Which match and which end of it has been shown. */
    private static String shown = "";

    private final Film film;
    private final boolean after;
    private final Vector3f at = new Vector3f();
    private final Quaternionf turn = new Quaternionf();
    private float wide = 40.0f;
    private long seen;
    private Pose pose;
    private double waits;

    private Curtain(Film film, boolean after) {
        this.film = film;
        this.after = after;
    }

    public static boolean on() {
        return on != null && on.film == Film.now();
    }

    /** Whether whoever has won is still to be seen, and how it went has to wait. */
    public static boolean after() {
        return on() && on.after;
    }

    public static LiveCamera leading() {
        return on() && on.film.ready() ? on : null; // asked for in every picture, and reads on with each
    }

    /** How black the picture is because of it. */
    public static float black() {
        MatchView v = MatchClient.view();
        boolean waits = v != null && v.stage() == 0 && v.stand() != null && v.me() >= 0 && (on() ? !on.film.shows() : shown.isEmpty() && (v.left() < 0 || v.left() >= LEAST * 20.0));
        return waits ? 1.0f : on() && on.film.shows() ? on.film.black() : 0.0f;
    }

    static void tick(Minecraft mc) {
        MatchView v = MatchClient.view();
        if (v == null || mc.level == null || v.stage() != 0 && v.stage() != 3 || v.me() < 0) {
            ends();
            shown = v == null || v.stage() == 1 ? "" : shown;
            return;
        }
        boolean after = v.stage() == 3;
        if (on()) {
            on.waits += on.film.shows() ? 0.0 : 0.05;
            if (on.film.over() || on.after != after || on.waits > (after ? 3.0 : 1.5) || !after && v.left() >= 0 && v.left() < 3) {
                ends();
            }
            return;
        }
        String what = v.map() + v.kind() + v.stage();
        if (v.stage() == 0 && (v.left() < LEAST * 20.0 || dev.halo3mc.client.menu.Loading.black() > 0.0f) || v.stage() == 3 && v.left() < 120) {
            return;
        }
        if (v.stage() == 3 && shown.isEmpty()) {
            shown = "-"; // Somebody who comes in now has not seen the match either.
        }
        if (what.equals(shown) || v.stage() != 1 && v.stand() == null || Film.now() != null) {
            return;
        }
        List<Chair> who = after ? winners(v) : mates(v);
        if (who.isEmpty()) {
            return;
        }
        shown = what;
        List<double[]> places = places(who.size(), p -> good(mc, v, p));
        who = who.subList(0, places.size());
        double long_ = after ? AFTER : Math.min(BEFORE, v.left() / 20.0 - 0.3);
        on = new Curtain(Film.start(Screenplay.read("curtain", "", script(cast(who), places, after, long_), p -> null), v.stand(), v.faces()), after);
    }

    private static void ends() {
        if (on()) {
            Film.stop();
        }
        on = null;
    }

    public static void forget() {
        ends();
        shown = "";
    }

    // ------------------------------------------------------------------ who

    /** He himself, and those he is with. */
    private static List<Chair> mates(MatchView v) {
        List<Chair> out = new ArrayList<>(List.of(v.mine()));
        for (Chair c : v.chairs()) {
            if (c != v.mine() && c.here() && v.teams() > 0 && c.team() == v.mine().team() && out.size() < 4) {
                out.add(c);
            }
        }
        return out;
    }

    /** The best of those who have won; nobody when two are even. */
    private static List<Chair> winners(MatchView v) {
        List<Chair> all = new ArrayList<>(v.chairs().stream().filter(Chair::here).sorted(java.util.Comparator.comparingInt(Chair::score).reversed().thenComparingInt(c -> -c.kills())).toList());
        if (v.teams() > 0) {
            int best = 0;
            boolean even = false;
            for (int i = 1; i < v.teams(); i++) {
                even = v.points()[i] == v.points()[best] || v.points()[i] < v.points()[best] && even;
                best = v.points()[i] > v.points()[best] ? i : best;
            }
            int team = best;
            return even ? List.of() : all.stream().filter(c -> c.team() == team).limit(4).toList();
        }
        if (v.kind().equals("royale")) {
            return all.stream().filter(c -> !all.isEmpty() && c.team() == all.getFirst().team()).limit(4).toList();
        }
        return all.stream().limit(3).toList();
    }

    // ------------------------------------------------------------------ what they do

    /** Where they stand: he in front, and for each of the others the places that would do, the best first. */
    private static final double[][][] PLACES = {{{0.0, 0.0}}, {{-1.30, 0.85}, {-1.05, 1.35}, {-1.45, 0.35}, {-0.75, 1.9}},
            {{1.35, 0.95}, {1.05, 1.45}, {1.45, 0.4}, {0.8, 2.0}}, {{-2.55, 1.75}, {2.55, 1.8}, {-2.5, 0.9}, {2.5, 0.9}, {0.15, 2.3}, {-1.9, 2.5}}};

    /** Of those places the first on even ground with nothing between him and it; whoever finds none stays away. */
    static List<double[]> places(int many, java.util.function.Predicate<double[]> good) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < many; i++) {
            for (double[] p : PLACES[i]) {
                if (i == 0 || good.test(p) && out.stream().allMatch(o -> Math.hypot(o[0] - p[0], o[1] - p[1]) > 0.95)) {
                    out.add(p);
                    break;
                }
            }
        }
        return out;
    }

    private static boolean good(Minecraft mc, MatchView v, double[] p) {
        double rise = Film.rises(v.stand(), v.faces(), p[0], p[1]);
        if (Double.isNaN(rise) || Math.abs(rise) > 0.45) {
            return false;
        }
        var chest = v.stand().add(0.0, 1.3, 0.0);
        for (double high : new double[] {0.7, 1.9}) {
            if (dev.halo3mc.arms.Paths.free(mc.level, chest, Film.place(v.stand(), v.faces(), p[0] * 1.2, rise + high, p[1] * 1.2)) < 1.0) {
                return false;
            }
        }
        return mc.level.getBlockState(net.minecraft.core.BlockPos.containing(Film.place(v.stand(), v.faces(), p[0], rise + 0.6, p[1]))).isAir();
    }

    private static List<String> cast(List<Chair> who) {
        return who.stream().map(c -> dev.halo3mc.client.render3d.Halo3Models.player(c.bot() ? HaloSpartanMode.Appearance.SPARTAN : HaloSpartanMode.appearanceClient(c.id()), true) + " holds " + gun(c.gun()) + " paint " + c.colour()).toList();
    }

    private static String gun(String name) {
        return dev.halo3mc.client.model.HaloModels.entry(name) == null ? "assault_rifle" : name;
    }

    /** They look at each other, and then it begins. */
    private static final String SEVERAL = """
            p1 looks p0
            p0 looks p1
            cut at -1.9 0.85 -6.6 > -0.2 0.95 -6.3 on -0.5 1.15 0.6 mm 44
            fade in 0.35
            +0.5 p0 looks p2
            +0.9 p1 looks freely
            +0.8 p1 holds ready
            +1.3 p2 does no much 0.6
            wait %1$.2f
            """, ALONE = """
            cut medium p0 from -24
            p0 looks at -2 1.7 -9
            +0.35 p0 holds ready
            wait %2$.2f
            fade out 0.25
            wait 0.3
            """, WON = """
            mark sky -2.2 4.4 -3.2
            p1 looks p0
            p2 looks p0
            p3 looks p0
            cut medium p0 from -20 push 0.1
            p0 looks at 0 1.9 -8
            fade in 0.4
            +0.7 p0 holds aim sky
            +0.7 p0 looks sky
            wait 2.5
            cut at 2.4 0.6 -6.2 > 1.5 0.7 -6.5 on -0.4 1.35 0.6 mm 42
            +0.3 p2 does fist
            +0.7 p3 does wave
            +0.9 p0 holds ease
            +1.1 p0 looks p1
            +1.2 p1 does offer to p0
            wait 3.4
            fade out 0.4
            wait 0.45
            """;

    /** All of it, as a scene is written. @param cast who stands there, he himself or the best first */
    static String script(List<String> cast, List<double[]> places, boolean after, double long_) {
        StringBuilder b = new StringBuilder("lamp key at 2.2 3.0 -3.6 rgb 1.5 1.42 1.3 reach 9\nlamp edge at -2.4 2.8 3.4 rgb 0.9 1.1 1.5 reach 8\n");
        for (int i = 0; i < cast.size(); i++) {
            b.append("cast p").append(i).append(' ').append(cast.get(i)).append('\n');
        }
        for (int i = 0; i < cast.size(); i++) {
            b.append(String.format(Locale.ROOT, "p%d at %.2f %.2f facing 0\n", i, places.get(i)[0], places.get(i)[1]));
        }
        boolean several = cast.size() > 1;
        String text = after ? WON : String.format(Locale.ROOT, several ? SEVERAL + ALONE : "fade in 0.35\n" + ALONE, long_ * 0.5, several ? long_ * 0.5 - 0.3 : long_ - 0.3);
        return b + only(text, cast.size());
    }

    /** Without what those do who are not there. */
    private static String only(String text, int many) {
        return text.lines().filter(l -> java.util.stream.IntStream.range(many, PLACES.length).noneMatch(i -> l.contains("p" + i))).collect(java.util.stream.Collectors.joining("\n"));
    }

    // ------------------------------------------------------------------ the camera

    @Override
    public Pose camera() {
        if (seen != Pictures.number() || pose == null) {
            seen = Pictures.number();
            Film.frame();
            wide = film.eye(at, turn);
            pose = new Pose(film.origin().add(at.x, at.y, at.z), new Quaternionf(turn));
        }
        return pose;
    }

    @Override
    public float fov() {
        camera(); // the game asks for this first
        return wide;
    }

    @Override
    public float fovScale() {
        return 1.0f;
    }
}
