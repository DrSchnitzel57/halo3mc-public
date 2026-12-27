package dev.halo3mc.mixin;

import dev.halo3mc.client.sound.Air;
import dev.halo3mc.client.sound.Echo;
import java.util.Map;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every sound is heard in the room it is in; and where Halo has its own air, Minecraft's stays out. */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin implements Echo.Voices {
    @Shadow
    @Final
    private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

    @Override
    public Map<SoundInstance, ChannelAccess.ChannelHandle> halo3mc$voices() {
        return instanceToChannel;
    }

    @Inject(method = "play", at = @At("HEAD"), cancellable = true)
    private void halo3mc$instead(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
        if (Air.instead(sound)) {
            cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
        }
    }

    @Inject(method = "play", at = @At("RETURN"))
    private void halo3mc$room(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
        ChannelAccess.ChannelHandle voice = instanceToChannel.get(sound);
        if (voice != null) {
            Echo.begun(sound, voice);
        }
    }
}
