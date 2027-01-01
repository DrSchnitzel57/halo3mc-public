package dev.halo3mc.physics.hull;

import com.github.stephengold.joltjni.CharacterVirtual;
import com.github.stephengold.joltjni.CharacterVirtualRef;
import com.github.stephengold.joltjni.CharacterVirtualSettings;
import com.github.stephengold.joltjni.ClosestHitCastShapeCollector;
import com.github.stephengold.joltjni.ExtendedUpdateSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RMat44;
import com.github.stephengold.joltjni.RShapeCast;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeCastSettings;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.Vec3;
import com.github.stephengold.joltjni.enumerate.EGroundState;

/**
 * Slides one upright body against the hulls around it. Keeps every native object it needs for its
 * whole life: creating them per move is what used to leak hundreds of megabytes an hour.
 */
public final class HullMover implements AutoCloseable {
    /** Halo people walk up anything they can keep their feet on. */
    private static final float MAX_SLOPE = (float) Math.toRadians(50);
    private static final double WALKABLE = Math.cos(MAX_SLOPE);
    private static final float DT = 0.05f;
    private static final float GAP = 0.015f;
    /** Keeps feet in contact going uphill; a move exactly along the surface can count as leaving it. */
    private static final double PRESS = 0.004;
    private static final Vec3 NO_GRAVITY = new Vec3(0f, 0f, 0f);

    private final HullWorld world;
    private final CharacterVirtual character;
    private final CharacterVirtualRef owner;
    private final ExtendedUpdateSettings update = new ExtendedUpdateSettings();
    private final ClosestHitCastShapeCollector nearest = new ClosestHitCastShapeCollector();
    private final ShapeCastSettings casting = new ShapeCastSettings();
    private final RVec3 at = new RVec3();
    private final Vec3 velocity = new Vec3();
    private final Vec3 normal = new Vec3(0f, 1f, 0f);
    private final Vec3 one = new Vec3(1f, 1f, 1f);
    private ShapeRefC shape;
    private float width, height;
    private boolean settled;
    private boolean closed;

    /** The hull underfoot after the last move, or null. */
    private HullWorld.Body standing;
    /** Whether a hull or the ground of a map holds it up. */
    private boolean held;

    HullMover(HullWorld world, float width, float height) {
        this.world = world;
        this.width = width;
        this.height = height;
        this.shape = HullShapes.person(width, height);
        try (CharacterVirtualSettings settings = new CharacterVirtualSettings()) {
            settings.setShape(shape);
            settings.setMaxSlopeAngle(MAX_SLOPE);
            settings.setCharacterPadding(GAP);
            settings.setPredictiveContactDistance(0.1f);
            settings.setPenetrationRecoverySpeed(1f);
            settings.setMaxNumHits(128);
            // Compound hulls are full of touching pieces; without this their seams trip people.
            settings.setEnhancedInternalEdgeRemoval(true);
            this.character = new CharacterVirtual(settings, at, Quat.sIdentity(), 0L, world.system);
        }
        this.owner = character.toRef();
        update.setWalkStairsStepUp(NO_GRAVITY);
    }

    public HullWorld.Body standing() {
        return standing;
    }

    /** Whether it stands on a hull or on the ground of a map. */
    public boolean held() {
        return held;
    }

    public boolean usable() {
        return !closed && !world.isClosed();
    }

    void forget(HullWorld.Body body) {
        if (standing == body) {
            standing = null;
            held = false;
        }
        settled = false;
    }

    /** Call after a teleport or a gap in moves: the next move starts from what is really there. */
    public void unsettle() {
        settled = false;
        standing = null;
        held = false;
    }

    public void resize(float newWidth, float newHeight) {
        if (Math.abs(newWidth - width) < 0.01f && Math.abs(newHeight - height) < 0.01f) return;
        width = newWidth;
        height = newHeight;
        shape = HullShapes.person(newWidth, newHeight);
        character.setShape(shape, Float.MAX_VALUE, world.anyBroadPhase, world.anyLayer, world.anyBody,
                world.anyShape, world.scratch);
    }

    /**
     * Slides from {@code (x, y, z)} (the feet) by {@code (dx, dy, dz)} and writes the movement that
     * hulls allow into {@code out}.
     *
     * @param grounded whether the body stood on something, hull or terrain, before this move
     * @param step     how high it can step up
     * @return true when a hull changed the move or holds the body up
     */
    public boolean move(double x, double y, double z, double dx, double dy, double dz,
                        boolean grounded, float step, double[] out) {
        at.set(x, y, z);
        character.setPosition(at);
        if (!settled) {
            velocity.set(0f, 0f, 0f);
            slide(1.0e-4f, false);
            settled = true;
            under();
        }
        boolean walking = dy <= 0 && held;
        double want = Math.hypot(dx, dz);
        double along = slideAlong(dx, dy, dz, walking, x, z, want);
        if (!walking && dy <= 0 && held && along < want - 1.0e-3) {
            // Just walked onto a slope: spend what is left of the move following its surface.
            double left = 1.0 - Math.max(0, along) / want;
            along = slideAlong(dx * left, dy, dz * left, walking = true, x, z, want);
        }
        if (dy <= 0 && step > 0 && want > 1.0e-4 && (grounded || walking) && along < want - 1.0e-3
                && stepUp(x, y, z, dx, dz, step, along / want, out)) {
            return true;
        }
        character.getPosition(at);
        double gotX = at.xx() - x, gotY = at.yy() - y, gotZ = at.zz() - z;
        boolean touched = held || Math.abs(gotX - dx) > 1.0e-4 || Math.abs(gotY - dy) > 1.0e-4
                || Math.abs(gotZ - dz) > 1.0e-4;
        out[0] = touched ? gotX : dx;
        out[1] = touched ? gotY : dy;
        out[2] = touched ? gotZ : dz;
        return touched;
    }

    /** One slide; returns how far it got in the direction it wanted to go. */
    private double slideAlong(double dx, double dy, double dz, boolean walking, double x, double z, double want) {
        double rise = dy;
        if (walking) {
            // Walk along the surface at full speed instead of pressing down into it and creeping. Who stands still is not pressed at all, for that
            // would creep as well.
            character.getGroundNormal(normal);
            rise = want < 1.0e-6 ? 0.0 : -(normal.getX() * dx + normal.getZ() * dz) / Math.max(WALKABLE, normal.getY()) - PRESS;
        }
        velocity.set((float) (dx / DT), (float) (rise / DT), (float) (dz / DT));
        slide(DT, walking);
        character.getPosition(at);
        under();
        double length = Math.hypot(dx, dz);
        return want < 1.0e-9 || length < 1.0e-9 ? 0 : ((at.xx() - x) * dx + (at.zz() - z) * dz) / length;
    }

    private void slide(float seconds, boolean stick) {
        update.setStickToFloorStepDown(stick ? new Vec3(0f, -0.6f, 0f) : NO_GRAVITY);
        character.setLinearVelocity(velocity);
        character.extendedUpdate(seconds, NO_GRAVITY, update, world.anyBroadPhase, world.anyLayer,
                world.anyBody, world.anyShape, world.scratch);
    }

    private void under() {
        held = character.getGroundState() == EGroundState.OnGround;
        standing = held ? world.byId(character.getGroundBodyId()) : null;
    }

    /** Up, over and down onto a ledge. Accepts only a floor that gets the body further than sliding did. */
    private boolean stepUp(double x, double y, double z, double dx, double dz, float step, double slid, double[] out) {
        double up = step * cast(x, y, z, 0, step, 0);
        if (up < 0.05) return false;
        // Reach a little past the edge so the rounded foot lands on the ledge, not on its lip.
        double length = Math.hypot(dx, dz);
        double reach = Math.max(length, 0.12) / length;
        double far = cast(x, y + up, z, dx * reach, 0, dz * reach) * reach;
        if (far <= slid + 0.05) return false;
        double ahead = Math.min(1.0, far);
        double downTo = up + 0.02;
        double probe = Math.min(far, reach);
        double fall = cast(x + dx * probe, y + up, z + dz * probe, 0, -downTo, 0);
        if (fall >= 1.0 || nearest.getHit().getPenetrationAxis().normalized().getY() > -WALKABLE) return false;
        if (up - fall * downTo < 0.02) return false;
        // Stand where the body really ends up, which on a slope is lower than where it looked.
        double endX = x + dx * ahead, endZ = z + dz * ahead;
        fall = cast(endX, y + up, endZ, 0, -downTo, 0);
        double ground = fall >= 1.0 ? 1.0 : Math.max(WALKABLE, -nearest.getHit().getPenetrationAxis().normalized().getY());
        double height = up - fall * downTo + (fall >= 1.0 ? 0 : GAP / ground);
        at.set(endX, y + height, endZ);
        character.setPosition(at);
        velocity.set(0f, 0f, 0f);
        slide(1.0e-4f, false);
        under();
        character.getPosition(at);
        out[0] = at.xx() - x;
        out[1] = at.yy() - y;
        out[2] = at.zz() - z;
        return true;
    }

    /** Fraction of the line this body can travel before it touches a hull. */
    private double cast(double x, double y, double z, double dx, double dy, double dz) {
        nearest.reset();
        RVec3 origin = new RVec3(x, y, z);
        float centre = height * 0.5f;
        try (RMat44 start = RMat44.sTranslation(new RVec3(x, y + centre, z));
             RShapeCast line = new RShapeCast(shape, one, start, new Vec3((float) dx, (float) dy, (float) dz))) {
            world.system.getNarrowPhaseQuery().castShape(line, casting, origin, nearest, world.anyBroadPhase,
                    world.anyLayer, world.anyBody, world.anyShape);
        }
        return nearest.hadHit() ? Math.max(0, nearest.getHit().getFraction()) : 1.0;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        world.release(this);
        owner.close();
        update.close();
        nearest.close();
        casting.close();
    }
}
