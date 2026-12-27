package dev.halo3mc.vehicle;

/**
 * Where a vehicle is drawn between two ticks: on the way from the last place it was told to be in to the newest. When
 * no news comes it goes on for a moment, slowing down; when it is told to be somewhere it cannot have got to, it glides
 * there instead of jumping, unless that is so far that it was plainly put there.
 */
public final class HaloPoseSmoother {

    /** How far it may go in a tick, a little more than a Ghost at full boost does; the rest is caught up with later. */
    public static final double MAX_SMOOTH_STEP_BLOCKS = 0.9;
    /** The same for turning, in degrees; the quickest vehicle turns thirteen. */
    public static final float MAX_SMOOTH_STEP_DEG = 20.0f;
    /** From here on it was put there. */
    public static final double TELEPORT_SNAP_BLOCKS = 12.0;
    /** How much of what is left it catches up with in a tick. */
    public static final double SNAP_DECAY_PER_TICK = 0.35;
    /** For how many ticks it goes on without news. */
    public static final double EXTRAP_MAX_TICKS = 1.0;
    /** Slower than this it stands. */
    public static final double EXTRAP_MIN_SPEED_BLOCKS_PER_TICK = 0.02;

    /** One synced state: world position, rotation and the tick stamp it belongs to. */
    public record Pose(long tick, double x, double y, double z, float yawDeg, float pitchDeg) {}

    /** A pose drawn for one render frame. */
    public record Sample(double x, double y, double z, float yawDeg, float pitchDeg) {}

    private Pose previous;
    private Pose current;
    /** What it has still to catch up with. */
    private double residualX;
    private double residualY;
    private double residualZ;
    private float residualYaw;

    public boolean hasStream() {
        return current != null;
    }

    public double residualLength() {
        return Math.sqrt(residualX * residualX + residualY * residualY + residualZ * residualZ);
    }

    /** News of where it is, once a tick; the same tick again corrects the last. */
    public void record(long tick, double x, double y, double z, float yawDeg, float pitchDeg) {
        Pose incoming = new Pose(tick, x, y, z, yawDeg, pitchDeg);
        if (current == null) {
            previous = null;
            current = incoming;
            return;
        }
        if (tick == current.tick()) {
            current = incoming;
            return;
        }
        double jump = Math.sqrt(sqr(incoming.x - current.x()) + sqr(incoming.y - current.y())
                + sqr(incoming.z - current.z()));
        float yawJump = wrapDegrees(incoming.yawDeg - current.yawDeg());
        if (jump >= TELEPORT_SNAP_BLOCKS || !Double.isFinite(jump)) {
            residualX = residualY = residualZ = 0.0;
            residualYaw = 0.0f;
        } else {
            residualX *= 1.0 - SNAP_DECAY_PER_TICK;
            residualY *= 1.0 - SNAP_DECAY_PER_TICK;
            residualZ *= 1.0 - SNAP_DECAY_PER_TICK;
            residualYaw *= 1.0f - (float) SNAP_DECAY_PER_TICK;
            if (jump > MAX_SMOOTH_STEP_BLOCKS) {
                double keep = MAX_SMOOTH_STEP_BLOCKS / jump;
                residualX += (incoming.x - current.x()) * (1.0 - keep);
                residualY += (incoming.y - current.y()) * (1.0 - keep);
                residualZ += (incoming.z - current.z()) * (1.0 - keep);
            }
            if (Math.abs(yawJump) > MAX_SMOOTH_STEP_DEG) {
                residualYaw += yawJump * (1.0f - MAX_SMOOTH_STEP_DEG / Math.abs(yawJump));
            }
        }
        previous = current;
        current = incoming;
    }

    /** Where it is drawn. */
    public Sample sample(long renderTick, double partial) {
        return sampleWithStall(renderTick, partial, 0.0);
    }

    /** @param stallTicks for how long there has been no news beyond what is usual */
    public Sample sampleWithStall(long renderTick, double partial, double stallTicks) {
        if (current == null) {
            return null;
        }
        double x = current.x();
        double y = current.y();
        double z = current.z();
        float yaw = current.yawDeg();
        float pitch = current.pitchDeg();
        if (previous != null && current.tick() > previous.tick()) {
            double span = current.tick() - previous.tick();
            double base = Math.max(0.0, (renderTick + partial) - current.tick())
                    + Math.max(0.0, stallTicks);
            double vx = current.x() - previous.x();
            double vy = current.y() - previous.y();
            double vz = current.z() - previous.z();
            double speed = Math.sqrt(sqr(vx) + sqr(vy) + sqr(vz)) / span;
            if (base <= span) {
                double f = base / span;
                x = previous.x() + vx * f;
                y = previous.y() + vy * f;
                z = previous.z() + vz * f;
                yaw = previous.yawDeg() + wrapDegrees(current.yawDeg() - previous.yawDeg()) * (float) f;
                pitch = previous.pitchDeg() + (current.pitchDeg() - previous.pitchDeg()) * (float) f;
            } else if (speed > EXTRAP_MIN_SPEED_BLOCKS_PER_TICK) {
                double extra = Math.min(base - span, EXTRAP_MAX_TICKS);
                double fade = 1.0 - extra / EXTRAP_MAX_TICKS;
                x = current.x() + vx / span * extra * fade;
                y = current.y() + vy / span * extra * fade;
                z = current.z() + vz / span * extra * fade;
                yaw = current.yawDeg()
                        + wrapDegrees(current.yawDeg() - previous.yawDeg()) * (float) (extra / span * fade);
                pitch = current.pitchDeg();
            }
        }
        return new Sample(x - residualX, y - residualY, z - residualZ,
                wrapDegrees(yaw - residualYaw), pitch);
    }

    public static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0f;
        if (wrapped >= 180.0f) {
            wrapped -= 360.0f;
        } else if (wrapped < -180.0f) {
            wrapped += 360.0f;
        }
        return wrapped;
    }

    private static double sqr(double v) {
        return v * v;
    }
}
