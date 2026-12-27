package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Magazine;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloMotions.Mark;
import dev.halo3mc.motion.HaloMotions.Motion;

/** How long hands take over things, as the animations made for each gun have it. */
public final class Moves {
    private Moves() {
    }

    /** The graph of the player's own hands with a gun in them; null when it has not been converted. */
    public static HaloMotions hands(Weapon w) {
        var views = w.row.in("player_interface").rows("first_person");
        return views.isEmpty() ? null : HaloMotions.get(views.getFirst().path("first_person_animations"));
    }

    /** @param pair whether there is a gun in either hand, for which every gun has moves of its own */
    private static Motion find(Weapon w, String what, boolean pair) {
        HaloMotions graph = hands(w);
        return graph == null ? null : graph.find("any", pair && graph.holds("any", "dual") ? "dual" : "any", "any", what);
    }

    /** Seconds one of its motions takes, or {@code otherwise} when it has none of that name. */
    public static float seconds(Weapon w, String what, float otherwise) {
        Motion m = find(w, what, false);
        return m == null ? otherwise : m.seconds();
    }

    private static float when(Motion m, Mark mark, float otherwise) {
        if (m != null) {
            for (HaloMotions.Event e : m.events) {
                if (e.mark() == mark) {
                    return e.frame() / HaloMotions.FRAMES_PER_SECOND;
                }
            }
        }
        return otherwise;
    }

    /** When in a motion the thing itself happens: the blow lands, the rounds are in, the grenade is let go. */
    public static float key(Weapon w, String what, float otherwise) {
        return when(find(w, what, false), Mark.KEY, otherwise);
    }

    /** Seconds into a motion from which the hands may do something else already. */
    public static float free(Weapon w, String what, float otherwise) {
        Motion m = find(w, what, false);
        return when(m, Mark.MAY_INTERRUPT, m == null ? otherwise : m.seconds());
    }

    public static String reload(boolean empty) {
        return empty ? "reload_empty" : "reload_full";
    }

    private static Motion reloading(Weapon w, boolean empty, boolean pair) {
        Motion m = find(w, reload(empty), pair);
        return m != null ? m : find(w, reload(!empty), pair);
    }

    /** Seconds until the gun can be fired again after a reload. */
    public static float reloadSeconds(Weapon w, boolean empty, boolean pair) {
        Magazine mag = w.magazine();
        Motion m = reloading(w, empty, pair);
        return m == null ? mag != null && mag.reloadSeconds > 0.0f ? mag.reloadSeconds : 2.0f : when(m, Mark.MAY_INTERRUPT, m.seconds());
    }

    /** Seconds until the new rounds count; breaking off after that keeps them. */
    public static float roundsIn(Weapon w, boolean empty, boolean pair) {
        float all = reloadSeconds(w, empty, pair);
        return Math.min(when(reloading(w, empty, pair), Mark.KEY, all * 0.7f), all);
    }

    /** What guns loaded one by one call putting in the next round. */
    public static final String[] ONE_ROUND = {"reload_continue", "reload_continue_full", "reload_continue_empty"};

    private static Motion oneMore(Weapon w) {
        Motion m = null;
        for (int i = 0; i < ONE_ROUND.length && m == null; i++) {
            m = find(w, ONE_ROUND[i], false);
        }
        return m;
    }

    /** Seconds each round takes in a gun loaded one by one. */
    public static float oneRound(Weapon w) {
        Magazine mag = w.magazine();
        Motion m = oneMore(w);
        return m != null ? m.seconds() : mag == null || mag.reloadSeconds <= 0.0f ? 0.5f : mag.reloadSeconds;
    }

    /** Seconds into that until the round is in. */
    public static float oneRoundIn(Weapon w) {
        return when(oneMore(w), Mark.KEY, oneRound(w) * 0.8f);
    }
}
