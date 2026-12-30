package dev.halo3mc.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.client.input.Gamepad;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Whoever clicks has put the controller down, and is shown his keys again. */
@Mixin(MouseHandler.class)
public abstract class MouseInUseMixin {
    @Inject(method = "onButton", at = @At("HEAD"))
    private void halo3mc$clicked(long window, MouseButtonInfo button, int action, CallbackInfo info) {
        if (action == InputConstants.PRESS) {
            Gamepad.putDown();
        }
    }
}
