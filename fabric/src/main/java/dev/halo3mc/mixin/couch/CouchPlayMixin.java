package dev.halo3mc.mixin.couch;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.input.Gamepad;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A Spartan on the couch plays with Halo's buttons. Menus, joining and leaving stay Couchcraft's, and so does everybody who is no Spartan. */
@Pseudo
@Mixin(targets = "dev.couchcraft.input.WorldControls", remap = false)
public abstract class CouchPlayMixin {
    @Inject(method = "frame", at = @At("HEAD"), cancellable = true, remap = false)
    private void halo3mc$plays(Minecraft minecraft, @Coerce Object pad, @Coerce Object controls, LocalPlayer player, float seconds, CallbackInfo info) {
        if (HaloSpartanMode.isOn(player) && !player.isSpectator()) {
            Gamepad.couch(minecraft, ((CouchPadAccessor) pad).halo3mc$handle(), seconds);
            info.cancel();
        }
    }

    @Inject(method = "releaseAll", at = @At("HEAD"), remap = false)
    private void halo3mc$rests(Options options, CallbackInfo info) {
        Gamepad.couchRests();
    }
}
