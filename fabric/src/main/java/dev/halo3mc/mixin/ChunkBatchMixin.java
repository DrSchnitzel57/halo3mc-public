package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ChunkBatchSizeCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Minecraft takes in new land for up to seven milliseconds of every tick, which is half of what a picture may take: whoever
 * moves sees it as a tremble twenty times a second. While somebody plays, the land may take a little longer to come.
 */
@Mixin(ChunkBatchSizeCalculator.class)
abstract class ChunkBatchMixin {
    @ModifyExpressionValue(method = "getDesiredChunksPerTick", at = @At(value = "CONSTANT", args = "doubleValue=7000000.0"))
    private double halo3mc$share(double most) {
        return Minecraft.getInstance().gui.screen() == null ? 2.5e6 : most;
    }
}
