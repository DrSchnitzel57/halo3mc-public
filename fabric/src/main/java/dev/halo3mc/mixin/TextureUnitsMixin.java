package dev.halo3mc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Minecraft keeps count of twelve pictures at once; Halo's ground wears up to fifteen, and every graphics card has room for sixteen. */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlStateManager")
abstract class TextureUnitsMixin {
    @ModifyConstant(method = "<clinit>", constant = @Constant(intValue = 12))
    private static int halo3mc$more(int twelve) {
        return Math.max(twelve, 16);
    }
}
