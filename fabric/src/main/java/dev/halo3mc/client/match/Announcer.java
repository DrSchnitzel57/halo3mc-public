package dev.halo3mc.client.match;

import dev.halo3mc.client.couch.Seats;
import dev.halo3mc.client.sound.HaloSound;
import java.util.ArrayDeque;
import java.util.Deque;

/** Halo's announcer: he says one thing after the other, and not more than anybody can still follow. */
final class Announcer {
    private static final int MOST = 5;

    private static final Deque<String> LINES = new ArrayDeque<>();
    private static long busy;
    /** What was last asked for, by whom and when: a game that begins is told to everybody on a couch. */
    private static String asked = "";
    private static int by;
    private static long when;

    private Announcer() {
    }

    static void say(String sound) {
        String path = sound.endsWith(".sound") ? sound.substring(0, sound.length() - 6) : sound;
        if (!path.contains("/dialog/")) {
            HaloSound.ui(path);
            return;
        }
        long now = System.nanoTime();
        boolean told = path.equals(asked) && by != Seats.turn() && now - when < 1_000_000_000L;
        asked = path;
        by = Seats.turn();
        when = now;
        if (told || LINES.contains(path)) {
            return;
        }
        if (LINES.size() >= MOST) {
            LINES.removeFirst();
        }
        LINES.add(path);
        tick();
    }

    static void tick() {
        long now = System.nanoTime();
        if (LINES.isEmpty() || now < busy) {
            return;
        }
        String next = LINES.removeFirst();
        HaloSound.ui(next);
        busy = now + (long) (Math.max(0.6f, HaloSound.seconds(next)) * 1.0e9f);
    }

    static void clear() {
        LINES.clear();
        busy = 0;
    }
}
