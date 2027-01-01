package dev.halo3mc.client.film.act;

import java.util.Map;
import org.joml.Vector3f;

/**
 * What hands and heads do while people talk. None of it is anybody's recorded performance: each is a few places for a wrist, counted in lengths of his own arm
 * from his own shoulder, so a grunt points as well as a brute does.
 *
 * @param seconds how long it goes on, @param open how far the hand opens, 2 for only the first finger; @param both whether the other arm does the same
 * @param from what the places count from
 */
public record Gesture(String name, float seconds, float open, boolean both, From from, Key... keys) {
    enum From { SHOULDER, HEAD, TARGET }

    /**
     * @param at the share of the gesture at which the wrist is there
     * @param place out to his side, up, ahead; @param fingers which way they go, @param palm and which way it looks, by the same three
     */
    record Key(float at, Vector3f place, Vector3f fingers, Vector3f palm) {
        Key(double at, double out, double up, double ahead, double fo, double fu, double fa, double po, double pu, double pa) {
            this((float) at, new Vector3f((float) out, (float) up, (float) ahead), new Vector3f((float) fo, (float) fu, (float) fa), new Vector3f((float) po, (float) pu, (float) pa));
        }
    }

    private static final Map<String, Gesture> ALL = new java.util.HashMap<>();

    static {
        // Small ones that go with the words.
        put(new Gesture("beat", 1.15f, 0.8f, false, From.SHOULDER, new Key(0.0, 0.10, -0.62, 0.48, -0.2, 0.3, 1, -0.7, 0.4, 0), new Key(0.32, 0.12, -0.50, 0.58, -0.1, 0.45, 1, -0.6, 0.6, 0),
                new Key(0.52, 0.16, -0.64, 0.62, 0.0, 0.1, 1, -0.5, 0.7, 0), new Key(1.0, 0.14, -0.62, 0.52, -0.1, 0.1, 1, -0.6, 0.5, 0)));
        put(new Gesture("open", 1.9f, 1.0f, false, From.SHOULDER, new Key(0.0, 0.02, -0.55, 0.45, -0.4, 0.3, 1, -0.5, 0.7, 0), new Key(0.35, 0.34, -0.42, 0.62, 0.45, 0.2, 1, -0.1, 1, -0.2),
                new Key(1.0, 0.36, -0.46, 0.60, 0.5, 0.1, 1, -0.1, 1, -0.2)));
        put(new Gesture("sweep", 1.9f, 0.9f, false, From.SHOULDER, new Key(0.0, -0.35, -0.38, 0.55, -0.6, 0.2, 0.8, 0.1, -0.6, 0.6), new Key(0.3, -0.15, -0.28, 0.72, -0.2, 0.2, 1, 0.2, -0.7, 0.5),
                new Key(0.8, 0.62, -0.30, 0.60, 0.9, 0.1, 0.6, 0.0, -0.8, 0.5), new Key(1.0, 0.66, -0.34, 0.55, 1, 0.0, 0.5, 0.0, -0.8, 0.5)));
        put(new Gesture("no", 1.1f, 0.9f, false, From.SHOULDER, new Key(0.0, -0.10, -0.42, 0.55, -0.5, 0.5, 0.8, 0.2, -0.5, 0.8), new Key(0.3, -0.22, -0.34, 0.60, -0.7, 0.4, 0.7, 0.2, -0.6, 0.7),
                new Key(0.65, 0.34, -0.40, 0.62, 0.6, 0.3, 0.8, 0.0, -0.7, 0.7), new Key(1.0, 0.30, -0.48, 0.55, 0.5, 0.1, 0.9, 0.0, -0.8, 0.5)));
        put(new Gesture("count", 1.5f, 0.0f, false, From.SHOULDER, new Key(0.0, 0.05, -0.40, 0.50, 0.0, 1, 0.3, -0.8, 0, -0.4), new Key(0.4, 0.08, -0.22, 0.55, 0.0, 1, 0.2, -0.7, 0, -0.6),
                new Key(1.0, 0.08, -0.28, 0.55, 0.0, 1, 0.3, -0.7, 0, -0.6)));
        // Those that say something themselves.
        put(new Gesture("point", 2.0f, 2.0f, false, From.TARGET, new Key(0.0, 0, 0, 0.70, 0, 0, 1, -0.6, -0.7, 0), new Key(0.25, 0, 0, 0.94, 0, 0, 1, -0.5, -0.8, 0), new Key(1.0, 0, 0, 0.92, 0, 0, 1, -0.5, -0.8, 0)));
        put(new Gesture("grip", 4.0f, 0.25f, false, From.TARGET, new Key(0.0, 0, -0.1, 0.60, 0, 0.1, 1, 0, -1, 0), new Key(0.25, 0, 0, 0.90, 0, 0.1, 1, 0, -1, 0), new Key(1.0, 0, 0, 0.90, 0, 0.1, 1, 0, -1, 0)));
        put(new Gesture("offer", 2.4f, 1.0f, false, From.TARGET, new Key(0.0, 0, -0.3, 0.55, 0, 0, 1, 0, 1, 0), new Key(0.3, 0, -0.22, 0.78, 0, 0.1, 1, 0, 1, 0), new Key(1.0, 0, -0.24, 0.78, 0, 0.05, 1, 0, 1, 0)));
        put(new Gesture("stop", 1.8f, 1.0f, false, From.SHOULDER, new Key(0.0, 0.0, -0.30, 0.50, 0, 1, 0.3, 0, -0.2, 1), new Key(0.22, 0.04, -0.06, 0.86, 0, 1, 0.1, 0, 0, 1), new Key(1.0, 0.04, -0.08, 0.84, 0, 1, 0.1, 0, 0, 1)));
        put(new Gesture("shrug", 1.6f, 1.0f, true, From.SHOULDER, new Key(0.0, 0.16, -0.66, 0.42, 0.3, 0.0, 1, -0.4, 0.8, 0), new Key(0.35, 0.40, -0.50, 0.44, 0.8, 0.2, 0.7, 0.0, 1, 0.2), new Key(1.0, 0.36, -0.54, 0.44, 0.7, 0.1, 0.8, 0.0, 1, 0.2)));
        put(new Gesture("fist", 1.7f, 0.0f, false, From.SHOULDER, new Key(0.0, 0.05, -0.45, 0.45, 0, 1, 0.4, -1, 0, 0), new Key(0.3, 0.10, -0.12, 0.52, 0, 1, 0.1, -1, 0, -0.2), new Key(0.5, 0.10, -0.20, 0.56, 0, 1, 0.3, -1, 0, -0.2),
                new Key(1.0, 0.10, -0.16, 0.54, 0, 1, 0.2, -1, 0, -0.2)));
        put(new Gesture("heart", 2.2f, 0.7f, false, From.SHOULDER, new Key(0.0, -0.15, -0.50, 0.40, -1, 0.3, 0.2, 0, 0, -1), new Key(0.3, -0.34, -0.26, 0.30, -1, 0.25, 0.0, 0, 0, -1), new Key(1.0, -0.34, -0.27, 0.30, -1, 0.25, 0.0, 0, 0, -1)));
        put(new Gesture("hip", 4.0f, 0.3f, false, From.SHOULDER, new Key(0.0, 0.25, -0.80, 0.10, 0, -1, 0.3, -1, 0, 0), new Key(0.2, 0.26, -0.70, 0.02, -0.6, -0.4, 0.7, -0.7, 0, -0.6), new Key(1.0, 0.26, -0.70, 0.02, -0.6, -0.4, 0.7, -0.7, 0, -0.6)));
        put(new Gesture("fold", 5.0f, 0.4f, true, From.SHOULDER, new Key(0.0, 0.0, -0.60, 0.42, -0.5, 0.3, 0.8, -0.4, 0, -0.9), new Key(0.18, -0.46, -0.44, 0.34, -1, 0.15, 0.0, 0, 0, -1), new Key(1.0, -0.46, -0.44, 0.34, -1, 0.15, 0.0, 0, 0, -1)));
        put(new Gesture("lap", 8.0f, 0.5f, true, From.SHOULDER, new Key(0.0, 0.06, -0.80, 0.36, -0.1, -0.4, 1, 0, -1, 0.1), new Key(1.0, 0.06, -0.80, 0.36, -0.1, -0.4, 1, 0, -1, 0.1)));
        put(new Gesture("wave", 1.9f, 1.0f, false, From.SHOULDER, new Key(0.0, 0.30, -0.20, 0.40, 0.1, 1, 0.1, 0, 0, 1), new Key(0.25, 0.42, 0.36, 0.34, 0.2, 1, 0, 0, 0, 1), new Key(0.5, 0.22, 0.38, 0.38, -0.3, 1, 0, 0, 0, 1),
                new Key(0.75, 0.44, 0.36, 0.34, 0.3, 1, 0, 0, 0, 1), new Key(1.0, 0.30, 0.30, 0.38, 0, 1, 0, 0, 0, 1)));
        put(new Gesture("salute", 2.0f, 1.0f, false, From.HEAD, new Key(0.0, 0.42, -0.30, 0.42, -0.6, 0.6, 0.1, 0, -0.8, 0.4), new Key(0.25, 0.25, 0.10, 0.24, -0.95, 0.35, 0.05, 0, -0.75, 0.6), new Key(0.8, 0.25, 0.10, 0.24, -0.95, 0.35, 0.05, 0, -0.75, 0.6),
                new Key(1.0, 0.36, -0.10, 0.42, -0.5, 0.5, 0.5, 0, -0.8, 0.5)));
        put(new Gesture("radio", 2.8f, 0.5f, false, From.HEAD, new Key(0.0, 0.40, -0.30, 0.25, -0.5, 0.8, 0, -0.8, 0, -0.4), new Key(0.2, 0.27, -0.06, 0.05, -0.45, 0.85, 0.0, -1, 0, 0), new Key(1.0, 0.27, -0.06, 0.05, -0.45, 0.85, 0.0, -1, 0, 0)));
        put(new Gesture("chin", 3.0f, 0.3f, false, From.HEAD, new Key(0.0, 0.20, -0.50, 0.35, -0.4, 0.8, 0.0, -0.3, 0, -1), new Key(0.25, 0.06, -0.24, 0.26, -0.5, 0.8, 0.0, 0, 0, -1), new Key(1.0, 0.06, -0.24, 0.26, -0.5, 0.8, 0.0, 0, 0, -1)));
    }

    private static void put(Gesture g) {
        ALL.put(g.name(), g);
    }

    /** @return null when nobody knows such a one */
    public static Gesture named(String name) {
        return ALL.get(name);
    }

    public static java.util.Set<String> names() {
        return ALL.keySet();
    }

    /** Where the hand is at a share of it, without a corner anywhere. */
    void at(float u, Vector3f place, Vector3f fingers, Vector3f palm) {
        int i = 0;
        while (i < keys.length - 2 && u >= keys[i + 1].at()) {
            i++;
        }
        Key a = keys[i], b = keys[Math.min(i + 1, keys.length - 1)];
        float s = b.at() <= a.at() ? 1.0f : Math.clamp((u - a.at()) / (b.at() - a.at()), 0.0f, 1.0f);
        s = s * s * (3.0f - 2.0f * s);
        a.place().lerp(b.place(), s, place);
        a.fingers().lerp(b.fingers(), s, fingers);
        a.palm().lerp(b.palm(), s, palm);
    }
}
