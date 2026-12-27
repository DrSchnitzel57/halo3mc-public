package dev.halo3mc.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * One of Halo's tag functions: a curve over time or over a named object value, read out as a
 * number or a colour. Written by {@code converter/h3ek/functions.py}; the shapes match it.
 */
public final class HaloFunction {
    private static final int CONST = 0;
    private static final int IDENTITY = 1;
    private static final int TRANSITION = 2;
    private static final int WAVE = 3;
    private static final int POWER = 4;
    private static final int SEGMENTS = 5;

    private record Curve(int type, int kind, float[] p, float[][] segments) {
        float at(double x) {
            switch (type) {
                case IDENTITY -> {
                    return (float) x;
                }
                case TRANSITION -> {
                    double t = Math.clamp(x, 0.0, 1.0);
                    double shaped = switch (kind) {
                        case 1 -> Math.sqrt(t);
                        case 2 -> Math.sqrt(Math.sqrt(t));
                        case 3 -> t * t;
                        case 4 -> t * t * t * t;
                        case 5 -> 0.5 - 0.5 * Math.cos(Math.PI * t);
                        case 6 -> 0.0;
                        case 7 -> 1.0;
                        default -> t;
                    };
                    return (float) (p[0] + (p[1] - p[0]) * shaped);
                }
                case WAVE -> {
                    return (float) (p[2] + (p[3] - p[2]) * wave(kind, x * p[0] + p[1]));
                }
                case POWER -> {
                    return (float) (p[0] + (p[1] - p[0]) * Math.pow(Math.max(x, 0.0), p[2]));
                }
                case SEGMENTS -> {
                    float[] s = segments[segments.length - 1];
                    for (float[] candidate : segments) {
                        if (x <= candidate[0]) {
                            s = candidate;
                            break;
                        }
                    }
                    double v = 0.0;
                    for (int i = 1; i < s.length; i++) {
                        v = v * x + s[i];
                    }
                    return (float) v;
                }
                default -> {
                    return p.length > 0 ? p[0] : 0.0f;
                }
            }
        }
    }

    private final Curve curve;
    /** The second curve of a ranged function, or null. */
    private final Curve other;
    private final float low;
    private final float high;
    private final float[][] colours;
    /** Whether the curves are held between 0 and 1. */
    private final boolean held;
    /** The span of values the function jumps over, or null. */
    private final float[] skip;

    private HaloFunction(Curve curve, Curve other, float low, float high, float[][] colours, boolean held,
            float[] skip) {
        this.curve = curve;
        this.other = other;
        this.low = low;
        this.high = high;
        this.colours = colours;
        this.held = held;
        this.skip = skip;
    }

    public static HaloFunction parse(JsonObject json) {
        float[][] colours = null;
        if (json.has("c")) {
            JsonArray list = json.getAsJsonArray("c");
            colours = new float[list.size()][];
            for (int i = 0; i < colours.length; i++) {
                colours[i] = floats(list.get(i).getAsJsonArray());
            }
        }
        return new HaloFunction(curve(json.getAsJsonObject("f")),
                json.has("g") ? curve(json.getAsJsonObject("g")) : null,
                json.has("lo") ? json.get("lo").getAsFloat() : 0.0f,
                json.has("hi") ? json.get("hi").getAsFloat() : 1.0f, colours,
                json.has("clamp"), json.has("skip") ? floats(json.getAsJsonArray("skip")) : null);
    }

    private static Curve curve(JsonObject json) {
        return switch (json.get("t").getAsString()) {
            case "const" -> new Curve(CONST, 0, new float[]{json.get("v").getAsFloat()}, null);
            case "id" -> new Curve(IDENTITY, 0, new float[0], null);
            case "trans" -> new Curve(TRANSITION, json.get("k").getAsInt(), floats(json.getAsJsonArray("r")), null);
            case "wave" -> new Curve(WAVE, json.get("k").getAsInt(), floats(json.getAsJsonArray("w")), null);
            case "pow" -> new Curve(POWER, 0, floats(json.getAsJsonArray("p")), null);
            case "seg" -> {
                JsonArray list = json.getAsJsonArray("s");
                float[][] segments = new float[list.size()][];
                for (int i = 0; i < segments.length; i++) {
                    segments[i] = floats(list.get(i).getAsJsonArray());
                }
                yield new Curve(SEGMENTS, 0, new float[0], segments);
            }
            default -> throw new IllegalArgumentException("unknown curve " + json);
        };
    }

    static float[] floats(JsonArray list) {
        float[] out = new float[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i).getAsFloat();
        }
        return out;
    }

    /** Whether it is a repeating wave rather than a curve with a beginning and an end. */
    boolean waves() {
        return curve.type == WAVE;
    }

    /** Position on the curve, before it is mapped onto the output range. */
    private float position(double x, float range) {
        float v = shaped(curve, x);
        return other == null ? v : v + (shaped(other, x) - v) * range;
    }

    private float shaped(Curve c, double x) {
        float v = c.at(x);
        if (skip != null && v > skip[0]) {
            v += skip[1] - skip[0];
        }
        return held ? Math.clamp(v, 0.0f, 1.0f) : v;
    }

    public float value(double x, float range) {
        return low + (high - low) * position(x, range);
    }

    /** Colour at {@code x} into {@code out[at..at+2]}. */
    public void colour(double x, float range, float[] out, int at) {
        if (colours == null) {
            float v = value(x, range);
            out[at] = out[at + 1] = out[at + 2] = v;
            return;
        }
        if (colours.length == 1) {
            System.arraycopy(colours[0], 0, out, at, 3);
            return;
        }
        float p = Math.clamp(position(x, range), 0.0f, 1.0f) * (colours.length - 1);
        int i = Math.min((int) p, colours.length - 2);
        float t = p - i;
        for (int c = 0; c < 3; c++) {
            out[at + c] = colours[i][c] + (colours[i + 1][c] - colours[i][c]) * t;
        }
    }

    /** Halo's periodic shapes; one unit of input is one period. */
    static double wave(int kind, double x) {
        double f = x - Math.floor(x);
        double turn = 2.0 * Math.PI * f;
        return switch (kind) {
            case 0 -> 1.0;
            case 1 -> 0.0;
            case 2, 3 -> 0.5 * (Math.cos(turn) + 1.0);
            case 4, 5 -> f < 0.5 ? 2.0 * f : 2.0 - 2.0 * f;
            case 8 -> {
                double n = Math.pow(2.0, f) * 10000.0;
                yield n - Math.floor(n);
            }
            case 9 -> 0.5 * (Math.cos(turn / 4) * Math.sin(turn / 2) + Math.cos(turn / 7) * Math.cos(4 * turn)
                    + Math.sin(turn / 4) * Math.cos(7 * turn)) + 1.0;
            case 10 -> 0.5 * (Math.cos(turn) * Math.sin(turn / 2) + 0.5 * Math.cos(turn / 7) * Math.cos(4 * turn)
                    + 0.5 * Math.sin(turn / 4) * Math.cos(7 * turn)) + 1.0;
            default -> f;
        };
    }
}
