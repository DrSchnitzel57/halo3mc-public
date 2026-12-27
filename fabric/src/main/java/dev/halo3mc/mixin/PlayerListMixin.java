package dev.halo3mc.mixin;

import dev.halo3mc.client.match.MatchClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** In a match the key for the list of players brings up Halo's own table instead. */
@Mixin(PlayerTabOverlay.class)
abstract class PlayerListMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void halo3mc$table(GuiGraphicsExtractor gui, int width, Scoreboard scores, Objective objective, CallbackInfo ci) {
        if (MatchClient.plays()) {
            ci.cancel();
        }
    }
}
