package dev.halo3mc.client.fx;

import java.util.List;
import net.minecraft.world.phys.Vec3;

/**
 * A blow somewhere in the world. Effects ask for the directions of one by name.
 *
 * @param normal away from the surface; zero when there is none, which counts as up
 * @param way    the way whatever hit it was going; zero when nothing did
 */
public record FxImpact(Vec3 at, Vec3 normal, Vec3 way, float a, float b) implements FxHost {
    @Override
    public boolean lasts() {
        return false;
    }

    @Override
    public void places(String name, List<FxPlace> into) {
        Vec3 out = normal.lengthSqr() < 1e-8 ? new Vec3(0.0, 1.0, 0.0) : normal.normalize();
        Vec3 going = way.lengthSqr() < 1e-8 ? out.scale(-1.0) : way.normalize();
        Vec3 facing = switch (name) {
            case "up" -> new Vec3(0.0, 1.0, 0.0);
            case "gravity" -> new Vec3(0.0, -1.0, 0.0);
            case "forward" -> going;
            case "backward" -> going.scale(-1.0);
            case "reflection" -> going.subtract(out.scale(2.0 * going.dot(out)));
            default -> out;
        };
        into.add(spot -> {
            spot.at(at.x, at.y, at.z).facing((float) facing.x, (float) facing.y, (float) facing.z);
            return true;
        });
    }
}
