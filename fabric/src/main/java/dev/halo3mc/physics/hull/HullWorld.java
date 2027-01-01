package dev.halo3mc.physics.hull;

import com.github.stephengold.joltjni.BatchBodyInterface;
import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.BodyFilter;
import com.github.stephengold.joltjni.BroadPhaseLayerFilter;
import com.github.stephengold.joltjni.BroadPhaseLayerInterfaceTable;
import com.github.stephengold.joltjni.ObjectLayerFilter;
import com.github.stephengold.joltjni.ObjectLayerPairFilterTable;
import com.github.stephengold.joltjni.ObjectVsBroadPhaseLayerFilterTable;
import com.github.stephengold.joltjni.PhysicsSystem;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeFilter;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.TempAllocatorImpl;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.arena.TerrainBodies;
import dev.halo3mc.physics.jolt.HaloJoltNative;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Every solid moving object in one level, as this side of the game sees it. Nothing is simulated
 * here: hulls are posed once per tick and people are slid against them, so the same code gives a
 * player and the server the same floor.
 */
public final class HullWorld implements AutoCloseable {
    static final String[] NO_LIMBS = {};
    private static final Map<String, Optional<Model>> MODELS = new ConcurrentHashMap<>();
    private static final int MAX_BODIES = 8192;

    /** What a hull looks like, shared by every copy of the vehicle. */
    record Model(HullSpec spec, ShapeRefC shape, List<HullSpec.Part> solid, List<HullSpec.Part> carry,
                 List<HullSpec.Part> lifts, double reach, double minX, double minY, double minZ,
                 double maxX, double maxY, double maxZ) {
    }

    /** One placed hull. */
    public final class Body {
        final Model model;
        final int id;
        public final HullPose pose = new HullPose();
        final HullPose next = new HullPose();
        private final HullPose before = new HullPose();
        Object owner;
        boolean moved;

        Body(Model model, HullPose at) {
            this.model = model;
            this.pose.set(at);
            this.next.set(at);
            this.before.set(at);
            BodyCreationSettings settings = new BodyCreationSettings(model.shape, new RVec3(at.x, at.y, at.z),
                    new Quat(at.turn.x, at.turn.y, at.turn.z, at.turn.w), EMotionType.Kinematic, 0);
            this.id = bodies.createAndAddBody(settings, EActivation.DontActivate);
            settings.close();
        }

        public ShapeRefC shape() {
            return model.shape;
        }

        public HullSpec spec() {
            return model.spec;
        }

        /** Whether the box comes within {@code margin} blocks of anything this hull could touch. */
        public boolean near(double loX, double loY, double loZ, double hiX, double hiY, double hiZ, double margin) {
            double r = model.reach + margin;
            return hiX > pose.x - r && loX < pose.x + r && hiZ > pose.z - r && loZ < pose.z + r
                    && hiY > pose.y - r && loY < pose.y + r;
        }

        /** Whether a point is within {@code margin} blocks of the hull's own bounding box. */
        boolean around(double x, double y, double z, double margin) {
            Vector3d p = pose.toLocal(new Vector3d(x, y, z));
            return p.x > model.minX - margin && p.x < model.maxX + margin
                    && p.y > model.minY - margin && p.y < model.maxY + margin
                    && p.z > model.minZ - margin && p.z < model.maxZ + margin;
        }

        public boolean insideCarryZone(double x, double y, double z) {
            if (model.carry.isEmpty()) return false;
            Vector3d p = pose.toLocal(new Vector3d(x, y, z));
            for (HullSpec.Part zone : model.carry) {
                if (zone.volume().contains(p.x, p.y, p.z)) return true;
            }
            return false;
        }

        List<HullSpec.Part> lifts() {
            return model.lifts;
        }

        /** Declares where the hull will be after this tick; {@link #commitPoses()} makes it so. */
        public void moveTo(HullPose target) {
            next.set(target);
            moved = !next.sameAs(pose);
        }

        public Object owner() {
            return owner;
        }

        /** How fast the hull's own surface moves at a point, in blocks per second. */
        public Vector3d speedAt(double x, double y, double z) {
            Vector3d was = before.toWorld(pose.toLocal(new Vector3d(x, y, z)));
            return new Vector3d(x, y, z).sub(was).mul(20);
        }

        void commit() {
            before.set(pose);
            if (!moved) return;
            pose.set(next);
            moved = false;
            place.set(pose.x, pose.y, pose.z);
            turn.set(pose.turn.x, pose.turn.y, pose.turn.z, pose.turn.w);
            bodies.setPositionAndRotation(id, place, turn, EActivation.DontActivate);
            stale = true;
        }

        void remove() {
            bodies.removeBody(id);
            bodies.destroyBody(id);
        }
    }

    // The native system keeps raw pointers to these three, so they must live as long as it does.
    private final ObjectLayerPairFilterTable pairs = new ObjectLayerPairFilterTable(1);
    private final BroadPhaseLayerInterfaceTable layers;
    private final ObjectVsBroadPhaseLayerFilterTable against;
    final PhysicsSystem system = new PhysicsSystem();
    private final BatchBodyInterface bodies;
    final TempAllocatorImpl scratch = new TempAllocatorImpl(4 * 1024 * 1024);
    final BroadPhaseLayerFilter anyBroadPhase = new BroadPhaseLayerFilter();
    final ObjectLayerFilter anyLayer = new ObjectLayerFilter();
    final BodyFilter anyBody = new BodyFilter();
    final ShapeFilter anyShape = new ShapeFilter();
    private final RVec3 place = new RVec3();
    private final Quat turn = new Quat();
    private final List<Body> all = new ArrayList<>();
    private final List<HullMover> movers = new ArrayList<>();
    private TerrainBodies ground;
    private boolean stale;
    private boolean closed;

    static {
        HaloJoltNative.ensureLoaded();
    }

    public HullWorld() {
        layers = new BroadPhaseLayerInterfaceTable(1, 1);
        layers.mapObjectToBroadPhaseLayer(0, 0);
        against = new ObjectVsBroadPhaseLayerFilterTable(layers, 1, pairs, 1);
        system.init(MAX_BODIES, 0, 1024, 1024, layers, against, pairs);
        bodies = system.getBodyInterface();
    }

    /** Lets people stand on the faces of blocks and of what belongs to a map as well. */
    void ground(Terrain terrain) {
        if (ground != null) {
            if (ground.terrain() == terrain) return;
            ground.clear();
        }
        ground = new TerrainBodies(terrain, bodies, 0, 0.8f, 0.0f, false);
        ground.tick();
        stale = true;
        commitPoses();
    }

    boolean grounded(Terrain terrain) {
        return ground != null && ground.terrain() == terrain;
    }

    /** The intact hull for this id, or null when the player's files do not have it. */
    static Model model(String hullId) {
        return model(hullId, NO_LIMBS, -1, false);
    }

    /**
     * One rigid piece of a hull.
     *
     * @param limbs the bones that move by themselves; the hull is everything else
     * @param limb  which of them, or -1 for the hull
     */
    static Model model(String hullId, String[] limbs, int limb, boolean wreck) {
        String key = hullId + (wreck ? "!" : "") + "/" + (limb < 0 ? limbs.length : limbs[limb]);
        return MODELS.computeIfAbsent(key, k -> load(hullId, limbs, limb, wreck)).orElse(null);
    }

    /** The intact hull's shape in model space for other simulations to use, or null. */
    public static ShapeRefC shapeOf(String hullId) {
        Model model = model(hullId);
        return model == null ? null : model.shape;
    }

    /** The shape of one piece, see {@link #model(String, String[], int, boolean)}. */
    public static ShapeRefC shapeOf(String hullId, String[] limbs, int limb, boolean wreck) {
        Model model = model(hullId, limbs, limb, wreck);
        return model == null ? null : model.shape;
    }

    private static Optional<Model> load(String hullId, String[] limbs, int limb, boolean wreck) {
        HullSpec spec = HullLibrary.get(hullId);
        if (spec == null) return Optional.empty();
        List<String> own = List.of(limbs);
        List<HullSpec.Part> parts = spec.standing(wreck).stream().filter(p -> limb >= 0 ? p.node().equals(limbs[limb])
                : !own.contains(p.node()) && !movesOnItsOwn(p.node())).toList();
        List<HullSpec.Part> solid = parts.stream().filter(p -> p.zone() == HullSpec.Zone.SOLID).toList();
        ShapeRefC shape = HullShapes.compound(solid);
        if (shape == null) return Optional.empty();
        double[] lo = {1e9, 1e9, 1e9}, hi = {-1e9, -1e9, -1e9};
        double reach = 0;
        for (HullSpec.Part part : parts) {
            if (part.zone() == HullSpec.Zone.TERRAIN || part.zone() == HullSpec.Zone.TRIGGER) continue;
            ConvexVolume v = part.volume();
            double x = Math.max(Math.abs(v.minX), Math.abs(v.maxX));
            double y = Math.max(Math.abs(v.minY), Math.abs(v.maxY));
            double z = Math.max(Math.abs(v.minZ), Math.abs(v.maxZ));
            reach = Math.max(reach, Math.sqrt(x * x + y * y + z * z));
            if (part.zone() == HullSpec.Zone.LIFT) continue;
            lo[0] = Math.min(lo[0], v.minX); lo[1] = Math.min(lo[1], v.minY); lo[2] = Math.min(lo[2], v.minZ);
            hi[0] = Math.max(hi[0], v.maxX); hi[1] = Math.max(hi[1], v.maxY); hi[2] = Math.max(hi[2], v.maxZ);
        }
        return Optional.of(new Model(spec, shape, solid,
                parts.stream().filter(p -> p.zone() == HullSpec.Zone.CARRY).toList(),
                parts.stream().filter(p -> p.zone() == HullSpec.Zone.LIFT).toList(),
                reach, lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]));
    }

    /** Legs swing far from their rest pose; a rigid copy of them on the hull would block thin air. */
    private static boolean movesOnItsOwn(String node) {
        return node.endsWith("_shin") || node.endsWith("_thigh") || node.endsWith("_toe")
                || node.endsWith("_kneecap") || node.endsWith("_toe_hinge");
    }

    /** Places a hull, or returns null when there is no collision data for it. */
    public Body add(String hullId, HullPose at) {
        return add(hullId, NO_LIMBS, -1, false, at);
    }

    Body add(String hullId, String[] limbs, int limb, boolean wreck, HullPose at) {
        Model model = model(hullId, limbs, limb, wreck);
        if (model == null) return null;
        Body body = new Body(model, at);
        all.add(body);
        stale = true;
        return body;
    }

    public void remove(Body body) {
        if (!all.remove(body)) return;
        for (HullMover mover : movers) mover.forget(body);
        body.remove();
    }

    public List<Body> all() {
        return all;
    }

    Body byId(int id) {
        for (Body body : all) {
            if (body.id == id) return body;
        }
        return null;
    }

    public boolean anyNear(double loX, double loY, double loZ, double hiX, double hiY, double hiZ, double margin) {
        for (Body body : all) {
            if (body.near(loX, loY, loZ, hiX, hiY, hiZ, margin)) return true;
        }
        if (ground == null) return false;
        stale |= ground.near(loX - margin, loY - margin, loZ - margin, hiX + margin, hiY + margin, hiZ + margin);
        return ground.any(loX - margin, loY - margin, loZ - margin, hiX + margin, hiY + margin, hiZ + margin);
    }

    /** Moves every hull to the pose it announced. */
    public void commitPoses() {
        for (Body body : all) body.commit();
        stale |= ground != null && ground.tick();
        if (stale) {
            // This world is never stepped, and stepping is what normally keeps the search tree tight.
            system.optimizeBroadPhase();
            stale = false;
        }
    }

    /** Where a line first meets a hull: how far along it (0..1), which piece, and which way that surface faces. */
    public record Hit(Body body, HullSpec.Part part, double at, float nx, float ny, float nz) {
    }

    /** First solid surface along a line, as a fraction of it, or -1. What it struck is null for the ground. */
    public double clip(double x, double y, double z, double dx, double dy, double dz, float[] normal, Body[] struck) {
        Hit hit = hit(x, y, z, dx, dy, dz, body -> true);
        if (ground != null) {
            Terrain.Meeting face = ground.terrain().meet(new Vec3(x, y, z), new Vec3(x + dx, y + dy, z + dz), true);
            if (face != null && (hit == null || face.share() < hit.at)) {
                hit = new Hit(null, null, face.share(), (float) face.normal().x, (float) face.normal().y, (float) face.normal().z);
            }
        }
        if (hit == null) return -1;
        if (normal != null) {
            normal[0] = hit.nx; normal[1] = hit.ny; normal[2] = hit.nz;
        }
        if (struck != null) struck[0] = hit.body;
        return hit.at;
    }

    /** First solid surface along a line on the hulls that {@code which} lets through, or null. */
    public Hit hit(double x, double y, double z, double dx, double dy, double dz, Predicate<Body> which) {
        double best = -1;
        Body struck = null;
        HullSpec.Part piece = null;
        float[] face = new float[3], kept = new float[3];
        double loX = Math.min(x, x + dx), loY = Math.min(y, y + dy), loZ = Math.min(z, z + dz);
        for (Body body : all) {
            if (!body.near(loX, loY, loZ, loX + Math.abs(dx), loY + Math.abs(dy), loZ + Math.abs(dz), 0)
                    || !which.test(body)) continue;
            Vector3d from = body.pose.toLocal(new Vector3d(x, y, z));
            Vector3d along = body.pose.turn.transformInverse(new Vector3d(dx, dy, dz));
            double x0 = Math.min(from.x, from.x + along.x), y0 = Math.min(from.y, from.y + along.y), z0 = Math.min(from.z, from.z + along.z);
            double x1 = x0 + Math.abs(along.x), y1 = y0 + Math.abs(along.y), z1 = z0 + Math.abs(along.z);
            for (HullSpec.Part part : body.model.solid) {
                ConvexVolume box = part.volume(); // a whole ship has thousands of them
                if (box.minX > x1 || box.maxX < x0 || box.minY > y1 || box.maxY < y0 || box.minZ > z1 || box.maxZ < z0) continue;
                double t = part.volume().clip(from.x, from.y, from.z, along.x, along.y, along.z, face);
                if (t < 0 || best >= 0 && t >= best) continue;
                best = t;
                struck = body;
                piece = part;
                System.arraycopy(face, 0, kept, 0, 3);
            }
        }
        if (struck == null) return null;
        var n = struck.pose.turn.transform(new org.joml.Vector3f(kept));
        return new Hit(struck, piece, best, n.x, n.y, n.z);
    }

    /** Whether an upright body of this size would overlap a hull. */
    public boolean blocked(double x, double y, double z, float width, float height) {
        double half = width * 0.5;
        if (!anyNear(x - half, y, z - half, x + half, y + height, z + half, 0)) return false;
        // Five short vertical lines through the body are enough to find a floor, wall or ceiling.
        double inset = half * 0.7;
        return clip(x, y + 0.02, z, 0, height - 0.04, 0, null, null) >= 0
                || clip(x - inset, y + 0.02, z - inset, 0, height - 0.04, 0, null, null) >= 0
                || clip(x + inset, y + 0.02, z - inset, 0, height - 0.04, 0, null, null) >= 0
                || clip(x - inset, y + 0.02, z + inset, 0, height - 0.04, 0, null, null) >= 0
                || clip(x + inset, y + 0.02, z + inset, 0, height - 0.04, 0, null, null) >= 0;
    }

    public HullMover mover(float width, float height) {
        HullMover mover = new HullMover(this, width, height);
        movers.add(mover);
        return mover;
    }

    void release(HullMover mover) {
        movers.remove(mover);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (HullMover mover : List.copyOf(movers)) mover.close();
        for (Body body : all) body.remove();
        all.clear();
        if (ground != null) ground.clear();
        scratch.close();
    }

    public boolean isClosed() {
        return closed;
    }
}
