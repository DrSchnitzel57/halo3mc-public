package dev.halo3mc.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Whether lightning lights the sky just now. */
@Mixin(ClientLevel.class)
public interface SkyFlashAccessor {
    @Accessor("skyFlashTime")
    int halo3mc$skyFlash();
}
