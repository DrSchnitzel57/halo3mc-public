package dev.halo3mc.mixin;

import com.mojang.blaze3d.audio.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The sound engine's own number for a voice. */
@Mixin(Channel.class)
public interface ChannelAccessor {
    @Accessor("source")
    int halo3mc$source();
}
