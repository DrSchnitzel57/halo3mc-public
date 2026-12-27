package dev.halo3mc.mixin;

import com.mojang.blaze3d.audio.SoundBuffer;
import dev.halo3mc.client.sound.Noises;
import java.util.OptionalInt;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.SOFTLoopPoints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets a sound play its beginning once and then go round and round in its middle, without a gap. */
@Mixin(SoundBuffer.class)
public abstract class SoundBufferMixin implements Noises.Rounds {
    @Unique
    private int[] halo3mc$round;

    @Override
    public void halo3mc$round(int from, int to) {
        halo3mc$round = new int[] {from, to};
    }

    @Inject(method = "getAlBuffer", at = @At("RETURN"))
    private void halo3mc$setRound(CallbackInfoReturnable<OptionalInt> cir) {
        if (halo3mc$round != null && cir.getReturnValue().isPresent()) {
            if (AL.getCapabilities().AL_SOFT_loop_points) {
                AL11.alBufferiv(cir.getReturnValue().getAsInt(), SOFTLoopPoints.AL_LOOP_POINTS_SOFT, halo3mc$round);
                AL11.alGetError();
            }
            halo3mc$round = null;
        }
    }
}
