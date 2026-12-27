package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.halo3mc.client.item.Showcase;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;

/** The player's own figure in the inventory stands in the same light as the things next to it. */
@Mixin(PictureInPictureRenderer.class)
abstract class FigureMixin {
    @WrapMethod(method = "prepare")
    private void halo3mc$light(PictureInPictureRenderState state, GuiRenderState gui, FeatureRenderDispatcher features, int scale,
                               Operation<Void> draw) {
        Showcase.under(() -> draw.call(state, gui, features, scale));
    }
}
