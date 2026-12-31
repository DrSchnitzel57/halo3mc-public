package dev.halo3mc.entity;

import net.minecraft.core.PositionAndRotation;
import net.minecraft.world.entity.AbstractInterpolationHandler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.PositionStep;
import net.minecraft.world.phys.Vec3;

/** Has somebody go along his {@link Trail} in the game that draws him. Minecraft's own way keeps nothing in hand for whoever is told of every tick. */
public final class Follows extends AbstractInterpolationHandler {
    private final Trail trail = new Trail();

    /** Where he is on his way to. */
    private final class End extends PositionAndRotation.Mutable {
        @Override
        public void addDelta(Vec3 by) {
            super.addDelta(by);
            trail.shift(by.x, by.y, by.z);
        }

        @Override
        public void addRotation(float yaw, float pitch) {
            super.addRotation(yaw, pitch);
            trail.turn(yaw, pitch);
        }
    }

    private final End end = new End();

    /** @param every after how many ticks the server tells of him */
    public Follows(Entity who, int every) {
        super(who, every);
    }

    @Override
    protected PositionAndRotation.Mutable interpolationData() {
        return end;
    }

    @Override
    protected void startInterpolating(PositionPath path, float yaw, float pitch) {
        if (!trail.goes()) {
            trail.begin(place(entity.position(), entity.getYRot(), entity.getXRot()));
        }
        if (path instanceof PositionPath.Stepped stepped && !stepped.steps().isEmpty()) {
            for (PositionStep step : stepped.steps()) {
                trail.add(place(step.position(), yaw, pitch), step.tickOffset());
            }
        } else {
            trail.add(place(path.endPosition(), yaw, pitch), interpolationSteps);
        }
        end.set(path.endPosition(), yaw, pitch);
    }

    @Override
    protected void doInterpolate() {
        Trail.Place at = trail.next(entity.level().getRelativeTickSpeed());
        Vec3 to = new Vec3(at.x(), at.y(), at.z());
        if (trail.put()) {
            entity.snapTo(to, at.yaw(), at.pitch());
        } else {
            entity.setPos(to);
            entity.setYRot(at.yaw());
            entity.setXRot(at.pitch());
        }
    }

    @Override
    public boolean hasActiveInterpolation() {
        return trail.goes();
    }

    @Override
    public void cancel() {
        trail.halt();
    }

    private static Trail.Place place(Vec3 at, float yaw, float pitch) {
        return new Trail.Place(at.x, at.y, at.z, yaw, pitch);
    }
}
