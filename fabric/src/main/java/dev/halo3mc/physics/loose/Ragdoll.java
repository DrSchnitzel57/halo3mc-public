package dev.halo3mc.physics.loose;

import com.github.stephengold.joltjni.CollisionGroup;
import com.github.stephengold.joltjni.GroupFilterTable;
import com.github.stephengold.joltjni.HingeConstraint;
import com.github.stephengold.joltjni.HingeConstraintSettings;
import com.github.stephengold.joltjni.MotorSettings;
import com.github.stephengold.joltjni.PointConstraintSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.SpringSettings;
import com.github.stephengold.joltjni.SwingTwistConstraint;
import com.github.stephengold.joltjni.SwingTwistConstraintSettings;
import com.github.stephengold.joltjni.TwoBodyConstraint;
import com.github.stephengold.joltjni.TwoBodyConstraintSettings;
import com.github.stephengold.joltjni.Vec3;
import com.github.stephengold.joltjni.enumerate.EConstraintSpace;
import com.github.stephengold.joltjni.enumerate.EMotorState;
import com.github.stephengold.joltjni.enumerate.ESpringMode;
import com.github.stephengold.joltjni.enumerate.ESwingType;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.motion.HaloSkeleton;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Somebody who has stopped holding himself up: Halo's ragdoll of his kind, let go in the pose he was in.
 *
 * <p>Joints begin wherever the pose has them, however far that is past what the kit allows a dead limb, and
 * are drawn back within its limits over half a second. Halo's joints have motors, strong for the dying and weak
 * for the dead; here they hold the last pose with that strength until it gives out.</p>
 */
public final class Ragdoll {
    /** How long a joint may take to come back within its limits. */
    private static final float EASES = 0.5f;
    /** How long the dying hold on once they fall, where the motion does not say. */
    private static final float FADES = 0.45f;
    private static int groups;

    private final class Joint {
        final BodyPlan.Joint plan;
        final TwoBodyConstraint made;
        final float[] limits;
        /** Where the limits start, wide enough for the pose. */
        final float[] from;
        boolean settled;
        boolean limp;

        Joint(BodyPlan.Joint plan, TwoBodyConstraint made, float[] limits, float[] from) {
            this.plan = plan;
            this.made = made;
            this.limits = limits;
            this.from = from;
        }
    }

    private final LooseWorld world;
    private final HaloSkeleton skeleton;
    /** The piece that carries each bone, or null. */
    private final LooseWorld.Piece[] carries;
    private final Matrix4f[] held;
    private final int[] order;
    public final LooseWorld.Piece[] pieces;
    private final List<Joint> joints = new ArrayList<>();
    private final Runnable each = this::step;
    private final float scale;
    private float age;
    private float holds;
    private double spotX = Double.NaN;
    private double spotZ;
    /** Which way he goes over if nothing else decides it, and how high his trunk was at first. */
    private final Vector3f over;
    private final float stood;
    private float helped;

    /**
     * @param bones  the pose, inside the model
     * @param speeds how fast each bone moves and turns, six numbers each, in blocks and radians a second
     * @param holds  how long the dying still hold on
     */
    public Ragdoll(LooseWorld world, BodyPlan plan, HaloSkeleton skeleton, Matrix4f[] bind, Matrix4f[] bones, float[][] speeds, double x,
                   double y, double z, float scale, float holds) {
        this.world = world;
        this.skeleton = skeleton;
        this.scale = scale;
        this.holds = holds < 0.0f ? FADES : holds;
        int n = skeleton.names.length;
        carries = new LooseWorld.Piece[n];
        held = new Matrix4f[n];
        order = skeleton.order();
        pieces = new LooseWorld.Piece[plan.solids.length];
        int[] nodes = new int[plan.solids.length];
        CollisionGroup[] own = friends(plan);
        for (int i = 0; i < plan.solids.length; i++) {
            BodyPlan.Solid solid = plan.solids[i];
            nodes[i] = skeleton.bone(solid.node);
            if (nodes[i] < 0) {
                continue;
            }
            Matrix4f at = new Matrix4f(bones[nodes[i]]);
            at.setTranslation(at.m30() * scale, at.m31() * scale, at.m32() * scale);
            Arms.Material m = Arms.get().material(solid.material);
            float[] v = speeds[nodes[i]];
            pieces[i] = world.add(solid, scale, at, x, y, z, new Vector3f(v[0], v[1], v[2]), new Vector3f(v[3], v[4], v[5]), LooseWorld.LIMBS,
                    m == null ? 0.85f : m.friction(), m == null ? 0.2f : m.restitution() * 0.5f, 1000.0f, own[i]);
            if (pieces[i] != null && carries[nodes[i]] == null) {
                carries[nodes[i]] = pieces[i];
            }
        }
        for (BodyPlan.Joint j : plan.joints) {
            if (pieces[j.a()] != null && pieces[j.b()] != null) {
                Joint made = join(j, nodes[j.a()], nodes[j.b()], bind, bones, x, y, z);
                joints.add(made);
                world.system().addConstraint(made.made);
            }
        }
        // Halo's bones run along x, so the first one's y or z looks out of his chest or his side; whichever, it is level.
        float turn = (groups * 0.618f % 1.0f - 0.5f) * 2.4f;
        over = bones[order[0]].transformDirection(new Vector3f(0.0f, Mth.sin(turn), Mth.cos(turn)));
        over.y = 0.0f;
        if (over.lengthSquared() < 1.0e-3f) {
            over.set(0.0f, 0.0f, 1.0f);
        }
        over.normalize();
        LooseWorld.Piece middle = trunk();
        stood = middle == null ? 0.0f : (float) (middle.y() - lowest());
        topple(2.4f);
        for (int i = 0; i < n; i++) {
            int up = skeleton.parents[i];
            held[i] = up < 0 ? new Matrix4f(bones[i]) : new Matrix4f(bones[up]).invertAffine().mulAffine(bones[i]);
        }
        world.every(each);
    }

    /** Nobody dies standing: whoever goes limp in perfect balance is helped over, on his back more often than not. */
    private void topple(float fast) {
        float fastest = 0.0f;
        double top = -Double.MAX_VALUE;
        double low = lowest();
        for (LooseWorld.Piece p : pieces) {
            if (p != null) {
                fastest = Math.max(fastest, world.bodies.getLinearVelocity(p.id).length());
                top = Math.max(top, p.y());
            }
        }
        if (fastest > 2.0f || top <= low + 0.2) {
            return;
        }
        for (LooseWorld.Piece p : pieces) {
            if (p != null) {
                float share = (float) Math.clamp((p.y() - low) / (top - low), 0.0, 1.0);
                p.push(p.x(), p.y(), p.z(), over.x * fast * share, 0.0f, over.z * fast * share, 0.0f);
            }
        }
    }

    private double lowest() {
        double low = Double.MAX_VALUE;
        for (LooseWorld.Piece p : pieces) {
            if (p != null) {
                low = Math.min(low, p.y() - p.reach * 0.5);
            }
        }
        return low;
    }

    /** Neighbours, and the limbs of one trunk, pass through each other; an arm still lands on the chest. */
    private static CollisionGroup[] friends(BodyPlan plan) {
        int n = plan.solids.length;
        GroupFilterTable table = new GroupFilterTable(n);
        for (BodyPlan.Joint j : plan.joints) {
            table.disableCollision(j.a(), j.b());
            for (BodyPlan.Joint k : plan.joints) {
                if (j != k && j.a() == k.a() && j.b() != k.b()) {
                    table.disableCollision(j.b(), k.b());
                }
            }
        }
        var shared = table.toRef();
        CollisionGroup[] out = new CollisionGroup[n];
        int group = ++groups;
        for (int i = 0; i < n; i++) {
            out[i] = new CollisionGroup(shared, group, i);
        }
        return out;
    }

    private Joint join(BodyPlan.Joint j, int a, int b, Matrix4f[] bind, Matrix4f[] bones, double x, double y, double z) {
        // The trunk is one piece, though his back is bent: the shoulder goes where the back has it now.
        int up = skeleton.parents[b];
        Matrix3f carried = new Matrix3f().set(bones[a].get3x3(new Matrix3f()));
        if (up >= 0 && up != a) {
            Matrix3f rest = bind[up].get3x3(new Matrix3f()).transpose().mul(bind[a].get3x3(new Matrix3f()));
            carried = bones[up].get3x3(new Matrix3f()).mul(rest);
        }
        Matrix3f fa = tidy(carried.mul(j.frameA(), new Matrix3f()));
        Matrix3f fb = tidy(bones[b].get3x3(new Matrix3f()).mul(j.frameB()));
        Vector3f at = bones[b].transformPosition(new Vector3f(j.atB())).mul(scale);
        RVec3 pivot = new RVec3(x + at.x, y + at.y, z + at.z);
        float[] l = j.limits();
        TwoBodyConstraintSettings settings;
        float[] limits;
        float[] from;
        switch (j.kind()) {
            case SWING -> {
                // Leaning is allowed further one way than the other: turn the middle of it to the middle.
                float twistLow = Math.min(l[0], l[1]);
                float twistHigh = Math.max(l[0], l[1]);
                float low = Math.min(l[3], l[4]);
                float high = Math.max(l[3], l[4]);
                float middle = Mth.DEG_TO_RAD * (low + high) * 0.5f;
                Vector3f f = fa.getColumn(0, new Vector3f());
                Vector3f left = fa.getColumn(1, new Vector3f());
                Vector3f twist = new Vector3f(f).mul(Mth.cos(middle)).add(new Vector3f(left).mul(Mth.sin(middle)));
                Vector3f plane = new Vector3f(f).mul(-Mth.sin(middle)).add(new Vector3f(left).mul(Mth.cos(middle)));
                Vector3f twistB = fb.getColumn(0, new Vector3f());
                Vector3f planeB = fb.getColumn(1, new Vector3f());
                limits = new float[] {rad(twistLow, -175, 0), rad(twistHigh, 0, 175), rad(l[2], 3, 175), rad((high - low) * 0.5f, 3, 175)};
                float[] now = swing(frame(twist, plane), frame(twistB, planeB));
                float more = 0.06f;
                from = new float[] {Math.min(limits[0], now[0] - more), Math.max(limits[1], now[0] + more),
                        Math.min(3.0f, Math.max(limits[2], now[2] * 1.05f + more)), Math.min(3.0f, Math.max(limits[3], now[1] * 1.05f + more))};
                SwingTwistConstraintSettings s = new SwingTwistConstraintSettings();
                s.setSpace(EConstraintSpace.WorldSpace);
                s.setSwingType(ESwingType.Pyramid);
                s.setPosition1(pivot);
                s.setPosition2(pivot);
                s.setTwistAxis1(twist.x, twist.y, twist.z);
                s.setPlaneAxis1(plane.x, plane.y, plane.z);
                s.setTwistAxis2(twistB.x, twistB.y, twistB.z);
                s.setPlaneAxis2(planeB.x, planeB.y, planeB.z);
                s.setTwistMinAngle(from[0]);
                s.setTwistMaxAngle(from[1]);
                s.setNormalHalfConeAngle(from[2]);
                s.setPlaneHalfConeAngle(from[3]);
                s.setMaxFrictionTorque(j.rubs());
                if (j.motors().length == 3) {
                    motor(s.getTwistMotorSettings(), j.motors()[0]);
                    motor(s.getSwingMotorSettings(), j.motors()[1].length > 0 ? j.motors()[1] : j.motors()[2]);
                }
                settings = s;
            }
            case HINGE, FREE_HINGE -> {
                boolean limited = l.length == 2;
                float low = limited ? Mth.DEG_TO_RAD * Math.min(l[0], l[1]) : -3.1f;
                float high = limited ? Mth.DEG_TO_RAD * Math.max(l[0], l[1]) : 3.1f;
                float middle = (low + high) * 0.5f;
                Vector3f axis = fa.getColumn(2, new Vector3f());
                Vector3f zero = new Vector3f(fa.getColumn(0, new Vector3f())).rotateAxis(middle, axis.x, axis.y, axis.z);
                Vector3f axisB = fb.getColumn(2, new Vector3f());
                Vector3f zeroB = fb.getColumn(0, new Vector3f());
                float now = (float) Math.atan2(new Vector3f(zero).cross(zeroB).dot(axis), zero.dot(zeroB));
                limits = new float[] {low - middle, high - middle};
                from = new float[] {Math.max(-3.1f, Math.min(limits[0], now - 0.06f)), Math.min(3.1f, Math.max(limits[1], now + 0.06f))};
                HingeConstraintSettings s = new HingeConstraintSettings();
                s.setSpace(EConstraintSpace.WorldSpace);
                s.setPoint1(pivot);
                s.setPoint2(pivot);
                s.setHingeAxis1(axis.x, axis.y, axis.z);
                s.setNormalAxis1(zero.x, zero.y, zero.z);
                s.setHingeAxis2(axisB.x, axisB.y, axisB.z);
                s.setNormalAxis2(zeroB.x, zeroB.y, zeroB.z);
                s.setLimitsMin(from[0]);
                s.setLimitsMax(from[1]);
                s.setMaxFrictionTorque(j.rubs());
                if (j.motors().length == 1) {
                    MotorSettings m = new MotorSettings();
                    motor(m, j.motors()[0]);
                    s.setMotorSettings(m);
                }
                settings = s;
            }
            default -> {
                PointConstraintSettings s = new PointConstraintSettings();
                s.setSpace(EConstraintSpace.WorldSpace);
                s.setPoint1(pivot);
                s.setPoint2(pivot);
                settings = s;
                limits = from = new float[0];
            }
        }
        TwoBodyConstraint made = world.bodies.createConstraint(settings, pieces[j.a()].id, pieces[j.b()].id);
        if (made instanceof SwingTwistConstraint s && j.motors().length == 3) {
            s.setSwingMotorState(EMotorState.Position);
            s.setTwistMotorState(EMotorState.Position);
            Quaternionf q = frame(s2(fa, j)).conjugate().mul(frame(fb));
            s.setTargetOrientationCs(new Quat(q.x, q.y, q.z, q.w));
        } else if (made instanceof HingeConstraint h && j.motors().length == 1) {
            h.setMotorState(EMotorState.Position);
            h.setTargetAngle(h.getCurrentAngle());
        }
        return new Joint(j, made, limits, from);
    }

    /** The frame a swinging joint is held in, leaning evenly both ways. */
    private static Matrix3f s2(Matrix3f fa, BodyPlan.Joint j) {
        float[] l = j.limits();
        float middle = Mth.DEG_TO_RAD * (l[3] + l[4]) * 0.5f;
        Vector3f f = fa.getColumn(0, new Vector3f());
        Vector3f left = fa.getColumn(1, new Vector3f());
        Matrix3f out = new Matrix3f(fa);
        out.setColumn(0, new Vector3f(f).mul(Mth.cos(middle)).add(new Vector3f(left).mul(Mth.sin(middle))));
        out.setColumn(1, new Vector3f(f).mul(-Mth.sin(middle)).add(new Vector3f(left).mul(Mth.cos(middle))));
        return out;
    }

    private static Quaternionf frame(Matrix3f columns) {
        return frame(columns.getColumn(0, new Vector3f()), columns.getColumn(1, new Vector3f()));
    }

    /** Jolt's own axes of a swinging joint: twist, plane across twist, plane. */
    private static Quaternionf frame(Vector3f twist, Vector3f plane) {
        Vector3f normal = new Vector3f(plane).cross(twist);
        return new Matrix3f(twist, normal, plane).getNormalizedRotation(new Quaternionf());
    }

    /** How far a joint is twisted, and leans about its two other axes. */
    private static float[] swing(Quaternionf a, Quaternionf b) {
        Quaternionf q = new Quaternionf(a).conjugate().mul(b);
        if (q.w < 0.0f) {
            q.mul(-1.0f);
        }
        float s = Mth.sqrt(q.w * q.w + q.x * q.x);
        Quaternionf twist = s > 1.0e-5f ? new Quaternionf(q.x / s, 0.0f, 0.0f, q.w / s) : new Quaternionf();
        Quaternionf swing = new Quaternionf(q).mul(new Quaternionf(twist).conjugate());
        return new float[] {2.0f * (float) Math.atan2(twist.x, twist.w), Math.abs(2.0f * (float) Math.atan2(swing.y, swing.w)),
                Math.abs(2.0f * (float) Math.atan2(swing.z, swing.w))};
    }

    private static float rad(float degrees, float low, float high) {
        return Mth.DEG_TO_RAD * Math.clamp(degrees, low, high);
    }

    private static Matrix3f tidy(Matrix3f m) {
        Quaternionf q = m.getNormalizedRotation(new Quaternionf());
        return new Matrix3f().rotation(q);
    }

    /** Halo closes a share of the gap every step of its physics. */
    private static void motor(MotorSettings to, float[] held) {
        if (held.length < 4) {
            return;
        }
        float a = Math.clamp(held[2], 0.02f, 0.95f);
        try (SpringSettings spring = to.getSpringSettings()) {
            spring.setMode(ESpringMode.FrequencyAndDamping);
            spring.setFrequency(a * 60.0f / (2.0f * Mth.PI));
            spring.setDamping(1.0f);
        }
        to.setTorqueLimit(held[0]);
    }

    /** Where the server thinks he lies; while he still slides he drifts that way. */
    public void leans(double x, double z) {
        spotX = x;
        spotZ = z;
    }

    private void step() {
        age += 1.0f / 60.0f;
        LooseWorld.Piece middle = trunk();
        if (middle != null && middle.awake() && !Double.isNaN(spotX) && age > 0.3f && age < 4.0f) {
            float dx = (float) (spotX - middle.x());
            float dz = (float) (spotZ - middle.z());
            float far = Mth.sqrt(dx * dx + dz * dz);
            if (far > 0.4f && middle.speed.length() > 0.5f) {
                float add = Math.min(far, 3.0f) * 2.0f / 60.0f / far;
                for (LooseWorld.Piece p : pieces) {
                    if (p != null) {
                        p.push(p.x(), p.y(), p.z(), dx * add, 0.0f, dz * add, 0.0f);
                    }
                }
            }
        }
        float t = Math.min(1.0f, age / EASES);
        t = t * t * (3.0f - 2.0f * t);
        boolean limp = age > holds + 1.2f;
        float strong = Math.clamp(1.0f - (age - holds) / FADES, 0.0f, 1.0f);
        for (Joint j : joints) {
            if (!j.settled) {
                if (j.made instanceof SwingTwistConstraint s) {
                    s.setTwistMinAngle(Mth.lerp(t, j.from[0], j.limits[0]));
                    s.setTwistMaxAngle(Mth.lerp(t, j.from[1], j.limits[1]));
                    s.setNormalHalfConeAngle(Mth.lerp(t, j.from[2], j.limits[2]));
                    s.setPlaneHalfConeAngle(Mth.lerp(t, j.from[3], j.limits[3]));
                } else if (j.made instanceof HingeConstraint h) {
                    h.setLimits(Mth.lerp(t, j.from[0], j.limits[0]), Mth.lerp(t, j.from[1], j.limits[1]));
                }
                j.settled = t >= 1.0f;
            }
            if (!j.limp && age > holds) {
                j.limp = limp;
                if (j.made instanceof SwingTwistConstraint s && j.plan.motors().length == 3) {
                    if (limp) {
                        s.setSwingMotorState(EMotorState.Off);
                        s.setTwistMotorState(EMotorState.Off);
                    } else {
                        weaken(s.getTwistMotorSettings(), j.plan.motors()[0], strong);
                        weaken(s.getSwingMotorSettings(), j.plan.motors()[1].length > 0 ? j.plan.motors()[1] : j.plan.motors()[2], strong);
                    }
                } else if (j.made instanceof HingeConstraint h && j.plan.motors().length == 1) {
                    if (limp) {
                        h.setMotorState(EMotorState.Off);
                    } else {
                        weaken(h.getMotorSettings(), j.plan.motors()[0], strong);
                    }
                }
            }
        }
        if (age < 4.0f && age - helped > 0.4f && middle != null && middle.speed.length() < 1.2f && middle.y() - lowest() > stood * 0.7f) {
            helped = age;
            topple(3.0f);
        }
        if (age > 2.0f && middle != null && middle.awake() && middle.speed.length() < 0.7f) {
            // The last twitches die away, or a pile of bodies would never come to rest.
            float left = age > 4.0f ? 0.86f : 0.94f;
            for (LooseWorld.Piece p : pieces) {
                if (p != null && p.awake()) {
                    Vec3 v = world.bodies.getLinearVelocity(p.id);
                    Vec3 w = world.bodies.getAngularVelocity(p.id);
                    if (v.lengthSq() < 1.0f) {
                        world.bodies.setLinearAndAngularVelocity(p.id, v.getX() * left, v.getY() * left, v.getZ() * left, w.getX() * left,
                                w.getY() * left, w.getZ() * left);
                    }
                }
            }
        }
        if (age > 9.0f) {
            // Whoever still twitches by now lies on something he cannot lie on.
            for (LooseWorld.Piece p : pieces) {
                if (p != null && p.awake() && p.speed.length() < 0.8f) {
                    world.bodies.deactivateBody(p.id);
                }
            }
            age = 7.0f;
        }
    }

    private static void weaken(MotorSettings m, float[] held, float strong) {
        if (held.length >= 4) {
            m.setTorqueLimit(Mth.lerp(strong, held[1], held[0]));
        }
    }

    /** The trunk, or whatever is there of him. */
    public LooseWorld.Piece trunk() {
        for (int bone : order) {
            if (carries[bone] != null) {
                return carries[bone];
            }
        }
        return null;
    }

    public boolean lying() {
        for (LooseWorld.Piece p : pieces) {
            if (p != null && p.awake()) {
                return false;
            }
        }
        return true;
    }

    /** Writes the pose he is in, inside a model that stands at a point. */
    public void pose(Matrix4f[] bones, double x, double y, double z) {
        for (int i : order) {
            LooseWorld.Piece p = carries[i];
            int up = skeleton.parents[i];
            if (p != null) {
                p.place(x, y, z, bones[i]);
                bones[i].setTranslation(bones[i].m30() / scale, bones[i].m31() / scale, bones[i].m32() / scale);
            } else if (up >= 0) {
                bones[up].mulAffine(held[i], bones[i]);
            } else {
                // Nothing carries the very first bone: it follows the first piece there is.
                LooseWorld.Piece t = trunk();
                if (t != null) {
                    bones[i].set(held[i]);
                }
            }
        }
    }

    /** All of him is thrown, and what was struck most of all. */
    public void push(double x, double y, double z, Vector3f way, float fast) {
        LooseWorld.Piece nearest = null;
        double best = Double.MAX_VALUE;
        for (LooseWorld.Piece p : pieces) {
            if (p != null) {
                double d = (p.x() - x) * (p.x() - x) + (p.y() - y) * (p.y() - y) + (p.z() - z) * (p.z() - z);
                if (d < best) {
                    best = d;
                    nearest = p;
                }
            }
        }
        for (LooseWorld.Piece p : pieces) {
            if (p != null) {
                float share = p == nearest ? 1.0f : 0.25f;
                p.push(x, y, z, way.x * fast * share, way.y * fast * share, way.z * fast * share, p == nearest ? 0.4f : 0.0f);
            }
        }
    }

    public void remove() {
        if (world.isClosed()) {
            return;
        }
        world.never(each);
        for (Joint j : joints) {
            world.system().removeConstraint(j.made);
        }
        joints.clear();
        for (LooseWorld.Piece p : pieces) {
            if (p != null) {
                p.remove();
            }
        }
    }
}
