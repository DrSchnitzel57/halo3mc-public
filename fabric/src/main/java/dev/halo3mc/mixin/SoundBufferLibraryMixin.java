package dev.halo3mc.mixin;

import com.mojang.blaze3d.audio.SoundBuffer;
import dev.halo3mc.client.sound.Noises;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Halo's sounds come out of its own files rather than out of .ogg ones. */
@Mixin(SoundBufferLibrary.class)
public abstract class SoundBufferLibraryMixin {
    @Inject(method = "getCompleteBuffer", at = @At("HEAD"), cancellable = true)
    private void halo3mc$own(Identifier file, CallbackInfoReturnable<CompletableFuture<SoundBuffer>> cir) {
        CompletableFuture<SoundBuffer> own = Noises.buffer(file);
        if (own != null) {
            cir.setReturnValue(own);
        }
    }

    @Inject(method = "getStream", at = @At("HEAD"), cancellable = true)
    private void halo3mc$music(Identifier file, boolean round, CallbackInfoReturnable<CompletableFuture<AudioStream>> cir) {
        CompletableFuture<AudioStream> own = Noises.stream(file);
        if (own != null) {
            cir.setReturnValue(own);
        }
    }

    @Inject(method = "clear", at = @At("HEAD"))
    private void halo3mc$clear(CallbackInfo ci) {
        Noises.clear();
    }
}
