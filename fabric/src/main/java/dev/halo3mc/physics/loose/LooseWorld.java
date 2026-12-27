package dev.halo3mc.physics.loose;

import com.github.stephengold.joltjni.BatchBodyInterface;
import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.BroadPhaseLayerInterfaceTable;
import com.github.stephengold.joltjni.JobSystemSingleThreaded;
import com.github.stephengold.joltjni.Jolt;
import com.github.stephengold.joltjni.ObjectLayerPairFilterTable;
import com.github.stephengold.joltjni.ObjectVsBroadPhaseLayerFilterTable;
import com.github.stephengold.joltjni.PhysicsSettings;
import com.github.stephengold.joltjni.PhysicsSystem;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.TempAllocatorImpl;
import com.github.stephengold.joltjni.Vec3;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EMotionQuality;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.physics.hull.HullWorld;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.physics.jolt.HaloJoltNative;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Everything that lies about: the dead, and what broke off. Each player's own game keeps one of these; a
 * fallen body is not worth a word over the network, and it moves as smoothly as the picture.
 */
public final class LooseWorld implements AutoCloseable {
    static final int GROUND = 0;
    static final int MOVERS = 1;
    static final int LIMBS = 2;
    static final int SCRAPS = 3;
    /** Guns leave the hands of the dead without catching on their fingers. */
    static final int GUNS = 4;
    private static final int LAYERS = 5;
    private static final float STEP = 1.0f / 60.0f;
    private static final int MOST_BODIES = 2048;

    /** Something hard met something hard. */
    public interface Knocked {
        void knocked(Piece piece, float speed);
    }

    /** One stiff thing and where it was at the last two steps. */
    public final class Piece {
        final int id;
        public final BodyPlan.Solid solid;
        final float reach;
        final RVec3 was = new RVec3();
        final RVec3 is = new RVec3();
        final Quat wasTurned = new Quat();
        final Quat turned = new Quat();
        final Vec3 speed = new Vec3();
        boolean awake = true;
        boolean wet;
        private float quiet;
        private int checked;
        public Knocked listener;

        Piece(int id, BodyPlan.Solid solid, float reach) {
            this.id = id;
            this.solid = solid;
            this.reach = reach;
            bodies.getPositionAndRotation(id, is, turned);
            settle();
        }

        private void settle() {
            was.set(is);
            wasTurned.set(turned);
        }

        /** Where its node is between the last two steps, seen from a point. */
        public Matrix4f place(double ox, double oy, double oz, Matrix4f out) {
            float t = awake ? share : 1.0f;
            Quaternionf q = new Quaternionf(wasTurned.getX(), wasTurned.getY(), wasTurned.getZ(), wasTurned.getW())
                    .slerp(new Quaternionf(turned.getX(), turned.getY(), turned.getZ(), turned.getW()), t);
            return out.rotation(q).setTranslation((float) (was.xx() + (is.xx() - was.xx()) * t - ox),
                    (float) (was.yy() + (is.yy() - was.yy()) * t - oy), (float) (was.zz() + (is.zz() - was.zz()) * t - oz));
        }

        public double x() {
            return is.xx();
        }

        public double y() {
            return is.yy();
        }

        public double z() {
            return is.zz();
        }

        public boolean awake() {
            return awake;
        }

        public Vector3f speed() {
            return new Vector3f(speed.getX(), speed.getY(), speed.getZ());
        }

        /** Speeds it up at a point of the world. */
        public void push(double x, double y, double z, float vx, float vy, float vz, float spin) {
            bodies.activateBody(id);
            awake = true;
            Vec3 v = bodies.getLinearVelocity(id);
            bodies.setLinearVelocity(id, v.getX() + vx, v.getY() + vy, v.getZ() + vz);
            if (spin > 0.0f) {
                // The nearer to one end it is struck, the more it turns.
                RVec3 middle = bodies.getCenterOfMassPosition(id);
                Vector3f arm = new Vector3f((float) (x - middle.xx()), (float) (y - middle.yy()), (float) (z - middle.zz()));
                Vector3f w = arm.cross(vx, vy, vz).mul(spin / Math.max(0.05f, reach * reach));
                Vec3 now = bodies.getAngularVelocity(id);
                bodies.setAngularVelocity(id, now.getX() + w.x, now.getY() + w.y, now.getZ() + w.z);
            }
        }

        /** Slides a little the way the server has it, while it still slides. */
        public void drift(double dx, double dz) {
            double far = Math.sqrt(dx * dx + dz * dz);
            if (awake && far > 0.3 && speed.length() > 0.5f) {
                float add = (float) (Math.min(far, 2.0) * 0.05 / far);
                push(x(), y(), z(), (float) dx * add, 0.0f, (float) dz * add, 0.0f);
            }
        }

        public void remove() {
            if (pieces.remove(this)) {
                bodies.removeBody(id);
                bodies.destroyBody(id);
            }
        }
    }

    private static final class Mover {
        int id;
        int seen;
        final RVec3 to = new RVec3();
        final Quat turn = new Quat();
    }

    final Level level;
    private final PhysicsSystem system = new PhysicsSystem();
    private final BroadPhaseLayerInterfaceTable broad;
    private final ObjectLayerPairFilterTable pairs;
    private final ObjectVsBroadPhaseLayerFilterTable against;
    final BatchBodyInterface bodies;
    private final TempAllocatorImpl scratch = new TempAllocatorImpl(12 * 1024 * 1024);
    private final JobSystemSingleThreaded jobs;
    private final Ground ground;
    private final List<Piece> pieces = new ArrayList<>();
    private final Map<HullWorld.Body, Mover> movers = new IdentityHashMap<>();
    private final List<Runnable> steps = new ArrayList<>();
    private float due;
    private float share = 1.0f;
    private int ticks;
    private int steppedInTick;
    private boolean closed;
    public long nanos;

    static {
        HaloJoltNative.ensureLoaded();
    }

    public LooseWorld(Level level) {
        this.level = level;
        pairs = new ObjectLayerPairFilterTable(LAYERS);
        for (int layer : new int[] {LIMBS, SCRAPS}) {
            pairs.enableCollision(layer, GROUND);
            pairs.enableCollision(layer, MOVERS);
            pairs.enableCollision(layer, LIMBS);
            pairs.enableCollision(layer, SCRAPS);
        }
        pairs.enableCollision(GUNS, GROUND);
        pairs.enableCollision(GUNS, MOVERS);
        broad = new BroadPhaseLayerInterfaceTable(LAYERS, 2);
        broad.mapObjectToBroadPhaseLayer(GROUND, 0);
        broad.mapObjectToBroadPhaseLayer(MOVERS, 1);
        broad.mapObjectToBroadPhaseLayer(LIMBS, 1);
        broad.mapObjectToBroadPhaseLayer(SCRAPS, 1);
        broad.mapObjectToBroadPhaseLayer(GUNS, 1);
        against = new ObjectVsBroadPhaseLayerFilterTable(broad, 2, pairs, LAYERS);
        system.init(MOST_BODIES, 0, 8192, 4096, broad, against, pairs);
        system.setGravity(0.0f, -(float) Arms.GRAVITY, 0.0f);
        try (PhysicsSettings settings = system.getPhysicsSettings()) {
            settings.setTimeBeforeSleep(0.5f);
            settings.setPointVelocitySleepThreshold(0.15f);
            system.setPhysicsSettings(settings);
        }
        bodies = system.getBodyInterface();
        jobs = new JobSystemSingleThreaded(Jolt.cMaxPhysicsJobs);
        ground = new Ground(bodies, GROUND);
    }

    PhysicsSystem system() {
        return system;
    }

    /** Something called before every step of a sixtieth of a second. */
    void every(Runnable step) {
        steps.add(step);
    }

    void never(Runnable step) {
        steps.remove(step);
    }

    /**
     * Lets something go.
     *
     * @param density what a block of it weighs, for those whose weight the kit leaves open
     */
    Piece add(BodyPlan.Solid solid, float scale, Matrix4f at, double ox, double oy, double oz, Vector3f speed, Vector3f spin, int layer,
              float friction, float restitution, float density, com.github.stephengold.joltjni.CollisionGroup group) {
        ShapeRefC shape = solid.shape(scale);
        if (shape == null || pieces.size() > MOST_BODIES - 700) {
            return null;
        }
        Quaternionf q = at.getNormalizedRotation(new Quaternionf());
        try (BodyCreationSettings made = new BodyCreationSettings(shape, new RVec3(ox + at.m30(), oy + at.m31(), oz + at.m32()),
                new Quat(q.x, q.y, q.z, q.w), EMotionType.Dynamic, layer)) {
            var weight = shape.getMassProperties(); // as if of water
            float mass = solid.mass > 0.0f ? solid.mass * scale * scale * scale : Math.max(2.0f, weight.getMass() * density / 1000.0f);
            weight.scaleToMass(mass);
            made.setMassPropertiesOverride(weight);
            made.setOverrideMassProperties(com.github.stephengold.joltjni.enumerate.EOverrideMassProperties.CalculateInertia);
            made.setLinearDamping(Math.max(0.02f, solid.linear));
            made.setAngularDamping(Math.max(0.05f, solid.angular));
            made.setFriction(friction);
            made.setRestitution(restitution);
            made.setMaxAngularVelocity(28.0f);
            made.setMaxLinearVelocity(80.0f);
            made.setMotionQuality(EMotionQuality.LinearCast);
            made.setLinearVelocity(speed.x, speed.y, speed.z);
            made.setAngularVelocity(spin.x, spin.y, spin.z);
            if (group != null) {
                made.setCollisionGroup(group);
            }
            Piece piece = new Piece(bodies.createAndAddBody(made, EActivation.Activate), solid, Math.max(0.1f, solid.reach() * scale));
            pieces.add(piece);
            // It must not be in the air before the ground is there.
            look(piece, true);
            return piece;
        }
    }

    private final com.github.stephengold.joltjni.GroupFilterTable siblings = new com.github.stephengold.joltjni.GroupFilterTable(1);

    /**
     * Something that broke off. Halo weighs it by what it is made of.
     *
     * @param burst what it broke off with: pieces of one thing start out inside each other and must not hold each other up
     */
    public Piece throwOne(BodyPlan.Solid solid, Matrix4f at, double x, double y, double z, Vector3f speed, Vector3f spin, int burst) {
        Arms.Material m = Arms.get().material(solid.material);
        return add(solid, 1.0f, at, x, y, z, speed, spin, SCRAPS, m == null ? 0.7f : m.friction(),
                m == null ? 0.3f : m.restitution(), 600.0f, new com.github.stephengold.joltjni.CollisionGroup(siblings, burst & 0x3FFFFFFF, 0));
    }

    public Piece throwGun(BodyPlan.Solid solid, Matrix4f at, double x, double y, double z, Vector3f speed, Vector3f spin) {
        return add(solid, 1.0f, at, x, y, z, speed, spin, GUNS, 0.6f, 0.25f, 600.0f, null);
    }

    private boolean look(Piece p, boolean anyway) {
        if (!anyway && ticks - p.checked < (p.awake ? 2 : 11)) {
            return false;
        }
        p.checked = ticks;
        double ahead = p.awake ? 0.6 + p.reach + p.speed.length() * 0.15 : 0.6 + p.reach;
        return ground.near(level, new AABB(p.x() - ahead, p.y() - ahead - 0.5, p.z() - ahead, p.x() + ahead, p.y() + ahead, p.z() + ahead), ticks);
    }

    /** Once a game tick: what the world around them has turned into. */
    public void tick() {
        ticks++;
        steppedInTick = 0;
        if (pieces.isEmpty()) {
            if (ticks % 100 == 0) {
                ground.tidy(ticks);
            }
            return;
        }
        for (Piece p : pieces) {
            if (look(p, false) && !p.awake) {
                bodies.activateBody(p.id);
                p.awake = true;
            }
            if (p.awake) {
                boolean wet = !level.getFluidState(BlockPos.containing(p.x(), p.y(), p.z())).isEmpty();
                if (wet != p.wet) {
                    p.wet = wet;
                    bodies.setGravityFactor(p.id, wet ? 0.12f : 1.0f);
                }
            }
        }
        carry();
        if (ticks % 100 == 0) {
            ground.tidy(ticks);
        }
    }

    /** Vehicles and Scarabs shove what lies in their way. */
    private void carry() {
        Hulls hulls = Hulls.of(level);
        if (hulls != null) {
            for (HullWorld.Body b : hulls.world().all()) {
                boolean close = false;
                for (Piece p : pieces) {
                    if (b.near(p.x(), p.y(), p.z(), p.x(), p.y(), p.z(), 3.0 + p.reach)) {
                        close = true;
                        break;
                    }
                }
                Mover m = movers.get(b);
                if (!close) {
                    continue;
                }
                if (m == null) {
                    m = new Mover();
                    try (BodyCreationSettings made = new BodyCreationSettings(b.shape(), new RVec3(b.pose.x, b.pose.y, b.pose.z),
                            new Quat(b.pose.turn.x, b.pose.turn.y, b.pose.turn.z, b.pose.turn.w), EMotionType.Kinematic, MOVERS)) {
                        made.setFriction(0.7f);
                        m.id = bodies.createAndAddBody(made, EActivation.DontActivate);
                    }
                    movers.put(b, m);
                }
                m.seen = ticks;
                m.to.set(b.pose.x, b.pose.y, b.pose.z);
                m.turn.set(b.pose.turn.x, b.pose.turn.y, b.pose.turn.z, b.pose.turn.w);
            }
        }
        for (Iterator<Map.Entry<HullWorld.Body, Mover>> it = movers.entrySet().iterator(); it.hasNext(); ) {
            Mover m = it.next().getValue();
            if (ticks - m.seen > 5) {
                bodies.removeBody(m.id);
                bodies.destroyBody(m.id);
                it.remove();
            }
        }
    }

    /** Moves everything on by the time of one picture. */
    public void advance(float seconds) {
        if (pieces.isEmpty() && movers.isEmpty()) {
            due = 0.0f;
            return;
        }
        long start = System.nanoTime();
        due += Math.min(seconds, 0.2f);
        int most = 12;
        while (due >= STEP && most-- > 0) {
            due -= STEP;
            step();
        }
        if (due > STEP) {
            due = 0.0f;
        }
        share = due / STEP;
        nanos = System.nanoTime() - start;
    }

    private void step() {
        boolean any = false;
        for (Piece p : pieces) {
            any |= p.awake;
        }
        if (!any && movers.isEmpty()) {
            return;
        }
        int left = Math.max(1, 3 - steppedInTick++);
        for (Mover m : movers.values()) {
            bodies.moveKinematic(m.id, m.to, m.turn, STEP * left);
        }
        for (int i = 0; i < steps.size(); i++) {
            steps.get(i).run();
        }
        system.update(STEP, 1, scratch, jobs);
        Vec3 now = new Vec3();
        for (Piece p : pieces) {
            boolean active = bodies.isActive(p.id);
            if (!active && !p.awake) {
                continue;
            }
            p.was.set(p.is);
            p.wasTurned.set(p.turned);
            bodies.getPositionAndRotation(p.id, p.is, p.turned);
            p.awake = active;
            if (!active) {
                p.settle();
                continue;
            }
            bodies.getLinearVelocity(p.id, now);
            if (p.wet) {
                now.scaleInPlace(0.94f);
                bodies.setLinearVelocity(p.id, now);
            }
            float dx = now.getX() - p.speed.getX();
            float dy = now.getY() - p.speed.getY() + (float) Arms.GRAVITY * STEP;
            float dz = now.getZ() - p.speed.getZ();
            float jolt = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            p.quiet -= STEP;
            if (jolt > 1.5f && p.quiet <= 0.0f && p.listener != null) {
                p.quiet = 0.18f;
                p.listener.knocked(p, jolt);
            }
            p.speed.set(now.getX(), now.getY(), now.getZ());
        }
    }

    /** Throws about what is near something that blew up. */
    public void blast(double x, double y, double z, float inner, float outer, float shove) {
        for (Piece p : pieces) {
            RVec3 at = bodies.getCenterOfMassPosition(p.id);
            Vector3f away = new Vector3f((float) (at.xx() - x), (float) (at.yy() - y), (float) (at.zz() - z));
            float far = away.length();
            if (far >= outer) {
                continue;
            }
            float strength = outer <= inner ? 1.0f : 1.0f - Math.clamp((far - inner) / (outer - inner), 0.0f, 1.0f);
            float fast = Math.min(shove, 32.0f) * (0.35f + 0.65f * strength);
            if (far < 1.0e-3f) {
                away.set(0.0f, 1.0f, 0.0f);
            } else {
                away.div(far);
            }
            away.mul(fast);
            p.push(at.xx() + (p.id * 7919 % 11 - 5) * 0.03, at.yy(), at.zz() + (p.id * 104729 % 11 - 5) * 0.03, away.x,
                    Math.max(away.y, fast * 0.45f), away.z, 0.35f);
        }
    }

    public int awake() {
        int n = 0;
        for (Piece p : pieces) {
            n += p.awake ? 1 : 0;
        }
        return n;
    }

    public int count() {
        return pieces.size();
    }

    int cells() {
        return ground.count();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        steps.clear();
        system.removeAllConstraints();
        system.removeAllBodies();
        system.destroyAllBodies();
        pieces.clear();
        movers.clear();
        jobs.close();
        scratch.close();
    }

    public boolean isClosed() {
        return closed;
    }
}
