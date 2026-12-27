package dev.halo3mc.client.fx;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.halo3mc.client.model.HaloFunction;

/**
 * One number or colour of an effect: fixed, or a curve over one of the inputs below. Written by
 * {@code converter/h3ek/effects.py}, whose {@code INPUTS} number them the same way.
 */
public final class FxValue {
    static final int AGE = 0;
    static final int SYSTEM_AGE = 1;
    static final int RANDOM = 2;
    static final int SYSTEM_RANDOM = 3;
    static final int CORRELATION = 4;
    static final int SYSTEM_CORRELATION = 8;
    static final int BORN = 10;
    static final int LOD = 11;
    static final int TIME = 12;
    static final int A = 13;
    static final int B = 14;
    static final int ROTATION = 15;
    static final int PLACE_RANDOM = 16;
    static final int DISTANCE = 17;
    static final int UNCAPPED = 21;
    static final int LENGTH = 22;
    static final int SPEED = 23;
    static final int LIFESPAN = 24;
    static final int INPUTS = 28;

    static final FxValue ZERO = new FxValue(0.0f);
    static final FxValue ONE = new FxValue(1.0f);

    private final float still;
    private final float[] stillColour;
    private final HaloFunction function;
    private final int input;
    private final int range;
    private final int modifier;
    private final int other;
    private final float scale;

    private FxValue(float still) {
        this(still, null, null, 0, -1, 0, 0, 1.0f);
    }

    private FxValue(float still, float[] stillColour, HaloFunction function, int input, int range, int modifier, int other,
            float scale) {
        this.still = still;
        this.stillColour = stillColour;
        this.function = function;
        this.input = input;
        this.range = range;
        this.modifier = modifier;
        this.other = other;
        this.scale = scale;
    }

    static FxValue of(JsonObject from, String name, float fallback) {
        return of(from, name, fallback, 1.0f);
    }

    /** @param scale what every value is multiplied by, such as blocks per world unit */
    static FxValue of(JsonObject from, String name, float fallback, float scale) {
        JsonElement e = from.get(name);
        return e == null ? fixed(fallback * scale) : of(e, scale);
    }

    static FxValue fixed(float value) {
        return value == 0.0f ? ZERO : value == 1.0f ? ONE : new FxValue(value);
    }

    static FxValue of(JsonElement e, float scale) {
        if (e.isJsonPrimitive()) {
            return fixed(e.getAsFloat() * scale);
        }
        if (e.isJsonArray()) {
            JsonArray c = e.getAsJsonArray();
            return new FxValue(1.0f, new float[]{c.get(0).getAsFloat(), c.get(1).getAsFloat(), c.get(2).getAsFloat()},
                    null, 0, -1, 0, 0, 1.0f);
        }
        JsonObject o = e.getAsJsonObject();
        if (!o.has("fn")) {
            // A bare curve, read over age.
            return new FxValue(0.0f, null, HaloFunction.parse(o), AGE, -1, 0, 0, scale);
        }
        return new FxValue(0.0f, null, HaloFunction.parse(o.getAsJsonObject("fn")), input(o, "i"),
                o.has("r") ? input(o, "r") : -1, o.has("m") ? o.get("m").getAsInt() : 0, input(o, "mi"), scale);
    }

    /** Lights and flares name their inputs; an empty name is their own age and any other an object's value. */
    private static int input(JsonObject o, String name) {
        JsonElement e = o.get(name);
        if (e == null) {
            return AGE;
        }
        if (e.getAsJsonPrimitive().isNumber()) {
            return e.getAsInt();
        }
        return e.getAsString().isEmpty() || e.getAsString().equals("light_age") ? AGE : A;
    }

    boolean fixed() {
        return function == null;
    }

    /** Whether it is nothing whatever happens. */
    boolean nothing() {
        return function == null && still == 0.0f && stillColour == null;
    }

    private static float bounded(float[] in, int which) {
        float x = in[which];
        return which == TIME ? x : x < 0.0f ? 0.0f : Math.min(x, 1.0f);
    }

    float at(float[] in) {
        if (function == null) {
            return still;
        }
        float v = function.value(bounded(in, input), range < 0 ? 0.0f : bounded(in, range));
        if (modifier == 1) {
            v += in[other];
        } else if (modifier == 2) {
            v *= in[other];
        }
        return v * scale;
    }

    void colour(float[] in, float[] out) {
        if (stillColour != null) {
            out[0] = stillColour[0];
            out[1] = stillColour[1];
            out[2] = stillColour[2];
        } else if (function == null) {
            out[0] = out[1] = out[2] = still;
        } else {
            function.colour(bounded(in, input), range < 0 ? 0.0f : bounded(in, range), out, 0);
            if (modifier != 0) {
                for (int i = 0; i < 3; i++) {
                    out[i] = modifier == 1 ? out[i] + in[other] : out[i] * in[other];
                }
            }
        }
    }
}
