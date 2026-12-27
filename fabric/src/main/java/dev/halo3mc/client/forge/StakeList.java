package dev.halo3mc.client.forge;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.Stake;
import dev.halo3mc.client.frontier.FrontierClient;
import dev.halo3mc.client.match.MatchClient;
import dev.halo3mc.client.menu.ListScreen;
import dev.halo3mc.client.menu.Picker.Choice;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/** What can be changed about a mark for a map: whose it is, how large, which one and what it is called. */
public final class StakeList {
    private StakeList() {
    }

    private static HaloProp prop(int id) {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getEntity(id) instanceof HaloProp p && !p.isRemoved() ? p : null;
    }

    public static void open(int id) {
        Stake s = prop(id) == null ? null : Stake.of(prop(id));
        if (s != null) {
            Minecraft.getInstance().gui.setScreen(new ListScreen(s.sort().title().toUpperCase(java.util.Locale.ROOT), () -> all(id), true));
        }
    }

    private static void ask(int id, String what) {
        FrontierClient.ask("forge", 0L, "mark " + id + " " + what);
    }

    private static Choice of(String words, String about, List<Choice> in) {
        return new Choice(words, about, -1, false, in, null);
    }

    private static List<Choice> all(int id) {
        Stake s = prop(id) == null ? null : Stake.of(prop(id));
        List<Choice> out = new ArrayList<>();
        if (s == null) {
            return out;
        }
        Stake.Kind k = s.sort();
        if (s.kind().equals("map")) {
            out.add(new Choice(s.name().isEmpty() ? "Name it" : "Name: " + s.name(), "What the map is called in the lobby.", -1, false, List.of(), () -> name(id, s)));
            List<Choice> sizes = new ArrayList<>();
            for (int i = 0; i < Stake.SIZES.length; i++) {
                int n = Stake.SIZES[i];
                sizes.add(Choice.of(Stake.SIZE_NAMES[i] + ", " + n + " blocks to each side", Math.round(s.size()) == n, () -> ask(id, "size " + n)));
            }
            out.add(of("Size: " + Math.round(s.size()) + " blocks to each side", "How far the map goes from here. The blue wall shows where it ends.", sizes));
            out.add(new Choice("Save the map", s.name().isEmpty() ? "Name it first." : "Then it is in the lobby under My maps, with everything on it: marks, guns, vehicles and Scarabs. What is not marked is chosen for you.", -1, false, List.of(),
                    () -> {
                        if (s.name().isEmpty()) {
                            name(id, s);
                        } else {
                            ask(id, "save");
                            Minecraft.getInstance().gui.setScreen(null);
                        }
                    }));
        }
        if (k.teams()) {
            List<Choice> teams = new ArrayList<>();
            for (int t = 0; t < 4; t++) {
                int team = t;
                teams.add(Choice.of(MatchClient.name(t), s.team() == t, () -> ask(id, "team " + team)));
            }
            if (k.free()) {
                teams.add(Choice.of("Nobody's", s.team() == 8, () -> ask(id, "team 8")));
            }
            out.add(of("Team: " + (s.team() < 4 ? MatchClient.name(s.team()) : "Nobody's"), "Whose it is.", teams));
        }
        if (k.numbered()) {
            List<Choice> numbers = new ArrayList<>();
            for (int n = 0; n < 9; n++) {
                int number = n;
                numbers.add(Choice.of(Integer.toString(n + 1), s.number() == n, () -> ask(id, "number " + number)));
            }
            out.add(of("Number: " + (s.number() + 1), "Which one it is.", numbers));
        }
        if (k.size() > 0 && !s.kind().equals("map")) {
            List<Choice> sizes = new ArrayList<>();
            for (int n : new int[] {2, 3, 4, 5, 6, 8, 10, 14, 20}) {
                sizes.add(Choice.of(n + " blocks", Math.round(s.size()) == n, () -> ask(id, "size " + n)));
            }
            out.add(of("Size: " + Math.round(s.size()) + " blocks", "How far it goes to every side.", sizes));
        }
        if (s.kind().equals("area")) {
            out.add(new Choice(s.name().isEmpty() ? "Name it" : "Name: " + s.name(), "What whoever comes here reads.", -1, false, List.of(), () -> name(id, s)));
        }
        out.add(new Choice("Take it away", "The mark goes. Blocks stay as they are.", -1, false, List.of(), () -> {
            ask(id, "gone");
            Minecraft.getInstance().gui.setScreen(null);
        }));
        return out;
    }

    private static void name(int id, Stake s) {
        Minecraft.getInstance().gui.setScreen(new NameScreen(s.kind().equals("map") ? "NAME OF THE MAP" : "NAME OF THIS PLACE", s.name(), n -> ask(id, "name " + n)));
    }
}
