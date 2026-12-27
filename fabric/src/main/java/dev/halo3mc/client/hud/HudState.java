package dev.halo3mc.client.hud;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

/** What is the case right now, in the HUD's own words: which of its states hold and how high its values stand. */
public final class HudState {
    private static final Map<String, Integer> IDS = new HashMap<>();
    /** Never the case. */
    static final int NEVER = id("never");

    private final BitSet on = new BitSet();
    private final Map<String, Float> values = new HashMap<>();
    /** When, in seconds, something last happened that shows for a moment, and how much of it. */
    private final Map<Integer, float[]> moments = new HashMap<>();

    static synchronized int id(String name) {
        return IDS.computeIfAbsent(name, n -> IDS.size());
    }

    public HudState clear() {
        on.clear();
        values.clear();
        return this;
    }

    /** Starts from what another says. */
    public HudState from(HudState other) {
        on.clear();
        on.or(other.on);
        values.clear();
        values.putAll(other.values);
        return this;
    }

    public HudState set(String state, boolean value) {
        on.set(id(state), value);
        return this;
    }

    public HudState set(String state) {
        return set(state, true);
    }

    public HudState value(String name, float value) {
        values.put(name, value);
        return this;
    }

    /** Something to be shown for a moment, such as ammunition picked up. */
    public void moment(String state, float now, float amount) {
        moments.put(id(state), new float[] {now, amount});
    }

    float[] moment(int id) {
        return moments.get(id);
    }

    boolean is(int id) {
        return on.get(id);
    }

    public float value(String name) {
        return switch (name) {
            case "zero" -> 0.0f;
            case "one" -> 1.0f;
            default -> values.getOrDefault(name, 0.0f);
        };
    }

    boolean any(int[] ids) {
        for (int id : ids) {
            if (on.get(id)) {
                return true;
            }
        }
        return false;
    }

    boolean allows(HudFile.Widget w) {
        for (int id : w.all) {
            if (!on.get(id)) {
                return false;
            }
        }
        for (int[] set : w.oneOf) {
            if (!any(set)) {
                return false;
            }
        }
        return !any(w.none);
    }
}
