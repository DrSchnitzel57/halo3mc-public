package dev.halo3mc.client.menu;

import dev.halo3mc.client.input.Act;
import dev.halo3mc.client.input.Gamepad;
import dev.halo3mc.client.input.PadSettings;
import dev.halo3mc.client.menu.Picker.Choice;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** CONTROLLER: how fast it turns, what it helps with, and what each of its buttons does. */
final class PadRules {
    private static final float[] SPEEDS = {0.5f, 0.75f, 1.0f, 1.35f, 1.8f};
    private static final String[] CALLED = {"Slow", "A bit slower", "Usual", "Fast", "Very fast"};

    private PadRules() {
    }

    static void open(Screen before) {
        Minecraft.getInstance().gui.setScreen(new ListScreen("CONTROLLER", PadRules::all, true, before));
    }

    private static List<Choice> all() {
        PadSettings mine = PadSettings.mine();
        List<Choice> out = new ArrayList<>();
        out.add(new Choice("Turning speed", "How fast the right stick turns you.", -1, false, IntStream.range(0, SPEEDS.length)
                .mapToObj(i -> Choice.of(CALLED[i], Math.abs(mine.speed() - SPEEDS[i]) < 0.01f, () -> mine.speed(SPEEDS[i]))).toList(), null));
        out.add(either("Up is down", "Pushing the right stick forward looks down, as in a plane.", mine.inverted(), mine::inverted));
        out.add(either("Help with aiming", "Turning is slower while an enemy is under the reticle.", mine.help(), mine::help));
        out.add(either("Rumble", "It trembles when you shoot, are hit, and when something blows up.", mine.rumble(), mine::rumble));
        for (Act act : Act.values()) {
            out.add(new Choice(act.title + ": " + Gamepad.name(mine.button(act)), "Whatever has the button you pick gets this one instead.", -1, false,
                    IntStream.range(0, Act.BUTTONS).filter(b -> b != Act.GUIDE).mapToObj(b -> Choice.of(Gamepad.name(b), b == mine.button(act), () -> mine.choose(act, b))).toList(), null));
        }
        out.add(new Choice("Buttons as they were", "Every button does again what it did at first.", -1, false, List.of(), mine::again));
        return out;
    }

    private static Choice either(String words, String about, boolean on, java.util.function.Consumer<Boolean> put) {
        return new Choice(words, about, -1, false, List.of(Choice.of("On", on, () -> put.accept(true)), Choice.of("Off", !on, () -> put.accept(false))), null);
    }
}
