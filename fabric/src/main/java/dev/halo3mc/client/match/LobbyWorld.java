package dev.halo3mc.client.match;

import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.gui.screens.Screen;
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

    /** Whether this is his own game and others on his network can come in; null when it is somebody else's. */
    static Boolean friends() {
        IntegratedServer own = Minecraft.getInstance().getSingleplayerServer();
        return own == null ? null : own.isPublished();
    }

    /** Lets those on the same network in, who find him under Matchmaking, or keeps them out. */
    static void friends(boolean in) {
        IntegratedServer own = Minecraft.getInstance().getSingleplayerServer();
        if (own != null && own.isPublished() != in) {
            if (in) {
                own.publishServer(MinecraftServer.MultiplayerScope.LAN, false, HttpUtil.getAvailablePort());
            } else {
                own.unpublishServer();
            }
        }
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
