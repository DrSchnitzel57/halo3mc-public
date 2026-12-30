package dev.halo3mc.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.client.input.Gamepad;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Whoever types has put the controller down, and is shown his keys again. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardInUseMixin {
    @Inject(method = "keyPress", at = @At("HEAD"))
    private void halo3mc$typed(long window, int action, KeyEvent key, CallbackInfo info) {
        if (action == InputConstants.PRESS) {
            Gamepad.putDown();
        }
    }
}
