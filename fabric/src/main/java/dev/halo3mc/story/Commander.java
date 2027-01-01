package dev.halo3mc.story;

import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.world.phys.Vec3;

/** Commander Adeyemi at the base, where a mission begins: one goes and talks to her. */
final class Commander {
    private static final String FACE = "film:objects/characters/marine/marine_female/marine_female@fem1";

    private Commander() {
    }

    /** Sees to it that she stands there. */
    static HaloMobEntity stands(Chapter of, Vec3 base) {
        HaloMobEntity her = of.person("adeyemi", "marine", "magnum", Script.name("adeyemi"), () -> {
            for (int i = 0; i < 12; i++) {
                double a = of.level.getRandom().nextDouble() * Math.PI * 2.0;
                Vec3 at = of.ground(base.x + Math.cos(a) * 6.0, base.z + Math.sin(a) * 6.0);
                if (at != null && Math.abs(at.y - base.y) < 3.0 && of.level.noCollision(net.minecraft.world.phys.AABB.ofSize(at.add(0.0, 1.1, 0.0), 0.9, 2.0, 0.9))) {
                    return at;
                }
            }
            return of.ground(base.x + 3.0, base.z + 3.0);
        });
        if (her != null) {
            if (!her.guise().equals(FACE)) {
                her.guise(FACE);
                her.hold(her.position());
            }
            her.setPermanentlyInvulnerable(true);
        }
        return her;
    }
}
