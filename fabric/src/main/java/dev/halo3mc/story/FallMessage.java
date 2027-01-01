package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * How far the falling ship has come, for everybody in it.
 *
 * @param stage  which {@link Fall.Stage}, or -1 when it is over
 * @param since  ticks since that began; once it lies there, which way one comes out of it, in degrees
 * @param falling ticks since the first length of the corridor broke away; all of them count from there
 * @param floor  ticks since the floor went, or -1 while it is there
 * @param tube   which one he lies in, or -1
 * @param rifle  whether it is still on the rack
 * @param again  whether he has just been put back
 */
public record FallMessage(int stage, int since, int falling, int floor, int tube, boolean rifle, boolean again) implements CustomPacketPayload {
    public static final Type<FallMessage> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "fall"));
    public static final StreamCodec<FriendlyByteBuf, FallMessage> CODEC = StreamCodec.of((b, m) -> {
        b.writeVarInt(m.stage + 1);
        b.writeVarInt(m.since);
        b.writeVarInt(m.falling);
        b.writeVarInt(m.floor + 1);
        b.writeVarInt(m.tube + 1);
        b.writeBoolean(m.rifle);
        b.writeBoolean(m.again);
    }, b -> new FallMessage(b.readVarInt() - 1, b.readVarInt(), b.readVarInt(), b.readVarInt() - 1, b.readVarInt() - 1, b.readBoolean(), b.readBoolean()));

    @Override
    public Type<FallMessage> type() {
        return TYPE;
    }
}
