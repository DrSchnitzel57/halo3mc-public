package dev.halo3mc.mixin;

import dev.halo3mc.client.input.Gamepad;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A stick that is half way out walks half as fast, and in any direction. */
@Mixin(KeyboardInput.class)
public abstract class StickMoveMixin extends ClientInput {
    @Inject(method = "tick", at = @At("TAIL"))
    private void halo3mc$stick(CallbackInfo info) {
        Vec2 stick = Gamepad.move();
        if (stick != null) {
            moveVector = stick;
        }
    }
}
