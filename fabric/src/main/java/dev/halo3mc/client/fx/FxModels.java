package dev.halo3mc.client.fx;

import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModel;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.motion.HaloBones;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where the markers of everything on screen are, so effects can hang on them: a muzzle, an engine, a
 * severed arm. Whoever draws a creature or machine says so with {@link #begin}; what is drawn until
 * {@link #end} is its own.
 */
public final class FxModels {
    /** What the player sees in front of the camera belongs to nobody in the world. */
    public static final int HAND = -2;
    private static final int NOBODY = -1;
    /** The first of those who are only in a film; the others have the numbers below it. */
    public static final int FILM = -1000;

    /** One model of one owner, as last drawn. */
    private static final class Drawn {
        final int owner;
        HaloModel model;
        HaloObject object;
        HaloLook look;
        HaloInputs inputs;
        /** Three rows a bone, from the model's own space to the world around the camera. */
        float[] palette;
        boolean view;
        long frame;
        int order;
        double cameraX;
        double cameraY;
        double cameraZ;
        /** How the camera was turned. */
        final Matrix3f camera = new Matrix3f();
        FxPlaying[] attached;

        Drawn(int owner) {
            this.owner = owner;
        }
    }

    private static Map<String, Drawn> DRAWN = new HashMap<>();
    /** The last frame each owner was drawn in. */
    private static Map<Integer, Long> SEEN = new HashMap<>();
    private static Map<String, Integer> TWICE = new HashMap<>();
    private static int owner = NOBODY;
    private static int count;
    private static long frame;
    private static Matrix3f VIEW = new Matrix3f();

    private FxModels() {
    }

    public static void begin(int entityId) {
        owner = entityId;
        TWICE.clear();
        count = 0;
        SEEN.put(entityId, frame);
    }

    public static void end() {
        owner = NOBODY;
    }

    /** Called for every model that goes on screen. */
    public static void drawn(HaloLook look, float[] palette, boolean viewSpace, HaloInputs inputs) {
        if (owner == NOBODY) {
            return;
        }
        String name = look.object == null ? look.model.path : look.object.key;
        int twin = TWICE.merge(name, 1, Integer::sum);
        String key = owner + "/" + name + (twin > 1 ? "#" + twin : "");
        Drawn d = DRAWN.computeIfAbsent(key, k -> new Drawn(owner));
        d.model = look.model;
        d.object = look.object;
        d.look = look;
        d.inputs = inputs;
        d.palette = palette;
        d.view = viewSpace;
        d.frame = frame;
        d.order = count++;
        Minecraft.getInstance().gameRenderer.mainCamera().rotation().get(d.camera);
        var eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
        d.cameraX = eye.x;
        d.cameraY = eye.y;
        d.cameraZ = eye.z;
    }

    /** Starts and stops what objects carry by themselves: engine glow, exhaust, the trail of a rocket. */
    static void attach() {
        Minecraft.getInstance().gameRenderer.mainCamera().rotation().get(VIEW);
        double seconds = System.nanoTime() / 1e9 % 86400.0;
        for (Iterator<Drawn> it = DRAWN.values().iterator(); it.hasNext(); ) {
            Drawn d = it.next();
            boolean here = here(d);
            HaloObject.Attachment[] wanted = d.object == null ? null : d.object.attachments;
            if (wanted != null && wanted.length > 0) {
                if (d.attached == null || d.attached.length != wanted.length) {
                    d.attached = new FxPlaying[wanted.length];
                }
                for (int i = 0; i < wanted.length; i++) {
                    HaloObject.Attachment a = wanted[i];
                    if (hangs(a)) {
                        continue;
                    }
                    float value = a.primary().isEmpty() ? 1.0f : d.inputs.value(a.primary(), d.object, seconds);
                    boolean on = here && value > 0.0f;
                    if (on && d.attached[i] == null) {
                        d.attached[i] = FxWorld.INSTANCE.hang(new FxTags.Ref(a.kind(), a.path()), new Attached(d, a));
                    } else if (!on && d.attached[i] != null) {
                        d.attached[i].stop();
                        d.attached[i] = null;
                    }
                }
            }
            if (!here) {
                it.remove();
            }
        }
        frame++;
        if (frame % 600 == 0) {
            SEEN.values().removeIf(f -> frame - f > 600);
        }
    }

    private static boolean hangs(HaloObject.Attachment a) {
        return a.kind().equals("cloth") || a.kind().equals("antenna");
    }

    /** Tells of every flag's cloth and every antenna on what is in this picture. */
    public static void hanging(dev.halo3mc.client.loose.Dangles.Hook to) {
        for (Map.Entry<String, Drawn> e : DRAWN.entrySet()) {
            Drawn d = e.getValue();
            if (d.view || d.object == null || d.object.attachments == null || frame - d.frame > 0 || d.palette == null) {
                continue;
            }
            for (int i = 0; i < d.object.attachments.length; i++) {
                if (hangs(d.object.attachments[i])) {
                    to.hang(e.getKey() + "/" + i, d.object.attachments[i], name -> marks(d, name), d.look);
                }
            }
        }
    }

    private static List<Matrix4f> marks(Drawn d, String name) {
        List<Matrix4f> out = new java.util.ArrayList<>();
        for (HaloBones.Marker m : d.model.markers) {
            if (m.name().equals(name) && d.look.has(m) && d.palette.length >= (m.node() + 1) * 12) {
                int at = m.node() * 12;
                float[] p = d.palette;
                out.add(new Matrix4f(p[at], p[at + 4], p[at + 8], 0.0f, p[at + 1], p[at + 5], p[at + 9], 0.0f, p[at + 2], p[at + 6], p[at + 10], 0.0f,
                        p[at + 3], p[at + 7], p[at + 11], 1.0f).mulAffine(d.model.bind[m.node()]).mulAffine(m.onBone()));
            }
        }
        return out;
    }

    /** Whether a model is still worn: its owner lives, and shows it whenever it is on screen itself. */
    private static boolean here(Drawn d) {
        if (d.owner == HAND) {
            return frame - d.frame <= 2;
        }
        if (d.owner <= FILM) {
            return frame - d.frame <= 1;
        }
        var level = Minecraft.getInstance().level;
        Entity entity = level == null ? null : level.getEntity(d.owner);
        if (entity == null || entity.isRemoved()) {
            return false;
        }
        long seen = SEEN.getOrDefault(d.owner, -1000L);
        return d.frame >= seen - 1;
    }

    static void clear() {
        DRAWN.clear();
        SEEN.clear();
        owner = NOBODY;
    }

    private static Drawn find(int owner, String object) {
        Drawn d = DRAWN.get(owner + "/" + object);
        return d != null && frame - d.frame < 600 ? d : null;
    }

    /**
     * Plays an effect on a model somebody shows.
     *
     * @param entityId its owner, or {@link #HAND}
     * @param object   the object's kit path and kind, such as {@code objects/.../assault_rifle.weapon}
     * @param quiet    whether its sounds are made elsewhere
     * @return false when that owner shows no such thing
     */
    public static boolean play(int entityId, String object, String effect, float a, float b, boolean quiet) {
        return play(entityId, object, effect, a, b, quiet, null);
    }

    /**
     * @param child where whatever the effect sends away has got to, for beams that end there; or null
     */
    public static boolean play(int entityId, String object, String effect, float a, float b, boolean quiet, FxPlace child) {
        Drawn d = find(entityId, object);
        if (d == null) {
            return false;
        }
        OnModel on = new OnModel(d, "", a, b, quiet);
        on.child = child;
        FxWorld.INSTANCE.play(FxTags.Ref.of(effect), on);
        return true;
    }

    /** Plays only what is heard of an effect, right in the player's ears. */
    public static void hear(String effect) {
        FxWorld.INSTANCE.play(effect, new FxHost() {
            @Override
            public void places(String name, List<FxPlace> into) {
                into.add(out -> {
                    var eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
                    out.at(eye.x, eye.y, eye.z);
                    return true;
                });
            }

            @Override
            public boolean inHand() {
                return true;
            }

            @Override
            public boolean unseen() {
                return true;
            }

            @Override
            public boolean lasts() {
                return false;
            }
        });
    }

    /**
     * The same on whatever model of an owner has the markers the effect asks for, for guns that are part of a machine.
     *
     * @param near which of several places of the same name: the one closest to here
     */
    public static boolean play(Entity entity, String effect, Vec3 near, FxPlace child) {
        boolean any = false;
        for (Drawn d : DRAWN.values()) {
            any |= d.owner == entity.getId() && frame - d.frame < 30;
        }
        if (any) {
            FxWorld.INSTANCE.play(FxTags.Ref.of(effect), new OnAll(entity, near, child));
        }
        return any;
    }

    /**
     * Where a marker of a drawn model is in the world. On the gun in front of the camera it is where that marker
     * seems to be, which its own field of view decides.
     */
    public static Vec3 marker(int entityId, String object, String marker) {
        Drawn d = find(entityId, object);
        return d == null ? null : marker(d, marker);
    }

    private static Vec3 marker(Drawn d, String marker) {
        for (HaloBones.Marker m : d.model.markers) {
            if (m.name().equals(marker)) {
                FxSpot spot = new FxSpot();
                if (frame - d.frame > 3 || !place(d, m.node(), m.onBone(), spot)) {
                    return null;
                }
                Vec3 at = new Vec3(spot.x, spot.y, spot.z);
                return d.view ? throughHands(at, true) : at;
            }
        }
        return null;
    }

    /** The marker of this name closest to a point, of all that an entity shows; null when it shows none. */
    public static Vec3 nearest(Entity entity, String marker, Vec3 to) {
        Vec3 best = null;
        FxSpot spot = new FxSpot();
        for (Drawn d : of(entity.getId())) {
            for (HaloBones.Marker m : d.model.markers) {
                if (m.name().equals(marker) && frame - d.frame <= 3 && place(d, m.node(), m.onBone(), spot)) {
                    Vec3 at = new Vec3(spot.x, spot.y, spot.z);
                    best = best == null || at.distanceToSqr(to) < best.distanceToSqr(to) ? at : best;
                }
            }
        }
        return best;
    }

    /**
     * Hands are drawn with a field of view of their own. Gives the place in the world that is seen where something
     * in the hands is, or the other way round.
     */
    static Vec3 throughHands(Vec3 at, boolean out) {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        double hands = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.hudFov;
        double wide = Math.tan(Math.toRadians(camera.getFov() * 0.5)) / Math.tan(Math.toRadians(hands * 0.5));
        if (!out) {
            wide = 1.0 / wide;
        }
        Vec3 eye = camera.position();
        Vector3f v = new Vector3f((float) (at.x - eye.x), (float) (at.y - eye.y), (float) (at.z - eye.z));
        Matrix3f back = new Matrix3f(VIEW).transpose();
        back.transform(v);
        v.x *= (float) wide;
        v.y *= (float) wide;
        VIEW.transform(v);
        return new Vec3(eye.x + v.x, eye.y + v.y, eye.z + v.z);
    }

    /** Half the height of Halo's 70 degree wide view, one unit ahead of the eye. */
    public static final double HANDS_HALF_HEIGHT = Math.tan(Math.toRadians(35.0)) / (16.0 / 9.0);

    /**
     * Where every bone of a body was drawn last, so that shots strike what is seen.
     *
     * @param origin receives the point the bones are placed around
     * @return null when it is not on screen
     */
    public static java.util.function.Function<String, org.joml.Matrix4fc> bones(Entity entity, String model, double[] origin) {
        for (Drawn d : DRAWN.values()) {
            if (d.owner != entity.getId() || d.view || frame - d.frame > 3 || !d.model.path.equals(model) || d.palette == null) {
                continue;
            }
            origin[0] = d.cameraX;
            origin[1] = d.cameraY;
            origin[2] = d.cameraZ;
            return name -> {
                int node = d.model.node(name);
                if (node < 0 || d.palette.length < (node + 1) * 12) {
                    return null;
                }
                int at = node * 12;
                float[] p = d.palette;
                return new Matrix4f(p[at], p[at + 4], p[at + 8], 0.0f, p[at + 1], p[at + 5], p[at + 9], 0.0f,
                        p[at + 2], p[at + 6], p[at + 10], 0.0f, p[at + 3], p[at + 7], p[at + 11], 1.0f).mulAffine(d.model.bind[node]);
            };
        }
        return null;
    }

    /** Plays an effect at a marker of whatever an entity is drawn as; at its middle when it lacks that marker. */
    public static void play(Entity entity, String effect, String marker, float a, float b) {
        for (Drawn d : DRAWN.values()) {
            if (d.owner == entity.getId() && has(d.model, marker)) {
                FxWorld.INSTANCE.play(effect, new OnModel(d, marker, a, b, false));
                return;
            }
        }
        FxWorld.INSTANCE.play(effect, new OnEntity(entity, a, b));
    }

    /** Everything an owner shows, in the order it is drawn. */
    private static List<Drawn> of(int owner) {
        List<Drawn> out = new ArrayList<>();
        for (Drawn d : DRAWN.values()) {
            if (d.owner == owner && frame - d.frame <= 30) {
                out.add(d);
            }
        }
        out.sort(java.util.Comparator.comparingInt(d -> d.order));
        return out;
    }

    private static boolean has(HaloBones model, String marker) {
        for (HaloBones.Marker m : model.markers) {
            if (m.name().equals(marker)) {
                return true;
            }
        }
        return marker.isEmpty();
    }

    private static boolean place(Drawn d, int node, Matrix4f onBone, FxSpot out) {
        if (d.palette == null || d.palette.length < (node + 1) * 12) {
            return false;
        }
        int at = node * 12;
        float[] p = d.palette;
        Matrix4f m = new Matrix4f(p[at], p[at + 4], p[at + 8], 0.0f, p[at + 1], p[at + 5], p[at + 9], 0.0f,
                p[at + 2], p[at + 6], p[at + 10], 0.0f, p[at + 3], p[at + 7], p[at + 11], 1.0f);
        m.mulAffine(d.model.bind[node]);
        if (onBone != null) {
            m.mulAffine(onBone);
        }
        Vector3f where = m.getTranslation(new Vector3f());
        m.get3x3(out.turn);
        out.turn.normal();
        Vector3f c = new Vector3f();
        for (int i = 0; i < 3; i++) {
            out.turn.getColumn(i, c);
            if (c.lengthSquared() < 1e-12f) {
                return false;
            }
            out.turn.setColumn(i, c.normalize());
        }
        if (d.view) {
            // Hands turn with the camera, which has moved on since they were drawn.
            Matrix3f since = new Matrix3f(VIEW).mul(new Matrix3f(d.camera).transpose());
            since.transform(where);
            out.turn.mulLocal(since);
            var eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
            out.at(eye.x + where.x, eye.y + where.y, eye.z + where.z);
        } else {
            out.at(d.cameraX + where.x, d.cameraY + where.y, d.cameraZ + where.z);
        }
        return true;
    }

    /** A place on a drawn model that goes on with its owner while that is out of sight. */
    private static final class OnBone implements FxPlace {
        private final Drawn on;
        private final int node;
        private final Matrix4f onBone;
        private final FxSpot last = new FxSpot();
        private Vec3 offset;

        OnBone(Drawn on, int node, Matrix4f onBone) {
            this.on = on;
            this.node = node;
            this.onBone = onBone;
        }

        @Override
        public boolean find(FxSpot out) {
            var level = Minecraft.getInstance().level;
            Entity entity = on.owner == HAND || level == null ? null : level.getEntity(on.owner);
            Vec3 feet = entity == null ? null
                    : entity.getPosition(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
            if (frame - on.frame <= 1 && place(on, node, onBone, last)) {
                offset = feet == null ? null : new Vec3(last.x, last.y, last.z).subtract(feet);
            } else if (feet != null && offset != null) {
                last.at(feet.x + offset.x, feet.y + offset.y, feet.z + offset.z);
            } else {
                return false;
            }
            out.at(last.x, last.y, last.z);
            out.turn.set(last.turn);
            return true;
        }
    }

    private static class OnModel implements FxHost {
        final Drawn on;
        private final String main;
        private final float a;
        private final float b;
        private final boolean quiet;
        FxPlace child;

        OnModel(Drawn on, String main, float a, float b, boolean quiet) {
            this.on = on;
            this.main = main;
            this.a = a;
            this.b = b;
            this.quiet = quiet;
        }

        @Override
        public void places(String name, List<FxPlace> into) {
            if (name.equals("child") && child != null) {
                into.add(on.view ? out -> {
                    if (!child.find(out)) {
                        return false;
                    }
                    Vec3 seen = throughHands(new Vec3(out.x, out.y, out.z), false);
                    out.at(seen.x, seen.y, seen.z);
                    return true;
                } : child);
                return;
            }
            String wanted = name.isEmpty() || name.equals("replace") || name.equals("marker") || name.equals("child") ? main : name;
            if (wanted.isEmpty() || wanted.equals("root")) {
                into.add(new OnBone(on, 0, null));
                return;
            }
            if (wanted.equals("up") || wanted.equals("gravity")) {
                OnBone at = new OnBone(on, 0, null);
                float y = wanted.equals("up") ? 1.0f : -1.0f;
                into.add(out -> {
                    if (!at.find(out)) {
                        return false;
                    }
                    out.facing(0.0f, y, 0.0f);
                    return true;
                });
                return;
            }
            for (HaloBones.Marker m : on.model.markers) {
                if (m.name().equals(wanted)) {
                    into.add(new OnBone(on, m.node(), m.onBone()));
                }
            }
        }

        @Override
        public boolean alive() {
            return here(on);
        }

        @Override
        public boolean inHand() {
            return on.view;
        }

        @Override
        public boolean quiet() {
            return quiet;
        }

        @Override
        public float a() {
            return a;
        }

        @Override
        public float b() {
            return b;
        }
    }

    /** Something an object always carries; its strength follows one of the object's own values. */
    private static final class Attached extends OnModel {
        private final HaloObject.Attachment what;

        Attached(Drawn on, HaloObject.Attachment what) {
            super(on, what.marker(), 1.0f, 1.0f, false);
            this.what = what;
        }

        private float value(String name) {
            return name.isEmpty() ? 1.0f
                    : Math.clamp(on.inputs.value(name, on.object, System.nanoTime() / 1e9 % 86400.0), 0.0f, 1.0f);
        }

        @Override
        public float a() {
            return value(what.primary());
        }

        @Override
        public float b() {
            return value(what.secondary());
        }
    }

    /** A machine of several models, any of which may have the marker an effect asks for. */
    private record OnAll(Entity entity, Vec3 near, FxPlace child) implements FxHost {
        @Override
        public void places(String name, List<FxPlace> into) {
            if (name.equals("child") && child != null) {
                into.add(child);
                return;
            }
            Drawn first = null;
            Drawn found = null;
            HaloBones.Marker marker = null;
            double nearest = Double.MAX_VALUE;
            FxSpot spot = new FxSpot();
            for (Drawn d : of(entity.getId())) {
                first = first == null ? d : first;
                for (HaloBones.Marker m : d.model.markers) {
                    if (!m.name().equals(name)) {
                        continue;
                    }
                    double far = place(d, m.node(), m.onBone(), spot) ? near.distanceToSqr(spot.x, spot.y, spot.z) : 1e12;
                    if (found == null || far < nearest) {
                        nearest = far;
                        found = d;
                        marker = m;
                    }
                }
            }
            if (found != null) {
                into.add(new OnBone(found, marker.node(), marker.onBone()));
            } else if (first != null) {
                new OnModel(first, "", 1.0f, 1.0f, false).places(name.equals("up") || name.equals("gravity") ? name : "", into);
            }
        }

        @Override
        public boolean alive() {
            return !entity.isRemoved();
        }
    }

    /** Something that is not drawn as a Halo model, or lacks the marker. */
    private record OnEntity(Entity entity, float a, float b) implements FxHost {
        @Override
        public void places(String name, List<FxPlace> into) {
            into.add(out -> {
                Vec3 at = entity.getPosition(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
                Vec3 look = entity.getViewVector(1.0f);
                out.at(at.x, at.y + entity.getBbHeight() * 0.5, at.z);
                if (name.equals("up") || name.equals("normal")) {
                    out.facing(0.0f, 1.0f, 0.0f);
                } else {
                    out.facing((float) look.x, (float) look.y, (float) look.z);
                }
                return true;
            });
        }

        @Override
        public boolean alive() {
            return !entity.isRemoved();
        }
    }
}
