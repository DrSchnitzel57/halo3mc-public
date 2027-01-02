package dev.halo3mc.client.film.act;

import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloMotions.Motion;
import dev.halo3mc.motion.HaloPose;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What a body does with itself while nobody tells it anything: how it stands, shifts its weight, looks its rifle over. Somebody whose every joint is
 * made up is stiff, so these are the small moves that the people of Halo have in ordinary play; {@code films/ways.txt} says which.
 */
final class Ways {
    /** @param a the picture from which on he stays in it, or -1 for a move that is over when it is over; @param b up to which; @param round whether it goes round */
    record Clip(Motion motion, int a, int b, boolean round) {
        double in() {
            return round || a < 0 ? 0.0 : a / FRAMES;
        }

        double out() {
            return round || a < 0 ? 0.0 : (motion.frames - 1 - b) / FRAMES;
        }

        /** One time there, in seconds. */
        double once() {
            return round ? motion.frames / FRAMES : a < 0 ? (motion.frames - 1) / FRAMES : (b - a) / FRAMES * 1.35;
        }
    }

    private record Kin(String name, String source) {
    }

    private static final double FRAMES = 30.0, OVER = 0.6;
    private static final Map<String, Kin> WHO = new HashMap<>();
    /** By name, class and what it is for. */
    private static final Map<String, List<String>> LINES = new HashMap<>();

    static {
        try (var in = new BufferedReader(new InputStreamReader(Objects.requireNonNull(Ways.class.getResourceAsStream("/halo3mc/films/ways.txt")), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] w = line.strip().split("\\s+");
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                if (w[0].equals("who")) {
                    WHO.put(w[1], new Kin(w[2], w[3]));
                    continue;
                }
                for (String name : w[0].split(",")) {
                    LINES.put(name + " " + w[1] + " " + w[2], List.of(w).subList(3, w.length));
                }
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Which graph the small moves of somebody who plays this one are in; "" for none. */
    static String source(String graph) {
        Kin k = WHO.get(graph);
        return k == null ? "" : k.source;
    }

    private final String name;
    private final HaloMotions graph;
    private final int seed;
    private final Map<String, Motion> does = new HashMap<>();
    private final Map<String, List<Stretch>> flows = new HashMap<>();

    Ways(String graph, HaloMotions moves, int seed) {
        this.name = WHO.get(graph).name;
        this.graph = moves;
        this.seed = seed;
    }

    /** The move that stands for a gesture of the script, or null when there is none and his arm has to be led. */
    Motion does(String what, String held) {
        return does.computeIfAbsent(held + " " + what, k -> {
            List<String> named = LINES.get(name + " " + k);
            return named == null ? null : graph.named(named.getFirst());
        });
    }

    private List<Clip> clips(String held, String what) {
        List<Clip> out = new ArrayList<>();
        for (String s : LINES.getOrDefault(name + " " + held + " " + what, List.of())) {
            int cut = s.indexOf('@');
            Motion m = graph.named(cut < 0 ? s : s.substring(0, cut));
            if (m == null) {
                continue;
            }
            String[] part = cut < 0 || cut == s.length() - 1 ? null : s.substring(cut + 1).split("-");
            out.add(part == null ? new Clip(m, cut < 0 ? -1 : 0, m.frames - 1, cut >= 0)
                    : new Clip(m, Integer.parseInt(part[0]), Math.min(Integer.parseInt(part[1]), m.frames - 1), false));
        }
        return out;
    }

    /** One of them from a moment on. @param stays how often he goes through the middle of it */
    private record Stretch(double from, double to, Clip clip, int stays) {
        float frame(double t) {
            double x = Math.clamp(t - from, 0.0, to - from);
            Clip c = clip;
            if (c.round) {
                return HaloPose.loop(c.motion, x);
            }
            if (c.a < 0 || x < c.in()) {
                return (float) (x * FRAMES);
            }
            double there = x - c.in(), long_ = stays * c.once();
            return (float) (there < long_ ? c.a + (c.b - c.a) * (0.5 - 0.5 * Math.cos(Math.PI * there / c.once())) : c.b + (there - long_) * FRAMES);
        }
    }

    /** Whether he knows how to stand with that in his hands. */
    boolean stands(String held) {
        return !flow(held, 0.0).isEmpty();
    }

    /** Has a pose be how he stands at a moment of the scene. @param other is written over */
    void at(HaloPose pose, HaloPose other, String held, double t) {
        List<Stretch> all = flow(held, t);
        Stretch now = all.getFirst(), was = null;
        for (Stretch s : all) {
            if (s.from <= t && s.to > s.from) {
                was = now == s ? null : now;
                now = s;
            }
        }
        pose.rest().play(now.clip.motion, now.frame(t));
        float u = (float) ((t - now.from) / OVER);
        if (was != null && u < 1.0f) {
            // They end and begin nearly alike, but nearly is a jerk.
            other.rest().play(was.clip.motion, was.frame(was.to));
            pose.toward(other, 1.0f - u * u * (3.0f - 2.0f * u));
        }
    }

    private List<Stretch> flow(String held, double until) {
        List<Stretch> all = flows.computeIfAbsent(held, h -> new ArrayList<>());
        if (!all.isEmpty() && all.getLast().to > until) {
            return all;
        }
        List<Clip> rest = clips(held, "rest"), now = clips(held, "now");
        if (rest.isEmpty()) {
            return all;
        }
        while (all.isEmpty() || all.getLast().to <= until) {
            int n = all.size();
            double from = n == 0 ? 0.0 : all.getLast().to;
            boolean once = n % 2 == 1 && !now.isEmpty() && Troupe.dice(n, seed + 7) < 0.55f;
            if (n % 2 == 1 && !once) {
                all.add(new Stretch(from, from, rest.getFirst(), 0)); // he goes on as he is
                continue;
            }
            List<Clip> of = once ? now : rest;
            // The first of the list is his own way more often than not.
            float luck = Troupe.dice(n, seed + 3);
            Clip c = of.get(!once && luck < 0.5f ? 0 : (int) (luck * 7919.0f) % of.size());
            if (once) {
                all.add(new Stretch(from, from + c.once(), c, 1));
                continue;
            }
            double wants = 6.0 + 8.0 * Troupe.dice(n, seed + 5);
            int stays = Math.max(1, (int) Math.round(wants / c.once()));
            stays += c.round || stays % 2 == 1 ? 0 : 1; // it has to end where the way out begins
            double first = n == 0 ? c.in() : 0.0; // he stands there already when the scene begins
            all.add(new Stretch(from - first, from - first + c.in() + stays * c.once() + c.out(), c, stays));
        }
        return all;
    }
}
