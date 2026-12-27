package dev.halo3mc.arena;

import dev.halo3mc.Halo3Mod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Which blocks of the map a player is in are not what they were, or are so again.
 *
 * @param whole whether everything not named is as it was
 */
public record GroundMessage(String map, boolean whole, long[] touched, long[] mended) implements CustomPacketPayload {
    public static final Type<GroundMessage> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "ground"));
    public static final StreamCodec<FriendlyByteBuf, GroundMessage> CODEC = StreamCodec.of((buf, m) -> {
        buf.writeUtf(m.map);
        buf.writeBoolean(m.whole);
        buf.writeLongArray(m.touched);
        buf.writeLongArray(m.mended);
    }, buf -> new GroundMessage(buf.readUtf(), buf.readBoolean(), buf.readLongArray(), buf.readLongArray()));

    @Override
    public Type<GroundMessage> type() {
        return TYPE;
    }
}
