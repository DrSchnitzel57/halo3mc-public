package dev.halo3mc.client.loose;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloMaterial;
import dev.halo3mc.client.model.HaloModel;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.motion.HaloPose;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * What hangs on things and swings by itself: the cloth of a flag, fastened to its pole as its files say, and the antennas
 * of vehicles. Each is a net or a string of points; the model bends with them because every point is a bone of it.
 */
public final class Dangles {
    public static final Dangles INSTANCE = new Dangles();
    private static final double STEP = 1.0 / 60.0;
    private static final float THICK = 0.011f;

    /** One of {@code widgets.json}. */
    private record Kind(String second, int wide, int high, double stepX, double stepY, int iterations, double weight, double drag, double wind, double flap,
                        double[] pieces, double spring, HaloModel model) {
        boolean cloth() {
            return pieces == null;
        }

        int points() {
            return cloth() ? wide * high : pieces.length + 1;
        }
    }

    private final Map<String, Kind> kinds = new HashMap<>();
    private final Map<String, Hung> hung = new HashMap<>();
    private boolean read;
    private Level level;
    private long frame;

    /** One of them somewhere. */
    private final class Hung {
        final Kind kind;
        final Vector3d[] now;
        final Vector3d[] was;
        final boolean[] held;
        final Matrix4f[] bones;
        HaloLook from;
        HaloLook look;
        long seen;
        double late;

        Hung(Kind kind) {
            this.kind = kind;
            now = new Vector3d[kind.points()];
            was = new Vector3d[now.length];
            held = new boolean[now.length];
            bones = HaloPose.matrices(now.length);
        }

        private void put(int i, double x, double y, double z) {
            if (now[i] == null) {
                now[i] = new Vector3d(x, y, z);
                was[i] = new Vector3d(x, y, z);
            } else {
                now[i].set(x, y, z);
            }
        }

        /** The corners of the cloth go where the pole is. */
        boolean fasten(List<Matrix4f> marks, List<Matrix4f> seconds, Vec3 eye) {
            if (marks.isEmpty()) {
                return false;
            }
            if (!kind.cloth()) {
                Matrix4f m = marks.getFirst();
                Vector3f p = m.getTranslation(new Vector3f());
                boolean first = now[0] == null || now[0].distanceSquared(eye.x + p.x, eye.y + p.y, eye.z + p.z) > 25.0;
                Vector3f up = m.getColumn(2, new Vector3f()).normalize().negate(); // an antenna goes the way its marker looks
                double far = 0.0;
                for (int i = 0; i < now.length; i++) {
                    if (first) {
                        now[i] = null;
                        put(i, eye.x + p.x + up.x * far, eye.y + p.y + up.y * far, eye.z + p.z + up.z * far);
                    }
                    far += i < kind.pieces.length ? kind.pieces[i] : 0.0;
                }
                put(0, eye.x + p.x, eye.y + p.y, eye.z + p.z);
                straight.set(up);
                side.set(m.getColumn(0, new Vector3f()).normalize());
                return true;
            }
            if (seconds.isEmpty()) {
                return false;
            }
            Vector3d end = place(seconds.getFirst(), eye);
            List<Vector3d> pole = new ArrayList<>();
            for (Matrix4f m : marks) {
                pole.add(place(m, eye));
            }
            pole.sort(java.util.Comparator.comparingDouble(q -> q.distanceSquared(end)));
            Vector3d top = pole.getFirst(), low = pole.getLast();
            boolean first = now[0] == null || now[0].distanceSquared(top) > 25.0;
            if (first) {
                Vector3d across = new Vector3d(end).sub(top).div(kind.wide - 1), down = new Vector3d(low).sub(top).div(kind.high - 1);
                for (int y = 0; y < kind.high; y++) {
                    for (int x = 0; x < kind.wide; x++) {
                        int i = y * kind.wide + x;
                        now[i] = null;
                        put(i, top.x + across.x * x + down.x * y, top.y + across.y * x + down.y * y, top.z + across.z * x + down.z * y);
                    }
                }
            }
            for (Vector3d q : pole) {
                int y = Math.clamp(Math.round(q.distance(top) / kind.stepY), 0, kind.high - 1);
                put(y * kind.wide, q.x, q.y, q.z);
                held[y * kind.wide] = true;
            }
            put(kind.wide - 1, end.x, end.y, end.z);
            held[kind.wide - 1] = true;
            return true;
        }

        final Vector3f straight = new Vector3f(0, 1, 0);
        final Vector3f side = new Vector3f(1, 0, 0);

        void move(double dt, Vec3 wind) {
            late = Math.min(late + dt, 0.1);
            int steps = (int) (late / STEP);
            late -= steps * STEP;
            if (!kind.cloth()) {
                whip(wind, steps);
                return;
            }
            for (int i = 0; i < steps; i++) {
                flutter(wind);
            }
        }

        private void flutter(Vec3 wind) {
            int w = kind.wide, h = kind.high;
            Vector3d a = new Vector3d(), b = new Vector3d(), n = new Vector3d(), air = new Vector3d();
            double t = System.nanoTime() / 1.0e9 % 1000.0;
            for (int i = 0; i < now.length; i++) {
                if (held[i]) {
                    was[i].set(now[i]);
                    continue;
                }
                int x = i % w, y = i / w;
                Vector3d p = now[i], q = was[i];
                double vx = (p.x - q.x) * (1.0 - kind.drag), vy = (p.y - q.y) * (1.0 - kind.drag), vz = (p.z - q.z) * (1.0 - kind.drag);
                a.set(now[y * w + Math.min(w - 1, x + 1)]).sub(now[y * w + Math.max(0, x - 1)]);
                b.set(now[Math.max(0, y - 1) * w + x]).sub(now[Math.min(h - 1, y + 1) * w + x]);
                a.cross(b, n);
                if (n.lengthSquared() > 1.0e-12) {
                    n.normalize();
                }
                double gust = 1.0 + kind.flap * 4.0 * Math.sin(t * 6.3 + x * 0.9 + y * 0.6) * Math.sin(t * 2.1 + y * 0.4);
                air.set(wind.x * gust - vx / STEP, wind.y - vy / STEP, wind.z * gust - vz / STEP);
                double push = n.dot(air) * kind.wind / 0.15 * 2.2 / Math.max(0.1, kind.weight) * STEP * STEP;
                q.set(p);
                p.add(vx + n.x * push, vy + n.y * push - Arms.GRAVITY * STEP * STEP, vz + n.z * push);
            }
            for (int round = 0; round < kind.iterations * 2; round++) {
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int i = y * w + x;
                        if (x + 1 < w) {
                            tie(i, i + 1, kind.stepX, 1.0);
                        }
                        if (y + 1 < h) {
                            tie(i, i + w, kind.stepY, 1.0);
                        }
                        if (x + 1 < w && y + 1 < h) {
                            double across = Math.hypot(kind.stepX, kind.stepY);
                            tie(i, i + w + 1, across, 0.5);
                            tie(i + 1, i + w, across, 0.5);
                        }
                        if (x + 2 < w) {
                            tie(i, i + 2, kind.stepX * 2.0, 0.15);
                        }
                        if (y + 2 < h) {
                            tie(i, i + 2 * w, kind.stepY * 2.0, 0.15);
                        }
                    }
                }
            }
        }

        private void tie(int i, int j, double length, double hard) {
            Vector3d a = now[i], b = now[j];
            double x = b.x - a.x, y = b.y - a.y, z = b.z - a.z, l = Math.sqrt(x * x + y * y + z * z);
            if (l < 1.0e-9) {
                return;
            }
            double off = (l - length) / l * hard;
            double mine = held[i] ? 0.0 : held[j] ? 1.0 : 0.5, theirs = held[j] ? 0.0 : held[i] ? 1.0 : 0.5;
            a.add(x * off * mine, y * off * mine, z * off * mine);
            b.sub(x * off * theirs, y * off * theirs, z * off * theirs);
        }

        // How far the tip of an antenna is from where it wants to be, slowly and in its quicker shiver, and how fast.
        private final Vector3d tip = new Vector3d(), tipped = new Vector3d(), shiver = new Vector3d(), shivered = new Vector3d();
        private final Vector3d foot = new Vector3d(Double.NaN), step = new Vector3d();

        /** Steel: the tip stays behind when the foot is moved, and swings back; the pieces between them make a curve of it. */
        private void whip(Vec3 wind, int steps) {
            double length = 0.0;
            for (double p : kind.pieces) {
                length += p;
            }
            Vector3d rest = new Vector3d(straight).mul(length), base = now[0];
            if (steps > 0) {
                step.set(foot.isFinite() && foot.distanceSquared(base) < 25.0 ? base : foot.set(base)).sub(foot).div(steps);
                foot.set(base);
            }
            double slow = Mth.TWO_PI * 1.8 * Math.sqrt(kind.spring / 0.25) / Math.pow(length, 0.7), quick = slow * 4.5;
            for (int i = 0; i < steps; i++) {
                tip.sub(step);
                shiver.sub(step);
                swing(tip, tipped, slow, 0.07, wind, 0.35);
                swing(shiver, shivered, quick, 0.05, wind, 0.1);
            }
            double most = length * 0.9;
            limit(tip, tipped, most);
            limit(shiver, shivered, most * 0.5);
            Vector3d to = new Vector3d();
            for (int i = 1; i < now.length; i++) {
                double t = (double) i / kind.pieces.length;
                to.set(rest).mul(t).add(base).fma(t * t, tip).fma(0.3 * Math.sin(Math.PI * t), shiver).sub(now[i - 1]);
                if (to.lengthSquared() < 1.0e-12) {
                    to.set(straight);
                }
                now[i].set(to.normalize(kind.pieces[i - 1])).add(now[i - 1]);
            }
        }

        /** One step of something on a spring that has the air to push through, whose foot has already moved on. */
        private void swing(Vector3d far, Vector3d fast, double pace, double damp, Vec3 wind, double air) {
            double drag = 2.0 * damp * pace;
            fast.add((-pace * pace * far.x - drag * fast.x + air * (wind.x - step.x / STEP)) * STEP,
                    (-pace * pace * far.y - drag * fast.y - air * step.y / STEP) * STEP, (-pace * pace * far.z - drag * fast.z + air * (wind.z - step.z / STEP)) * STEP);
            far.fma(STEP, fast);
        }

        private static void limit(Vector3d far, Vector3d fast, double most) {
            double l = far.length();
            if (l > most) {
                far.mul(most / l);
                fast.mul(0.8);
            }
        }

        void bend(Vec3 eye) {
            Vector3f x = new Vector3f(), y = new Vector3f(), z = new Vector3f();
            if (kind.cloth()) {
                int w = kind.wide, h = kind.high;
                for (int i = 0; i < now.length; i++) {
                    int cx = i % w, cy = i / w;
                    Vector3d l = now[cy * w + Math.max(0, cx - 1)], r = now[cy * w + Math.min(w - 1, cx + 1)];
                    Vector3d u = now[Math.max(0, cy - 1) * w + cx], d = now[Math.min(h - 1, cy + 1) * w + cx];
                    x.set((float) (r.x - l.x), (float) (r.y - l.y), (float) (r.z - l.z)).normalize();
                    y.set((float) (u.x - d.x), (float) (u.y - d.y), (float) (u.z - d.z));
                    x.cross(y, z).normalize();
                    z.cross(x, y).normalize();
                    set(i, x, y, z, eye);
                }
                return;
            }
            for (int i = 0; i < now.length; i++) {
                Vector3d a = now[Math.max(0, i - 1)], b = now[Math.min(now.length - 1, i + 1)];
                y.set((float) (b.x - a.x), (float) (b.y - a.y), (float) (b.z - a.z)).normalize();
                side.cross(y, z).normalize();
                y.cross(z, x).normalize();
                set(i, x, y, z, eye);
            }
        }

        private void set(int i, Vector3f x, Vector3f y, Vector3f z, Vec3 eye) {
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) {
                return;
            }
            bones[i].set(x.x, x.y, x.z, 0.0f, y.x, y.y, y.z, 0.0f, z.x, z.y, z.z, 0.0f,
                    (float) (now[i].x - eye.x), (float) (now[i].y - eye.y), (float) (now[i].z - eye.z), 1.0f);
        }
    }

    private static Vector3d place(Matrix4f m, Vec3 eye) {
        return new Vector3d(eye.x + m.m30(), eye.y + m.m31(), eye.z + m.m32());
    }

    private Dangles() {
    }

    /** The player's files changed, or the world did. */
    public void clear() {
        hung.clear();
        kinds.values().forEach(k -> k.model.release());
        kinds.clear();
        read = false;
    }

    /** Draws and moves everything that hangs on what was drawn in this picture. */
    public void draw(PoseStack poseStack, SubmitNodeCollector collector) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            hung.clear();
        }
        if (level == null) {
            return;
        }
        if (!read) {
            read();
        }
        frame++;
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        double dt = mc.isPaused() ? 0.0 : Pictures.seconds();
        Vec3 wind = wind(level);
        FxModels.hanging((key, a, marks, look) -> {
            Kind kind = kinds.get(a.path());
            if (kind == null) {
                return;
            }
            Hung h = hung.computeIfAbsent(key, k -> new Hung(kind));
            if (h.kind != kind || !h.fasten(marks.apply(a.marker()), kind.cloth() ? marks.apply(kind.second) : List.of(), eye)) {
                return;
            }
            h.seen = frame;
            if (h.from != look) {
                h.from = look;
                h.look = HaloLook.of(kind.model, look);
            }
            h.move(dt, wind);
            h.bend(eye);
            Vector3d at = h.now[h.now.length / 2];
            BlockPos in = BlockPos.containing(at.x, at.y, at.z);
            int light = LightCoordsUtil.pack(level.getBrightness(LightLayer.BLOCK, in), level.getBrightness(LightLayer.SKY, in));
            HaloModelDrawer.show(h.look, poseStack, collector, light, h.bones);
        });
        for (Iterator<Hung> it = hung.values().iterator(); it.hasNext(); ) {
            if (frame - it.next().seen > 120) {
                it.remove();
            }
        }
    }

    /** A breeze that wanders about, and more of it in the rain. */
    private static Vec3 wind(Level level) {
        double t = (level.getGameTime() % 72000L) / 20.0;
        double way = 0.8 + 0.7 * Math.sin(t * 0.07) + 0.3 * Math.sin(t * 0.31);
        double strong = 1.6 + 0.9 * Math.sin(t * 0.23) * Math.sin(t * 0.11) + 3.5 * level.getRainLevel(1.0f) + 3.0 * level.getThunderLevel(1.0f);
        return new Vec3(Math.cos(way) * strong, 0.0, Math.sin(way) * strong);
    }

    // ------------------------------------------------------------------ reading

    private void read() {
        read = true;
        try {
            byte[] file = HaloFiles.read("widgets.json");
            if (file == null) {
                return;
            }
            JsonObject all = JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : all.getAsJsonObject("cloths").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                int w = o.getAsJsonArray("size").get(0).getAsInt(), h = o.getAsJsonArray("size").get(1).getAsInt();
                kinds.put(e.getKey(), new Kind(o.get("second").getAsString(), w, h, o.getAsJsonArray("step").get(0).getAsDouble(),
                        o.getAsJsonArray("step").get(1).getAsDouble(), o.get("iterations").getAsInt(), o.get("weight").getAsDouble(), o.get("drag").getAsDouble(),
                        o.get("wind").getAsDouble(), o.get("flap").getAsDouble(), null, 0.0, net(e.getKey(), w, h, o.getAsJsonObject("material"))));
            }
            for (Map.Entry<String, JsonElement> e : all.getAsJsonObject("antennas").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                JsonArray p = o.getAsJsonArray("pieces");
                double[] pieces = new double[p.size()];
                for (int i = 0; i < pieces.length; i++) {
                    pieces[i] = p.get(i).getAsDouble();
                }
                kinds.put(e.getKey(), new Kind("", 0, 0, 0, 0, 0, 0, 0, 0, 0, pieces, o.get("spring").getAsDouble(), rod(e.getKey(), pieces.length + 1, o.getAsJsonArray("colour"))));
            }
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: what hangs on things cannot be read", e);
        }
    }

    /** A cloth of so many points, each a bone, seen from both sides. */
    private static HaloModel net(String name, int w, int h, JsonObject material) {
        ByteBuffer v = ByteBuffer.allocate(w * h * 2 * HaloModel.VERTEX_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer t = ByteBuffer.allocate((w - 1) * (h - 1) * 24).order(ByteOrder.LITTLE_ENDIAN);
        for (int side = 0; side < 2; side++) {
            for (int i = 0; i < w * h; i++) {
                HaloModel.corner(v, new Vector3f(), i % w / (w - 1.0f), i / w / (h - 1.0f), new Vector3f(0, 0, side == 0 ? 1 : -1), new Vector3f(1, 0, 0), side == 0, i);
            }
            int first = side * w * h;
            for (int y = 0; y < h - 1; y++) {
                for (int x = 0; x < w - 1; x++) {
                    int a = first + y * w + x, b = a + 1, c = b + w, d = a + w;
                    for (int k : side == 0 ? new int[] {a, d, c, a, c, b} : new int[] {a, c, d, a, b, c}) {
                        t.putShort((short) k);
                    }
                }
            }
        }
        return HaloModel.strung(name, new HaloMaterial(material), w * h, v.flip(), t.flip());
    }

    /** A thin rod that tapers off. */
    private static HaloModel rod(String name, int points, JsonArray colour) {
        int around = 4;
        ByteBuffer v = ByteBuffer.allocate(points * around * HaloModel.VERTEX_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer t = ByteBuffer.allocate((points - 1) * around * 12).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < points; i++) {
            float r = THICK * (1.0f - 0.7f * i / points);
            for (int k = 0; k < around; k++) {
                float a = k * Mth.TWO_PI / around;
                Vector3f out = new Vector3f(Mth.cos(a), 0.0f, Mth.sin(a));
                HaloModel.corner(v, new Vector3f(out).mul(r), 0.0f, 0.0f, out, new Vector3f(0, 1, 0), true, i);
                if (i + 1 < points) {
                    int p = i * around + k, q = i * around + (k + 1) % around;
                    for (int c : new int[] {p, p + around, q + around, p, q + around, q}) {
                        t.putShort((short) c);
                    }
                }
            }
        }
        JsonObject m = JsonParser.parseString("{\"shader\":\"antenna\",\"group\":\"rmsh\",\"opt\":{\"albedo\":\"constant_color\",\"material_model\":\"diffuse_only\"},\"maps\":{},\"vals\":{},\"anim\":[],\"layer\":2}").getAsJsonObject();
        m.getAsJsonObject("vals").add("albedo_color", colour);
        return HaloModel.strung(name, new HaloMaterial(m), points, v.flip(), t.flip());
    }

    /** Who tells what hangs where. */
    public interface Hook {
        /** @param marks every place of a marker's name on the thing it hangs on, seen from the camera */
        void hang(String key, HaloObject.Attachment what, Function<String, List<Matrix4f>> marks, HaloLook on);
    }
}
