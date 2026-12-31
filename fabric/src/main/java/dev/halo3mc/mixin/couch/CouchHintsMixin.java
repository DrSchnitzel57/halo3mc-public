package dev.halo3mc.mixin.couch;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.story.CutsceneScreen;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Couchcraft writes on the screen what its own buttons do. A Spartan has Halo's, and his visor tells him what they do when it matters. */
@Pseudo
@Mixin(targets = "dev.couchcraft.input.ButtonHints", remap = false)
public abstract class CouchHintsMixin {
    @Inject(method = "inWorld", at = @At("HEAD"), cancellable = true, remap = false)
    private static void halo3mc$notHis(Minecraft minecraft, @Coerce Object context, LocalPlayer player, CallbackInfoReturnable<List<?>> info) {
        if (HaloSpartanMode.isOn(player)) {
            info.setReturnValue(List.of());
        }
    }

    /** There is nothing to choose in a scene, and nothing to close. */
    @Inject(method = "inMenu", at = @At("HEAD"), cancellable = true, remap = false)
    private static void halo3mc$noMenu(Minecraft minecraft, @Coerce Object menu, Screen screen, CallbackInfoReturnable<List<?>> info) {
        if (screen instanceof CutsceneScreen) {
            info.setReturnValue(List.of());
        }
    }
}
