package dev.halo3mc.client;

import dev.halo3mc.HaloNetworking.SettingsPayload;

/** What the server a player is on says about how Halo and Minecraft mix there. */
public final class RemoteSettings {
    public static final RemoteSettings INSTANCE = new RemoteSettings();

    // Fabric 6.3.10 supplies the same per-listener addon as JOIN sender and
    // Context.responseSender(). Context.player() instead looks up the current player,
    // so it cannot identify a late packet from an earlier connection.
    private Object listener;
    private Object sender;
    private boolean integrated;
    private SettingsPayload latest;

    synchronized void join(Object listener, Object sender, boolean integrated) {
        this.listener = listener;
        this.sender = sender;
        this.integrated = integrated;
        latest = null;
    }

    synchronized void receive(Object source, SettingsPayload payload) {
        if (!integrated && accepts(source)) latest = payload;
    }

    synchronized boolean accepts(Object source) {
        return source != null && source == sender;
    }

    public synchronized SettingsPayload forConnection(Object current) {
        return current == listener ? latest : null;
    }

    synchronized boolean disconnect(Object departing) {
        if (departing != listener) return false;
        listener = null;
        sender = null;
        latest = null;
        return true;
    }
}
