package dev.halo3mc.mixin;

import dev.halo3mc.arena.Terrain;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Level.class)
abstract class LevelTerrainMixin implements Terrain.Holder {
    @Unique private Terrain halo3mc$terrain;

    @Override
    public Terrain halo3mc$terrain() {
        return halo3mc$terrain;
    }

    @Override
    public void halo3mc$terrain(Terrain terrain) {
        halo3mc$terrain = terrain;
    }
}
