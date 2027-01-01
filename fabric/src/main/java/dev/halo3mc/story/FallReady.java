package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Somebody sees the falling ship and can stand in it. */
public record FallReady() implements CustomPacketPayload {
    public static final Type<FallReady> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "fall_ready"));
    public static final StreamCodec<FriendlyByteBuf, FallReady> CODEC = StreamCodec.unit(new FallReady());

    @Override
    public Type<FallReady> type() {
        return TYPE;
    }
}
