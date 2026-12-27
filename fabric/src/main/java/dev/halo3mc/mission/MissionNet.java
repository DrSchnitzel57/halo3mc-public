package dev.halo3mc.mission;

import dev.halo3mc.Halo3Mod;
import java.util.Collection;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** What the scripts of a level have to show and to be heard. */
public final class MissionNet {
    /**
     * One thing of that.
     *
     * @param what  {@code sound} once, {@code radio} the same over the radio, {@code music} from now on and {@code quiet} no longer;
     *              {@code title} and {@code aim} for words, {@code words} for those somebody says
     *              {@code sky} for what of it is not to be seen, by its numbers
     * @param which its path in the files, or the words
     * @param where who it comes from, or -1 for from nowhere
     * @param much  how loud it is, or for how long there are words
     */
    public record Cue(String what, String which, int where, float much) implements CustomPacketPayload {
        public static final Type<Cue> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "mission_cue"));
        public static final StreamCodec<FriendlyByteBuf, Cue> CODEC = StreamCodec.of((b, c) -> {
            b.writeUtf(c.what);
            b.writeUtf(c.which);
            b.writeInt(c.where);
            b.writeFloat(c.much);
        }, b -> new Cue(b.readUtf(), b.readUtf(), b.readInt(), b.readFloat()));

        @Override
        public Type<Cue> type() {
            return TYPE;
        }
    }

    private MissionNet() {
    }

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(Cue.TYPE, Cue.CODEC);
    }

    public static void send(Collection<ServerPlayer> to, Cue cue) {
        for (ServerPlayer p : to) {
            if (ServerPlayNetworking.canSend(p, Cue.TYPE)) {
                ServerPlayNetworking.send(p, cue);
            }
        }
    }
}
