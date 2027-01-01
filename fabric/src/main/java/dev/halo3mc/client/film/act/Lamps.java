package dev.halo3mc.client.film.act;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/** The lamps that somebody brought onto a stage: each hangs somewhere or on somebody, shines all around or one way, and may be turned up, down and out. */
public final class Lamps {
    /** @param on whom it goes along with, or -1; @param to what it shines at, or null for all around; @param flicker how much it does, 0 to 1 */
    private record Bulb(String name, int on, Vector3f place, Troupe.Target to, Vector3f colour, float reach, float cone, float flicker, List<double[]> bright) {
    }

    /** One of them as it is just now, all of it counted from the stage. @param way where it shines, or null for all around */
    public record Lit(Vector3f at, Vector3f way, Vector3f colour, float reach, float cone) {
    }

    private final List<Bulb> bulbs = new ArrayList<>();

    /** @param at from when on it burns */
    void hang(double at, String name, int on, Vector3f place, Troupe.Target to, Vector3f colour, float reach, float cone, float flicker) {
        List<double[]> bright = new ArrayList<>();
        bright.add(new double[] {at, 1.0, 0.0});
        bulbs.add(new Bulb(name, on, place, to, colour, reach, cone, flicker, bright));
    }

    void dims(double at, String name, float to, float over) {
        boolean any = false;
        for (Bulb b : bulbs) {
            if (b.name().equals(name)) {
                b.bright().add(new double[] {at, to, over});
                any = true;
            }
        }
        if (!any) {
            throw new IllegalArgumentException("no lamp is called " + name);
        }
    }

    public boolean none() {
        return bulbs.isEmpty();
    }

    /** What burns at a moment. */
    public List<Lit> at(double t, Troupe troupe) {
        List<Lit> out = new ArrayList<>();
        for (Bulb b : bulbs) {
            double now = 0.0;
            for (double[] k : b.bright()) {
                now += k[0] > t ? 0.0 : (k[1] - now) * (k[2] <= 0.0 ? 1.0 : Math.min((t - k[0]) / k[2], 1.0));
            }
            if (b.flicker() > 0.0f) {
                // An old tube: mostly it burns, and now and then it does not.
                double f = Math.sin(t * 23.0 + b.name().hashCode() % 7) * Math.sin(t * 7.3) * Math.sin(t * 1.9 + 1.0);
                now *= 1.0 - b.flicker() * Math.clamp(f * 3.0 + 0.2, 0.0, 1.0);
            }
            if (now < 0.004) {
                continue;
            }
            Vector3f at = new Vector3f(b.place());
            if (b.on() >= 0) {
                at.add(troupe.parts.get(b.on()).eyes());
            }
            Vector3f way = b.to() == null ? null : (b.to().who() >= 0 ? new Vector3f(troupe.parts.get(b.to().who()).eyes()).sub(at)
                    : b.to().place() != null ? new Vector3f(b.to().place()).sub(at) : new Vector3f(b.to().way()).mul(1.0f, 1.0f, -1.0f)).normalize();
            out.add(new Lit(at, way, new Vector3f(b.colour()).mul((float) now), b.reach(), b.cone()));
        }
        return out;
    }
}
