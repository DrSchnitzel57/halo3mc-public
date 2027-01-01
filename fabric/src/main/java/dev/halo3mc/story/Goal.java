package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** What the story wants somebody to do now, in one line; empty when it wants nothing. */
public record Goal(String says) implements CustomPacketPayload {
    public static final Type<Goal> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "story_goal"));
    public static final StreamCodec<FriendlyByteBuf, Goal> CODEC = StreamCodec.of((b, g) -> b.writeUtf(g.says), b -> new Goal(b.readUtf(256)));

    @Override
    public Type<Goal> type() {
        return TYPE;
    }
}
