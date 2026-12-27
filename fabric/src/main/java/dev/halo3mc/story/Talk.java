package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * A talk of the story begins for somebody.
 *
 * @param by for each of its lines who says it, by entity number: -1 when nobody is seen saying it, -2 when it is left out
 */
public record Talk(String scene, int talk, int[] by) implements CustomPacketPayload {
    public static final int NOBODY = -1, LEFT_OUT = -2;
    public static final Type<Talk> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "story_talk"));
    public static final StreamCodec<FriendlyByteBuf, Talk> CODEC = StreamCodec.of((b, t) -> {
        b.writeUtf(t.scene);
        b.writeVarInt(t.talk);
        b.writeVarInt(t.by.length);
        for (int i : t.by) {
            b.writeInt(i);
        }
    }, b -> {
        String scene = b.readUtf(64);
        int talk = b.readVarInt();
        int[] by = new int[Math.min(64, b.readVarInt())];
        for (int i = 0; i < by.length; i++) {
            by[i] = b.readInt();
        }
        return new Talk(scene, talk, by);
    });

    @Override
    public Type<Talk> type() {
        return TYPE;
    }
}
