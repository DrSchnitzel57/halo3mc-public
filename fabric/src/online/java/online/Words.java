package online;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** What the server's script asks of the two games, and what they answer. */
public final class Words implements ModInitializer {
    /** Whether this game says that its Halo 3.5 is another one. Here, because a server has no {@link Friend}. */
    public static volatile boolean pretends;
    /** Shots he has seen strike somebody. */
    public static volatile int struck;

    /** @param number which question it is, for the answer */
    public record Ask(int number, String what) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(Identifier.fromNamespaceAndPath("halo3mc_online", "ask"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ask> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Ask::number, ByteBufCodecs.STRING_UTF8, Ask::what, Ask::new);

        @Override
        public Type<Ask> type() {
            return TYPE;
        }
    }

    public record Answer(int number, String says) implements CustomPacketPayload {
        public static final Type<Answer> TYPE = new Type<>(Identifier.fromNamespaceAndPath("halo3mc_online", "answer"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Answer> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Answer::number, ByteBufCodecs.STRING_UTF8, Answer::says, Answer::new);

        @Override
        public Type<Answer> type() {
            return TYPE;
        }
    }

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(Ask.TYPE, Ask.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Answer.TYPE, Answer.CODEC);
    }
}
