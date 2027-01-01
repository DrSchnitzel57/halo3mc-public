package dev.halo3mc.scarab;

import net.minecraft.util.Mth;

/**
 * How a Scarab gets about: which foot goes where and when, and how high the hull rides over the ground.
 *
 * <p>Halo's giants play one walk cycle with a foot in the air at a time. A foot on the ground stays exactly
 * where it came down; the hull moves on over it, and the foot in the air heads for where the hull is going
 * to need it. Nothing here touches the world except through {@link Ground}.
 */
public final class ScarabWalk {
    /** Height of whatever a foot can stand on. */
    public interface Ground {
        double at(double x, double z);
    }

    private static final float DT = 1.0f / 20.0f;
    private static final float FRAMES_PER_TICK = 1.5f;
    /** From the giant's own tag: seconds to get going and to stop, and the slowest the legs go. */
    private static final float ACCELERATION_TIME = 4.0f;
    private static final float SLOWEST = 0.5f;
    /** The most its rate of stepping changes in a tick. */
    private static final float EVEN = 0.006f;
    /** Feet further than this from where they belong keep stepping even when it stands. */
    private static final float SETTLED = 1.3f;
    /** How far a leg reaches up and down from level ground, blocks. */
    private static final float REACH_UP = 14.0f;
    private static final float REACH_DOWN = 17.0f;
    /** The belly's height over the ground it stands on, less room to spare. */
    private static final float BELLY = 8.6f;
    private static final float RISE = 2.6f * DT;

    private final ScarabRig rig;
    private final Ground ground;
    public double x, y, z;
    public float yaw;
    /** Share of full speed it is making, forward and turning right. */
    public float speed, spin;
    public float phase;
    public boolean marching;
    private float march;
    /** Share of the full rate its legs go at. */
    private float pace;
    private final double[] foot = new double[ScarabRig.LEGS * 3];
    private final double[] from = new double[ScarabRig.LEGS * 3];
    private final float[] faces = new float[ScarabRig.LEGS];
    private final float[] faced = new float[ScarabRig.LEGS];
    private final boolean[] up = new boolean[ScarabRig.LEGS];
    private final float[] height = new float[ScarabRig.LEGS];
    private double climb;
    /** How much higher or lower than usual it is to stand, in blocks. */
    public double stature;
    private boolean halted;
    /** Feet that came down this tick, one bit each. */
    public int landed;

    public ScarabWalk(ScarabRig rig, Ground ground) {
        this.rig = rig;
        this.ground = ground;
    }

    /** Stands it on the ground here with its feet at rest. */
    public void stand(double x, double z, float yaw) {
        this.x = x;
        this.z = z;
        this.yaw = yaw;
        speed = spin = march = 0.0f;
        marching = false;
        phase = 0.0f;
        climb = 0.0;
        double sum = 0.0;
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            double fx = x + ahead(rig.rest[i].x, rig.rest[i].z, yaw, true);
            double fz = z + ahead(rig.rest[i].x, rig.rest[i].z, yaw, false);
            put(i, fx, ground.at(fx, fz), fz, yaw);
            sum += foot[i * 3 + 1];
        }
        y = Math.max(sum / ScarabRig.LEGS, clearance());
    }

    /** Takes over with the feet where another motion left them. */
    public void takeOver(double x, double y, double z, float yaw, double[] feet) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        speed = spin = march = 0.0f;
        marching = false;
        phase = 0.0f;
        climb = 0.0;
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            put(i, feet[i * 3], feet[i * 3 + 1], feet[i * 3 + 2], yaw);
        }
    }

    private void put(int i, double fx, double fy, double fz, float facing) {
        faces[i] = facing;
        foot[i * 3] = fx;
        foot[i * 3 + 1] = fy;
        foot[i * 3 + 2] = fz;
        up[i] = false;
        height[i] = 0.0f;
    }

    /** A model-space offset turned to {@code yaw}: its world x, or z. */
    private static double ahead(float mx, float mz, float yaw, boolean wantX) {
        double a = Math.toRadians(180.0 - yaw);
        return wantX ? mx * Math.cos(a) + mz * Math.sin(a) : mz * Math.cos(a) - mx * Math.sin(a);
    }

    /**
     * One tick.
     *
     * @param forward wanted share of full speed, -1..1
     * @param right   wanted share of full turning speed, -1..1
     */
    public void tick(float forward, float right) {
        landed = 0;
        float step = DT / ACCELERATION_TIME;
        // Retain the intended direction while the clearance brake brings us to rest.
        double requested = halted ? 0.0 : Math.signum(forward);
        double lacks = above(requested) - y;
        if (lacks > 2.0) {
            forward *= (float) Math.clamp(1.0 - (lacks - 2.0) / 6.0, 0.0, 1.0);
        }
        // Downhill it goes no faster than it can set itself down: it would walk on over the valley.
        double over = y - stature - Math.max(under(0.0), under(requested * 14.0) + 3.0);
        if (over > 1.5) {
            forward *= (float) Math.clamp(1.0 - (over - 1.5) / 5.0, 0.0, 1.0);
        }
        speed += Math.clamp(forward - speed, over > 1.5 ? -step * 5.0f : -step, step);
        spin += Math.clamp(right - spin, -step * 1.5f, step * 1.5f);
        if (halted) {
            speed *= 0.86f;
            spin *= 0.86f;
        }
        boolean wanted = !halted && Math.abs(forward) > 0.02f || !halted && (Math.abs(right) > 0.02f || Math.abs(speed) > 0.02f || Math.abs(spin) > 0.02f);
        if (!marching && (wanted || !halted && unsettled())) {
            marching = true;
            phase = 0.0f;
            pace = 0.0f;
        } else if (marching && !wanted && !anyUp() && (halted || !unsettled())) {
            marching = false;
        }
        boolean stopping = halted;
        halted = false;
        march += Math.clamp((marching ? 1.0f : 0.0f) - march, -0.08f, 0.08f);
        if (!marching) {
            settle(requested);
            return;
        }
        // Below half speed the legs keep their slowest pace and take shorter steps instead.
        float wants = Math.max(SLOWEST, Math.min(1.0f, Math.max(Math.abs(speed), Math.abs(spin))));
        // So heavy a thing does not change its step from one moment to the next.
        pace = pace <= 0.0f ? wants : pace + Math.clamp(wants - pace, -EVEN, EVEN);
        float frames = FRAMES_PER_TICK * pace;
        float perFrame = 1.0f / ScarabRig.CYCLE;
        double way = speed / pace * rig.stride * perFrame * frames;
        float swing = spin / pace * rig.swivel * perFrame * frames;
        double heading = Math.toRadians(yaw + swing * 0.5);
        x += -Math.sin(heading) * way;
        z += Math.cos(heading) * way;
        yaw = Mth.wrapDegrees(yaw + swing);
        float before = phase;
        phase = (phase + frames) % ScarabRig.CYCLE;
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            float now = phase < before ? phase + ScarabRig.CYCLE : phase;
            float lift = rig.lift[i];
            float land = rig.land[i];
            if (!up[i] && !stopping && passes(before, now, lift)) {
                up[i] = true;
                System.arraycopy(foot, i * 3, from, i * 3, 3);
                faced[i] = faces[i];
            }
            if (!up[i]) {
                continue;
            }
            boolean down = passes(before, now, land);
            float left = down ? 0.0f : (land - phase + ScarabRig.CYCLE) % ScarabRig.CYCLE;
            float share = 1.0f - Math.min(1.0f, left / (land - lift));
            // Where the hull will be when this foot carries it at the middle of its time on the ground.
            float ahead = left + (ScarabRig.CYCLE - (land - lift)) * 0.5f;
            float laterYaw = yaw + swing / frames * ahead;
            double mean = Math.toRadians(yaw + swing / frames * ahead * 0.5f);
            double on = way / frames * ahead;
            double goalX = x - Math.sin(mean) * on + ahead(rig.rest[i].x, rig.rest[i].z, laterYaw, true);
            double goalZ = z + Math.cos(mean) * on + ahead(rig.rest[i].x, rig.rest[i].z, laterYaw, false);
            double goalY = Math.clamp(ground.at(goalX, goalZ), y - REACH_DOWN, y + REACH_UP);
            if (down) {
                put(i, goalX, goalY, goalZ, laterYaw);
                landed |= 1 << i;
                continue;
            }
            float ease = share * share * (3.0f - 2.0f * share);
            foot[i * 3] = from[i * 3] + (goalX - from[i * 3]) * ease;
            foot[i * 3 + 2] = from[i * 3 + 2] + (goalZ - from[i * 3 + 2]) * ease;
            faces[i] = Mth.rotLerp(ease, faced[i], laterYaw);
            // It rises early and comes down on the spot, over anything in between.
            double base = Mth.lerp(ease, from[i * 3 + 1], goalY);
            double under = ground.at(foot[i * 3], foot[i * 3 + 2]);
            height[i] = rig.height(i, phase);
            foot[i * 3 + 1] = Math.max(base + height[i], Math.min(under, y + REACH_UP) + Math.min(1.0, height[i]));
        }
        settle(requested);
    }

    /** Makes the next tick put down whatever foot is in the air and take no further step. */
    public void halt() {
        halted = true;
    }

    private static boolean passes(float before, float now, float frame) {
        return before < frame && frame <= now || before < frame + ScarabRig.CYCLE && frame + ScarabRig.CYCLE <= now;
    }

    private boolean anyUp() {
        for (boolean u : up) {
            if (u) {
                return true;
            }
        }
        return false;
    }

    private boolean unsettled() {
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            double dx = x + ahead(rig.rest[i].x, rig.rest[i].z, yaw, true) - foot[i * 3];
            double dz = z + ahead(rig.rest[i].x, rig.rest[i].z, yaw, false) - foot[i * 3 + 2];
            if (dx * dx + dz * dz > SETTLED * SETTLED) {
                return true;
            }
        }
        return false;
    }

    /** Lets the hull rise and sink with the ground its feet stand on, gently. */
    private void settle(double direction) {
        double sum = 0.0;
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            sum += up[i] ? foot[i * 3 + 1] - height[i] : foot[i * 3 + 1];
        }
        double goal = sum / ScarabRig.LEGS + stature;
        double clear = Math.max(clearance(), above(direction == 0.0 ? Math.signum(speed) : direction));
        goal = Math.max(goal, clear);
        double fast = clear > y + 0.5 ? 2.0 : goal < y - 1.0 ? 2.2 : 1.0;
        // No higher than the lowest of its feet still reaches the ground.
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            goal = up[i] ? goal : Math.min(goal, Math.max(clear, foot[i * 3 + 1] + REACH_DOWN));
        }
        climb += Math.clamp((goal - y) * 0.09 - climb, -0.012 * fast, 0.012 * fast);
        climb = Math.clamp(climb, -RISE * fast, RISE * fast);
        y += climb;
    }

    /** How high it has to ride to get over what comes next, going forward (1) or back (-1); far below when it stands. */
    private double above(double way) {
        if (way == 0.0) {
            return y - 100.0;
        }
        double top = Double.NEGATIVE_INFINITY;
        for (int side = -1; side <= 1; side++) {
            for (float far : new float[] {22.0f, 28.0f}) {
                double h = ground.at(x + ahead(side * 7.0f, (float) (-way * far), yaw, true), z + ahead(side * 7.0f, (float) (-way * far), yaw, false));
                top = Double.isNaN(h) || h - BELLY > y + CLIMBS ? top : Math.max(top, h);
            }
        }
        return top == Double.NEGATIVE_INFINITY ? y - 100.0 : top - BELLY;
    }

    /** How high the ground is where its feet belong, if it stood so many blocks further on. */
    private double under(double on) {
        double sum = 0.0;
        int known = 0;
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            double h = ground.at(x + ahead(rig.rest[i].x, rig.rest[i].z - (float) on, yaw, true), z + ahead(rig.rest[i].x, rig.rest[i].z - (float) on, yaw, false));
            if (!Double.isNaN(h)) {
                sum += h;
                known++;
            }
        }
        return known == 0 ? y : sum / known;
    }

    /** What lies higher than that over where it is now it does not even try. */
    private static final double CLIMBS = 24.0;

    /** The lowest it may ride so that its belly passes over what is under it. */
    private double clearance() {
        double top = Double.NEGATIVE_INFINITY;
        for (int fore = -2; fore <= 2; fore++) {
            for (int side = -1; side <= 1; side++) {
                float mx = side * 6.0f;
                float mz = fore * 8.0f;
                top = Math.max(top, ground.at(x + ahead(mx, mz, yaw, true), z + ahead(mx, mz, yaw, false)));
            }
        }
        return top - BELLY;
    }

    /** Two blocked lanes stop the vehicle. Missing terrain always stops it. */
    double uphill(double direction, int reach) {
        double slope = 0.0;
        for (int distance = 26; distance <= reach; distance += 8) {
            double left = grade(direction * distance, -14.0);
            double centre = grade(direction * distance, 0.0);
            double right = grade(direction * distance, 14.0);
            if (Double.isNaN(left) || Double.isNaN(centre) || Double.isNaN(right)) {
                return Double.POSITIVE_INFINITY;
            }
            double median = Math.max(Math.min(left, right), Math.min(centre, Math.max(left, right)));
            slope = Math.max(slope, median * 34.0 / distance);
        }
        return slope;
    }

    public double grade(double forward, double side) {
        double gx = x + ahead((float) side, (float) -forward, yaw, true);
        double gz = z + ahead((float) side, (float) -forward, yaw, false);
        return ground.at(gx, gz) - y;
    }

    public double footX(int i) {
        return foot[i * 3];
    }

    public double footY(int i) {
        return foot[i * 3 + 1];
    }

    public double footZ(int i) {
        return foot[i * 3 + 2];
    }

    public boolean inAir(int i) {
        return up[i];
    }

    public void write(ScarabStance out) {
        out.x = x;
        out.y = y;
        out.z = z;
        out.yaw = yaw;
        out.phase = phase;
        out.march = march;
        out.forward = Math.clamp(speed, -1.0f, 1.0f);
        out.turn = Math.clamp(spin, -1.0f, 1.0f);
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            out.feet[i * 3] = (float) (foot[i * 3] - x);
            out.feet[i * 3 + 1] = (float) (foot[i * 3 + 1] - y);
            out.feet[i * 3 + 2] = (float) (foot[i * 3 + 2] - z);
            out.toes[i] = Mth.wrapDegrees(faces[i] - yaw);
        }
    }
}
