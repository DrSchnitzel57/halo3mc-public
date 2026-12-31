package dev.halo3mc.client;

import dev.halo3mc.HaloNetworking.SettingsPayload;

/** What the server a player is on says about how Halo and Minecraft mix there. */
public final class RemoteSettings {
    public static RemoteSettings INSTANCE = new RemoteSettings();

    // Fabric 6.3.10 supplies the same per-listener addon as JOIN sender and
    // Context.responseSender(). Context.player() instead looks up the current player,
    // so it cannot identify a late packet from an earlier connection.
    private Object listener;
    private Object sender;
    private boolean integrated;
    private SettingsPayload latest;

    /** Whether something is on where the player is, as his own game knows it. */
    public static boolean is(dev.halo3mc.HaloSettings.Rule rule) {
        var line = net.minecraft.client.Minecraft.getInstance().getConnection();
        if (line == null || line.getConnection().isMemoryConnection()) {
            return dev.halo3mc.HaloSettings.is(rule);
        }
        SettingsPayload says = INSTANCE.forConnection(line);
        return says != null && says.is(rule);
    }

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
