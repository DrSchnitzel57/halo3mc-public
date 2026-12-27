package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Barrel;
import dev.halo3mc.arms.Arms.Magazine;
import dev.halo3mc.arms.Arms.Trigger;
import dev.halo3mc.arms.Arms.Weapon;
import java.util.random.RandomGenerator;

/**
 * One gun and what goes on inside it: triggers, barrels, charge, heat, rounds and battery, running on real time.
 * A player's own game pulls the trigger on this, so that it answers at once; the server keeps another one to
 * see that the rounds were there. Whatever fires by itself has only the server's.
 */
public final class Gun {
    /** What the gun does to whoever holds it. */
    public interface Hand {
        /**
         * A shot leaves.
         *
         * @param ago    seconds before the end of the step it left
         * @param worked how far off the barrel has strayed by firing, 0 to 1
         * @param run    how many shots this barrel has fired without a break, this one included
         * @param opens  whether it starts a burst
         */
        void shot(int barrel, float ago, float worked, int run, boolean opens);

        /** The trigger was pulled for nothing. */
        default void empty(int barrel) {
        }

        /** A dying battery let it down. */
        default void misfire(int barrel) {
        }

        default void overheated() {
        }

        default void cooled() {
        }
    }

    /** One barrel at work. */
    private static final class Work {
        /** Seconds until the next shot of a burst. */
        float wait;
        /** Shots of the burst still to come. */
        int burst;
        float rest;
        float spin;
        float strayed;
        float glow;
        float eject;
        int run;
        boolean firing;
        boolean opened;
    }

    /** The longest slice of time it thinks in. */
    private static final float SLICE = 1.0f / 120.0f;

    public final Weapon def;
    public int loaded;
    public int spare;
    /** 0 to 1 and a little over. */
    public float heat;
    /** 1 full to 0 dead. */
    public float battery = 1.0f;
    /** Too hot to fire until it has cooled right down. */
    public boolean hot;
    /** 0 to 1; holds at 1. */
    public float charge;
    /** Whether rounds and battery never run out. */
    public boolean bottomless;
    /** Whether a gun is in the other hand too. */
    public boolean pair;
    /** Hands that are busy with something else keep the trigger still. */
    public boolean busy;
    private final Trigger trigger;
    private final Work[] work;
    private boolean down;
    private float held;
    /** Pulled and not answered yet. */
    private boolean asked;
    private boolean emptied;
    private final RandomGenerator chance;

    public Gun(Weapon def, RandomGenerator chance) {
        this(def, chance, 0);
    }

    /** @param trigger which of its triggers this one is pulled by; machines have two */
    public Gun(Weapon def, RandomGenerator chance, int trigger) {
        this.def = def;
        this.chance = chance;
        this.trigger = trigger < def.triggers.size() ? def.triggers.get(trigger) : null;
        work = new Work[def.barrels.size()];
        for (int i = 0; i < work.length; i++) {
            work[i] = new Work();
        }
        Magazine m = def.magazine();
        loaded = m == null ? 0 : m.loaded;
        spare = m == null ? 0 : m.spareAtFirst;
    }

    // ------------------------------------------------------------------ what it can do

    /** Whether there is anything left to fire from a barrel. */
    public boolean fed(int barrel) {
        Barrel b = def.barrels.get(barrel);
        Magazine m = def.magazine();
        if (m != null && b.magazine >= 0) {
            return loaded >= Math.max(1, b.roundsPerShot) || loaded > 0 && b.flags.contains("can_fire_with_partial_ammo");
        }
        return bottomless || battery > 0.0f || b.flags.contains("can_fire_at_maximum_age")
                || !def.flags.contains("cannot_fire_at_maximum_age");
    }

    public boolean full() {
        Magazine m = def.magazine();
        return m == null || loaded >= m.loaded;
    }

    public boolean canReload() {
        return !full() && (bottomless || spare > 0);
    }

    /** Moves rounds over the way one reload does. */
    public void fill() {
        Magazine m = def.magazine();
        if (m == null) {
            return;
        }
        int more = Math.min(m.loaded - loaded, m.single ? m.reloaded : m.loaded);
        more = bottomless ? more : Math.min(more, spare);
        loaded += more;
        spare = bottomless ? spare : spare - more;
    }

    /** Takes what one shot costs; true when that was the last straw and it overheats. */
    public boolean spend(int barrel) {
        Barrel b = def.barrels.get(barrel);
        if (def.magazine() != null && b.magazine >= 0) {
            loaded = Math.max(0, loaded - Math.max(1, b.roundsPerShot));
        }
        if (!bottomless) {
            battery = Math.max(0.0f, battery - b.battery);
        }
        heat += b.heat;
        if (b.heat > 0.0f && def.overheatsAt > 0.0f && heat >= def.overheatsAt && !hot) {
            heat = Math.max(heat, def.overheatsAt);
            hot = true;
            return true;
        }
        return false;
    }

    /** Lets it cool; true when it can be fired again. */
    public boolean cool(float seconds) {
        heat = Math.max(0.0f, heat - (hot ? def.overheatedLoss : def.heatLoss) * seconds);
        if (hot && heat <= def.cooledAt) {
            hot = false;
            return true;
        }
        return false;
    }

    /** Shots a second this barrel can fire at the very most, for keeping others honest. */
    public static float fastest(Barrel b) {
        float gap = b.gap(1.0f);
        if (b.shotsHigh <= 0) {
            return gap > 0.0f ? 1.0f / gap : 1.0f / Math.max(0.05f, b.recovery);
        }
        float cycle = Math.max(0.03f, (b.shotsHigh - 1) * gap + Math.max(b.recovery, gap));
        return Math.max(b.shotsHigh / cycle, 0.1f);
    }

    // ------------------------------------------------------------------ what it looks like

    /** How brightly a barrel still glows from its last shot, 0 to 1. */
    public float glow() {
        float most = 0.0f;
        for (int i = 0; i < work.length; i++) {
            float seconds = def.barrels.get(i).glowSeconds;
            most = Math.max(most, seconds <= 0.0f ? 0.0f : Math.clamp(work[i].glow / seconds, 0.0f, 1.0f));
        }
        return most;
    }

    /** How far the slide is still back, 0 to 1. */
    public float ejecting() {
        float most = 0.0f;
        for (int i = 0; i < work.length; i++) {
            float seconds = def.barrels.get(i).ejectSeconds;
            most = Math.max(most, seconds <= 0.0f ? 0.0f : Math.clamp(work[i].eject / seconds, 0.0f, 1.0f));
        }
        return most;
    }

    /** How fast it has spun up, 0 to 1. */
    public float spin() {
        return work.length == 0 ? 0.0f : work[0].spin;
    }

    public float strayed(int barrel) {
        return work.length <= barrel ? 0.0f : work[barrel].strayed;
    }

    public boolean firing() {
        for (Work w : work) {
            if (w.firing || w.burst > 0) {
                return true;
            }
        }
        return false;
    }

    /** Whether it is between shots with the trigger still wanting more. */
    public boolean recovering() {
        for (Work w : work) {
            if (w.rest > 0.0f) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ running

    /** Lets go of everything: the gun was put away. */
    public void release() {
        down = false;
        held = 0.0f;
        charge = 0.0f;
        asked = false;
        for (Work w : work) {
            w.burst = 0;
            w.firing = false;
        }
    }

    /**
     * Goes on for a while.
     *
     * @param pulled whether the trigger is held
     */
    public void step(float seconds, boolean pulled, Hand hand) {
        float left = seconds;
        while (left > 1e-6f) {
            float s = Math.min(left, SLICE);
            left -= s;
            slice(s, pulled, left, hand);
        }
        if (seconds <= 0.0f) {
            down = pulled;
        }
    }

    private void slice(float s, boolean pulled, float ago, Hand hand) {
        if (cool(s)) {
            hand.cooled();
        }
        for (int i = 0; i < work.length; i++) {
            Work w = work[i];
            Barrel b = def.barrels.get(i);
            w.wait = Math.max(w.wait - s, w.firing || w.burst > 0 ? -s : 0.0f);
            w.rest = Math.max(0.0f, w.rest - s);
            w.glow = Math.max(0.0f, w.glow - s);
            w.eject = Math.max(0.0f, w.eject - s);
            boolean busyBarrel = w.firing || w.burst > 0;
            w.spin = toward(w.spin, busyBarrel, b.spinUp, b.spinDown, s);
            Arms.Stray stray = pair ? b.strayInPairs : b.stray;
            w.strayed = toward(w.strayed, busyBarrel, stray.up(), stray.down(), s);
            if (!busyBarrel && w.rest <= 0.0f) {
                w.run = 0;
            }
            w.firing = false;
        }
        boolean edge = pulled && !down;
        boolean let = !pulled && down;
        down = pulled;
        if (edge) {
            asked = true;
            emptied = false;
            held = 0.0f;
        }
        if (pulled) {
            held += s;
        }
        if (trigger != null && work.length > 0) {
            pull(trigger, edge, let, s, ago, hand);
        }
        for (int i = 0; i < work.length; i++) {
            burst(i, ago, hand);
        }
        if (!pulled) {
            held = 0.0f;
        }
    }

    private static float toward(float now, boolean up, float upSeconds, float downSeconds, float s) {
        if (up) {
            return upSeconds <= 0.0f ? 1.0f : Math.min(1.0f, now + s / upSeconds);
        }
        return downSeconds <= 0.0f ? 0.0f : Math.max(0.0f, now - s / downSeconds);
    }

    private void pull(Trigger t, boolean edge, boolean let, float s, float ago, Hand hand) {
        int first = Math.min(t.first, work.length - 1);
        int second = t.second < 0 ? first : Math.min(t.second, work.length - 1);
        Barrel b = def.barrels.get(first);
        switch (t.pull) {
            case SPEW -> {
                if (down) {
                    begin(first, ago, hand);
                }
            }
            case LATCH -> latch(first, b, ago, hand);
            case LATCH_AUTOFIRE -> {
                if (held <= t.autofire || t.second < 0) {
                    latch(first, b, ago, hand);
                } else if (t.chargeSeconds > 0.0f && !busy && !hot && fed(second)) {
                    charging(t, s);
                }
                if (let) {
                    if (charge >= 1.0f) {
                        begin(second, ago, hand);
                    }
                    charge = 0.0f;
                }
            }
            case CHARGE -> {
                if (down && !busy && !hot && fed(second) && ready(second)) {
                    charging(t, s);
                    if (charge >= 1.0f && t.overcharged.equals("discharge")) {
                        begin(second, ago, hand);
                        charge = 0.0f;
                    }
                } else if (let) {
                    if (charge >= 1.0f) {
                        begin(second, ago, hand);
                    }
                    charge = 0.0f;
                }
            }
            case SPEW_CHARGE -> {
                if (down && !busy && !hot && fed(second) && work[second].burst == 0) {
                    begin(first, ago, hand);
                    charging(t, s);
                    if (charge >= 1.0f && t.overcharged.equals("discharge")) {
                        begin(second, ago, hand);
                        charge = 0.0f;
                    }
                } else {
                    if (edge && !fed(second) && !emptied) {
                        emptied = true;
                        hand.empty(second);
                    }
                    charge = 0.0f;
                }
            }
        }
    }

    private void charging(Trigger t, float s) {
        charge = t.chargeSeconds <= 0.0f ? 1.0f : Math.min(1.0f, charge + s / t.chargeSeconds);
        if (charge >= 1.0f && !bottomless) {
            battery = Math.max(0.0f, battery - t.chargedDrain * s);
        }
    }

    /** Once a pull; a pull that comes a little early is kept until the barrel is ready. */
    private void latch(int barrel, Barrel b, float ago, Hand hand) {
        Work w = work[barrel];
        if (asked && !ready(barrel) && w.rest > b.recovery * b.softRecovery && (w.rest > 0.0f || w.burst > 0)) {
            asked = b.goesOn() && down; // too early to count
        }
        if (asked && ready(barrel)) {
            asked = false;
            begin(barrel, ago, hand);
        } else if (down && b.goesOn() && ready(barrel)) {
            begin(barrel, ago, hand);
        } else if (!down && w.rest <= 0.0f && w.burst == 0) {
            asked = false;
        }
    }

    private boolean ready(int barrel) {
        Work w = work[barrel];
        if (w.burst > 0 || w.rest > 0.0f || w.wait > 0.0f) {
            return false;
        }
        Barrel b = def.barrels.get(barrel);
        for (int i = 0; i < work.length; i++) {
            if (i != barrel && (b.flags.contains("cant_fire_when_others_firing") && work[i].burst > 0
                    || b.flags.contains("cant_fire_when_others_recovering") && work[i].rest > 0.0f)) {
                return false;
            }
        }
        return true;
    }

    private void begin(int barrel, float ago, Hand hand) {
        Work w = work[barrel];
        Barrel b = def.barrels.get(barrel);
        if (busy || hot) {
            return;
        }
        if (!fed(barrel)) {
            if (!emptied) {
                emptied = true;
                hand.empty(barrel);
            }
            return;
        }
        boolean steady = b.shotsHigh <= 0 && b.recovery <= 0.0f;
        if (steady) {
            w.firing = true;
            w.opened = w.run == 0;
            if (w.wait > 0.0f) {
                return;
            }
            shoot(barrel, w, b, ago, hand);
            return;
        }
        if (!ready(barrel)) {
            return;
        }
        int low = Math.max(1, b.shotsLow);
        w.burst = b.shotsHigh > low ? low + chance.nextInt(b.shotsHigh - low + 1) : low;
        w.opened = true;
        w.wait = 0.0f;
    }

    private void burst(int barrel, float ago, Hand hand) {
        Work w = work[barrel];
        Barrel b = def.barrels.get(barrel);
        while (w.burst > 0 && w.wait <= 1e-6f) {
            if (busy || !fed(barrel)) {
                w.burst = 0;
                w.rest = b.recovery;
                return;
            }
            w.firing = true;
            w.burst--;
            shoot(barrel, w, b, ago, hand);
            if (w.burst == 0) {
                w.rest = Math.max(b.recovery, w.wait);
                w.wait = 0.0f;
            }
        }
    }

    private void shoot(int barrel, Work w, Barrel b, float ago, Hand hand) {
        float late = Math.max(0.0f, -w.wait);
        w.wait += b.gap(w.spin);
        float misfires = def.row.number("age_misfire_chance");
        if (misfires > 0.0f && !bottomless && b.battery > 0.0f && 1.0f - battery > def.row.number("age_misfire_start")
                && chance.nextFloat() < misfires) {
            hand.misfire(barrel);
            return;
        }
        w.run++;
        w.glow = b.glowSeconds;
        w.eject = b.ejectSeconds;
        boolean opens = w.opened;
        w.opened = false;
        boolean cooked = spend(barrel);
        hand.shot(barrel, ago + late, w.strayed, w.run, opens);
        if (cooked) {
            hand.overheated();
        }
    }
}
