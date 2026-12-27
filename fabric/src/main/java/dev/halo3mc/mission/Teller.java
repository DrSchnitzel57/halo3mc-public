package dev.halo3mc.mission;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.halo3mc.mission.Script.Node;
import dev.halo3mc.mission.Script.One;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Tells the story of a level: runs its scripts, many of them side by side, each until it wants to wait. It can be asked at
 * any time how far it is and go on from there another day.
 *
 * <p>What a script knows is a number, whether something is so, a word (the name of whatever is meant), somebody in the
 * world by his {@link UUID}, or a list of those.</p>
 */
final class Teller {
    /** Halo's time in ours. */
    private static final double TICKS = 20.0 / 30.0;
    /** So much is done of one script at once; one that does more never waits. */
    private static final int MOST = 20_000;
    /** A word was not done yet: it is asked again in the next tick. */
    static final Object AGAIN = new Object();

    /** What the scripts can do in the world. */
    interface World {
        /**
         * Does something, or finds something out.
         *
         * @param told what it is told
         * @param by   who does it, when somebody follows a script of his own; else null
         * @param in   the script that wants it
         * @param since ticks since it was first asked to do just this
         * @return what is so then, {@link #AGAIN}, or null for nothing
         */
        Object call(String word, List<Object> told, UUID by, String in, long since);

        /** A script went wrong. */
        void broken(String script, RuntimeException why);
    }

    /** Something half done. */
    private static final class Frame {
        final Node node;
        /** The script this is the body of, or null. */
        final One of;
        int at;
        final List<Object> got = new ArrayList<>();
        /** What the script was told. */
        Map<String, Object> knows;
        /** In which order things are done that are done in any order. */
        int[] order;
        /** When it was asked first to do what it is still doing. */
        long since = -1;

        Frame(Node node, One of) {
            this.node = node;
            this.of = of;
        }

        List<Node> parts() {
            return of != null ? of.body() : node.all;
        }
    }

    /** One script that is under way. */
    private final class Thread {
        final String name;
        final UUID by;
        final Deque<Frame> stack = new ArrayDeque<>();
        /** Does nothing before that. */
        double wakes;
        boolean over;

        Thread(String name, UUID by) {
            this.name = name;
            this.by = by;
        }
    }

    private final Script script;
    private final World world;
    private final Random random;
    private final Map<String, Object> globals = new HashMap<>();
    private final Map<String, Thread> going = new LinkedHashMap<>();
    private final Map<UUID, Thread> acting = new LinkedHashMap<>();
    /** Those that have been woken once do not start again. */
    private final Set<String> woken = new HashSet<>();
    private long now;
    /** What the last thing that was finished came to. */
    private Object result;

    Teller(Script script, World world, long seed) {
        this.script = script;
        this.world = world;
        random = new Random(seed);
        globals.put("global_playtest_mode", false); // the makers' own: a button to press at the end
        script.globals.forEach((name, node) -> globals.put(name, ask(node)));
        for (One one : script.all.values()) {
            if (one.kind() == Script.Kind.STARTUP || one.kind() == Script.Kind.CONTINUOUS) {
                wake(one.name());
            }
        }
    }

    // ------------------------------------------------------------------ from outside

    /** What the scripts are waiting for just now, by the name of each; for tests, which see to it that it comes about. */
    Map<String, Node> waits() {
        Map<String, Node> out = new LinkedHashMap<>();
        for (Thread t : going.values()) {
            for (Frame f : t.stack) {
                if (f.of == null && f.node.head().equals("sleep_until")) {
                    out.put(t.name, f.parts().get(1));
                    break;
                }
            }
        }
        return out;
    }

    void tick() {
        now++;
        for (Thread t : List.copyOf(going.values())) {
            run(t);
            if (t.over && going.get(t.name) == t) {
                going.remove(t.name);
                One one = script.all.get(t.name);
                if (one != null && one.kind() == Script.Kind.CONTINUOUS) {
                    woken.remove(t.name);
                    wake(t.name);
                }
            }
        }
        for (Map.Entry<UUID, Thread> e : List.copyOf(acting.entrySet())) {
            run(e.getValue());
            if (e.getValue().over) {
                acting.remove(e.getKey(), e.getValue());
            }
        }
    }

    /** Starts one that waits to be started. */
    void wake(String name) {
        One one = script.all.get(name);
        if (one != null && woken.add(name)) {
            Thread t = new Thread(name, null);
            t.stack.push(new Frame(null, one));
            going.put(name, t);
        }
    }

    /** Ends one for good. */
    void end(String name) {
        Thread t = going.remove(name);
        if (t != null) {
            t.over = true;
        }
        woken.add(name);
    }

    /** Has somebody follow a script instead of his own head, and drop the one he follows. */
    void act(UUID who, String name) {
        drop(who);
        One one = script.all.get(name);
        if (one != null) {
            Thread t = new Thread(name, who);
            t.stack.push(new Frame(null, one));
            acting.put(who, t);
        }
    }

    void drop(UUID who) {
        Thread t = acting.remove(who);
        if (t != null) {
            t.over = true;
        }
    }

    /** The script somebody follows, or null. */
    String acts(UUID who) {
        Thread t = acting.get(who);
        return t == null ? null : t.name;
    }

    /** Finds something out at once; what would have to wait for that comes to nothing. */
    Object ask(Node node) {
        Thread t = new Thread("", null);
        try {
            Object known = plain(node, t);
            if (node.all == null) {
                return known;
            }
            result = null;
            t.stack.push(new Frame(node, null));
            run(t);
            return t.over ? result : null;
        } finally {
            t.over = true;
        }
    }

    boolean so(Node node) {
        return truth(ask(node));
    }

    Set<String> going() {
        return going.keySet();
    }

    Object known(String global) {
        return globals.get(global);
    }

    void know(String global, Object value) {
        globals.put(global, value);
    }

    boolean has(String name) {
        return script.all.containsKey(name);
    }

    // ------------------------------------------------------------------ one of them

    private void run(Thread t) {
        if (t.over || t.wakes > now) {
            return;
        }
        try {
            for (int i = 0; !t.over && !t.stack.isEmpty() && t.wakes <= now; i++) {
                if (i > MOST) {
                    t.wakes = now + 1;
                    return;
                }
                step(t);
            }
            t.over |= t.stack.isEmpty();
        } catch (RuntimeException e) {
            t.over = true;
            world.broken(t.name, e);
        }
    }

    /** What is meant by something that takes no doing: a number, something known, a word. */
    private Object plain(Node n, Thread t) {
        if (n.value != null) {
            return n.value;
        }
        if (n.word == null) {
            return null;
        }
        for (Frame f : t.stack) {
            if (f.knows != null) {
                if (f.knows.containsKey(n.word)) {
                    return f.knows.get(n.word);
                }
                break;
            }
        }
        if (globals.containsKey(n.word)) {
            return globals.get(n.word);
        }
        return n.word.equals("none") ? null : n.word;
    }

    /** Has one more part of a frame worked out. */
    private void part(Thread t, Frame f, Node n) {
        f.at++;
        if (n.all == null) {
            f.got.add(plain(n, t));
        } else {
            t.stack.push(new Frame(n, null));
        }
    }

    private void done(Thread t, Object value) {
        t.stack.pop();
        result = value;
        if (!t.stack.isEmpty()) {
            t.stack.peek().got.add(value);
        }
    }

    private static Object last(List<Object> got) {
        return got.isEmpty() ? null : got.getLast();
    }

    private void step(Thread t) {
        Frame f = t.stack.peek();
        List<Node> parts = f.parts();
        if (f.of != null) {
            if (f.at < parts.size()) {
                part(t, f, parts.get(f.at));
            } else {
                done(t, last(f.got));
            }
            return;
        }
        if (parts.isEmpty()) {
            done(t, null);
            return;
        }
        int size = parts.size();
        switch (f.node.head()) {
            case "begin" -> {
                if (f.at + 1 < size) {
                    part(t, f, parts.get(f.at + 1));
                } else {
                    done(t, last(f.got));
                }
            }
            case "begin_random" -> {
                if (f.order == null) {
                    List<Integer> order = new ArrayList<>();
                    for (int i = 1; i < size; i++) {
                        order.add(i);
                    }
                    Collections.shuffle(order, random);
                    f.order = order.stream().mapToInt(Integer::intValue).toArray();
                }
                if (f.at < f.order.length) {
                    part(t, f, parts.get(f.order[f.at]));
                } else {
                    done(t, last(f.got));
                }
            }
            case "if" -> {
                if (f.at == 0) {
                    part(t, f, parts.get(1));
                } else if (f.got.size() == 1) {
                    int then = truth(f.got.getFirst()) ? 2 : 3;
                    if (then < size) {
                        part(t, f, parts.get(then));
                    } else {
                        done(t, null);
                    }
                } else {
                    done(t, last(f.got));
                }
            }
            case "cond" -> {
                // Each part is a list: what has to be so, and what is done then.
                if (f.order == null) {
                    f.order = new int[] {1, 0};
                }
                if (f.order[0] >= size) {
                    done(t, null);
                    return;
                }
                List<Node> one = parts.get(f.order[0]).all;
                if (f.order[1] == 0) {
                    f.order[1] = 1;
                    f.got.clear();
                    part(t, f, one.getFirst());
                } else if (f.order[1] == 1 && !truth(last(f.got))) {
                    f.order[0]++;
                    f.order[1] = 0;
                } else if (f.order[1] < one.size()) {
                    part(t, f, one.get(f.order[1]++));
                } else {
                    done(t, last(f.got));
                }
            }
            case "and", "or" -> {
                boolean all = f.node.head().equals("and");
                if (!f.got.isEmpty() && truth(last(f.got)) != all) {
                    done(t, !all);
                } else if (f.at + 1 < size) {
                    part(t, f, parts.get(f.at + 1));
                } else {
                    done(t, all);
                }
            }
            case "set" -> {
                if (f.at == 0) {
                    part(t, f, parts.get(2));
                } else {
                    globals.put(parts.get(1).word, last(f.got));
                    done(t, last(f.got));
                }
            }
            case "sleep" -> {
                if (f.at == 0) {
                    part(t, f, parts.get(1));
                } else if (f.since < 0) {
                    f.since = now;
                    // (sleep n other) puts another one to sleep.
                    Thread who = size > 2 && going.containsKey(parts.get(2).word) ? going.get(parts.get(2).word) : t;
                    who.wakes = Math.max(who.wakes, now + Math.max(1.0, number(f.got.getFirst()) * TICKS));
                } else {
                    done(t, null);
                }
            }
            case "sleep_forever" -> {
                if (size > 1) {
                    end(parts.get(1).word);
                    done(t, null);
                } else {
                    t.wakes = Double.MAX_VALUE;
                }
            }
            case "sleep_until" -> {
                // What has to be so, how often to look, and how long to wait at most.
                if (f.since < 0) {
                    f.since = now;
                }
                if (f.order == null) {
                    f.order = new int[] {0};
                    for (int i = 2; i < size; i++) {
                        if (parts.get(i).all != null) {
                            t.stack.push(new Frame(parts.get(i), null));
                            return;
                        }
                    }
                }
                if (f.order[0] == 0) {
                    f.order[0] = 1;
                    f.got.clear();
                    part(t, f, parts.get(1));
                    return;
                }
                double every = (size > 2 ? number(plain(parts.get(2), t)) : 30.0) * TICKS;
                double most = size > 3 ? number(parts.get(3).all == null ? plain(parts.get(3), t) : ask(parts.get(3))) * TICKS : Double.MAX_VALUE;
                boolean so = truth(last(f.got));
                if (so || now - f.since >= most) {
                    done(t, so);
                } else {
                    f.order[0] = 0;
                    t.wakes = now + Math.max(1.0, every);
                }
            }
            case "wake" -> {
                wake(parts.get(1).word);
                done(t, null);
            }
            default -> {
                if (f.at + 1 < size) {
                    part(t, f, parts.get(f.at + 1));
                    return;
                }
                One own = script.all.get(f.node.head());
                if (own != null) {
                    List<Object> told = f.got;
                    t.stack.pop();
                    Frame in = new Frame(null, own);
                    in.knows = new HashMap<>();
                    for (int i = 0; i < own.takes().size(); i++) {
                        in.knows.put(own.takes().get(i), i < told.size() ? told.get(i) : null);
                    }
                    t.stack.push(in);
                    return;
                }
                if (f.since < 0) {
                    f.since = now;
                }
                Object value = sum(f.node.head(), f.got);
                if (value == null) {
                    value = world.call(f.node.head(), f.got, t.by, t.name, now - f.since);
                }
                if (value == AGAIN) {
                    t.wakes = now + 1;
                } else if (!t.over) {
                    done(t, value);
                }
            }
        }
    }

    /** Sums and comparisons; null for anything else. */
    private Object sum(String word, List<Object> a) {
        return switch (word) {
            case "+" -> a.stream().mapToDouble(Teller::number).sum();
            case "-" -> number(a.get(0)) - (a.size() > 1 ? number(a.get(1)) : 0.0);
            case "*" -> a.stream().mapToDouble(Teller::number).reduce(1.0, (x, y) -> x * y);
            case "/" -> number(a.get(1)) == 0.0 ? 0.0 : number(a.get(0)) / number(a.get(1));
            case "=" -> same(a.get(0), a.get(1));
            case "!=" -> !same(a.get(0), a.get(1));
            case "<" -> number(a.get(0)) < number(a.get(1));
            case ">" -> number(a.get(0)) > number(a.get(1));
            case "<=" -> number(a.get(0)) <= number(a.get(1));
            case ">=" -> number(a.get(0)) >= number(a.get(1));
            case "not" -> !truth(a.getFirst());
            case "min" -> a.stream().mapToDouble(Teller::number).min().orElse(0.0);
            case "max" -> a.stream().mapToDouble(Teller::number).max().orElse(0.0);
            case "random_range" -> (double) random.nextInt((int) number(a.get(0)), Math.max((int) number(a.get(1)), (int) number(a.get(0)) + 1));
            case "real_random_range" -> number(a.get(0)) + (number(a.get(1)) - number(a.get(0))) * random.nextDouble();
            default -> null;
        };
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof Boolean || b instanceof Boolean) {
            return truth(a) == truth(b);
        }
        if (a instanceof Double || b instanceof Double) {
            return number(a) == number(b);
        }
        return java.util.Objects.equals(a, b);
    }

    static boolean truth(Object value) {
        return value instanceof Boolean b ? b : value instanceof Double d ? d != 0.0 : value instanceof List<?> l ? !l.isEmpty() : value != null;
    }

    static double number(Object value) {
        return value instanceof Double d ? d : value instanceof Boolean b ? b ? 1.0 : 0.0 : value instanceof String s ? hard(s) : 0.0;
    }

    /** Halo's words for how hard it is count as well. */
    private static double hard(String word) {
        return switch (word) {
            case "normal" -> 1.0;
            case "heroic" -> 2.0;
            case "legendary" -> 3.0;
            default -> 0.0;
        };
    }

    // ------------------------------------------------------------------ keeping it

    JsonObject kept() {
        JsonObject out = new JsonObject();
        out.addProperty("version", script.version);
        out.addProperty("now", now);
        JsonObject known = new JsonObject();
        globals.forEach((name, value) -> known.add(name, kept(value)));
        out.add("globals", known);
        JsonArray names = new JsonArray();
        woken.forEach(names::add);
        out.add("woken", names);
        JsonArray threads = new JsonArray();
        going.values().forEach(t -> threads.add(kept(t)));
        acting.values().forEach(t -> threads.add(kept(t)));
        out.add("going", threads);
        return out;
    }

    private JsonObject kept(Thread t) {
        JsonObject out = new JsonObject();
        out.addProperty("name", t.name);
        if (t.by != null) {
            out.addProperty("by", t.by.toString());
        }
        out.addProperty("wakes", Math.min(t.wakes, 1.0e18));
        JsonArray stack = new JsonArray();
        t.stack.descendingIterator().forEachRemaining(f -> {
            JsonObject o = new JsonObject();
            if (f.of != null) {
                o.addProperty("of", f.of.name());
            } else {
                o.addProperty("node", f.node.id);
            }
            o.addProperty("at", f.at);
            o.addProperty("since", f.since);
            o.add("got", kept(f.got));
            if (f.knows != null) {
                JsonObject knows = new JsonObject();
                f.knows.forEach((name, value) -> knows.add(name, kept(value)));
                o.add("knows", knows);
            }
            if (f.order != null) {
                JsonArray order = new JsonArray();
                for (int i : f.order) {
                    order.add(i);
                }
                o.add("order", order);
            }
            stack.add(o);
        });
        out.add("stack", stack);
        return out;
    }

    private static JsonElement kept(Object value) {
        return switch (value) {
            case null -> JsonNull.INSTANCE;
            case Boolean b -> new JsonPrimitive(b);
            case Double d -> new JsonPrimitive(d);
            case UUID id -> new JsonPrimitive("#" + id);
            case List<?> l -> {
                JsonArray a = new JsonArray();
                l.forEach(v -> a.add(kept(v)));
                yield a;
            }
            default -> new JsonPrimitive("'" + value);
        };
    }

    private static Object found(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (e.isJsonArray()) {
            List<Object> out = new ArrayList<>();
            e.getAsJsonArray().forEach(v -> out.add(found(v)));
            return out;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return p.getAsBoolean();
        }
        if (p.isNumber()) {
            return p.getAsDouble();
        }
        String s = p.getAsString();
        return s.startsWith("#") ? UUID.fromString(s.substring(1)) : s.substring(1);
    }

    /** Goes on from where it was. @return false when it was about other scripts */
    @SuppressWarnings("unchecked")
    boolean resume(JsonObject from) {
        if (from.get("version").getAsInt() != script.version) {
            return false;
        }
        now = from.get("now").getAsLong();
        globals.clear();
        from.getAsJsonObject("globals").entrySet().forEach(e -> globals.put(e.getKey(), found(e.getValue())));
        woken.clear();
        from.getAsJsonArray("woken").forEach(e -> woken.add(e.getAsString()));
        going.clear();
        acting.clear();
        for (JsonElement e : from.getAsJsonArray("going")) {
            JsonObject o = e.getAsJsonObject();
            UUID by = o.has("by") ? UUID.fromString(o.get("by").getAsString()) : null;
            Thread t = new Thread(o.get("name").getAsString(), by);
            t.wakes = o.get("wakes").getAsDouble();
            for (JsonElement s : o.getAsJsonArray("stack")) {
                JsonObject one = s.getAsJsonObject();
                Frame f = one.has("of") ? new Frame(null, script.all.get(one.get("of").getAsString())) : new Frame(script.nodes.get(one.get("node").getAsInt()), null);
                if (f.of == null && f.node == null) {
                    return false;
                }
                f.at = one.get("at").getAsInt();
                f.since = one.get("since").getAsLong();
                f.got.addAll((List<Object>) found(one.get("got")));
                if (one.has("knows")) {
                    f.knows = new HashMap<>();
                    one.getAsJsonObject("knows").entrySet().forEach(k -> f.knows.put(k.getKey(), found(k.getValue())));
                }
                if (one.has("order")) {
                    f.order = one.getAsJsonArray("order").asList().stream().mapToInt(JsonElement::getAsInt).toArray();
                }
                t.stack.push(f);
            }
            if (by == null) {
                going.put(t.name, t);
            } else {
                acting.put(by, t);
            }
        }
        return true;
    }
}
