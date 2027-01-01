package dev.halo3mc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Minecraft keeps count of twelve pictures at once; Halo's ground wears up to fifteen, and every graphics card has room for sixteen. Iris asks for even more, and then it is its word. */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlStateManager", priority = 500)
abstract class TextureUnitsMixin {
    @ModifyConstant(method = "<init>", constant = @Constant(intValue = 12), require = 0)
    private int halo3mc$more(int twelve) {
        return Math.max(twelve, 16);
    }
}
