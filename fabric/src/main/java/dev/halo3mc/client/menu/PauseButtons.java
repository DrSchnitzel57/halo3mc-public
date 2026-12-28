package dev.halo3mc.client.menu;

import dev.halo3mc.HaloSettings;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.story.Campaign;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;

/** Halo controls on the pause menu and normal Create New World screen. */
public final class PauseButtons {
    private static final int WIDE = 150, HIGH = 20, EDGE = 6;

    private PauseButtons() {
    }

    public static void register() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (screen instanceof CreateWorldScreen) {
                addCreateWorldToggles(screen, height);
                return;
            }
            if (!(screen instanceof PauseScreen pause) || !pause.showsPauseMenu() || mc.level == null || mc.player == null) {
                return;
            }
            var all = Screens.getWidgets(screen);
            boolean away = Arenas.apart(mc.level);
            all.add(button(mc, "Halo maps and matches", "halo3 match lobby", height - EDGE - HIGH));
            all.add(Button.builder(Component.literal("Halo settings"), b -> Rules.open(pause))
                    .bounds(EDGE, height - 2 * (EDGE + HIGH), WIDE, HIGH).build());
            if (away) {
                all.add(button(mc, dev.halo3mc.client.match.LobbyWorld.here() ? "Back to the lobby" : "Back to my world", "halo3 map leave", height - 3 * (EDGE + HIGH)));
            }
        });
    }

    private static void addCreateWorldToggles(net.minecraft.client.gui.screens.Screen screen, int height) {
        boolean[] campOn = {HaloSettings.is(HaloSettings.Rule.CAMPAIGN)};
        boolean[] cutsOn = {HaloSettings.is(HaloSettings.Rule.CUTSCENES)};
        Campaign.prepareNextWorld(campOn[0], cutsOn[0]);
        var all = Screens.getWidgets(screen);
        all.add(Button.builder(label("Halo Campaign", campOn[0]), b -> {
            campOn[0] = !campOn[0];
            b.setMessage(label("Halo Campaign", campOn[0]));
            Campaign.prepareNextWorld(campOn[0], cutsOn[0]);
        }).bounds(EDGE, height - 2 * (EDGE + HIGH), 132, HIGH).build());
        all.add(Button.builder(label("Cutscenes", cutsOn[0]), b -> {
            cutsOn[0] = !cutsOn[0];
            b.setMessage(label("Cutscenes", cutsOn[0]));
            Campaign.prepareNextWorld(campOn[0], cutsOn[0]);
        }).bounds(EDGE, height - EDGE - HIGH, 132, HIGH).build());
    }

    private static Component label(String name, boolean on) {
        return Component.literal(name + ": " + (on ? "ON" : "OFF"));
    }

    private static Button button(Minecraft mc, String says, String command, int y) {
        return Button.builder(Component.literal(says), b -> {
            mc.gui.setScreen(null);
            mc.player.connection.sendCommand(command);
        }).bounds(EDGE, y, WIDE, HIGH).build();
    }
}
