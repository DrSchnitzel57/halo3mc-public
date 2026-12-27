package dev.halo3mc.client.sky;

/**
 * The light of the sky: how sunlight scatters in a thick, clean atmosphere. Everything is in linear light with
 * the sun above the air at {@link #SUN}; distances are kilometres.
 *
 * <p>One table holds how much sunlight reaches any height at any sun; another, for the sun as it stands, holds
 * the colour of every direction above the horizon. It is worked out a few rows at a time.
 */
public final class Air {
    /** Directions across, from towards the sun to away from it, and up, from the horizon to overhead. */
    public static final int WIDE = 48, HIGH = 64;
    static final float SUN = 20.0f;

    private static final double GROUND = 6360.0, TOP = 6420.0, EYE = 0.4;
    private static final double THIN = 8.0, HAZE = 1.2;
    /** Scattering of clean air for red, green and blue, and of haze, for each kilometre at the ground. */
    private static final double[] CLEAN = {5.8e-3, 13.5e-3, 33.1e-3};
    private static final double DUST = 2.4e-3, DUST_KEPT = 0.9;
    /** What the ozone high up swallows: it keeps dusk blue. */
    private static final double[] OZONE = {0.65e-3, 1.88e-3, 0.085e-3};
    private static final double FORWARD = 0.78;
    private static final int STEPS = 18;
    /** Bungie paints its skies deeper than they are. */
    private static final double DEEP = 1.45;
    private static final double[] DUSK = {1.12, 0.74, 1.05};
    private static final double[] LOW = {0.40, 0.44, 0.62};

    private static final int LIT_HIGH = 48, LIT_WIDE = 96;
    private static float[] lit;

    private final float[] now = new float[WIDE * HIGH * 3];
    private final float[] next = new float[WIDE * HIGH * 3];
    private double sun = Double.NaN;
    private double asked = Double.NaN;
    private int row = HIGH;

    // ------------------------------------------------------------------ sunlight on its way down

    private static void depth(double h, double[] sum, double length) {
        double clean = Math.exp(-h / THIN) * length;
        double dust = Math.exp(-h / HAZE) * length * DUST / DUST_KEPT;
        double ozone = Math.max(0.0, 1.0 - Math.abs(h - 25.0) / 15.0) * length;
        for (int c = 0; c < 3; c++) {
            sum[c] += CLEAN[c] * clean + dust + OZONE[c] * ozone;
        }
    }

    /** What is left of light that comes in at a height from an angle ({@code up} is its sine). */
    private static double[] through(double h, double up) {
        double r = GROUND + h;
        double ground = r * r * (up * up - 1.0) + GROUND * GROUND;
        if (up < 0.0 && ground > 0.0) {
            return new double[] {0.0, 0.0, 0.0};
        }
        double far = -r * up + Math.sqrt(Math.max(0.0, r * r * (up * up - 1.0) + TOP * TOP));
        double[] sum = new double[3];
        int steps = 48;
        for (int i = 0; i < steps; i++) {
            // Closer together where the air is thick.
            double a = (double) i / steps, b = (double) (i + 1) / steps;
            double t0 = far * a * a, t1 = far * b * b, t = (t0 + t1) * 0.5;
            depth(Math.sqrt(r * r + t * t + 2.0 * r * up * t) - GROUND, sum, t1 - t0);
        }
        return new double[] {Math.exp(-sum[0]), Math.exp(-sum[1]), Math.exp(-sum[2])};
    }

    private static float[] lit() {
        if (lit == null) {
            float[] out = new float[LIT_HIGH * LIT_WIDE * 3];
            for (int j = 0; j < LIT_HIGH; j++) {
                double h = Math.pow(j / (LIT_HIGH - 1.0), 2.0) * (TOP - GROUND);
                for (int i = 0; i < LIT_WIDE; i++) {
                    double[] t = through(h, sine(i / (LIT_WIDE - 1.0)));
                    // The sun is a disc: it does not go out all at once.
                    for (int c = 0; c < 3; c++) {
                        out[(j * LIT_WIDE + i) * 3 + c] = (float) t[c];
                    }
                }
            }
            lit = out;
        }
        return lit;
    }

    /** The table's columns lie closest together about the horizon. */
    private static double sine(double share) {
        double s = share * 2.0 - 1.0;
        return Math.signum(s) * s * s;
    }

    /** Share of sunlight that reaches a height, for red, green and blue. */
    static void sunlight(double h, double up, float[] out) {
        float[] table = lit();
        double y = Math.sqrt(Math.clamp(h / (TOP - GROUND), 0.0, 1.0)) * (LIT_HIGH - 1);
        double x = (Math.signum(up) * Math.sqrt(Math.min(1.0, Math.abs(up))) + 1.0) * 0.5 * (LIT_WIDE - 1);
        int x0 = Math.min(LIT_WIDE - 2, (int) x), y0 = Math.min(LIT_HIGH - 2, (int) y);
        float fx = (float) (x - x0), fy = (float) (y - y0);
        for (int c = 0; c < 3; c++) {
            int at = (y0 * LIT_WIDE + x0) * 3 + c;
            float low = table[at] + (table[at + 3] - table[at]) * fx;
            float high = table[at + LIT_WIDE * 3] + (table[at + LIT_WIDE * 3 + 3] - table[at + LIT_WIDE * 3]) * fx;
            out[c] = low + (high - low) * fy;
        }
    }

    // ------------------------------------------------------------------ the sky

    /** How bright a direction is; {@code up} and {@code sunUp} are sines, {@code turn} the angle between them seen from above. */
    static void sky(double up, double turn, double sunUp, float[] out) {
        double level = Math.sqrt(Math.max(0.0, 1.0 - up * up)), sunLevel = Math.sqrt(Math.max(0.0, 1.0 - sunUp * sunUp));
        double towards = up * sunUp + level * sunLevel * Math.cos(turn);
        double clean = 3.0 / (16.0 * Math.PI) * (1.0 + towards * towards);
        double g = FORWARD;
        double dust = 3.0 / (8.0 * Math.PI) * (1.0 - g * g) * (1.0 + towards * towards) / ((2.0 + g * g) * Math.pow(1.0 + g * g - 2.0 * g * towards, 1.5));
        double r = GROUND + EYE;
        double far = -r * up + Math.sqrt(r * r * (up * up - 1.0) + TOP * TOP);
        double[] sum = new double[3];
        double[] all = new double[3];
        float[] sun = new float[3];
        float[] over = new float[3];
        for (int i = 0; i < STEPS; i++) {
            double a = (double) i / STEPS, b = (double) (i + 1) / STEPS;
            double t0 = far * a * a, t1 = far * b * b, t = (t0 + t1) * 0.5, length = t1 - t0;
            double at = Math.sqrt(r * r + t * t + 2.0 * r * up * t);
            double h = at - GROUND;
            double here = (r * sunUp + t * towards) / at;
            sunlight(h, here, sun);
            sunlight(h, Math.max(0.12, here + 0.25), over);
            // Light that has been scattered before comes from everywhere; it is what keeps the shadow side blue.
            double twice = 0.040 * Math.clamp((here + 0.16) / 0.45, 0.0, 1.0);
            double thin = Math.exp(-h / THIN), haze = Math.exp(-h / HAZE) * DUST;
            double[] before = {sum[0], sum[1], sum[2]};
            depth(h, sum, length);
            for (int c = 0; c < 3; c++) {
                double left = Math.exp(-(before[c] + sum[c]) * 0.5);
                all[c] += left * length * ((CLEAN[c] * thin * clean + haze * dust) * sun[c] + (CLEAN[c] * thin + haze) * twice * over[c]);
            }
        }
        // Low down it is a pale blue, not white.
        double low = 1.0 - Math.clamp(up / 0.34, 0.0, 1.0);
        low *= low * Math.clamp(sunUp * 4.0, 0.0, 1.0);
        for (int c = 0; c < 3; c++) {
            all[c] *= 1.0 + (LOW[c] - 1.0) * low;
        }
        // And at dusk it burns red and rose, not yellow.
        double dusk = Math.clamp(1.0 - Math.abs(sunUp - 0.02) / 0.26, 0.0, 1.0);
        for (int c = 0; c < 3; c++) {
            all[c] *= 1.0 + (DUSK[c] - 1.0) * dusk;
        }
        double grey = all[0] * 0.2126 + all[1] * 0.7152 + all[2] * 0.0722;
        for (int c = 0; c < 3; c++) {
            out[c] = (float) (Math.max(0.0, grey + (all[c] - grey) * DEEP) * SUN);
        }
    }

    static double up(int row) {
        double share = row / (HIGH - 1.0);
        return Math.sin(share * share * Math.PI * 0.5);
    }

    /**
     * Follows the sun, a few rows of the table each time.
     *
     * @return whether the colours have changed
     */
    public boolean follow(double sunUp, int rows) {
        if (Double.isNaN(sun) || Math.abs(sunUp - sun) > 0.03) {
            asked = sunUp;
            fill(0, HIGH);
            row = HIGH;
        } else if (row >= HIGH) {
            if (Math.abs(sunUp - sun) < 0.0012) {
                return false;
            }
            asked = sunUp;
            row = 0;
            return false;
        } else {
            int to = Math.min(HIGH, row + rows);
            fill(row, to);
            row = to;
            if (row < HIGH) {
                return false;
            }
        }
        sun = asked;
        System.arraycopy(next, 0, now, 0, now.length);
        return true;
    }

    private void fill(int from, int to) {
        float[] c = new float[3];
        for (int j = from; j < to; j++) {
            for (int i = 0; i < WIDE; i++) {
                sky(up(j), i * Math.PI / (WIDE - 1), asked, c);
                System.arraycopy(c, 0, next, (j * WIDE + i) * 3, 3);
            }
        }
    }

    /** The colours, row by row from the horizon up. */
    public float[] colours() {
        return now;
    }

    /** The colour of a direction, from the table. */
    public void look(double up, double turn, float[] out) {
        double y = Math.sqrt(Math.asin(Math.clamp(up, 0.0, 1.0)) / (Math.PI * 0.5)) * (HIGH - 1);
        double x = Math.clamp(Math.abs(turn) / Math.PI, 0.0, 1.0) * (WIDE - 1);
        int x0 = Math.min(WIDE - 2, (int) x), y0 = Math.min(HIGH - 2, (int) y);
        float fx = (float) (x - x0), fy = (float) (y - y0);
        for (int c = 0; c < 3; c++) {
            int at = (y0 * WIDE + x0) * 3 + c;
            float low = now[at] + (now[at + 3] - now[at]) * fx;
            float high = now[at + WIDE * 3] + (now[at + WIDE * 3 + 3] - now[at + WIDE * 3]) * fx;
            out[c] = low + (high - low) * fy;
        }
    }
}
