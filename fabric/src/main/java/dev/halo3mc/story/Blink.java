package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Somebody sees nothing for a moment: on his way from one place to another that belongs to it.
 *
 * @param ticks until he sees again
 * @param waits what has to be there before that, by the name a prop has, for he would fall through it; or nothing
 * @param bright whether it is the daylight that blinds him, and not the dark
 */
public record Blink(int ticks, String waits, boolean bright) implements CustomPacketPayload {
    public static final Type<Blink> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "blink"));
    public static final StreamCodec<FriendlyByteBuf, Blink> CODEC = StreamCodec.of((b, m) -> {
        b.writeVarInt(m.ticks);
        b.writeUtf(m.waits);
        b.writeBoolean(m.bright);
    }, b -> new Blink(b.readVarInt(), b.readUtf(), b.readBoolean()));

    @Override
    public Type<Blink> type() {
        return TYPE;
    }
}
