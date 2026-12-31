package dev.halo3mc.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where the pointer is, in the window's own measure. */
@Mixin(MouseHandler.class)
public interface PointerAccessor {
    @Accessor("xpos")
    double halo3mc$x();

    @Accessor("ypos")
    double halo3mc$y();
}
