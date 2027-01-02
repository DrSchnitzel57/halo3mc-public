package dev.halo3mc.client.film.act;

import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A camera that is told what to show and not where to stand. It finds its place from where people are at that moment, and how tall they are: near their eyes, off
 * the line along which they look at each other and always on the same side of it, with room in front of a face, and with nothing in between. It stays with them
 * when they move, as somebody does who carries one.
 */
public final class Lens {
    public enum Kind { TIGHT, CLOSE, MEDIUM, FULL, OVER, TWO, WIDE, POV, FOLLOW, LEAD, HAND, AT }

    /** Whether something stands between two places of the stage: the share of the way that is clear. */
    @FunctionalInterface
    public interface Sight {
        float clear(Vector3f from, Vector3f to);
    }

    public final Kind kind;
    /** Whom it is about; for {@link Kind#OVER} first the one it looks past. */
    final List<Integer> who;
    // What the script may say about it.
    float mm, push = Float.NaN, orbit, crane, roll, hand, height, away = 1.0f, from = Float.NaN;
    boolean cross, still;
    /** A place of its own, and where it goes from there; what it looks at, when it is none of those it is about. */
    Vector3f place, then;
    Troupe.Target on;

    private final Troupe troupe;
    private double length = 1.0;
    private final Vector3f eye = new Vector3f(), aim = new Vector3f(), side = new Vector3f(), middle = new Vector3f();
    private float angle, pulled = 1.0f, zoom = 1.0f, tight = 1.0f;
    private double last = Double.NaN;
    private int bodies;
    /** The widest lens there is for people, and how far off a place of its own counts as being with them. */
    private static final float WIDEST = 34.0f, NEAR = 22.0f;
    /** What a place of its own steps back from, and how much, so that it need not see wider than that. */
    private final Vector3f about = new Vector3f(), before = new Vector3f();
    private float back = 1.0f, step, looks, signed = 1.0f;
    /** Which way he faced when it was put there. */
    private final Vector3f faced = new Vector3f(0.0f, 0.0f, -1.0f);
    /** Where it thinks the heads of those it is about are. */
    private final Vector3f[] heads = {new Vector3f(), new Vector3f()};

    /**
     * A camera on its stand does not go along with every nod and every look to the side: a head moves about in the picture, and only when it leaves
     * the place it has there does the picture come after it, slowly.
     */
    private Vector3f head(int which, Troupe.Part a, boolean fresh) {
        Vector3f known = heads[which], now = new Vector3f(a.eyes());
        boolean goes = a.walking();
        if (goes && a.flesh != null && a.flesh.whole()) {
            // Whoever walks bobs up and down, and the camera beside him does not.
            now.set(a.stands().x, now.y, a.stands().z).add(a.front().mul(0.06f * a.size()));
        }
        if (fresh) {
            return new Vector3f(known.set(now));
        }
        Vector3f off = new Vector3f(now).sub(known);
        float far = off.length(), free = (a.hovers ? 0.03f : 0.13f) * a.size();
        if (goes) {
            float k = 1.0f - (float) Math.exp(-step * 8.0f);
            known.add(off.x * k, off.y * (1.0f - (float) Math.exp(-step * 1.6f)), off.z * k);
        } else if (far > free) {
            known.add(off.mul((far - free) / far * (1.0f - (float) Math.exp(-step * (a.hovers ? 4.5f : 1.7f)))));
        }
        return new Vector3f(known);
    }

    public Lens(Kind kind, List<Integer> who, Troupe troupe) {
        this.kind = kind;
        this.who = who;
        this.troupe = troupe;
        mm = switch (kind) {
            // As long as Halo's own: of its shots half see less than 23 degrees from top to bottom, and only one in ten more than 32.
            case TIGHT -> 95.0f;
            case CLOSE -> 72.0f;
            case MEDIUM, OVER -> 50.0f;
            case HAND -> 66.0f;
            case WIDE, AT -> WIDEST;
            default -> 40.0f;
        };
    }

    void lasts(double seconds) {
        length = Math.max(seconds, 0.2);
    }

    /** Those it is about, and whom it looks at besides. */
    public List<Integer> sees() {
        if (on == null || on.who() < 0 || who.contains(on.who())) {
            return who;
        }
        List<Integer> all = new java.util.ArrayList<>(who);
        all.add(on.who());
        return all;
    }

    /** The place it looks at when that is nobody, as seen from there; null when it is somebody, or only a way to look. */
    public Vector3f spot(Vector3f from) {
        return on == null || on.place() == null ? null : new Vector3f(on.place());
    }

    public int main() {
        return who.isEmpty() ? -1 : who.getLast();
    }

    private Troupe.Part part(int i) {
        return troupe.parts.get(who.get(i));
    }

    private static Vector3f level(Vector3f v) {
        v.y = 0.0f;
        return v.lengthSquared() < 1.0e-6f ? v.set(0.0f, 0.0f, -1.0f) : v.normalize();
    }

    private static Vector3f turned(Vector3f v, double degrees) {
        return new Quaternionf().rotateY((float) Math.toRadians(degrees)).transform(new Vector3f(v));
    }

    /** Which side of the line between people the camera is on all through a scene; whoever cuts to the other side makes everybody look the wrong way. */
    public static final class Line {
        private final Vector3f off = new Vector3f();

        Vector3f beside(Vector3f along, boolean cross) {
            Vector3f n = new Vector3f(along).cross(0.0f, 1.0f, 0.0f).normalize();
            if (off.lengthSquared() < 0.5f) {
                off.set(n);
            } else if (n.dot(off) < 0.0f) {
                n.negate();
            }
            if (cross) {
                n.negate();
            }
            off.set(n);
            return n;
        }

        void side(Vector3f off) {
            this.off.set(off);
        }

        public void forget() {
            off.zero();
        }
    }

    /**
     * Where it is.
     *
     * @param t seconds into its shot; @param sight null where nothing is in the way
     * @return how wide it sees from side to side, in radians
     */
    public float at(double t, Line line, Sight sight, Troupe.Ground ground, Vector3f at, Quaternionf turn) {
        float dt = (float) (t - last);
        boolean fresh = Double.isNaN(last) || dt < 0.0f || dt > 0.5f || bodies != troupe.bodies();
        bodies = troupe.bodies();
        last = t;
        step = fresh ? 0.0f : dt;
        if (fresh) {
            zoom = tight = 1.0f;
            if (kind == Kind.TIGHT || kind == Kind.CLOSE || kind == Kind.MEDIUM || kind == Kind.FULL) {
                choose(line, sight, ground);
            } else if (kind == Kind.AT) {
                stepBack(sight);
            }
        }
        float half = 18.0f / (mm * back) * zoom, tall = half * 9.0f / 16.0f; // half the picture, a block away
        float u = (float) Math.clamp(t / length, 0.0, 1.0);
        u = u * 0.82f + 0.18f * u * u * (3.0f - 2.0f * u);
        Vector3f to = new Vector3f(), want = new Vector3f();
        float sx = 0.0f, sy = 0.20f; // where in the picture that is which it looks at, -1 to 1
        float[] put = {sx, sy};
        if (kind == Kind.AT) {
            want.set(place);
            if (then != null) {
                want.lerp(then, u * u * (3.0f - 2.0f * u) * 0.5f + u * 0.5f);
            }
            to.set(target(want));
            want.x += (want.x - about.x) * (back - 1.0f);
            want.z += (want.z - about.z) * (back - 1.0f);
            put[1] = on != null && on.who() >= 0 || on == null && !who.isEmpty() ? 0.15f : 0.02f;
        } else {
            shot(t, u, fresh, line, sight, half, tall, want, to, put);
        }
        want.y += height + crane * u;
        // Whoever it is about may be on his way, on his feet or through the air.
        boolean moves = who.stream().anyMatch(i -> troupe.parts.get(i).walking()) || !fresh && kind != Kind.AT && dt > 0.0f && to.distance(before) / dt > 0.5f;
        before.set(to);
        if (fresh) {
            eye.set(want);
            aim.set(to);
            pulled = 1.0f;
        } else {
            eye.lerp(want, 1.0f - (float) Math.exp(-dt * (moves ? 5.0f : kind == Kind.AT ? 60.0f : 2.2f)));
            aim.lerp(to, 1.0f - (float) Math.exp(-dt * (moves ? 7.0f : 3.4f)));
        }
        at.set(eye);
        if (sight != null && kind != Kind.AT && kind != Kind.POV) {
            // What has to be seen is who it is about, wherever it looks.
            Vector3f about = kind == Kind.WIDE || kind == Kind.FOLLOW ? middle : aim;
            float clear = sight.clear(about, at), all = about.distance(at);
            float most = clear >= 0.999f ? 1.0f : Math.max(clear - 0.22f / Math.max(all, 0.3f), 0.15f);
            if (fresh && most < 0.95f) {
                tight = Math.min(1.0f / most, 2.4f / zoom); // with his back to the wall he sees wider instead
            }
            pulled = fresh || most < pulled ? most : Math.min(most, pulled + dt * 0.4f);
            at.sub(about).mul(pulled).add(about);
        }
        if (ground != null && kind != Kind.POV) {
            float low = ground.at(at.x, at.z) + 0.35f;
            at.y = low > at.y ? low : at.y;
        }
        Vector3f way = new Vector3f(aim).sub(at);
        double yaw = Math.atan2(-way.x, -way.z) + Math.atan(put[0] * half * tight), pitch = Math.atan2(way.y, Math.hypot(way.x, way.z)) - Math.atan(put[1] * tall * tight);
        float sway = hand * (moves ? 1.8f : 1.0f);
        yaw += Math.toRadians(0.9 * sway * wander(t * 0.55, 1) + 0.25 * sway * wander(t * 1.9, 2));
        pitch += Math.toRadians(0.7 * sway * wander(t * 0.5, 3) + 0.22 * sway * wander(t * 2.1, 4));
        turn.identity().rotateY((float) yaw).rotateX((float) pitch).rotateZ((float) Math.toRadians(roll + 0.5f * sway * wander(t * 0.4, 5)));
        return 2.0f * (float) Math.atan(half * tight);
    }

    private static float wander(double t, int seed) {
        return (float) (Math.sin(t * 2.1 + seed * 1.7) * 0.6 + Math.sin(t * 3.7 + seed * 4.1) * 0.4);
    }

    /** A wide lens near people looks like a door's spyhole. Where there is room behind it the camera goes back, and takes a longer one. */
    private void stepBack(Sight sight) {
        back = 1.0f;
        about.set(target(place));
        float far = about.distance(place), much = WIDEST / mm;
        if (much <= 1.0f || far > NEAR || still) {
            return;
        }
        for (Vector3f p : then == null ? List.of(place) : List.of(place, then)) {
            Vector3f there = new Vector3f(p).add((p.x - about.x) * (much - 1.0f) * 1.15f, 0.0f, (p.z - about.z) * (much - 1.0f) * 1.15f);
            float clear = sight == null ? 1.0f : sight.clear(p, there);
            much = clear >= 0.999f ? much : 1.0f + (much - 1.0f) * Math.max(clear - 0.1f, 0.0f);
        }
        back = much;
    }

    private Vector3f target(Vector3f from) {
        if (on == null) {
            return who.isEmpty() ? new Vector3f(from).add(0.0f, 0.0f, -5.0f) : new Vector3f(part(0).eyes());
        }
        return on.who() >= 0 ? new Vector3f(troupe.parts.get(on.who()).eyes()) : on.place() != null ? new Vector3f(on.place()) : new Vector3f(from).add(on.way());
    }

    /** All the kinds that find their place themselves. */
    private void shot(double t, float u, boolean fresh, Line line, Sight sight, float half, float tall, Vector3f want, Vector3f to, float[] put) {
        Troupe.Part a = part(who.size() - 1);
        float size = a.size();
        Vector3f eyes = head(0, a, fresh);
        if (fresh) {
            faced.set(kind == Kind.WIDE ? part(0).front() : a.shows()); // it does not swing round with whoever turns
        }
        float in = Float.isNaN(push) ? (still ? 0.0f : 0.05f) : push;
        float closer = (1.0f - in * u) * away;
        switch (kind) {
            case TIGHT, CLOSE, MEDIUM, FULL, HAND -> {
                Vector3f look = on != null ? level(target(eyes).sub(eyes)) : talksTo(a, eyes);
                // It goes round him and not through him when he turns or passes somebody.
                double way = Math.atan2(look.x, look.z);
                double off = Math.IEEEremainder(way - looks, Math.PI * 2.0);
                // Where he looks is his business, and whoever turns his back is seen from behind: a camera does not run around anybody.
                looks = fresh ? (float) way : looks + (float) off * (1.0f - (float) Math.exp(-step * (a.walking() ? 0.45f : 0.0f)));
                look.set((float) Math.sin(looks), 0.0f, (float) Math.cos(looks));
                if (fresh && kind == Kind.HAND) {
                    side.set(line.beside(look, cross));
                    angle = 34.0f;
                }
                float seen = seen() * size * crest(a);
                signed = fresh ? new Vector3f(look).cross(0.0f, 1.0f, 0.0f).dot(side) > 0.0f ? -1.0f : 1.0f : signed; // it stays on its side of him
                float sign = signed;
                Vector3f out = Float.isNaN(from) ? turned(look, sign * angle + orbit * u) : turned(faced, from + angle + orbit * u);
                float far = seen / (1.40f * tall) * closer;
                if (kind == Kind.HAND && a.flesh != null && a.flesh.whole()) {
                    eyes.set(a.flesh.wrist(a.bones, Flesh.LEFT).lerp(a.flesh.wrist(a.bones, Flesh.RIGHT), a.held.equals("unarmed") ? 1.0f : 0.5f));
                }
                to.set(eyes);
                want.set(eyes).add(out.mul(far)).add(0.0f, 0.02f * size, 0.0f);
                // Room in front of his face, and none behind it.
                float across = new Vector3f(look).dot(new Vector3f(to).sub(want).cross(0.0f, 1.0f, 0.0f).normalize());
                put[0] = kind == Kind.HAND ? 0.0f : -0.19f * Math.clamp(across * 1.6f, -1.0f, 1.0f);
                put[1] = switch (kind) {
                    case TIGHT -> 0.16f;
                    case CLOSE -> 0.20f - 0.45f * (crest(a) - 1.0f);
                    case HAND -> 0.03f;
                    case MEDIUM -> 0.36f;
                    default -> 0.52f;
                };
                if (a.hovers) {
                    put[1] = kind == Kind.MEDIUM ? 0.14f : 0.06f; // it is all head
                }
            }
            case OVER -> {
                Troupe.Part b = part(0);
                Vector3f back = head(1, b, fresh), ahead = level(new Vector3f(eyes).sub(back));
                if (fresh) {
                    side.set(line.beside(ahead, cross));
                }
                float s = b.size();
                want.set(back).add(new Vector3f(ahead).mul(-1.95f * s * closer)).add(new Vector3f(side).mul(0.98f * s)).add(0.0f, 0.20f * s, 0.0f);
                to.set(eyes);
                float right = new Vector3f(side).dot(new Vector3f(ahead).cross(0.0f, 1.0f, 0.0f)) > 0.0f ? 1.0f : -1.0f;
                put[0] = right * 0.20f;
                put[1] = 0.26f;
            }
            case TWO -> {
                Troupe.Part b = part(0);
                Vector3f other = head(1, b, fresh), between = new Vector3f(eyes).add(other).mul(0.5f), along = level(new Vector3f(eyes).sub(other));
                if (fresh) {
                    side.set(line.beside(along, cross));
                }
                float wide = (new Vector3f(eyes).sub(other).length() + 1.25f * Math.max(size, b.size())), far = Math.max(wide / (2.0f * half), 1.25f * Math.max(size, b.size()) / (1.40f * tall)) * closer;
                want.set(between).add(turned(side, 14.0 + orbit * u).mul(far)).add(0.0f, -0.10f * size, 0.0f);
                to.set(between);
                put[1] = 0.34f;
            }
            case WIDE -> {
                Vector3f middle = this.middle.zero();
                float reach = 0.0f;
                for (int i : who) {
                    middle.add(troupe.parts.get(i).stands());
                }
                middle.div(who.size());
                for (int i : who) {
                    reach = Math.max(reach, middle.distance(troupe.parts.get(i).stands()));
                }
                Troupe.Part lead = part(0);
                if (fresh) {
                    side.set(who.size() > 1 && Float.isNaN(from) ? line.beside(level(new Vector3f(part(1).stands()).sub(part(0).stands())), cross) : lead.front());
                }
                Vector3f out = Float.isNaN(from) ? turned(side, 24.0 + orbit * u) : turned(faced, from + orbit * u);
                float far = (reach + 1.9f * size) / half * 1.15f * closer;
                middle.y += 1.15f * size;
                want.set(middle).add(out.mul(far)).add(0.0f, 0.35f * size + 0.10f * far, 0.0f);
                to.set(middle);
                if (on != null) {
                    to.lerp(target(eyes), 0.5f);
                }
                put[1] = -0.04f;
            }
            case POV -> {
                want.set(eyes);
                to.set(target(eyes));
                if (on == null) {
                    to.set(eyes).add(a.flesh == null || a.flesh.head < 0 ? a.front() : a.flesh.facing(a.bones));
                }
                put[1] = 0.0f;
            }
            case FOLLOW, LEAD -> {
                Vector3f ahead = a.front(), beside = new Vector3f(ahead).cross(0.0f, 1.0f, 0.0f);
                boolean before = kind == Kind.LEAD;
                middle.set(eyes);
                want.set(eyes).add(new Vector3f(ahead).mul((before ? 2.85f : -2.6f) * size * closer)).add(beside.mul((before ? 0.55f : 0.62f) * size)).add(0.0f, before ? -0.05f : 0.22f * size, 0.0f);
                to.set(before ? eyes : on != null ? target(eyes) : new Vector3f(eyes).add(ahead.mul(5.0f)).add(0.0f, -0.25f, 0.0f));
                put[1] = before ? 0.28f : 0.08f;
            }
            default -> {
            }
        }
    }

    /** In a picture of his whole body it does not count. */
    private float crest(Troupe.Part a) {
        return kind == Kind.TIGHT || kind == Kind.CLOSE ? a.crest : kind == Kind.MEDIUM ? 1.0f + (a.crest - 1.0f) * 0.4f : 1.0f;
    }

    /** How much of somebody of a man's size is in the picture from top to bottom, in blocks. */
    private float seen() {
        return switch (kind) {
            case TIGHT -> 0.60f;
            case CLOSE -> 0.98f;
            case HAND -> 0.55f;
            case MEDIUM -> 1.45f;
            default -> 2.55f;
        };
    }

    /** Whom somebody stands across from: along that line he is looked at. */
    private Vector3f talksTo(Troupe.Part a, Vector3f eyes) {
        Troupe.Part near = null;
        float best = Float.MAX_VALUE;
        for (Troupe.Part p : troupe.parts) {
            if (p != a && p.bones != null && p.flesh.whole()) {
                // Whoever is right in front of him, rather than whoever stands at his elbow.
                Vector3f to = new Vector3f(p.stands()).sub(a.stands());
                float far = to.length() * (1.5f - level(to).dot(a.shows()));
                if (far < best) {
                    best = far;
                    near = p;
                }
            }
        }
        Vector3f way = near == null || near.stands().distance(a.stands()) > 9.0f ? a.shows() : level(new Vector3f(near.eyes()).sub(eyes));
        // When he faces elsewhere, the camera does not look at the back of his head.
        return way.dot(a.shows()) < 0.5f ? a.shows() : way;
    }

    /**
     * Finds a place for a picture of one of them: how far off the line along which he looks, and how near. Nothing may be in between, be it a wall or somebody's
     * shoulder; where there is no room for a long lens, the camera goes in and sees wider, and the face stays as large.
     */
    private void choose(Line line, Sight sight, Troupe.Ground ground) {
        Troupe.Part a = part(who.size() - 1);
        Vector3f eyes = new Vector3f(a.eyes()), look = on != null ? level(target(eyes).sub(eyes)) : talksTo(a, eyes);
        side.set(line.beside(look, cross));
        float sign = new Vector3f(look).cross(0.0f, 1.0f, 0.0f).dot(side) > 0.0f ? -1.0f : 1.0f, best = -99.0f;
        for (float near : new float[] {1.0f, 1.3f, 1.65f, 2.1f}) {
            float half = 18.0f / mm * near, far = seen() * a.size() * crest(a) / (1.40f * half * 9.0f / 16.0f) * away;
            for (float way : Float.isNaN(from) ? WAYS : ASIDE) {
                Vector3f out = Float.isNaN(from) ? turned(look, sign * way) : turned(a.shows(), from + way), there = new Vector3f(eyes).add(out.mul(far));
                if (ground != null) {
                    float low = ground.at(there.x, there.z) + 0.35f;
                    there.y = low > there.y ? low : there.y;
                }
                float aside = (Math.abs(way) - 32.0f) / 58.0f, score = -(near - 1.0f) * 0.45f - (Float.isNaN(from) ? aside * aside * 0.35f + (way < 0.0f || way > 90.0f ? 0.35f : 0.0f) : Math.abs(way) * 0.006f);
                if (Float.isNaN(from) && out.dot(a.shows()) < 0.1f) {
                    score -= 0.9f; // the back of his head
                }
                if (a.held.equals("hammer") && Float.isNaN(from) && new Vector3f(there).sub(eyes).normalize().dot(new Vector3f(a.front()).cross(0.0f, 1.0f, 0.0f)) < 0.1f) {
                    score -= 0.9f; // he has it over that shoulder, in front of his face
                }
                if (sight != null) {
                    float clear = sight.clear(eyes, there);
                    score -= clear < 0.999f ? 0.5f + (1.0f - clear) : 0.0f;
                }
                Vector3f to = level(new Vector3f(eyes).sub(there));
                for (Troupe.Part p : troupe.parts) {
                    if (p == a || p.bones == null || !p.flesh.whole() && !p.hovers) {
                        continue;
                    }
                    Vector3f off = new Vector3f(p.eyes()).sub(there);
                    float ahead = off.x * to.x + off.z * to.z, beside = Math.abs(off.x * to.z - off.z * to.x), wide = p.hovers ? 0.40f : 0.46f * p.size();
                    if (Math.hypot(off.x, off.z) < wide + 0.25f) {
                        score -= 1.5f; // in his own chest
                    } else if (ahead > 0.0f && ahead < far) {
                        // How far into the picture he comes from its side, and whether he covers the face.
                        float in = half * ahead - (beside - wide);
                        score -= beside - wide < 0.12f * ahead ? 1.2f : in > 0.0f ? 0.06f + 0.36f * Math.min(in / (half * ahead), 1.0f) : 0.0f;
                    }
                }
                if (score > best + 0.001f) {
                    best = score;
                    angle = way;
                    zoom = near;
                }
            }
        }
    }

    /** And off the way that was asked for. */
    private static final float[] ASIDE = {0.0f, 14.0f, -14.0f, 28.0f, -28.0f, 44.0f, -44.0f, 62.0f, -62.0f};
    private static final float[] WAYS = {36.0f, 26.0f, 46.0f, 16.0f, 58.0f, 72.0f, 86.0f, -26.0f, -42.0f, 104.0f, -64.0f};
}
