package dev.halo3mc.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** How often a key was pressed and nobody has asked for it yet; a controller's buttons count as well. */
@Mixin(KeyMapping.class)
public interface KeyClicksAccessor {
    @Accessor("clickCount")
    int halo3mc$clicks();

    @Accessor("clickCount")
    void halo3mc$clicks(int count);
}
