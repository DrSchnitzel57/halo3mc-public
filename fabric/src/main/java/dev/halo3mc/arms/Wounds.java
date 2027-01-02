package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Arms.Consequence;
import dev.halo3mc.arms.Arms.Section;
import dev.halo3mc.arms.Arms.Skin;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.world.entity.Entity;

/**
 * How a body of Halo's takes a beating: shields first, then the part that was struck, then the body itself.
 * Parts break one by one, and what happens then is written in the body's own file.
 */
public final class Wounds {
    /** What a blow did. */
    public static final class Harm {
        /** Halo points the shield paid. */
        public float shield;
        /** Halo points that reached the body. */
        public float body;
        public boolean shieldBroke;
        public boolean headshot;
        /** Whether it is over, whatever is left of the body. */
        public boolean kills;
        /** Whether there is nothing left to fall over. */
        public boolean shatters;
        public final List<Consequence> then = new ArrayList<>();
    }

    public final Body body;
    /** Halo points of the whole body. */
    private final float vitality;
    /** Halo points left in each part. */
    private final float[] left;
    private final float[] quiet;
    private final Map<String, String> regions = new TreeMap<>();

    public Wounds(Body body, float vitality) {
        this.body = body;
        this.vitality = vitality;
        left = new float[body.sections.size()];
        quiet = new float[left.length];
        for (int i = 0; i < left.length; i++) {
            left[i] = full(i);
        }
    }

    public float full(int section) {
        return body.sections.get(section).vitality * vitality;
    }

    /** Halo's name for how broken a region is. */
    public String state(String region) {
        return regions.getOrDefault(region, "whole");
    }

    public Map<String, String> regions() {
        return regions;
    }

    public void state(String region, String state) {
        regions.put(region, state);
    }

    /** Share of a part that is left, 0 to 1. */
    public float share(int section) {
        float full = full(section);
        return full <= 0.0f ? 1.0f : left[section] / full;
    }

    /**
     * Works out a blow and remembers what it broke.
     *
     * @param shield   Halo points left in the shield
     * @param scale    more or less than its file says, for difficulty and pairs
     */
    public Harm take(Blow blow, float shield, float scale) {
        return take(blow, shield, scale, false);
    }

    /** @param tilt whether it goes by the other table of Halo's, the one of the Tilt skull */
    public Harm take(Blow blow, float shield, float scale, boolean tilt) {
        Harm harm = new Harm();
        Arms arms = Arms.get();
        Section struck = body.section(blow.skin.section());
        float points = blow.points * scale;
        boolean bare = shield <= 0.0f;
        boolean around = struck != null && struck.flags.contains("ignores_shields");
        if (!bare && !around && !blow.hurt.flags.contains("skips_shields")) {
            float asked = points * arms.share(blow.hurt, body.shieldMaterial, tilt);
            if (asked <= 0.0f) {
                return harm;
            }
            if (asked < shield) {
                harm.shield = asked;
                return harm;
            }
            harm.shield = shield;
            harm.shieldBroke = true;
            points *= 1.0f - shield / asked;
            for (int i = 0; i < left.length; i++) {
                if (body.sections.get(i).flags.contains("takes_full_dmg_when_shield_depl")) {
                    lower(i, 0.0f, blow, harm);
                }
            }
        }
        if (blow.hurt.flags.contains("only_hurts_shields") || points <= 0.0f) {
            return harm;
        }
        points *= arms.share(blow.hurt, blow.skin.material(), tilt);
        if (points <= 0.0f) {
            return harm;
        }
        boolean absorbed = false;
        if (struck != null) {
            int i = blow.skin.section();
            absorbed = struck.flags.contains("absorbs_body_damage") && (full(i) <= 0.0f || left[i] > 0.0f);
            if (struck.headshots() && blow.toTheHead(body) && (bare || around)) {
                harm.headshot = true;
                harm.kills = true;
                lower(i, 0.0f, blow, harm);
            } else if (full(i) > 0.0f) {
                lower(i, left[i] - points, blow, harm);
            }
        }
        if (!absorbed || harm.kills) {
            harm.body = points;
        }
        return harm;
    }

    /** Takes so many Halo points off one part, whatever struck it. */
    public Harm spend(int section, float points) {
        Harm harm = new Harm();
        lower(section, left[section] - points, null, harm);
        return harm;
    }

    /** Sets what is left of a part, 0 to 1, without anything coming of it. */
    public void set(int section, float share) {
        left[section] = full(section) * share;
    }

    private void lower(int section, float to, Blow blow, Harm harm) {
        float full = full(section);
        quiet[section] = 0.0f;
        if (full <= 0.0f) {
            return; // never keeps count of what it takes
        }
        float before = left[section] / full;
        left[section] = Math.max(0.0f, Math.min(left[section], to));
        answer(section, before, left[section] / full, blow, harm);
    }

    private void answer(int section, float before, float after, Blow blow, Harm harm) {
        for (Consequence c : body.sections.get(section).then) {
            if (before <= c.below || after > c.below) {
                continue;
            }
            boolean labelled = blow != null && !c.label.isEmpty() && c.label.equals(blow.hurt.label);
            if (c.onlyLabelled && !labelled || c.neverLabelled && labelled
                    || blow != null && (c.onlyBlasts && blow.direct || c.onlyHits && !blow.direct)) {
                continue;
            }
            happen(c, harm);
        }
    }

    private void happen(Consequence c, Harm harm) {
        harm.then.add(c);
        change(c.region, c.state);
        change(c.otherRegion, c.otherState);
        if (!c.child.isEmpty()) {
            lose(c.child);
        }
        if (c.flags.contains("kills_object") && c.delay <= 0.0f) {
            harm.kills = true;
        }
        if (c.flags.contains("destroys_object")) {
            harm.kills = true;
            harm.shatters = true;
        }
    }

    /** What was mounted at a marker is there no longer. */
    public void lose(String mount) {
        regions.put(Bodies.MOUNTED + mount, "gone");
    }

    private void change(String region, String state) {
        if (!region.isEmpty() && !state.isEmpty() && !state.equals("default")) {
            regions.put(region, state.replace("_damage", ""));
        }
    }

    /**
     * The body gives out: parts that go with it break too.
     *
     * @param shattered whether nothing of it stays behind
     */
    public Harm die(Blow last, boolean shattered) {
        Harm harm = new Harm();
        for (int i = 0; i < left.length; i++) {
            Section s = body.sections.get(i);
            if (s.flags.contains("takes_full_dmg_when_object_dies")
                    || shattered && s.flags.contains("takes_full_dmg_when_obj_dstryd")) {
                float before = full(i) <= 0.0f ? 1.0f : share(i);
                left[i] = 0.0f;
                answer(i, before, 0.0f, last, harm);
            }
        }
        return harm;
    }

    /** It gets up again, as the Flood do. */
    public void revive() {
        for (int i = 0; i < left.length; i++) {
            left[i] = Math.max(left[i], full(i) * 0.5f);
        }
    }

    /** Parts left alone for a while mend, unless they are gone. */
    public void rest(float seconds) {
        for (int i = 0; i < left.length; i++) {
            Section s = body.sections.get(i);
            float full = full(i);
            if (left[i] <= 0.0f || left[i] >= full || s.healSeconds <= 0.0f) {
                continue;
            }
            quiet[i] += seconds;
            if (quiet[i] > s.stunSeconds) {
                left[i] = Math.min(full, left[i] + full / s.healSeconds * seconds);
            }
        }
    }

    /**
     * Shows and does what breaking a part brings with it.
     *
     * @param by whose doing it is
     * @return seconds until it is over for good, or 0
     */
    public static float play(Shots shots, Entity on, Harm harm, Entity by) {
        float over = 0.0f;
        for (Consequence c : harm.then) {
            if (c.skipped > 0.0f && shots.level().getRandom().nextFloat() < c.skipped) {
                continue;
            }
            shots.wear(c.effect, on, c.marker, by);
            shots.wear(c.exactEffect, on, c.marker, by);
            if (c.delay > 0.0f) {
                shots.wear(c.delayEffect, on, c.delayMarker.isEmpty() ? c.marker : c.delayMarker, by);
                over = c.flags.contains("kills_object") ? c.delay : over;
            }
            shots.burst(by, Arms.get().hurts.get(c.hurt), on.position().add(0.0, on.getBbHeight() * 0.5, 0.0), on);
        }
        return over;
    }

    /** Takes the names of broken regions back from {@link #text}. */
    public void recall(String text) {
        regions.putAll(read(text));
    }

    /** What is broken, in one line for the other side of the connection. */
    public String text() {
        StringBuilder text = new StringBuilder();
        regions.forEach((region, state) -> text.append(region).append('=').append(state).append(';'));
        return text.toString();
    }

    public static Map<String, String> read(String text) {
        Map<String, String> out = new TreeMap<>();
        for (String part : text.split(";")) {
            int at = part.indexOf('=');
            if (at > 0) {
                out.put(part.substring(0, at), part.substring(at + 1));
            }
        }
        return out;
    }

    /** The part a name of the body's own skin belongs to. */
    public Skin skin(String name) {
        return body.skin(name);
    }

    @Override
    public String toString() {
        return body.key + Arrays.toString(left) + regions;
    }
}
