package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.halo3mc.client.item.Showcase;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;

/** Pictures of our things in the inventory have a light of their own, whatever it is like where the player stands. */
@Mixin(GuiItemAtlas.class)
abstract class ItemPictureMixin {
    @WrapMethod(method = "drawToSlot")
    private void halo3mc$light(int x, int y, boolean clear, ItemStackRenderState item, Operation<Void> draw) {
        Showcase.under(() -> draw.call(x, y, clear, item));
    }
}
