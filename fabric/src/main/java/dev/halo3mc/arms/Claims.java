package dev.halo3mc.arms;

import dev.halo3mc.physics.hull.HullCarrier;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * What a player's own game saw his shots strike. It knows best, since it draws both the crosshair and what is under
 * it; the server only makes sure that such a hit was possible.
 */
public record Claims(List<Claim> all) {
    /** How far off a spot of a body may be, in blocks, beyond the way he has gone in the last second. */
    private static final double DRIFT = 2.5;

    /**
     * @param index which shot of the volley
     * @param kept  where on the body, in its own terms
     */
    public record Claim(int index, int entity, Vec3 kept, Vec3 normal, String skin, String region, String material) {
        static Claim read(FriendlyByteBuf buf) {
            return new Claim(buf.readVarInt(), buf.readVarInt(), new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat()),
                    new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat()), buf.readUtf(), buf.readUtf(), buf.readUtf());
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(index);
            buf.writeVarInt(entity);
            buf.writeFloat((float) kept.x);
            buf.writeFloat((float) kept.y);
            buf.writeFloat((float) kept.z);
            buf.writeFloat((float) normal.x);
            buf.writeFloat((float) normal.y);
            buf.writeFloat((float) normal.z);
            buf.writeUtf(skin);
            buf.writeUtf(region);
            buf.writeUtf(material);
        }
    }

    static Claims read(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 256);
        List<Claim> all = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            all.add(Claim.read(buf));
        }
        return new Claims(all);
    }

    void write(FriendlyByteBuf buf) {
        buf.writeVarInt(all.size());
        all.forEach(c -> c.write(buf));
    }

    /** What one shot of the volley meets: this world's own walls, and the bodies it is said to have struck. */
    Flight.Space of(Shots shots, Flight flight, int index, Predicate<Entity> which) {
        Paths walls = new Paths(shots.level(), flight.owner, e -> false);
        List<Claim> left = new ArrayList<>(all.stream().filter(c -> c.index == index).toList());
        return new Flight.Space() {
            @Override
            public Flight.Contact meet(Flight f, Vec3 from, Vec3 to) {
                Flight.Contact wall = walls.meet(f, from, to);
                double length = from.distanceTo(to);
                while (!left.isEmpty() && length > 1e-9) {
                    Claim c = left.removeFirst();
                    Entity e = shots.level().getEntity(c.entity);
                    if (e == null || !Bodies.strikes(e) || !which.test(e) || e == f.owner) {
                        continue;
                    }
                    Vec3 at = Bodies.held(e, c.kept, 1.0f);
                    Vec3 then = shots.closest(e, at, from, to); // he has gone on since whoever fired saw him
                    double share = then.subtract(from).dot(to.subtract(from)) / (length * length);
                    if (share < 0.0 || share > 1.0 || from.lerp(to, share).distanceTo(then) > DRIFT + e.getDeltaMovement().length() * 6.0
                            || !(e instanceof HullCarrier) && !e.getBoundingBox().inflate(DRIFT + e.getBbWidth() * 0.5).contains(at)
                            || Double.isNaN(at.x) || at.distanceToSqr(e.position()) > 90.0 * 90.0) {
                        continue;
                    }
                    if (wall != null && !wall.liquid() && (wall.share() - share) * length < -0.75) {
                        continue; // somebody dug himself in since, or it was never so
                    }
                    var body = Bodies.of(e);
                    var skin = Bodies.skin(e, c.skin);
                    Arms.Material material = body != null && Bodies.shielded(e, body, skin) ? body.shieldMaterial
                            : body != null && body.skins.containsKey(c.skin) ? skin.material() : Arms.get().material(c.material);
                    return new Flight.Contact(share, at, c.normal, material, e, c.skin, c.region, null, false);
                }
                return wall;
            }

            @Override
            public boolean wet(Vec3 at) {
                return walls.wet(at);
            }
        };
    }
}
