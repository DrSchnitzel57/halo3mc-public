package dev.halo3mc.client.match;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.Build;
import dev.halo3mc.arena.Wilds;
import dev.halo3mc.client.hud.HudCanvas;
import dev.halo3mc.client.hud.HudMatch;
import dev.halo3mc.client.menu.Board;
import dev.halo3mc.client.menu.Picker;
import dev.halo3mc.client.menu.Picker.Choice;
import dev.halo3mc.client.menu.Stage;
import dev.halo3mc.client.model.HaloTextures;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.match.Lobby;
import dev.halo3mc.match.MatchFile;
import dev.halo3mc.match.Setup;
import dev.halo3mc.match.Variant;
import dev.halo3mc.mission.Mission;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;


/**
 * Halo's own lobby for custom games: the game, the map and the rules on the left, everybody who plays on the right.
 * Whoever came first is in charge of it; the others watch him choose and pick their teams.
 */
public final class LobbyScreen extends Screen {
    private static final String[] SKILLS = {"Easy", "Normal", "Heroic", "Legendary"};
    private static final List<String> KINDS = List.of("slayer", "ctf", "assault", "oddball", "koth", "territories", "juggernaut", "vip", "infection", "firefight", "royale");
    private static final List<String> KIND_NAMES = List.of("Slayer", "Capture the Flag", "Assault", "Oddball", "King of the Hill", "Territories", "Juggernaut", "VIP",
            "Infection", "Firefight", "Battle Royale");
    private static final List<String> KIND_WORDS = List.of("Kill as many of your opponents as you can.", "Take the enemy flag and bring it home.",
            "Carry a bomb into the enemy base and keep it there until it goes off.", "Hold the skull. Every second counts.", "Control the hill. Nobody else may be in it.",
            "Stand in a territory long enough and it is yours.", "One is stronger than everybody else. Take that from him.", "Protect your VIP. Get theirs.", "Whoever dies becomes a zombie. Be the last man standing.",
            "Everybody together, against one wave after another.", "Fall out of orbit with empty hands, find what you can and be the last one alive.");
    private static final int[] ICONS = {2, 1, 9, 3, 4, 8, 7, 0, 10, 11, 2};
    private static final int GAME = 0, MAP = 1, RULES = 2, TEAM = 3, GO = 4, FRIENDS = 5;
    /** The lines from top to bottom: in his own game who can come in stands above all of it, as "Network" does in Halo's lobby. */
    private static final int[] OWN = {FRIENDS, GAME, MAP, RULES, TEAM, GO}, GUEST = {GAME, MAP, RULES, TEAM, GO};

    private static final HudCanvas CANVAS = new HudCanvas();
    private static LobbyScreen shown;

    private final long opened = System.nanoTime();
    private long left;
    private int row = GO;
    private long rowAt = System.nanoTime();
    private int rowBefore = -1;

    /** The list that lies over everything while something is being chosen. */
    private Picker picker;

    private float mouseX;
    private float mouseY;

    LobbyScreen() {
        super(Component.literal("Custom games"));
        shown = this;
        Stage.go(Stage.Room.CUSTOM);
    }

    /** Whether it hides everything else. */
    public static boolean covers() {
        return shown != null && Minecraft.getInstance().gui.screen() == shown;
    }

    private static Lobby.View lobby() {
        return MatchClient.lobby();
    }

    private static boolean leads() {
        Minecraft mc = Minecraft.getInstance();
        return lobby() != null && mc.player != null && mc.player.getUUID().equals(lobby().host());
    }

    private static Variant variant(Setup s) {
        MatchFile file = MatchFile.get();
        return file == null ? null : file.variant(s.kind(), s.number());
    }

    private static void change(Setup s) {
        MatchClient.act("setup", "", s);
    }

    private static void sound(String what) {
        HaloSound.ui(Board.sound(what));
    }

    // ------------------------------------------------------------------ what there is to choose

    private static int[] order() {
        return LobbyWorld.scope() == null ? GUEST : OWN;
    }

    /** Where each line goes: where Halo has its five, and with one more the last of them one further down. */
    private static float[][] places(Board.Lines list) {
        float[][] five = list.rows;
        if (order().length <= five.length) {
            return five;
        }
        float step = five[1][1] - five[0][1];
        float[][] six = java.util.Arrays.copyOf(five, five.length + 1);
        six[five.length] = new float[] {five[five.length - 1][0], five[five.length - 1][1] + step};
        six[five.length - 1] = new float[] {five[five.length - 2][0], five[five.length - 2][1] + step};
        return six;
    }

    private static String friendly(MinecraftServer.MultiplayerScope to) {
        return to == null || to == MinecraftServer.MultiplayerScope.OFF ? "Kept out" : to == MinecraftServer.MultiplayerScope.LAN ? "Can join" : to.getDisplayName().getString();
    }

    private List<String> rows() {
        Lobby.View v = lobby();
        if (v == null) {
            return List.of("", "", "", "", "");
        }
        Setup s = v.setup();
        Variant r = variant(s);
        int mine = v.members().stream().filter(m -> m.id().equals(id())).map(Lobby.View.Member::team).findFirst().orElse(-1);
        boolean teams = r != null && r.teams();
        if (s.along()) {
            return List.of(looks(s) ? "Game:  " + LOOK : "Game:  Campaign", (looks(s) ? "Place:  " : "Level:  ") + Arenas.title(s.map()), "Start:  " + start(Arenas.STORIED.contains(s.map()) ? s.number() : Setup.ALONE) + ", " + SKILLS[s.skill()], "Your team:  Everybody",
                    leads() ? "START GAME" : "WAITING FOR THE LEADER");
        }
        return List.of("Game:  " + (r == null ? s.kind() : r.title), "Map:  " + Arenas.title(s.map()),
                "Rules:  " + s.places() + (s.places() == 1 ? " player" : " players") + ", bots " + SKILLS[s.skill()],
                "Your team:  " + (!teams && r != null && r.whole("squad", 1) > 1 ? "A squad of " + r.whole("squad", 1) + ", friends first" : !teams ? "On your own" : mine < 0 ? "Wherever there is room" : MatchClient.name(mine)),
                v.making() >= 0.0f ? "MAKING THE LAND  " + Math.round(v.making() * 100.0f) + "%" : !v.going().isEmpty() ? "JOIN " + v.going().toUpperCase(java.util.Locale.ROOT) : leads() ? "START GAME" : "WAITING FOR THE LEADER");
    }

    private static UUID id() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? new UUID(0, 0) : mc.player.getUUID();
    }

    private List<Choice> games() {
        MatchFile file = MatchFile.get();
        List<Choice> out = new ArrayList<>();
        List<Choice> quick = quick();
        if (!quick.isEmpty()) {
            out.add(new Choice("Quick play", "Game, map and players in one go. All of it can still be changed before you start.", 0, false, quick, null));
        }
        for (int i = 0; file != null && i < KINDS.size(); i++) {
            String kind = KINDS.get(i);
            List<Choice> in = new ArrayList<>();
            for (Variant v : file.kinds.getOrDefault(kind, List.of())) {
                Setup s = lobby().setup();
                in.add(new Choice(v.title, v.about, ICONS[i], s.kind().equals(kind) && s.number() == v.number, List.of(), () -> change(v.suit(s.playing(kind, v.number), lobby().maps()))));
            }
            out.add(new Choice(KIND_NAMES.get(i), KIND_WORDS.get(i), ICONS[i], lobby().setup().kind().equals(kind), in, null));
        }
        List<Choice> levels = maps(true);
        if (!levels.isEmpty()) {
            out.add(new Choice("Campaign", "Bungie's own levels as worlds of blocks, to play along alone or together.", 0, lobby().setup().along() && !looks(lobby().setup()), levels, null));
        }
        out.add(new Choice(LOOK, "Any of Halo's maps and levels as a world to do as you like in: no match, no story, no enemies but those you bring. What you build stays. The pause menu takes you home again.",
                0, looks(lobby().setup()), places(), null));
        return out;
    }

    private static final String LOOK = "Look around";

    /** Games that are good as they are, for whoever only wants to play; those whose maps are there. */
    private List<Choice> quick() {
        List<Choice> out = new ArrayList<>();
        Setup s = Setup.USUAL;
        int bots = lobby().setup().skill();
        quick(out, "Team Slayer", "Four against four in the Pit. Where everybody begins.", s.on("the_pit").playing("slayer", 1).with(8, bots));
        quick(out, "Free for all", "Eight on Guardian, and none of them is your friend.", s.on("guardian").playing("slayer", 0).with(8, bots));
        quick(out, "Big team battle", "Eight against eight in Valhalla, with everything that drives and flies.", s.on("valhalla").playing("slayer", 1).with(16, bots));
        quick(out, "Capture the Flag", "Six against six in Valhalla.", s.on("valhalla").playing("ctf", 0).with(12, bots));
        quick(out, "Firefight", "You and your friends against one wave after another at Last Resort.", s.on("last_resort").playing("firefight", 0).with(4, bots));
        quick(out, "Infection", "Whoever dies becomes a zombie. In the Pit.", s.on("the_pit").playing("infection", 0).with(10, bots));
        quick(out, "Battle Royale", "Fifty fall out of orbit onto land nobody has seen before.", s.playing("royale", 0).with(50, bots));
        MatchFile file = MatchFile.get();
        List<String> maps = lobby().maps().stream().filter(m -> Arenas.MAPS.containsKey(m)).toList();
        if (file != null && !maps.isEmpty()) {
            out.add(new Choice("Surprise me", "Any game on any map.", 0, false, List.of(), () -> {
                var random = java.util.concurrent.ThreadLocalRandom.current();
                List<String> kinds = KINDS.stream().filter(k -> !k.equals("royale") && !file.kinds.getOrDefault(k, List.of()).isEmpty()).toList();
                List<Variant> some = file.kinds.get(kinds.get(random.nextInt(kinds.size())));
                Variant v = some.get(random.nextInt(some.size()));
                String map = maps.get(random.nextInt(maps.size()));
                change(v.suit(s.on(map).playing(v.kind, v.number).with(BIG.contains(map) ? 12 : 8, bots), lobby().maps()));
            }));
        }
        return out;
    }

    private void quick(List<Choice> out, String name, String about, Setup s) {
        if (lobby().maps().contains(s.map())) {
            out.add(new Choice(name, about, Math.max(0, KINDS.indexOf(s.kind())), false, List.of(), () -> change(s), Wilds.made(s.map()) ? "" : s.map()));
        }
    }

    /** Whether they only want to be there. */
    private static boolean looks(Setup s) {
        return s.along() && s.number() == Setup.ALONE;
    }

    /** All that is Halo's, to be there without a game. */
    private List<Choice> places() {
        List<Choice> out = new ArrayList<>();
        for (String m : lobby().maps()) {
            if (!Wilds.made(m)) {
                out.add(new Choice(Arenas.title(m), about(m), -1, lobby().setup().map().equals(m), List.of(), () -> change(lobby().setup().along(m, Setup.ALONE)), m));
            }
        }
        return out;
    }

    /** Those with room for many, vehicles and all. */
    private static final java.util.Set<String> BIG = java.util.Set.of("valhalla", "last_resort", "high_ground", "sandtrap", "standoff", "avalanche", "rats_nest", "longshore", "sandbox",
            "isolation");

    /** The maps in folders. */
    private List<Choice> maps() {
        if (looks(lobby().setup())) {
            return places();
        }
        List<Choice> all = maps(lobby().setup().along());
        if (lobby().setup().along()) {
            return all;
        }
        List<Choice> out = new ArrayList<>();
        if (lobby().setup().kind().equals("royale")) {
            return all.stream().filter(c -> Wilds.is(c.photo())).toList(); // nothing else is large enough
        }
        folder(out, "Small maps", "Close and quick, mostly on foot. For few players or a wild crowd.", all.stream().filter(c -> !BIG.contains(c.photo()) && !Wilds.made(c.photo())).toList());
        folder(out, "Big maps", "Room for many, with bases and vehicles. For big teams and Capture the Flag.", all.stream().filter(c -> BIG.contains(c.photo())).toList());
        folder(out, "Minecraft worlds", "Every game on land nobody has seen before. It is as large as you are many.", all.stream().filter(c -> Wilds.is(c.photo())).toList());
        folder(out, "My maps", "What you and your friends have built. In creative, look under Map making in the Forge.", all.stream().filter(c -> Build.is(c.photo())).toList());
        return out;
    }

    private static void folder(List<Choice> out, String title, String about, List<Choice> in) {
        if (!in.isEmpty()) {
            out.add(new Choice(title, about, -1, in.stream().anyMatch(Choice::on), in, null, in.stream().filter(Choice::on).findFirst().orElse(in.getFirst()).photo()));
        }
    }

    /** @param along whether those are asked for that are played along */
    private List<Choice> maps(boolean along) {
        List<Choice> out = new ArrayList<>();
        for (String m : lobby().maps()) {
            if (Arenas.LEVELS.containsKey(m) == along) {
                out.add(new Choice(Arenas.title(m), about(m), -1, lobby().setup().map().equals(m), List.of(),
                        () -> change(along ? lobby().setup().along(m, lobby().setup().along() && Arenas.STORIED.contains(m) && !looks(lobby().setup()) ? lobby().setup().number() : Arenas.STORIED.contains(m) ? 0 : Setup.ALONE) : lobby().setup().on(m)), m));
            }
        }
        return out;
    }

    private static String about(String map) {
        return Wilds.is(map) ? Wilds.land(map).about() : Build.is(map) ? "Built in Minecraft." : switch (map) {
            case "guardian" -> "Up in the trees, between lifts and long drops. Made for few players.";
            case "the_pit" -> "A training ground with two sides that are alike. Good for every game.";
            case "valhalla" -> "A valley with a river, two bases, vehicles and man cannons. Room for many.";
            case "sierra_117" -> "The jungle where it begins: rivers, rocks and an old dam. For now without its story.";
            case "crows_nest" -> "A base deep under a mountain, with hangars, barracks and long pipes. For now without its story.";
            case "tsavo_highway" -> "A long road over the savanna, made for Warthogs. For now without its story.";
            case "the_storm" -> "The docks and factories of Voi, and dry lake beds full of room. For now without its story.";
            case "floodgate" -> "Voi again, after the Flood has been there. For now without its story.";
            case "the_ark" -> "Desert, snow and Forerunner halls far outside of the galaxy. For now without its story.";
            case "cortana" -> "The inside of High Charity, which the Flood has made its own. For now without its story.";
            case "halo" -> "The last one: snow, a citadel and a run over falling ground. For now without its story.";
            case "the_covenant" -> "The way to the Citadel: a beach, three towers, two Scarabs and the Flood.";
            case "last_resort" -> "A beach, a sea wall and an old wheel behind it. One side defends.";
            case "narrows" -> "A long bridge between two bases over a bottomless drop, with man cannons.";
            case "high_ground" -> "An old base on a hill above a beach, with a gate. One side defends.";
            case "isolation" -> "A green valley over an old cellar the Flood has got into.";
            case "epitaph" -> "Halls of the Forerunners in the desert, with shield doors and a lift in the middle.";
            case "sandtrap" -> "A desert with two Elephants, mines around it and room for everybody.";
            case "snowbound" -> "Bunkers in the snow, joined underground. Turrets watch the border.";
            case "construct" -> "A tower of the Forerunners, storey upon storey, with lifts up its middle.";
            case "foundry" -> "A warehouse full of crates and containers that can be put anywhere.";
            case "rats_nest" -> "Garages under a mountain, with a road all around for Warthogs.";
            case "standoff" -> "Two bunkers face each other across a field of rocks.";
            case "avalanche" -> "A horseshoe of ice and snow between two bases, with everything that drives or flies.";
            case "blackout" -> "A station on the ice at night. Narrow walks and long falls.";
            case "ghost_town" -> "Ruins of an old water works in the jungle.";
            case "cold_storage" -> "Cold rooms of the Forerunners where something of the Flood is kept.";
            case "assembly" -> "A hall where Scarabs are put together.";
            case "orbital" -> "The corridors of a space elevator, high above the Earth.";
            case "sandbox" -> "An open place in the desert under a dome, with a crypt below it.";
            case "citadel" -> "A small hall of the Forerunners, the same on both sides.";
            case "heretic" -> "The heart of a Covenant ship. Small and quick.";
            case "longshore" -> "Docks by the sea with a drawbridge in the middle.";
            default -> "";
        };
    }

    private static List<Choice> each(int[] values, java.util.function.IntFunction<String> words, int now, java.util.function.IntConsumer take) {
        List<Choice> out = new ArrayList<>();
        for (int v : values) {
            out.add(Choice.of(words.apply(v), v == now, () -> take.accept(v)));
        }
        return out;
    }

    private static String start(int number) {
        return number == 0 ? "Where you left off" : number == Setup.ALONE ? "Just the world" : Mission.POINTS.get(number - 1);
    }

    /** The same for a level: where to begin, and how hard it is to be. */
    private List<Choice> beginning() {
        Setup s = lobby().setup();
        List<Choice> out = new ArrayList<>();
        String[] words = {"You go on from the last place it was saved.", "From the beach.", "The Hornets are ready, and the second tower lies ahead.",
                "Tanks through the snow to the crater, and two Scarabs in it."};
        boolean storied = Arenas.STORIED.contains(s.map());
        for (int i = 0; storied && i < words.length; i++) {
            int from = i;
            out.add(new Choice(start(i), words[i], -1, s.number() == i, List.of(), () -> change(s.along(s.map(), from))));
        }
        out.add(new Choice(start(Setup.ALONE), "No story and no enemies but those you bring. Every door and lift works, and what you build stays.", -1, s.number() == Setup.ALONE || !storied,
                List.of(), () -> change(s.along(s.map(), Setup.ALONE))));
        out.add(new Choice("Difficulty: " + SKILLS[s.skill()], "How much enemies hurt and how well they fight. This whole world takes it over.", -1, false,
                each(new int[] {0, 1, 2, 3}, n -> SKILLS[n], s.skill(), n -> change(s.with(s.places(), n))), null));
        return out;
    }

    /** Who can come in, in as many steps as this Minecraft has, and the way into somebody else's game. */
    private List<Choice> friends() {
        MinecraftServer.MultiplayerScope now = LobbyWorld.scope();
        List<Choice> out = new ArrayList<>();
        for (MinecraftServer.MultiplayerScope to : now == null ? new MinecraftServer.MultiplayerScope[0] : MinecraftServer.MultiplayerScope.values()) {
            out.add(new Choice(friendly(to), to == MinecraftServer.MultiplayerScope.OFF ? "Nobody else can come in."
                    : to == MinecraftServer.MultiplayerScope.LAN ? "Friends on the same network choose Matchmaking on their title screen and pick this game. They need the same mod." + LobbyWorld.port()
                    : to.getTooltip().getString(), -1, to == now, List.of(), () -> LobbyWorld.open(to)));
        }
        out.add(new Choice("Join a friend", "Leaves this lobby and shows the games that are open on your network. A friend who is somewhere else gives you an address to type in there.", -1, false,
                List.of(), LobbyWorld::look));
        return out;
    }

    private List<Choice> rules() {
        Setup s = lobby().setup();
        if (s.along()) {
            return beginning();
        }
        Variant r = variant(s);
        int usual = r == null ? 0 : r.goal(), time = r == null ? 0 : r.whole("miscellaneous_options/round_time_limit", 0);
        List<Choice> out = new ArrayList<>();
        boolean royale = s.kind().equals("royale");
        out.add(new Choice("Players: " + s.places(), royale ? "How many fall. Bots take the places that nobody has. The land grows with them." : "How many play in all. Bots take the places that nobody has.", -1, false,
                each(royale ? new int[] {16, 24, 32, 40, 50, 60, 80, 100} : new int[] {1, 2, 3, 4, 6, 8, 10, 12, 16}, Integer::toString, s.places(), n -> change(s.with(n, s.skill()))), null));
        out.add(new Choice("Bots: " + SKILLS[s.skill()], "How well the bots play.", -1, false,
                each(new int[] {0, 1, 2, 3}, n -> SKILLS[n], s.skill(), n -> change(s.with(s.places(), n))), null));
        if (royale) {
            out.add(new Choice("Enemy bases: " + (s.bases() ? "On" : "Off"), "The Covenant holds the best places on the land, and the best guns lie behind them.", -1, false,
                    each(new int[] {1, 0}, n -> n == 1 ? "On" : "Off", s.bases() ? 1 : 0, n -> change(s.guarded(n == 1))), null));
            out.add(new Choice("Friendly fire: " + (s.hurts() ? "On" : "Off"), "Whether friends can hurt each other.", -1, false,
                    each(new int[] {1, 0}, n -> n == 1 ? "On" : "Off", s.hurts() ? 1 : 0, n -> change(s.sides(s.teams(), n == 1, s.breaks()))), null));
            out.add(new Choice("Land: " + (s.breaks() ? "Can be broken" : "Unbreakable"), "Whether blasts tear holes into it.", -1, false,
                    each(new int[] {0, 1}, n -> n == 1 ? "Can be broken" : "Unbreakable", s.breaks() ? 1 : 0, n -> change(s.sides(s.teams(), s.hurts(), n == 1))), null));
            out.add(new Choice("Inventory & HUD: " + (s.survival() ? "Survival hotbar" : "Classic Halo (2 guns)"),
                    "Classic Halo limits you to two guns and hides the Minecraft hotbar. Survival hotbar uses all 9 hotbar slots and full inventory.", -1, false,
                    each(new int[] {0, 1}, n -> n == 1 ? "Survival hotbar" : "Classic Halo (2 guns)", s.survival() ? 1 : 0, n -> change(s.inventory(n == 1))), null));
            return out;
        }
        out.add(new Choice("Score to win: " + (s.score() == 0 ? usual == 0 ? "None" : Integer.toString(usual) : Integer.toString(s.score())), "What it takes to win a round.", -1, false,
                each(new int[] {0, 1, 3, 5, 10, 15, 25, 50, 75, 100, 150, 250}, n -> n == 0 ? "Usual" : Integer.toString(n), s.score(), n -> change(s.to(n, s.minutes()))), null));
        out.add(new Choice("Time: " + (s.minutes() == 0 ? time == 0 ? "No limit" : time + " minutes" : s.minutes() < 0 ? "No limit" : s.minutes() + " minutes"),
                "How long a round lasts at most.", -1, false,
                each(new int[] {0, -1, 3, 5, 8, 10, 12, 15, 20, 30}, n -> n == 0 ? "Usual" : n < 0 ? "No limit" : n + " minutes", s.minutes(), n -> change(s.to(s.score(), n))), null));
        out.add(new Choice("Teams: " + s.teams(), "How many teams there are, in games that have any.", -1, false,
                each(new int[] {2, 3, 4}, Integer::toString, s.teams(), n -> change(s.sides(n, s.hurts(), s.breaks()))), null));
        out.add(new Choice("Friendly fire: " + (s.hurts() ? "On" : "Off"), "Whether friends can hurt each other.", -1, false,
                each(new int[] {1, 0}, n -> n == 1 ? "On" : "Off", s.hurts() ? 1 : 0, n -> change(s.sides(s.teams(), n == 1, s.breaks()))), null));
        out.add(new Choice("Map: " + (s.breaks() ? "Can be broken" : "Unbreakable"), "Whether blasts tear holes into the map. Everything is put back after the match.", -1, false,
                each(new int[] {0, 1}, n -> n == 1 ? "Can be broken" : "Unbreakable", s.breaks() ? 1 : 0, n -> change(s.sides(s.teams(), s.hurts(), n == 1))), null));
        out.add(new Choice("Inventory & HUD: " + (s.survival() ? "Survival hotbar" : "Classic Halo (2 guns)"),
                "Classic Halo limits you to two guns and hides the Minecraft hotbar. Survival hotbar uses all 9 hotbar slots and full inventory.", -1, false,
                each(new int[] {0, 1}, n -> n == 1 ? "Survival hotbar" : "Classic Halo (2 guns)", s.survival() ? 1 : 0, n -> change(s.inventory(n == 1))), null));
        return out;
    }

    private void take(int row) {
        Lobby.View v = lobby();
        if (v == null) {
            return;
        }
        if (row == FRIENDS) {
            sound("button a");
            picker = new Picker("FRIENDS", this::friends, false);
        } else if (v.setup().along() && row == TEAM) {
            sound("error sound");
        } else if (row == TEAM) {
            Variant r = variant(v.setup());
            if (r == null || !r.teams()) {
                sound("error sound");
                return;
            }
            int now = v.members().stream().filter(m -> m.id().equals(id())).map(Lobby.View.Member::team).findFirst().orElse(-1);
            MatchClient.act("team", Integer.toString(now + 1 >= v.setup().teams() ? -1 : now + 1));
            sound("button a");
        } else if (row == GO) {
            if (v.making() >= 0.0f) {
                sound("error sound");
                return;
            }
            sound("button start");
            MatchClient.act(v.going().isEmpty() ? "start" : "join", "");
            if (!v.going().isEmpty() || leads() && !Wilds.made(v.setup().map())) {
                onClose(); // land has to be made first; the match itself shuts the lobby then
            }
        } else if (!leads()) {
            sound("error sound");
        } else {
            sound("button a");
            picker = new Picker(row == GAME ? "SELECT GAME TYPE" : row == MAP ? "SELECT MAP" : v.setup().along() ? "WHERE TO BEGIN" : "RULES", row == GAME ? this::games : row == MAP ? this::maps : this::rules, row == RULES);
        }
    }

    // ------------------------------------------------------------------ keys and mouse

    /** Which of a list's rows the mouse is on, or -1. */
    private int under(Board board, String list, int count, float wide, float high) {
        return Picker.under(board, list, count, wide, high, mouseX, mouseY);
    }

    /** Which of the lobby's own lines the mouse is on, or -1. */
    private int line() {
        Board board = Board.of("custom");
        Board.Lines list = board == null ? null : board.list("lobby_list");
        int on = list == null ? -1 : Picker.under(board, list, places(list), order().length, 456.0f, 26.0f, mouseX, mouseY);
        return on < 0 ? -1 : order()[on];
    }

    private void point(double x, double y) {
        var target = minecraft.gameRenderer.mainRenderTarget();
        float lines = Board.lines(target.width, target.height) / height;
        mouseX = (float) x * lines;
        mouseY = (float) y * lines;
    }

    private void go(int to) {
        if (to != row && to >= 0) {
            rowBefore = row;
            row = to;
            rowAt = System.nanoTime();
            sound("cursor sound up-down");
        }
    }

    @Override
    public void mouseMoved(double x, double y) {
        point(x, y);
        if (picker == null) {
            go(line());
        } else {
            picker.moved(mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
        point(click.x(), click.y());
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            back();
            return true;
        }
        if (picker == null) {
            int on = line();
            if (on >= 0) {
                go(on);
                take(on);
                return true;
            }
            int who = under(Board.of("custom"), "roster", 16, 260.0f, 30.0f);
            List<Seat> all = roster();
            if (who >= 0 && who < all.size() && all.get(who).asks) {
                MatchClient.act("invite", all.get(who).name);
                sound("button x");
            }
            return true;
        }
        picker.clicked(mouseX, mouseY);
        shut();
        return true;
    }

    private void shut() {
        picker = picker != null && picker.done() ? null : picker;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sideways, double by) {
        if (picker != null) {
            picker.scrolled(by);
        }
        return true;
    }

    private void back() {
        if (picker != null) {
            picker.back();
            shut();
        } else {
            sound("button b");
            leave();
        }
    }

    private void leave() {
        MatchClient.act("leave", "");
        onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        int k = key.key();
        if (picker != null) {
            boolean used = picker.key(k);
            shut();
            return used;
        }
        if (k == InputConstants.KEY_ESCAPE || k == InputConstants.KEY_BACKSPACE) {
            back();
            return true;
        }
        boolean enter = k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER || k == InputConstants.KEY_SPACE;
        int step = k == InputConstants.KEY_DOWN || k == InputConstants.KEY_S ? 1 : k == InputConstants.KEY_UP || k == InputConstants.KEY_W ? -1 : 0;
        if (step != 0) {
            int[] order = order();
            int at = 0;
            while (at < order.length - 1 && order[at] != row) {
                at++;
            }
            go(order[Math.floorMod(at + step, order.length)]);
        } else if (enter) {
            take(row);
        }
        return step != 0 || enter;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        left = System.nanoTime();
        super.onClose();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor gui) {
        // Halo's own board brings what it needs.
    }

    // ------------------------------------------------------------------ the picture

    /** A line of the list of people. */
    private record Seat(String name, int colour, boolean chosen, boolean asks) {
    }

    private static List<Seat> roster() {
        Lobby.View v = lobby();
        List<Seat> out = new ArrayList<>();
        if (v == null) {
            return out;
        }
        Variant r = variant(v.setup());
        boolean teams = r != null && r.teams();
        for (Lobby.View.Member m : v.members()) {
            out.add(new Seat(m.name() + (m.id().equals(v.host()) && v.members().size() > 1 ? "  -  leader" : ""), teams && m.team() >= 0 ? m.team() : -1, m.id().equals(id()), false));
        }
        int bots = Math.max(0, v.setup().places() - v.members().size());
        for (int i = 0; i < bots && out.size() < 16; i++) {
            if (out.size() == 15 && bots - i > 1) {
                out.add(new Seat((bots - i) + " more bots", -2, false, false));
                break;
            }
            out.add(new Seat("Bot  " + SKILLS[v.setup().skill()], -2, false, false));
        }
        for (String name : v.around()) {
            if (out.size() < 16) {
                out.add(new Seat("Invite " + name, -3, false, true));
            }
        }
        return out;
    }

    private static float seconds(long since) {
        return (System.nanoTime() - since) / 1.0e9f;
    }

    private final Board.Facts lobbyFacts = new Board.Facts() {
        @Override
        public String words(Board.Piece p) {
            Lobby.View v = lobby();
            Variant r = v == null ? null : variant(v.setup());
            return switch (p.name) {
                case "title" -> "CUSTOM GAMES";
                case "players_in_game" -> v == null ? "" : v.members().size() + (v.members().size() == 1 ? " player" : " players") + (LobbyWorld.scope() == null || LobbyWorld.scope() == MinecraftServer.MultiplayerScope.OFF ? "" : ", friends can join");
                case "change_teams", "postgame_stats", "advanced_options" -> "";
                case "not_squad_leader" -> leads() ? "" : "Only the leader can change the game.";
                case "multiplayer_game_name" -> v == null || r == null ? "" : r.title + " on " + Arenas.title(v.setup().map());
                case "lobby_status" -> r == null ? "" : r.about;
                default -> null;
            };
        }

        @Override
        public boolean shows(Board.Piece p) {
            return !p.name.equals("precache") && !p.name.equals("fade") && !p.name.equals("full_black_fade_in");
        }

        @Override
        public int sprite(Board.Piece p) {
            return p.name.equals("gametype_image") && lobby() != null ? icon(lobby().setup().kind()) : p.frame;
        }

        @Override
        public HaloTextures.Entry picture(Board.Piece p) {
            return p.name.equals("map_image") && lobby() != null ? photo(lobby().setup().map()) : null;
        }

        @Override
        public boolean shows(Board.Piece p, Board.Row r) {
            return p.name.isEmpty() || List.of("base_color", "base_color_hilite", "name", "name_hilite").contains(p.name);
        }

        @Override
        public int tint(Board.Piece p, int number) {
            if (!p.name.startsWith("base_color")) {
                return 0xFFFFFFFF;
            }
            List<Seat> all = roster();
            int c = number < all.size() ? all.get(number).colour : -1;
            return 0xFF000000 | (c >= 0 ? HudMatch.colour(c) : c == -1 ? 0x5A7FA6 : c == -2 ? 0x46525E : 0x2E3A44);
        }

        @Override
        public List<Board.Row> rows(Board.Lines list) {
            List<Board.Row> out = new ArrayList<>();
            if (list.of.equals("lobby_list")) {
                List<String> words = LobbyScreen.this.rows();
                int[] order = order();
                float[][] places = places(list);
                for (int i = 0; i < order.length && i < places.length; i++) {
                    int line = order[i];
                    out.add(new Board.Row(line == FRIENDS ? "Friends:  " + friendly(LobbyWorld.scope()) : words.get(line), line == row && picker == null, line >= TEAM || leads(),
                            line == rowBefore ? seconds(rowAt) : 100.0f, places[i][0], places[i][1]));
                }
            } else if (list.of.equals("roster")) {
                List<Seat> all = roster();
                for (int i = 0; i < all.size() && i < list.rows.length; i++) {
                    out.add(new Board.Row(all.get(i).name, false, true, 100.0f, list.rows[i][0], list.rows[i][1]));
                }
            }
            return out;
        }
    };

    /** How a map looks, or null when nobody took a picture of it. */
    private static HaloTextures.Entry photo(String map) {
        return map.isEmpty() ? null : HaloTextures.get("photo/" + map);
    }

    private static int icon(String kind) {
        int i = KINDS.indexOf(kind);
        return i < 0 ? 2 : ICONS[i];
    }

    /** Draws the lobby over the world; a moment longer when it has just been left. */
    public static void paint(RenderTarget target) {
        LobbyScreen s = shown;
        Board board = s == null ? null : Board.of("custom");
        if (board == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean here = mc.gui.screen() == s;
        if (!here && s.left == 0) {
            s.left = System.nanoTime();
        }
        float since = seconds(here ? s.opened : s.left);
        if (!here && since > 0.5f || mc.level == null) {
            shown = null;
            Stage.go(Stage.Room.MENU);
            return;
        }
        float now = System.nanoTime() / 1.0e9f % 3600.0f;
        if (here) {
            Stage.backdrop(target);
        }
        board.draw(target, CANVAS, here ? "to" : "from", since, now, s.lobbyFacts);
        if (s.picker != null && here) {
            s.picker.draw(target, CANVAS, now);
        }
    }
}
