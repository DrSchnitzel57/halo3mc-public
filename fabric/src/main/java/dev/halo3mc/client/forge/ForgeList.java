package dev.halo3mc.client.forge;

import dev.halo3mc.client.frontier.FrontierClient;
import dev.halo3mc.client.menu.ListScreen;
import dev.halo3mc.client.menu.Picker.Choice;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.forge.Forge;
import dev.halo3mc.frontier.Kind;
import dev.halo3mc.frontier.Patrols;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;

/** What there is to put into a world, in Halo's own list. */
public final class ForgeList {
    private static final Map<String, String> BATTLES = Map.of("skirmish", "Skirmish", "battle", "Battle", "armour", "Armour", "outbreak", "Flood outbreak", "flood_covenant", "Covenant against Flood",
            "scarab_war", "Scarab assault", "scarab", "Scarab alone");
    private static final Map<String, String> TOLD = Map.of("skirmish", "A squad of Marines and a Covenant patrol, a stone's throw apart.", "battle", "Three squads on each side, a Warthog and two Ghosts.",
            "armour", "A Scorpion and two Warthogs against a Wraith, Choppers and a Ghost.", "outbreak", "Marines hold out against the Flood.", "flood_covenant", "Brutes and their pack against the Flood and its pure forms.",
            "scarab_war", "Dropships, reinforcements on both sides, and the Scarab in the middle of it.", "scarab", "It comes down where you look and does as it likes.");
    private static final Map<String, String> EVENTS = Map.ofEntries(Map.entry("squad", "Covenant patrol"), Map.entry("wheels", "Covenant machines"), Map.entry("ship", "Phantom drop"),
            Map.entry("marines", "Marine patrol"), Map.entry("scouts", "Marine Warthog"), Map.entry("skirmish", "Skirmish near by"), Map.entry("pass", "Ships pass over"), Map.entry("flood", "The Flood comes"),
            Map.entry("nest", "Flood under ground"), Map.entry("party", "Brutes in the dark"), Map.entry("raid", "Raid on a village"));

    private ForgeList() {
    }

    public static void open() {
        Minecraft.getInstance().gui.setScreen(new ListScreen("FORGE", ForgeList::all, true));
    }

    /** Whether the player may put things into this world. */
    public static boolean may() {
        var p = Minecraft.getInstance().player;
        return p != null && p.gameMode() != null && p.gameMode().isCreative();
    }

    private static boolean holds;

    private static Choice put(String words, String about, String what) {
        return new Choice(words, about, -1, false, List.of(), () -> ForgeHand.take(what, words));
    }

    private static Choice now(String words, String about, String what) {
        return new Choice(words, about, -1, false, List.of(), () -> {
            FrontierClient.ask("forge", 0L, what);
            Minecraft.getInstance().gui.setScreen(null);
        });
    }

    private static Choice group(String words, String about, List<Choice> of) {
        return new Choice(words, about, -1, false, of, null);
    }

    private static List<Choice> units(Team side) {
        List<Choice> out = new ArrayList<>();
        for (HaloFactions f : HaloFactions.values()) {
            var type = HaloEntities.mob(f.id());
            if (type != null && f.team() == side) {
                out.add(put(type.getDescription().getString(), "Pick it, then click wherever you want one.", "unit " + f.id()));
            }
        }
        return out;
    }

    private static List<Choice> machines(boolean crewed) {
        List<Choice> out = new ArrayList<>();
        HaloEntities.vehicles().forEach((id, type) -> {
            if (!crewed || Forge.CREWS.containsKey(id)) {
                out.add(put(type.getDescription().getString(), crewed ? "With a crew, ready to fight." : "Empty, for whoever gets in first.", (crewed ? "crewed " : "machine ") + id));
            }
        });
        return out;
    }

    private static List<Choice> ships() {
        List<Choice> out = new ArrayList<>();
        for (String ship : List.of("pelican", "phantom")) {
            for (String load : Loads.names(ship)) {
                out.add(put(Forge.title(ship) + " - " + Forge.title(load).toLowerCase(java.util.Locale.ROOT), "Comes in from afar and unloads where you look.", "ship " + ship + " " + load));
            }
            out.add(put(Forge.title(ship) + " - fly over", "Passes over without stopping.", "ship " + ship + " pass"));
        }
        return out;
    }

    private static List<Choice> all() {
        List<Choice> out = new ArrayList<>();
        out.add(group("UNSC", "Marines and those who fight beside them.", units(Team.UNSC)));
        out.add(group("Covenant", "Grunts, Jackals, Brutes, Elites, Hunters and Drones.", units(Team.COVENANT)));
        out.add(group("Flood", "Every form it takes.", units(Team.FLOOD)));
        out.add(group("Forerunner", "What guards their works.", units(Team.FORERUNNER)));
        out.add(group("Squads", "A leader and those who follow him.", Forge.SQUADS.keySet().stream().map(s -> put(Forge.title(s), Forge.SQUADS.get(s).size() + " of them.", "squad " + s)).toList()));
        out.add(group("Vehicles", "Empty machines.", machines(false)));
        out.add(group("Crewed vehicles", "Machines with somebody in every seat.", machines(true)));
        out.add(group("Dropships", "Pelicans and Phantoms, and what they bring.", ships()));
        out.add(group("Battles", "Two sides, face to face, where you look.", Forge.BATTLES.stream().map(b -> put(BATTLES.get(b), TOLD.get(b), "battle " + b)).toList()));
        out.add(group("Places", "Camps, wrecks and gun positions that can be found and taken.", java.util.Arrays.stream(Kind.values()).map(k -> new Choice(k.title, "Set up where you look.", -1, false, List.of(),
                () -> ForgeHand.take("place " + k.id(), k.title), k.id())).toList()));
        out.add(group("Events", "What otherwise happens by itself.", java.util.Arrays.stream(Patrols.Kind.values()).map(k -> now(EVENTS.get(k.id()), "Now, somewhere around you.", "event " + k.id())).toList()));
        List<Choice> own = new ArrayList<>();
        dev.halo3mc.arena.Stake.KINDS.forEach((id, k) -> own.add(put(k.title(), k.about(), "stake " + id)));
        own.add(group("Crates and cover", "Things to stand behind. They are part of the map when you save it.", Forge.THINGS.keySet().stream().map(t -> put(Forge.title(t), "Looks the way you look.", "thing " + t)).toList()));
        out.add(group("Map making", "Turn what you have built into a map for every game. Guns that lie about and vehicles count too.", own));
        out.add(holds ? new Choice("Start the fight", "Everybody who has been waiting moves at once.", -1, true, List.of(), () -> hold(false))
                : new Choice("Hold fire", "Whoever you put down from now on waits until you give the word.", -1, false, List.of(), () -> hold(true)));
        out.add(group("Clear", "Takes troops, machines, ships and Scarabs away.", List.of(now("Clear everything around here", "Blocks, places and players stay as they are.", "clear"))));
        return out;
    }

    private static void hold(boolean on) {
        holds = on;
        FrontierClient.ask("forge", 0L, on ? "hold" : "go");
        Minecraft.getInstance().gui.setScreen(null);
    }
}
