package dev.halo3mc.physics.jolt;

import com.github.stephengold.joltjni.AaBox;
import com.github.stephengold.joltjni.BatchBodyInterface;
import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.BoxShapeSettings;
import com.github.stephengold.joltjni.BroadPhaseLayerInterfaceTable;
import com.github.stephengold.joltjni.JobSystemThreadPool;
import com.github.stephengold.joltjni.MassProperties;
import com.github.stephengold.joltjni.ObjectLayerFilter;
import com.github.stephengold.joltjni.ObjectLayerPairFilterTable;
import com.github.stephengold.joltjni.ObjectVsBroadPhaseLayerFilterTable;
import com.github.stephengold.joltjni.PhysicsSystem;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.SpecifiedBroadPhaseLayerFilter;
import com.github.stephengold.joltjni.TempAllocatorImpl;
import com.github.stephengold.joltjni.Vec3;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import com.github.stephengold.joltjni.enumerate.EOverrideMassProperties;
import com.github.stephengold.joltjni.readonly.ConstShape;

/**
 * Server-authoritative 60 Hz Jolt Physics 5.x world for Halo 3 vehicles, 1:1 walk-inside
 * Scarab hulls, ragdolls, and debris colliding natively against live Minecraft chunks.
 *
 * <p>Gravity defaults to Halo 3's retail world gravity:
 * {@code 4.1712594 wu/s^2 * 3.048 blocks/wu = 12.714 m/s^2} (can be overridden per body).</p>
 */
public final class HaloJoltWorld implements AutoCloseable {
    /** Fixed physics simulation rate: 60 Hz = 3 deterministic substeps per 20 Hz Minecraft tick. */
    public static final float FIXED_DT = 1.0f / 60.0f;
    public static final int SUBSTEPS_PER_MC_TICK = 3;

    /** Halo 3 retail gravity converted via 1 wu = 3.048 blocks (4.1712594 * 3.048). */
    public static final float HALO3_GRAVITY_BPS2 = -12.714f;

    // Broadphase layers
    public static final int BP_STATIC = 0;
    public static final int BP_MOVING = 1;
    public static final int NUM_BP_LAYERS = 2;

    // Object layers
    public static final int LAYER_WORLD_STATIC = 0;
    public static final int LAYER_VEHICLE = 1;
    public static final int LAYER_SCARAB_HULL = 2;
    public static final int LAYER_RAGDOLL = 3;
    public static final int LAYER_DEBRIS = 4;
    public static final int NUM_OBJECT_LAYERS = 5;

    private static final int MAX_BODIES = 65536;
    private static final int NUM_BODY_MUTEXES = 0;
    private static final int MAX_BODY_PAIRS = 16384;
    private static final int MAX_CONTACT_CONSTRAINTS = 8192;
    private static final int TEMP_ALLOCATOR_BYTES = 16 * 1024 * 1024;

    // The native system keeps raw pointers to these three, so they must live as long as it does.
    private final ObjectLayerPairFilterTable layerPairs;
    private final BroadPhaseLayerInterfaceTable broadPhaseLayers;
    private final ObjectVsBroadPhaseLayerFilterTable layerVsBroadPhase;
    private final PhysicsSystem physicsSystem;
    private final TempAllocatorImpl tempAllocator;
    private final JobSystemThreadPool jobSystem;
    private final BatchBodyInterface bodyInterface;
    private final java.util.List<Runnable> preSubstepCallbacks = new java.util.concurrent.CopyOnWriteArrayList<>();
    private boolean closed = false;
    private long totalSubsteps = 0;

    public HaloJoltWorld() {
        this(MAX_BODIES, TEMP_ALLOCATOR_BYTES, Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
    }

    /** A small world for one vehicle on its own. */
    static HaloJoltWorld small() {
        return new HaloJoltWorld(8192, TEMP_ALLOCATOR_BYTES, 1);
    }

    private HaloJoltWorld(int maxBodies, int scratchBytes, int threads) {
        HaloJoltNative.ensureLoaded();

        ObjectLayerPairFilterTable olpf = new ObjectLayerPairFilterTable(NUM_OBJECT_LAYERS);
        // Moving layers collide with static Minecraft world
        olpf.enableCollision(LAYER_VEHICLE, LAYER_WORLD_STATIC);
        olpf.enableCollision(LAYER_SCARAB_HULL, LAYER_WORLD_STATIC);
        olpf.enableCollision(LAYER_RAGDOLL, LAYER_WORLD_STATIC);
        olpf.enableCollision(LAYER_DEBRIS, LAYER_WORLD_STATIC);

        // Dynamic interactions
        olpf.enableCollision(LAYER_VEHICLE, LAYER_VEHICLE);
        olpf.enableCollision(LAYER_VEHICLE, LAYER_SCARAB_HULL);
        olpf.enableCollision(LAYER_VEHICLE, LAYER_RAGDOLL);
        olpf.enableCollision(LAYER_VEHICLE, LAYER_DEBRIS);
        olpf.enableCollision(LAYER_SCARAB_HULL, LAYER_RAGDOLL);
        olpf.enableCollision(LAYER_SCARAB_HULL, LAYER_DEBRIS);
        olpf.enableCollision(LAYER_RAGDOLL, LAYER_RAGDOLL);
        olpf.enableCollision(LAYER_DEBRIS, LAYER_DEBRIS);

        BroadPhaseLayerInterfaceTable bpli = new BroadPhaseLayerInterfaceTable(NUM_OBJECT_LAYERS, NUM_BP_LAYERS);
        bpli.mapObjectToBroadPhaseLayer(LAYER_WORLD_STATIC, BP_STATIC);
        bpli.mapObjectToBroadPhaseLayer(LAYER_VEHICLE, BP_MOVING);
        bpli.mapObjectToBroadPhaseLayer(LAYER_SCARAB_HULL, BP_MOVING);
        bpli.mapObjectToBroadPhaseLayer(LAYER_RAGDOLL, BP_MOVING);
        bpli.mapObjectToBroadPhaseLayer(LAYER_DEBRIS, BP_MOVING);

        ObjectVsBroadPhaseLayerFilterTable ovbplf =
                new ObjectVsBroadPhaseLayerFilterTable(bpli, NUM_BP_LAYERS, olpf, NUM_OBJECT_LAYERS);

        this.layerPairs = olpf;
        this.broadPhaseLayers = bpli;
        this.layerVsBroadPhase = ovbplf;
        this.physicsSystem = new PhysicsSystem();
        this.physicsSystem.init(
                maxBodies,
                NUM_BODY_MUTEXES,
                MAX_BODY_PAIRS,
                MAX_CONTACT_CONSTRAINTS,
                bpli,
                ovbplf,
                olpf);
        this.physicsSystem.setGravity(0.0f, HALO3_GRAVITY_BPS2, 0.0f);

        this.tempAllocator = new TempAllocatorImpl(scratchBytes);
        this.jobSystem = new JobSystemThreadPool(2048, 8, threads);
        this.bodyInterface = this.physicsSystem.getBodyInterface();
    }

    /** Minecraft yaw as a turn of a model that looks along -z. */
    public static Quat yaw(float degrees) {
        double half = Math.toRadians(180.0 - degrees) * 0.5;
        return new Quat(0f, (float) Math.sin(half), 0f, (float) Math.cos(half));
    }

    public PhysicsSystem system() {
        return physicsSystem;
    }

    public BatchBodyInterface bodies() {
        return bodyInterface;
    }

    public long totalSubsteps() {
        return totalSubsteps;
    }

    public boolean isClosed() {
        return closed;
    }

    public void addPreSubstepCallback(Runnable callback) {
        preSubstepCallbacks.add(callback);
    }

    public void removePreSubstepCallback(Runnable callback) {
        preSubstepCallbacks.remove(callback);
    }

    /** Advance one 20 Hz Minecraft server tick via 3 fixed 60 Hz Jolt substeps. */
    public void stepMinecraftTick() {
        if (closed) return;
        for (int i = 0; i < SUBSTEPS_PER_MC_TICK; i++) {
            stepSingle();
        }
    }

    /** Advance a single fixed 60 Hz step (runs all registered 60 Hz controllers before stepping). */
    public void stepSingle() {
        if (closed) return;
        for (Runnable cb : preSubstepCallbacks) {
            cb.run();
        }
        physicsSystem.update(FIXED_DT, 1, tempAllocator, jobSystem);
        totalSubsteps++;
    }

    /** Create and add a static axis-aligned box collider on {@link #LAYER_WORLD_STATIC}. */
    public int addStaticBox(double cx, double cy, double cz, float hx, float hy, float hz,
                            float friction, float restitution) {
        float cr = Math.min(0.02f, Math.min(hx, Math.min(hy, hz)) * 0.25f);
        ShapeRefC shape = new BoxShapeSettings(hx, hy, hz, cr).create().get();
        BodyCreationSettings bcs = new BodyCreationSettings(
                shape, new RVec3(cx, cy, cz), Quat.sIdentity(),
                EMotionType.Static, LAYER_WORLD_STATIC);
        bcs.setFriction(friction);
        bcs.setRestitution(restitution);
        return bodyInterface.createAndAddBody(bcs, EActivation.DontActivate);
    }

    /** Create and add a dynamic rigid body from a Jolt shape and Halo mass/damping properties. */
    public int addDynamicBody(ConstShape shape, double x, double y, double z, Quat rot,
                              int objectLayer, float mass, float linearDamping, float angularDamping,
                              float friction, float restitution) {
        BodyCreationSettings bcs = new BodyCreationSettings(
                shape, new RVec3(x, y, z), rot != null ? rot : Quat.sIdentity(),
                EMotionType.Dynamic, objectLayer);
        if (mass > 0.0f) {
            MassProperties mp = new MassProperties();
            mp.setMassAndInertiaOfSolidBox(new Vec3(1f, 1f, 1f), 1.0f);
            mp.scaleToMass(mass);
            bcs.setMassPropertiesOverride(mp);
            bcs.setOverrideMassProperties(EOverrideMassProperties.CalculateInertia);
        }
        bcs.setLinearDamping(Math.max(0.0f, linearDamping));
        bcs.setAngularDamping(Math.max(0.0f, angularDamping));
        bcs.setFriction(friction);
        bcs.setRestitution(restitution);
        return bodyInterface.createAndAddBody(bcs, EActivation.Activate);
    }

    /** Create a kinematic rigid body (used for moving Scarab hull/limbs driven by leg IK + patrol). */
    public int addKinematicBody(ConstShape shape, double x, double y, double z, Quat rot, int objectLayer) {
        BodyCreationSettings bcs = new BodyCreationSettings(
                shape, new RVec3(x, y, z), rot != null ? rot : Quat.sIdentity(),
                EMotionType.Kinematic, objectLayer);
        bcs.setFriction(0.8f);
        bcs.setRestitution(0.05f);
        return bodyInterface.createAndAddBody(bcs, EActivation.Activate);
    }

    public void removeAndDestroyBody(int bodyId) {
        if (closed || bodyId < 0) return;
        if (bodyInterface.isAdded(bodyId)) {
            bodyInterface.removeBody(bodyId);
        }
        bodyInterface.destroyBody(bodyId);
    }

    /** Wake every moving body that overlaps the box, so it reacts to ground that just changed. */
    public void wakeBodiesNear(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (closed) return;
        try (AaBox box = new AaBox(new RVec3(minX, minY, minZ), new RVec3(maxX, maxY, maxZ));
             SpecifiedBroadPhaseLayerFilter moving = new SpecifiedBroadPhaseLayerFilter(BP_MOVING);
             ObjectLayerFilter anyLayer = new ObjectLayerFilter()) {
            bodyInterface.activateBodiesInAaBox(box, moving, anyLayer);
        }
    }

    public RVec3 getPosition(int bodyId) {
        return bodyInterface.getPosition(bodyId);
    }

    public Quat getRotation(int bodyId) {
        return bodyInterface.getRotation(bodyId);
    }

    public Vec3 getLinearVelocity(int bodyId) {
        return bodyInterface.getLinearVelocity(bodyId);
    }

    public Vec3 getAngularVelocity(int bodyId) {
        return bodyInterface.getAngularVelocity(bodyId);
    }

    public void optimizeBroadPhase() {
        if (!closed) {
            physicsSystem.optimizeBroadPhase();
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        physicsSystem.removeAllConstraints();
        physicsSystem.removeAllBodies();
        physicsSystem.destroyAllBodies();
        // The thread pool and 16 MB scratch allocator would otherwise outlive every visited world.
        jobSystem.close();
        tempAllocator.close();
    }
}
