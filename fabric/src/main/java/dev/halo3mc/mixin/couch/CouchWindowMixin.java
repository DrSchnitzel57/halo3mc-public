package dev.halo3mc.mixin.couch;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.halo3mc.client.couch.Seats;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever is out of sight comes back with any button. In a scene that all of them watch he is not away: his button is his wish to skip it. */
@Pseudo
@Mixin(targets = "dev.couchcraft.context.PadOwners", remap = false)
public abstract class CouchWindowMixin {
    @ModifyExpressionValue(method = "update", at = @At(value = "INVOKE", target = "Ldev/couchcraft/context/ScreenLayout;isHidden(Ldev/couchcraft/context/PlayerContext;)Z"), remap = false)
    private static boolean halo3mc$watches(boolean hidden) {
        return hidden && !Seats.oneScreen();
    }
}
