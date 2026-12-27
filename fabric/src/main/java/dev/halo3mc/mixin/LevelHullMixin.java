package dev.halo3mc.mixin;

import dev.halo3mc.physics.hull.Hulls;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Level.class)
abstract class LevelHullMixin implements Hulls.Holder {
    @Unique private Hulls halo3mc$hulls;

    @Override
    public Hulls halo3mc$hulls() {
        return halo3mc$hulls;
    }

    @Override
    public void halo3mc$hulls(Hulls hulls) {
        halo3mc$hulls = hulls;
    }
}
