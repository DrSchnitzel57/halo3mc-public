package dev.halo3mc.client.hud;

import dev.halo3mc.arena.Chart;
import dev.halo3mc.client.match.MatchClient;
import dev.halo3mc.client.model.HaloTextures;
import dev.halo3mc.match.MatchView;
import dev.halo3mc.match.MatchView.Chair;
import dev.halo3mc.match.MatchView.Sign;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2f;

/** The map of a battle royale: the land, the ring about it and where it goes next; small in a corner, large when asked for. */
public final class HudRoyale {
    /** How many dots of the picture one of the chart's cells has to every side. */
    private static final int FINE = 5;
    private static final int NOW = 0xFFFF7A2E, NEXT = 0xFFFFFFFF, OWN = 0xFFFFE14D, FRIEND = 0xFF5BE07A, BASE = 0xFFFF4B4B, SUPPLY = 0xFFFFC23D, FALLEN = 0xFF7FD2FF;
    private static final int[] COLOURS = {0x2B5D86, 0x5F8B45, 0x3E6B3B, 0xC2AE77, 0xE3EAEE, 0x85888A, 0xB06A3C, 0x4C7D33};
    private static final HudCanvas.Paint PAINT = new HudCanvas.Paint();
    private static final Matrix3x2f TO = new Matrix3x2f();

    private static Chart chart;
    private static HaloTextures.Entry picture;
    /** The ring as it is drawn, which goes smoothly from one word of the server to the next. */
    private static double x, z, wide;
    private static long seen;

    private HudRoyale() {
    }

    /** The land has come. */
    public static void land(Chart now) {
        clear();
        chart = now;
    }

    public static void clear() {
        chart = null;
        HaloTextures.forget(picture);
        picture = null;
        wide = 0.0;
    }

    private static Sign place(MatchView v, int shape) {
        return v.signs().stream().filter(s -> s.kind().equals("place") && s.shape() == shape).findFirst().orElse(null);
    }

    /** Where the ring is in this picture: its middle, and how far it goes as y; null when there is none. */
    public static Vec3 ring(MatchView v) {
        Sign s = v == null || !v.kind().equals("royale") ? null : place(v, 4);
        if (s == null) {
            return null;
        }
        long now = System.nanoTime();
        double dt = Math.clamp((now - seen) / 1.0e9, 0.0, 0.5), by = wide <= 0.0 || Math.hypot(s.at().x - x, s.at().z - z) > 200.0 ? 1.0 : 1.0 - Math.exp(-dt * 3.0);
        seen = now;
        x += (s.at().x - x) * by;
        z += (s.at().z - z) * by;
        wide += (s.wide() - wide) * by;
        return new Vec3(x, Math.max(0.5, wide), z);
    }

    /** The land seen from above, with the sun in the north-west. */
    private static void paint() {
        int n = Chart.SIZE * FINE;
        int[] dots = new int[n * n];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < n; k++) {
                float a = (i + 0.5f) / FINE - 0.5f, b = (k + 0.5f) / FINE - 0.5f;
                float h = high(a, b), fall = (high(a + 0.6f, b) - high(a - 0.6f, b) + high(a, b + 0.6f) - high(a, b - 0.6f)) * 0.5f;
                int kind = chart.kindOf(Math.clamp(Math.round(a), 0, Chart.SIZE - 1), Math.clamp(Math.round(b), 0, Chart.SIZE - 1));
                boolean wet = h < chart.sea;
                float light = wet ? Math.clamp(1.0f - (chart.sea - h) * 0.02f, 0.55f, 1.0f) : Math.clamp(0.86f + fall * 0.045f + (h - chart.sea) * 0.0022f, 0.45f, 1.35f);
                if (!wet && Math.floorMod(Mth.floor(h), 12) == 0) {
                    light *= 0.93f; // lines of the same height
                }
                int c = COLOURS[wet ? Chart.WATER : kind == Chart.WATER ? Chart.SAND : kind];
                dots[k * n + i] = 0xFF000000 | tone(c >> 16, light) << 16 | tone(c >> 8, light) << 8 | tone(c, light);
            }
        }
        picture = HaloTextures.painted("chart", n, n, dots);
    }

    private static int tone(int c, float light) {
        return Math.clamp(Math.round((c & 255) * light), 0, 255);
    }

    private static float high(float a, float b) {
        int i = Math.clamp(Mth.floor(a), 0, Chart.SIZE - 2), k = Math.clamp(Mth.floor(b), 0, Chart.SIZE - 2);
        float u = Math.clamp(a - i, 0.0f, 1.0f), w = Math.clamp(b - k, 0.0f, 1.0f);
        return Mth.lerp(w, Mth.lerp(u, chart.highOf(i, k), chart.highOf(i + 1, k)), Mth.lerp(u, chart.highOf(i, k + 1), chart.highOf(i + 1, k + 1)));
    }

    static void draw(HudCanvas canvas, HudFile.Skin skin, MatchView v, boolean large) {
        if (chart == null || !v.kind().equals("royale")) {
            return;
        }
        if (picture == null) {
            paint();
        }
        Vec3 ring = ring(v);
        double half = large || ring == null ? chart.reach : Math.clamp(ring.y * 1.15, 60.0, chart.reach);
        double midX = large || ring == null ? chart.x : Mth.lerp(half / chart.reach, ring.x, chart.x), midZ = large || ring == null ? chart.z : Mth.lerp(half / chart.reach, ring.z, chart.z);
        float size = large ? 540.0f : 138.0f, left = large ? (canvas.wide - size) * 0.5f : canvas.wide * (1.0f - skin.safeX) - size, top = large ? 96.0f : HudFile.HIGH * 0.5f - 8.0f;
        new Sheet(canvas, midX, midZ, half, left, top, size).draw(v, ring, large);
    }

    /** One drawing of it. */
    private record Sheet(HudCanvas canvas, double midX, double midZ, double half, float left, float top, float size) {
        float px(double at) {
            return left + (float) ((at - midX) / half * 0.5 + 0.5) * size;
        }

        float py(double at) {
            return top + (float) ((at - midZ) / half * 0.5 + 0.5) * size;
        }

        boolean on(float x, float y) {
            return x >= left && y >= top && x <= left + size && y <= top + size;
        }

        void draw(MatchView v, Vec3 ring, boolean large) {
            box(left - 3.0f, top - 3.0f, size + 6.0f, size + 6.0f, 0xFF05080C, large ? 1.0f : 0.6f);
            float u0 = share(midX - half, chart.x), v0 = share(midZ - half, chart.z), u1 = share(midX + half, chart.x), v1 = share(midZ + half, chart.z);
            canvas.quad(picture, false, TO.translation(left, top), 0.0f, 0.0f, 0.0f, size, size, u0, v0, u1, v1, PAINT.set(HudCanvas.Kind.PICTURE, large ? 1.0f : 0.85f, 0xFFFFFFFF));
            Sign next = place(v, 5);
            if (next != null && next.wide() > 1.0f) {
                circle(next.at().x, next.at().z, next.wide(), NEXT, large ? 2.4f : 1.6f, 0.9f);
            }
            if (ring != null) {
                circle(ring.x, ring.z, ring.y, NOW, large ? 3.6f : 2.4f, 1.0f);
            }
            float dot = large ? 9.0f : 5.0f;
            for (Sign s : v.signs()) {
                int c = switch (s.kind()) {
                    case "base", "base far" -> BASE;
                    case "supply" -> SUPPLY;
                    case "fallen" -> FALLEN;
                    case "friend far" -> FRIEND;
                    default -> 0;
                };
                if (c != 0) {
                    dot(px(s.at().x), py(s.at().z), dot * (s.kind().startsWith("friend") ? 0.9f : 1.2f), c);
                    if (large && !s.kind().startsWith("friend")) {
                        name(s.kind().startsWith("base") ? "Enemy base" : s.kind().equals("supply") ? "Supply drop" : "Bring him back", px(s.at().x), py(s.at().z) + 9.0f, c);
                    }
                }
            }
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer me = mc.player;
            float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            for (Chair c : v.chairs()) {
                if (c != v.mine() && c.alive() && c.entity() >= 0 && v.friend(c, v.mine()) && mc.level.getEntity(c.entity()) != null) {
                    Vec3 at = mc.level.getEntity(c.entity()).getPosition(part);
                    dot(px(at.x), py(at.z), dot * 0.9f, FRIEND);
                }
            }
            Vec3 at = me.getPosition(part);
            float x = Math.clamp(px(at.x), left, left + size), y = Math.clamp(py(at.z), top, top + size), turn = (float) Math.toRadians(me.getViewYRot(part));
            float ahead = dot * 2.2f;
            TO.translation(x, y).rotate(turn);
            canvas.quad(null, false, TO, 0.0f, -1.3f, 0.0f, 1.3f, ahead, 0.0f, 0.0f, 1.0f, 1.0f, PAINT.set(HudCanvas.Kind.SOLID, 1.0f, OWN));
            dot(x, y, dot * 1.25f, OWN);
        }

        private static float share(double at, int middle) {
            return (float) (((at - middle) / chart.reach + 1.0) * 0.5);
        }

        void dot(float x, float y, float wide, int c) {
            x = Math.clamp(x, left, left + size);
            y = Math.clamp(y, top, top + size);
            for (int i = 0; i < 2; i++) {
                float h = wide * 0.5f + (i == 0 ? 1.6f : 0.0f);
                TO.translation(x, y).rotate((float) Math.PI / 4.0f);
                canvas.quad(null, false, TO, 0.0f, -h, -h, h, h, 0.0f, 0.0f, 1.0f, 1.0f, PAINT.set(HudCanvas.Kind.SOLID, i == 0 ? 0.7f : 1.0f, i == 0 ? 0xFF000000 : c));
            }
        }

        void circle(double cx, double cz, double far, int c, float thick, float alpha) {
            int n = 72;
            for (int i = 0; i < n; i++) {
                double a = Math.PI * 2.0 * i / n, b = Math.PI * 2.0 * (i + 1) / n;
                float x0 = px(cx + Math.cos(a) * far), y0 = py(cz + Math.sin(a) * far), x1 = px(cx + Math.cos(b) * far), y1 = py(cz + Math.sin(b) * far);
                if (!on(x0, y0) || !on(x1, y1)) {
                    continue;
                }
                float long_ = (float) Math.hypot(x1 - x0, y1 - y0);
                TO.translation(x0, y0).rotate((float) Math.atan2(y1 - y0, x1 - x0));
                canvas.quad(null, false, TO, 0.0f, -0.5f, -thick * 0.5f, long_ + 0.5f, thick * 0.5f, 0.0f, 0.0f, 1.0f, 1.0f, PAINT.set(HudCanvas.Kind.SOLID, alpha, c));
            }
        }

        void box(float x, float y, float w, float h, int c, float alpha) {
            canvas.quad(null, false, TO.translation(x, y), 0.0f, 0.0f, 0.0f, w, h, 0.0f, 0.0f, 1.0f, 1.0f, PAINT.set(HudCanvas.Kind.SOLID, alpha, c));
        }

        void name(String text, float x, float y, int c) {
            HudFont font = HudFont.of("body_text");
            if (font != null && on(x, y)) {
                canvas.text(font, text, x + 1.0f, y + 1.0f, 0.8f, 0.0f, -1.0f, 0xFF000000, 0.8f);
                canvas.text(font, text, x, y, 0.8f, 0.0f, -1.0f, c, 1.0f);
            }
        }
    }
}
