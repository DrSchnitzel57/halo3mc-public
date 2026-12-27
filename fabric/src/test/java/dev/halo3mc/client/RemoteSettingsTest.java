package dev.halo3mc.client;

import dev.halo3mc.HaloNetworking.SettingsPayload;
import dev.halo3mc.HaloSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class RemoteSettingsTest {
    private final RemoteSettings mirror = new RemoteSettings();
    private final Object listener = new Object();
    private final Object sender = new Object();
    private final SettingsPayload remote = new SettingsPayload("FULL", 7);

    @AfterEach
    void reset() {
        HaloSettings.load(null);
    }

    @Test
    void remoteDisconnectThenLocalPlayKeepsGameplayAndDiskRules(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("settings.json"), """
                {"settings_version":2,"destruction":"SOFT_ONLY","spartan":false,"starter_kit":false,
                 "natural_spawns":false,"creative_aggro":true,"fob_sites":false}
                """);
        HaloSettings.load(file);
        var local = HaloSettings.status();
        mirror.join(listener, sender, false);
        mirror.receive(sender, remote);
        assertEquals(remote, mirror.forConnection(listener));
        assertEquals(local, HaloSettings.status());
        HaloSettings.save();
        mirror.disconnect(listener);
        mirror.receive(sender, remote);
        assertNull(mirror.forConnection(listener));

        Object integrated = new Object();
        Object host = new Object();
        mirror.join(integrated, host, true);
        assertTrue(mirror.accepts(host));
        assertFalse(mirror.accepts(sender));
        mirror.receive(host, remote);
        assertNull(mirror.forConnection(integrated));
        assertFalse(HaloSettings.isFullDestruction());
        assertFalse(HaloSettings.starterKit());
        assertFalse(HaloSettings.spartan());
        assertFalse(HaloSettings.naturalSpawns());
        assertTrue(HaloSettings.creativeAggro());
        assertFalse(HaloSettings.sites());
        HaloSettings.load(null);
        HaloSettings.load(file);
        assertEquals(local, HaloSettings.status());
    }

    @Test
    void newConnectionIgnoresLatePacketsAndTeardownButAcceptsLiveChanges() {
        mirror.join(listener, sender, false);
        mirror.receive(sender, remote);
        Object next = new Object();
        Object nextSender = new Object();
        mirror.join(next, nextSender, false);
        assertNull(mirror.forConnection(next));
        assertNull(mirror.forConnection(listener));
        var changed = new SettingsPayload("SOFT_ONLY", 8);
        mirror.receive(nextSender, changed);
        assertFalse(mirror.disconnect(listener));
        assertTrue(mirror.accepts(nextSender));
        assertFalse(mirror.accepts(sender));
        mirror.receive(sender, remote);
        assertEquals(changed, mirror.forConnection(next));
        mirror.receive(nextSender, remote);
        assertEquals(remote, mirror.forConnection(next));
    }
}
