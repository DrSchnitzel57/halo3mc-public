package dev.halo3mc.client.menu;

import dev.halo3mc.arena.Arenas;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;

/** The ways to Halo's places and home again, on the pause menu of every world. */
public final class PauseButtons {
    private static final int WIDE = 150, HIGH = 20, EDGE = 6;

    private PauseButtons() {
    }

    public static void register() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof PauseScreen pause) || !pause.showsPauseMenu() || mc.level == null || mc.player == null) {
                return;
            }
            var all = Screens.getWidgets(screen);
            boolean away = Arenas.apart(mc.level);
            all.add(button(mc, "Halo maps and matches", "halo3 match lobby", height - EDGE - HIGH));
            if (away) {
                all.add(button(mc, "Back to my world", dev.halo3mc.client.match.MatchClient.plays() ? "halo3 match leave" : "halo3 map leave", height - 2 * (EDGE + HIGH)));
            }
        });
    }

    private static Button button(Minecraft mc, String says, String command, int y) {
        return Button.builder(Component.literal(says), b -> {
            mc.gui.setScreen(null);
            mc.player.connection.sendCommand(command);
        }).bounds(EDGE, y, WIDE, HIGH).build();
    }
}
