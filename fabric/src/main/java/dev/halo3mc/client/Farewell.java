package dev.halo3mc.client;

import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.multiplayer.ClientPacketListener;

/**
 * Tells when he who plays here has left a world. The connection may say so on the thread of the network, while this game draws and
 * ticks; what is thrown away then has to wait until it is at rest.
 */
public final class Farewell {
    private Farewell() {
    }

    public static void when(Consumer<ClientPacketListener> what) {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            // Somebody else on this couch may have left meanwhile. What was his went with him.
            if (client.getConnection() == null || client.getConnection() == handler) {
                what.accept(handler);
            }
        }));
    }
}
