package dev.halo3mc.mixin.couch;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What SDL knows one of Couchcraft's controllers by. Only there when Couchcraft is. */
@Pseudo
@Mixin(targets = "dev.couchcraft.input.Gamepad", remap = false)
public interface CouchPadAccessor {
    @Accessor("handle")
    long halo3mc$handle();
}
