package dev.halo3mc.client.match;

import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.HttpUtil;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** A world of its own for matches, so that whoever only wants to play one need not go into his survival world first. */
public final class LobbyWorld {
    public static final String ID = "halo3mc-matches";
    private LobbyWorld() {
    }

    /** Whether he is in it. */
    public static boolean here() {
        IntegratedServer own = Minecraft.getInstance().getSingleplayerServer();
        return own != null && dev.halo3mc.match.Lobby.ours(own);
    }

    /** Who can come into his own game; null when it is somebody else's. */
    static MinecraftServer.MultiplayerScope scope() {
        IntegratedServer own = Minecraft.getInstance().getSingleplayerServer();
        return own == null ? null : own.isPublished() ? own.getMultiplayerScope() : MinecraftServer.MultiplayerScope.OFF;
    }

    /**
     * Lets friends in or keeps them out. It always is Minecraft's usual port as long as nothing else has it, so an address that worked
     * once and a router that lets it through go on working.
     */
    static void open(MinecraftServer.MultiplayerScope to) {
        IntegratedServer own = Minecraft.getInstance().getSingleplayerServer();
        if (own == null || to == scope()) {
            return;
        }
        if (own.isPublished()) {
            own.unpublishServer();
        }
        if (to != MinecraftServer.MultiplayerScope.OFF) {
            own.publishServer(to, false, HttpUtil.isPortAvailable(PORT) ? PORT : HttpUtil.getAvailablePort());
        }
    }

    private static final int PORT = 25565;

    /** What a friend from elsewhere has to add to the address, once the game is open. */
    static String port() {
        IntegratedServer own = Minecraft.getInstance().getSingleplayerServer();
        return own == null || !own.isPublished() ? "" : " Port " + own.getPort() + ".";
    }

    /** Leaves this world, saved, for the list of games that are open. */
    static void look() {
        Minecraft mc = Minecraft.getInstance();
        mc.schedule(() -> {
            mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
            TitleScreen title = new TitleScreen();
            mc.gui.setScreen(!mc.allowsMultiplayer() ? title : mc.options.skipMultiplayerWarning ? new JoinMultiplayerScreen(title) : new SafetyScreen(title));
        });
    }

    /** Goes there from the title screen, making it the first time; in a world it only opens the lobby. */
    public static void open(Screen from) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            MatchClient.act("enter", "");
            return;
        }
        if (Files.isRegularFile(mc.getLevelSource().getBaseDir().resolve(ID).resolve("level.dat"))) {
            mc.createWorldOpenFlows().openWorld(ID, () -> mc.gui.setScreen(from));
            return;
        }
        LevelSettings settings = new LevelSettings(dev.halo3mc.match.Lobby.WORLD, GameType.SURVIVAL, new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false),
                true, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(ID, settings, new WorldOptions(20070925L, false, false),
                all -> all.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), from);
    }
}
