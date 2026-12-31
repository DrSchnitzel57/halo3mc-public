package dev.halo3mc.client.model;

import java.util.HashMap;
import java.util.Map;

/**
 * The live values an object feeds its materials: shield strength, heat, rounds left, tread position.
 *
 * <p>Names are Halo's own ({@code shield_intensity}, {@code primary_ammunition_ones}, ...). A material
 * asking for a value nobody set gets the resting value below, so an object works before anyone wires
 * its extras up.
 */
public final class HaloInputs {
    /** What a value reads as on an untouched object. */
    private static final Map<String, Float> RESTING = Map.ofEntries(
            // whole, awake and unhurt
            Map.entry("body_vitality", 1.0f), Map.entry("shield_vitality", 1.0f), Map.entry("vitality", 1.0f),
            Map.entry("health", 1.0f), Map.entry("shield", 0.0f), Map.entry("shield_intensity", 0.0f),
            Map.entry("current_shield_damage", 0.0f), Map.entry("shield_depleted", 0.0f), Map.entry("alive", 1.0f),
            Map.entry("one", 1.0f), Map.entry("zero", 0.0f), Map.entry("active_camouflage", 0.0f),
            Map.entry("integrated_light_power", 0.0f), Map.entry("membrane", 0.0f), Map.entry("random_constant", 0.5f),
            // a weapon in hand, loaded, cool and switched on
            Map.entry("electrical_power", 1.0f), Map.entry("turned_on", 1.0f), Map.entry("turning_on", 0.0f),
            Map.entry("ready", 1.0f), Map.entry("stowed", 0.0f), Map.entry("age", 0.0f), Map.entry("ammo", 1.0f),
            Map.entry("primary_ammunition", 1.0f), Map.entry("heat", 0.0f), Map.entry("overheated", 0.0f),
            Map.entry("primary_charged", 0.0f), Map.entry("primary_ejection_port", 0.0f), Map.entry("blade_activate", 1.0f),
            Map.entry("primary_trigger_down", 0.0f), Map.entry("primary_barrel_firing", 0.0f),
            // a vehicle or machine that is running
            Map.entry("flashlights_allowed", 1.0f), Map.entry("light_power", 1.0f), Map.entry("light_health", 1.0f), Map.entry("driver_seat_power", 1.0f),
            Map.entry("active", 1.0f), Map.entry("e_glow", 0.5f), Map.entry("random_glow", 0.5f));

    public static final HaloInputs REST = new HaloInputs();

    /** Light of its own for somebody in a scene, over the light of the place he is in. */
    public static final class Mood {
        /** How much of the place's light is left. */
        public float room = 1.0f;
        /** The same 16 numbers {@code halo_probe.glsl} reads. */
        final float[] own = new float[16];

        public void reset() {
            room = 1.0f;
            java.util.Arrays.fill(own, 0.0f);
        }

        /**
         * @param to     towards the light
         * @param colour as Bungie writes it
         * @param soft   how much of it comes from everywhere, 0 to 1
         */
        public void add(org.joml.Vector3f to, org.joml.Vector3f colour, float soft) {
            for (int c = 0; c < 3; c++) {
                float all = colour.get(c) * 0.886227f, straight = all * (1.0f - soft);
                own[c] += all * soft / 0.886227f + straight * 0.2820948f;
                own[3 + 4 * c] += straight;
                for (int i = 0; i < 3; i++) {
                    own[4 + 4 * c + i] += straight * 0.4886025f * to.get(i);
                }
            }
        }

        void over(float[] probe) {
            for (int i = 0; i < 16; i++) {
                probe[i] = probe[i] * room + own[i];
            }
        }
    }

    private final Map<String, Float> values = new HashMap<>();
    Mood mood;
    /** 0..1 place of the object's rank among its variants; drives rank tints. */
    float variant;
    /** Per-object offset so identical objects do not blink together. */
    float phase;

    public HaloInputs set(String name, float value) {
        values.put(name, value);
        return this;
    }

    /** @param own the light it is seen in from now on; null for that of the place it is in */
    public HaloInputs mood(Mood own) {
        mood = own;
        return this;
    }

    public HaloInputs clear() {
        values.clear();
        return this;
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    /** What was set for {@code name}, else its resting value, else 0. */
    public float value(String name) {
        Float set = values.get(name);
        return set != null ? set : RESTING.getOrDefault(name, 0.0f);
    }

    /**
     * The value of {@code name} at {@code seconds}: what the game set, else what the object works out
     * itself (Halo's own per-object functions), else the resting value.
     *
     * @return 0 when nobody knows the name, as Halo has it
     */
    public float value(String name, HaloObject object, double seconds) {
        return get(name, object, seconds);
    }

    float get(String name, HaloObject object, double seconds) {
        return get(name, object, seconds, 0);
    }

    private float get(String name, HaloObject object, double seconds, int depth) {
        if (name.equals("variant") || name.equals("variants")) {
            return variant;
        }
        Float set = values.get(name);
        if (set != null) {
            return set;
        }
        HaloObject.Export export = object == null || depth > 4 ? null : object.export(name);
        if (export != null && export.function() != null) {
            if (!export.off().isEmpty() && get(export.off(), object, seconds, depth + 1) <= 0.0f) {
                return 0.0f;
            }
            // Waves run on the clock, as fast as their input says; every other curve reads its input.
            double x = export.input().isEmpty() ? 1.0 : get(export.input(), object, seconds, depth + 1);
            if (export.input().isEmpty() || export.function().waves()) {
                x *= seconds + phase;
            }
            float v = export.function().value(x, 0.0f);
            return export.scale().isEmpty() ? v : v * get(export.scale(), object, seconds, depth + 1);
        }
        return RESTING.getOrDefault(name, 0.0f);
    }
}
