package dev.halo3mc.client.match;

import dev.halo3mc.client.hud.HudMatch;
import dev.halo3mc.client.hud.HudWords;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.match.Lobby;
import dev.halo3mc.match.MatchFile;
import dev.halo3mc.match.MatchNet;
import dev.halo3mc.match.MatchView;
import dev.halo3mc.match.MatchView.Chair;
import dev.halo3mc.match.Setup;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;

/** What this player's game knows about the match he is in and the lobby he sits in. */
public final class MatchClient {
    private static MatchView view;
    private static Lobby.View lobby;
    private static long seenAt;
    /** Ticks for which the map of a match that has not begun has stood before his eyes. */
    private static int sees;
    private static int slot;

    private MatchClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(MatchNet.State.TYPE, (m, context) -> take(m.view().orElse(null)));
        ClientPlayNetworking.registerGlobalReceiver(MatchNet.Happens.TYPE, (m, context) -> happens(m));
        ClientPlayNetworking.registerGlobalReceiver(MatchNet.Land.TYPE, (m, context) -> dev.halo3mc.client.hud.HudRoyale.land(m.chart()));
        ClientPlayNetworking.registerGlobalReceiver(MatchNet.Took.TYPE, (m, context) -> { });
        ClientPlayNetworking.registerGlobalReceiver(Lobby.View.TYPE, (m, context) -> {
            lobby = m.named();
            if (m.opens() && !(context.client().gui.screen() instanceof LobbyScreen)) {
                context.client().gui.setScreen(new LobbyScreen());
            }
        });
        dev.halo3mc.client.Farewell.when(handler -> {
            view = null;
            lobby = null;
            Announcer.clear();
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (LobbyWorld.here()) {
                act("enter", "");
                client.execute(() -> LobbyWorld.open(net.minecraft.server.MinecraftServer.MultiplayerScope.LAN));
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(MatchClient::tick);
    }

    private static void take(MatchView now) {
        MatchView before = view;
        view = now;
        seenAt = System.nanoTime();
        if (now != null && before == null && Minecraft.getInstance().gui.screen() instanceof LobbyScreen lobby) {
            lobby.onClose();
        }
        if (now != null && (before == null || before.stage() != now.stage()) && now.stage() == 3) {
            HudMatch.results(true);
        } else if (now == null || now.stage() == 1 && before != null && before.stage() != 1) {
            HudMatch.results(false);
        }
        if (now == null) {
            HudMatch.clear();
            dev.halo3mc.client.hud.HudRoyale.clear();
            Announcer.clear();
        }
    }

    // ------------------------------------------------------------------ what happens

    /** Tells the player in Halo's own words, with its own voice, what has just happened. */
    private static void happens(MatchNet.Happens h) {
        MatchFile file = MatchFile.get();
        if (file == null || view == null) {
            return;
        }
        Chair me = view.mine(), cause = chair(h.cause()), effect = chair(h.effect());
        MatchFile.Row row = null;
        for (String kind : new String[] {"flavor", h.kind(), "general"}) {
            row = row == null ? row(file, kind, h.what(), me, cause, effect) : row;
        }
        if (row == null) {
            own(h.what(), h.number(), cause);
            return;
        }
        if (!row.medal().isEmpty()) {
            HudMatch.medal(row.medal());
        }
        // Some medals have their words in another place.
        MatchFile.Row more = row.text().isEmpty() && !row.medal().isEmpty() ? row(file, "general", h.what(), me, cause, effect) : null;
        String text = more == null ? row.text() : more.text();
        if (!text.isEmpty()) {
            String words = file.words.getOrDefault(text, text);
            HudWords.news(fill(words, cause, effect).replace("#territory_number", String.valueOf(h.number())));
        }
        if (!row.sound().isEmpty()) {
            Announcer.say(row.sound());
        }
    }

    /** Whoever did it is told first, then whomever it was done to, then their teams, then all the rest. */
    private static MatchFile.Row row(MatchFile file, String kind, String what, Chair me, Chair cause, Chair effect) {
        for (String to : new String[] {"cause player", "effect player", "cause team", "effect team", "all"}) {
            boolean fits = switch (to) {
                case "cause player" -> cause != null && cause == me;
                case "effect player" -> effect != null && effect == me;
                case "cause team" -> cause != null && view.friend(cause, me);
                case "effect team" -> effect != null && view.friend(effect, me);
                default -> true;
            };
            for (MatchFile.Row r : fits ? file.events.getOrDefault(kind, List.of()) : List.<MatchFile.Row>of()) {
                if (r.what().equals(what) && r.to().equals(to)) {
                    return r;
                }
            }
        }
        return null;
    }

    /** What Halo 3 has no words for: its own Firefight came later. */
    private static void own(String what, int number, Chair cause) {
        String say = switch (what) {
            case "wave" -> view.note();
            case "set over" -> "Set complete. Two more lives.";
            case "siege won" -> "You held out.";
            case "ring closes" -> "The ring is closing.";
            case "ring set" -> number >= 5 ? "The ring closes one last time soon." : "The ring stands still. The next one is on your map.";
            case "supply drop" -> "Supply drop on its way. It is on your map.";
            case "friend back" -> cause == null ? "" : cause == view.mine() ? "They got you back." : cause.name() + " is on his way back.";
            case "squad out" -> cause != null && view.friend(cause, view.mine()) ? "You came in " + place(number) + "." : "";
            default -> "";
        };
        HudWords.news(say);
    }

    /** 1st, 2nd and so on. */
    public static String place(int n) {
        return n + (n % 100 / 10 == 1 ? "th" : n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th");
    }

    private static String fill(String words, Chair cause, Chair effect) {
        String c = cause == null ? "Nobody" : cause.name(), e = effect == null ? "somebody" : effect.name();
        return words.replace("#cause_player", c).replace("#effect_player", e).replace("#cause_team", team(cause)).replace("#effect_team", team(effect));
    }

    static final String[] TEAMS = {"Red Team", "Blue Team", "Green Team", "Orange Team"};

    public static String name(int team) {
        return team >= 0 && team < TEAMS.length ? TEAMS[team] : "";
    }

    static String team(Chair c) {
        return c == null ? "" : c.team() >= 0 && c.team() < TEAMS.length ? TEAMS[c.team()] : c.name();
    }

    // ------------------------------------------------------------------ who is who

    /** The match, or null when he is in none. */
    public static MatchView view() {
        return view;
    }

    /** Whether he has a place in a match. */
    public static boolean plays() {
        return view != null && view.me() >= 0;
    }

    /** Whether the current match uses full Survival hotbar &amp; HUD instead of Halo's 2-gun cap. */
    public static boolean survivalInventory() {
        return view != null && view.me() >= 0 && view.survival();
    }

    public static Lobby.View lobby() {
        return lobby;
    }

    /** Seconds since the server last said how it stands. */
    public static float since() {
        return (System.nanoTime() - seenAt) / 1.0e9f;
    }

    private static Chair chair(int seat) {
        return view == null || seat < 0 || seat >= view.chairs().size() ? null : view.chairs().get(seat);
    }

    /** Somebody's place in the match, by the number of his body; null when he has none. */
    public static Chair of(int entity) {
        if (view != null && entity >= 0) {
            for (Chair c : view.chairs()) {
                if (c.entity() == entity) {
                    return c;
                }
            }
        }
        return null;
    }

    /** Whether somebody is an enemy in this match; null when it does not say. */
    public static Boolean foe(Entity e) {
        Chair c = of(e.getId()), me = view == null ? null : view.mine();
        return c == null || me == null ? null : !view.friend(c, me);
    }

    /** Whose colours somebody wears; less than 0 for his own. */
    public static int paint(int entity) {
        Chair c = of(entity);
        return c == null ? -1 : c.colour();
    }

    public static int paint(Player p) {
        return paint(p.getId());
    }

    /** The colours of the flag somebody carries: those of whomever he took it from. */
    public static int burden(int entity) {
        Chair c = of(entity);
        return c == null || view == null || !view.kind().equals("ctf") || c.team() < 0 ? -1 : c.team() == 0 ? 1 : 0;
    }

    public static int burden(Player p) {
        return p.getMainHandItem().is(HaloWeapons.get("flag")) ? burden(p.getId()) : -1;
    }

    /** Whether he is waiting to come back. */
    public static boolean out() {
        MatchView v = view;
        return v != null && v.me() >= 0 && !v.mine().alive();
    }

    // ------------------------------------------------------------------ every tick

    private static void tick(Minecraft mc) {
        Announcer.tick();
        dev.halo3mc.client.sound.PodWind.tick(mc);
        DeathCamera.hold(mc);
        Curtain.tick(mc);
        boolean there = view != null && view.stage() == 0 && mc.level != null && mc.gui.overlay() == null && (!dev.halo3mc.client.map.Maps.entering() || dev.halo3mc.client.map.Maps.there())
                && dev.halo3mc.client.menu.Loading.black() <= 0.0f && !(mc.gui.screen() instanceof net.minecraft.client.gui.screens.LevelLoadingScreen);
        sees = there ? sees + 1 : 0;
        if (sees == 8) {
            ask("sees");
        }
        LocalPlayer p = mc.player;
        if (p == null || view == null || view.mine() == null || !view.mine().alive() || p.isSpectator() || view.survival()) {
            return;
        }
        // Only the first places of the bar are in use: whoever turns the wheel goes from gun to gun.
        Inventory bag = p.getInventory();
        int now = bag.getSelectedSlot();
        if (now != slot && bag.getItem(now).isEmpty()) {
            int step = Math.floorMod(now - slot, 9) <= 4 ? 1 : -1;
            int to = slot;
            for (int i = 0; i < 9; i++) {
                to = Math.floorMod(to + step, 9);
                if (!bag.getItem(to).isEmpty()) {
                    break;
                }
            }
            bag.setSelectedSlot(to);
            now = to;
        }
        slot = now;
    }

    // ------------------------------------------------------------------ what he wants

    static void act(String what, String name) {
        act(what, name, lobby == null ? Setup.USUAL : lobby.setup());
    }

    static void act(String what, String name, Setup setup) {
        if (Minecraft.getInstance().getConnection() != null && ClientPlayNetworking.canSend(Lobby.Act.TYPE)) {
            ClientPlayNetworking.send(new Lobby.Act(what, name, setup));
        }
    }

    public static void ask(String what) {
        if (ClientPlayNetworking.canSend(MatchNet.Ask.TYPE)) {
            ClientPlayNetworking.send(new MatchNet.Ask(what));
        }
    }
}
