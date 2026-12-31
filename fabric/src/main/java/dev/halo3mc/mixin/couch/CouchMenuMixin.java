package dev.halo3mc.mixin.couch;

import dev.halo3mc.client.input.Gamepad;
import dev.halo3mc.client.story.CutsceneScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Couchcraft moves a cursor about in every menu. A scene is none: a button held down is the wish to get on. */
@Pseudo
@Mixin(targets = "dev.couchcraft.input.MenuControls", remap = false)
public abstract class CouchMenuMixin {
    @Inject(method = "frame", at = @At("HEAD"), cancellable = true, remap = false)
    private void halo3mc$watches(Minecraft minecraft, @Coerce Object pad, @Coerce Object controls, Screen screen, float seconds, CallbackInfo info) {
        if (screen instanceof CutsceneScreen) {
            Gamepad.couchWatches(((CouchPadAccessor) pad).halo3mc$handle());
            info.cancel();
        }
    }
}
