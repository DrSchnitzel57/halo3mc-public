package online.mixin;

import dev.halo3mc.net.Hello;
import online.Friend;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Has a game pretend that its Halo 3.5 is another one. */
@Mixin(Hello.class)
abstract class OtherVersionMixin {
    @Inject(method = "mine", at = @At("RETURN"), cancellable = true)
    private static void online$pretends(CallbackInfoReturnable<Hello> cir) {
        if (Friend.pretends) {
            Hello real = cir.getReturnValue();
            cir.setReturnValue(new Hello("2025-01-01 (older)", real.wire() + 1, real.maps()));
        }
    }
}
