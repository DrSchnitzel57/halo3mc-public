package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.halo3mc.client.map.Giants;
import dev.halo3mc.client.map.Maps;
import dev.halo3mc.client.sky.Behind;
import dev.halo3mc.client.sky.HaloSky;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Halo's levels are drawn along with the blocks around them: first what is solid, then the sky, then what is seen through. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMapMixin {
    @Inject(method = "executeSolid", at = @At("HEAD"))
    private void halo3mc$ground(ChunkSectionsToRender sections, ChunkSectionsToRender.ImprovedFogTextures improvedFog,
                                FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass, boolean improvedFogEnabled,
                                CallbackInfo ci) {
        dev.halo3mc.client.vista.Vista.sampled(improvedFogEnabled);
        Maps.draw(pass, false);
    }

    @Inject(method = "executeSolid", at = @At("TAIL"))
    private void halo3mc$glass(ChunkSectionsToRender sections, ChunkSectionsToRender.ImprovedFogTextures improvedFog,
                               FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass, boolean improvedFogEnabled,
                               CallbackInfo ci) {
        Behind.drawAfterSolid(pass);
        Maps.draw(pass, true);
    }

    @Inject(method = "blitSky", at = @At("HEAD"), cancellable = true)
    private void halo3mc$skipVanillaSkyBlitOnHaloMaps(CallbackInfo ci) {
        if (Maps.entering()) {
            ci.cancel();
        }
    }

    @ModifyReturnValue(method = "shouldRenderClouds", at = @At("RETURN"))
    private boolean halo3mc$skipVanillaClouds(boolean original) {
        if (dev.halo3mc.client.Compat.irisShaderPackActive() && !Maps.entering()) {
            return original;
        }
        return original && !Maps.entering() && !HaloSky.over(Minecraft.getInstance().level);
    }

    /** One gets to see a level of Halo's when all of it is there, whatever blocks have been put into it. */
    @ModifyReturnValue(method = "isSectionCompiledAndVisible", at = @At("RETURN"))
    private boolean halo3mc$whole(boolean there, @Local(argsOnly = true) BlockPos pos) {
        return Maps.entering() ? Maps.there() : there || Giants.at(pos);
    }
}
