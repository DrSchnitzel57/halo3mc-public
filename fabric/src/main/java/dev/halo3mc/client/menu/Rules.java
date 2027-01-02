package dev.halo3mc.client.menu;

import dev.halo3mc.client.hud.SkullNews;
import dev.halo3mc.combat.Skulls;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.HaloNetworking;
import dev.halo3mc.HaloNetworking.SettingsPayload;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.HaloSettings.Mode;
import dev.halo3mc.HaloSettings.Rule;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.RemoteSettings;
import dev.halo3mc.client.menu.Picker.Choice;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** HALO SETTINGS: how Halo and Minecraft mix, and who you are in it. */
public final class Rules {
    private Rules() {
    }

    public static void open(Screen before) {
        Minecraft.getInstance().gui.setScreen(Board.of("main") == null ? new Without(before) : new ListScreen("HALO SETTINGS", Rules::all, true, before));
    }

    private static List<Choice> all() {
        Minecraft mc = Minecraft.getInstance();
        var line = mc.getConnection();
        boolean theirs = line != null && !line.getConnection().isMemoryConnection();
        SettingsPayload says = theirs ? RemoteSettings.INSTANCE.forConnection(line) : null;
        String whose = theirs ? "\n\nThis server decides that." : "";
        List<Choice> out = new ArrayList<>();
        if (mc.player != null) {
            var who = HaloSpartanMode.who(mc.player);
            out.add(new Choice("Who you are", "All are as strong as each other. Everybody is the Chief until he chooses. In the campaign nobody is the Arbiter: the story needs him.",
                    -1, false, java.util.stream.Stream.of(HaloSpartanMode.Appearance.values()).map(a -> Choice.of(a.title(), a == who,
                    () -> mc.player.connection.sendCommand("halo3 spartan species " + a.id()))).toList(), null));
        }
        if (dev.halo3mc.client.input.Gamepad.connected()) {
            out.add(new Choice("Controller", "How fast it turns, and what each button does.", -1, false, List.of(), () -> PadRules.open(mc.gui.screen())));
        }
        if (mc.player != null) {
            out.add(new Choice("Skulls", "Thirteen of them lie about in the world, high up, where somebody has to climb. Each changes how the fights go.", -1, false, List.of(), () -> skulls(mc.gui.screen())));
        }
        out.add(new Choice("Halo's light", "Halo's sun on ordinary worlds: long soft shadows, warm light, and a little glow on what is bright. A shader pack of your own goes before it.", -1, false, List.of(
                Choice.of("On", dev.halo3mc.client.Looks.daylight(), () -> dev.halo3mc.client.Looks.daylight(true)),
                Choice.of("Off", !dev.halo3mc.client.Looks.daylight(), () -> dev.halo3mc.client.Looks.daylight(false))), null));
        out.add(new Choice("Button hints", "A short line the first time a button would help you, and then never again.", -1, false, List.of(
                Choice.of("On", dev.halo3mc.client.hud.Hints.on(), () -> dev.halo3mc.client.hud.Hints.on(true)),
                Choice.of("Off", !dev.halo3mc.client.hud.Hints.on(), () -> dev.halo3mc.client.hud.Hints.on(false)),
                Choice.of("Show them all again", false, dev.halo3mc.client.hud.Hints::again)), null));
        for (Rule rule : Rule.values()) {
            boolean on = theirs ? says != null && says.is(rule) : HaloSettings.is(rule);
            out.add(new Choice(rule.title, rule.about + whose, -1, false, List.of(either("On", on, theirs, () -> HaloSettings.set(rule, true)),
                    either("Off", !on, theirs, () -> HaloSettings.set(rule, false))), null));
            if (rule == Rule.COMBAT_TERRAIN) {
                Mode mode = theirs ? Mode.parse(says == null ? null : says.destruction()) : HaloSettings.destruction();
                out.add(new Choice("What breaks", "Everything, or only glass, leaves, plants and lamps, so that whatever is built stays whole." + whose, -1, false, List.of(
                        either("Everything", mode == Mode.FULL, theirs, () -> HaloSettings.setDestruction(Mode.FULL)),
                        either("Only what is fragile", mode == Mode.SOFT_ONLY, theirs, () -> HaloSettings.setDestruction(Mode.SOFT_ONLY))), null));
            }
        }
        return out;
    }

    /** SKULLS: which are found, which are on, and where the others may be. */
    private static void skulls(Screen before) {
        Minecraft.getInstance().gui.setScreen(new ListScreen("SKULLS", () -> {
            List<Choice> out = new ArrayList<>();
            for (Skulls.Skull s : Skulls.Skull.values()) {
                boolean has = SkullNews.found(s), on = SkullNews.turned(s);
                Runnable turn = () -> Minecraft.getInstance().player.connection.sendCommand("halo3 skull " + s.id() + (on ? " off" : " on"));
                out.add(new Choice(has ? s.title : "Not found yet", has ? s.about : s.where, -1, false, has ? List.of(Choice.of("On", on, on ? null : turn), Choice.of("Off", !on, on ? turn : null)) : List.of(), null));
            }
            return out;
        }, true, before));
    }

    private static Choice either(String words, boolean on, boolean theirs, Runnable act) {
        return Choice.of(words, on, theirs ? null : () -> {
            act.run();
            var server = Minecraft.getInstance().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> HaloNetworking.syncSettings(server.overworld()));
            }
        });
    }

    /** What there is to see while Halo's own files are missing. */
    private static final class Without extends Screen {
        private static final String[] WORDS = {"Halo 3 for Minecraft brings nothing of Halo's along.", "Every model, picture, sound and motion comes from your own copy of the game,",
                "and none has been found yet.", "", "Run halo3mc Setup (or see README.md) to convert your Steam H3EK + MCC files.", "Choose just the maps and levels you want — takes a few minutes, once."};
        private final Screen before;

        private Without(Screen before) {
            super(Component.literal("Halo's files"));
            this.before = before;
        }

        @Override
        protected void init() {
            addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(width / 2 - 100, height / 2 + 60, 200, 20).build());
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor gui) {
            super.extractRenderState(gui);
            gui.centeredText(font, title, width / 2, height / 2 - 70, 0xFFFFFFFF);
            for (int i = 0; i < WORDS.length; i++) {
                gui.centeredText(font, Component.literal(HaloFiles.present() && i == 2 ? "and what has been made of it is too old for this version." : WORDS[i]), width / 2, height / 2 - 40 + i * 12, 0xFFCCCCCC);
            }
        }

        @Override
        public void onClose() {
            minecraft.gui.setScreen(before);
        }
    }
}
