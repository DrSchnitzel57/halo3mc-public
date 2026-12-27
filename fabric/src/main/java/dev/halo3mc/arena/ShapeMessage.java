package dev.halo3mc.arena;

import dev.halo3mc.Halo3Mod;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Whoever holds Halo blocks wants them in the next shape, or the one before. */
public record ShapeMessage(boolean back) implements CustomPacketPayload {
    public static final Type<ShapeMessage> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "shape"));
    private static final StreamCodec<FriendlyByteBuf, ShapeMessage> CODEC = StreamCodec.of((b, m) -> b.writeBoolean(m.back), b -> new ShapeMessage(b.readBoolean()));

    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE, (m, context) -> {
            ItemStack stack = context.player().getMainHandItem();
            if (stack.getItem() instanceof HaloBlockItem && !context.player().isSpectator()) {
                HaloBlockItem.turn(stack, m.back ? -1 : 1);
                context.player().sendOverlayMessage(stack.getHoverName());
            }
        });
    }

    @Override
    public Type<ShapeMessage> type() {
        return TYPE;
    }
}
