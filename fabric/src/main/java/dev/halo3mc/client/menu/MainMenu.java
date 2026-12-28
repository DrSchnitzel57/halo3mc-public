package dev.halo3mc.client.menu;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.halo3mc.client.match.LobbyWorld;
import dev.halo3mc.client.hud.HudCanvas;
import dev.halo3mc.client.sound.HaloSound;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlainTextButton;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * Halo 3's main menu in the place of Minecraft's title screen. Every button that screen has, its own and those other
 * mods put there, becomes a row of Halo's list and does what it always did.
 */
public final class MainMenu {
    private static final float STEP = 25.0f;
    /** The line of small words under the panel, and what is left between two of them. */
    private static final float LEGEND = 565.0f, GAP = 26.0f;

    /** One row of the list, or one of the small words below it. */
    private static final class Entry extends AbstractButton {
        final AbstractWidget of;
        final Runnable act;
        final boolean small;
        final String words;
        /** Something about it that is said in the place of the version while it is chosen. */
        final String about;
        float x;
        float y;
        long left;

        Entry(Component label, String words, String about, AbstractWidget of, Runnable act, boolean small) {
            super(0, 0, 10, 10, label);
            this.words = words;
            this.about = about;
            this.of = of;
            this.act = act;
            this.small = small;
        }

        /** Takes the place its words are drawn at. */
        void settle(float x, float y, float wide, float high, float scale) {
            this.x = x;
            this.y = y;
            setRectangle(Math.max(1, Math.round(wide * scale)), Math.max(1, Math.round(high * scale)), Math.round(x * scale), Math.round(y * scale));
        }

        boolean open() {
            return of == null || of.active;
        }

        @Override
        public void onPress(InputWithModifiers how) {
            if (act != null) {
                act.run();
            } else if (of instanceof AbstractButton b && b.active) {
                b.onPress(how);
            }
        }

        @Override
        public void playDownSound(SoundManager manager) {
            HaloSound.ui(Board.sound(open() ? "button a" : "error sound"));
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor gui, int mouseX, int mouseY, float part) {
            // The board shows it.
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }

    private static final HudCanvas CANVAS = new HudCanvas();
    private static TitleScreen screen;
    private static List<Entry> rows = List.of();
    private static List<Entry> small = List.of();
    private static Entry chosen;
    private static long opened;
    private static long left;
    private static int mouse;

    private MainMenu() {
    }

    /** Whether Halo's own menu can be shown. */
    public static boolean ready() {
        return Board.of("main") != null;
    }

    private static boolean is(AbstractWidget w, String key) {
        return w.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key);
    }

    /** Turns everything a title screen offers into Halo's list. */
    public static void dress(TitleScreen title, int width, int height) {
        Board board = Board.of("main");
        Minecraft mc = Minecraft.getInstance();
        if (board == null) {
            // Without Halo's files there is only the way to get them, under Minecraft's own buttons.
            Screens.getWidgets(title).add(Button.builder(Component.literal("Halo 3"), b -> Rules.open(title))
                    .bounds(width / 2 - 100, Math.min(height - 24, height / 4 + 48 + 72 + 12 + 24), 200, 20).build());
            return;
        }
        List<AbstractWidget> had = new ArrayList<>(Screens.getWidgets(title));
        List<Entry> first = new ArrayList<>();
        List<Entry> others = new ArrayList<>();
        List<Entry> words = new ArrayList<>();
        Entry options = null;
        Entry quit = null;
        Path last = lastWorld(mc);
        if (last != null && !mc.isDemo()) {
            String id = last.getFileName().toString();
            first.add(new Entry(Component.literal("Resume " + id), said(board, "resume_campaign", "RESUME SOLO GAME"), id, null,
                    () -> mc.createWorldOpenFlows().openWorld(id, () -> mc.gui.setScreen(new TitleScreen())), false));
        }
        if (!mc.isDemo()) {
            Path camp = dev.halo3mc.client.story.CampaignWorld.latestCampaignWorld(mc);
            first.add(new Entry(Component.literal("Survival Campaign"), "SURVIVAL CAMPAIGN",
                    camp != null ? "Continue or start a new Halo 3.5 campaign" : "Start a new Halo 3.5 survival world", null,
                    () -> mc.gui.setScreen(new dev.halo3mc.client.story.CampaignScreen(title)), false));
        }
        for (AbstractWidget w : had) {
            if (w instanceof PlainTextButton) {
                continue; // the notice in the corner stays as it is
            }
            if (!(w instanceof AbstractButton)) {
                continue;
            }
            Component label = w.getMessage();
            if (is(w, "menu.singleplayer")) {
                first.add(new Entry(label, "SINGLEPLAYER", "Ordinary Minecraft worlds", w, null, false));
            } else if (is(w, "menu.multiplayer")) {
                first.add(new Entry(label, said(board, "matchmaking", "MATCHMAKING"), "Servers and friends", w, null, false));
                first.add(new Entry(Component.literal("Custom games"), said(board, "multiplayer", "CUSTOM GAMES"), "Matches on Halo's own maps", null,
                        () -> LobbyWorld.open(title), false));
            } else if (is(w, "menu.options")) {
                options = new Entry(label, "SETTINGS", "", w, null, false);
            } else if (is(w, "menu.quit")) {
                quit = new Entry(label, "QUIT", "", w, null, false);
            } else if (w instanceof SpriteIconButton || w.getWidth() < 40) {
                words.add(new Entry(label, shorter(label.getString()), "", w, null, true));
            } else {
                others.add(new Entry(label, label.getString().toUpperCase(Locale.ROOT), "", w, null, false));
            }
            w.visible = false;
        }
        first.addAll(others);
        first.add(new Entry(Component.literal("Halo settings"), "HALO SETTINGS", "How Halo and Minecraft mix", null, () -> Rules.open(title), false));
        if (options != null) {
            first.add(options);
        }
        if (quit != null) {
            first.add(quit);
        }
        rows = first;
        small = words;
        place(board, width, height);
        Screens.getWidgets(title).addAll(rows);
        Screens.getWidgets(title).addAll(small);
        if (screen != title) {
            opened = 0;
            left = 0;
            chosen = null;
        }
        screen = title;
        // Another size of window makes the same rows again.
        Entry before = chosen;
        chosen = before == null ? null : rows.stream().filter(r -> r.words.equals(before.words)).findFirst().orElse(null);
        chosen = chosen == null ? rows.getFirst() : chosen;
        title.setFocused(chosen);
    }

    /** One word is enough for the small line. */
    private static String shorter(String label) {
        String s = label.replace("...", "").replace("\u2026", "").strip();
        int space = s.indexOf(' ');
        return space > 0 ? s.substring(0, space) : s;
    }

    private static String said(Board board, String id, String fallback) {
        String s = board.words(id);
        return s == null ? fallback : s;
    }

    private static Path lastWorld(Minecraft mc) {
        Path saves = mc.getLevelSource().getBaseDir();
        try (Stream<Path> all = Files.list(saves)) {
            // The world for matches has its own way in.
            return all.filter(p -> Files.isRegularFile(p.resolve("level.dat")) && !p.getFileName().toString().equals(LobbyWorld.ID)).max(java.util.Comparator.comparingLong(p -> changed(p.resolve("level.dat"))))
                    .orElse(null);
        } catch (IOException | java.io.UncheckedIOException e) {
            return null;
        }
    }

    private static long changed(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private static float[] corner = new float[2];

    /** Halo's list has six places; more rows go on upwards. */
    private static void place(Board board, int width, int height) {
        Board.Lines list = board.list("main_menu");
        float scale = height / Board.lines(width, height);
        corner = board.corner(list, width, height);
        for (int i = 0; i < rows.size(); i++) {
            Entry e = rows.get(i);
            float y = 100.0f - (rows.size() - 1 - i) * STEP - (i == 0 && !e.about.isEmpty() && e.of == null ? 7.0f : 0.0f);
            e.settle(corner[0] - 7.0f, corner[1] + y, 293.0f, STEP, scale);
        }
        float x = corner[0];
        for (Entry e : small) {
            float wide = new Board.Word(e.words, 0, 0, -1, "body_text", 0).wide();
            e.settle(x, corner[1] - 400.0f + LEGEND, wide, 22.0f, scale);
            x += wide + GAP;
        }
    }

    private static float higher() {
        return Math.max(0, rows.size() - 6) * STEP;
    }

    /** Which part of the scene belongs behind the screen that is open. */
    static void follow() {
        Screen s = Minecraft.getInstance().gui.screen();
        Stage.go(switch (s) {
            case SelectWorldScreen w -> Stage.Room.CAMPAIGN;
            case CreateWorldScreen w -> Stage.Room.CAMPAIGN;
            case JoinMultiplayerScreen w -> Stage.Room.MATCHMAKING;
            case ListScreen w -> Stage.Room.EDITOR;
            case null -> Stage.room();
            default -> s instanceof TitleScreen ? Stage.Room.MENU : Stage.room();
        });
    }

    private static final Board.Facts FACTS = new Board.Facts() {
        @Override
        public String words(Board.Piece p) {
            return switch (p.says) {
                case "version_number" -> chosen != null && !chosen.about.isEmpty() ? ""
                        : "Minecraft " + SharedConstants.getCurrentVersion().name();
                case "build_number" -> "";
                default -> null;
            };
        }

        @Override
        public boolean shows(Board.Piece p) {
            return !p.name.equals("bungie");
        }

        @Override
        public float raised(Board.Piece p) {
            return p.name.startsWith("channel") && p.box[1] < 400.0f ? higher() : 0.0f;
        }

        @Override
        public List<Board.Row> rows(Board.Lines list) {
            List<Board.Row> out = new ArrayList<>();
            long now = System.nanoTime();
            for (Entry e : rows) {
                out.add(new Board.Row(e.words, e == chosen, e.open(), e.left == 0 ? 100.0f : (now - e.left) / 1.0e9f,
                        e.x + 7.0f - corner[0], e.y - corner[1]));
            }
            return out;
        }
    };

    /** Draws the menu over its scene; for a moment longer when it has just been left. */
    static void paint(RenderTarget target) {
        Board board = Board.of("main");
        if (board == null || screen == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        boolean here = mc.gui.screen() == screen;
        if (here && left != 0) {
            left = 0;
            opened = now;
        }
        if (here && (opened == 0 || mc.gui.overlay() != null)) {
            opened = now;
        }
        if (!here && left == 0) {
            left = now;
        }
        float since = (now - (here ? opened : left)) / 1.0e9f;
        if (!here && since > 0.7f) {
            return;
        }
        if (here) {
            choose(mc);
        }
        board.draw(target, CANVAS, here ? "to" : "from", since, now / 1.0e9f % 3600.0f, FACTS);
        float share = here ? Math.clamp((since - 0.5f) * 4.0f, 0.0f, 1.0f) : Math.clamp(1.0f - since * 5.0f, 0.0f, 1.0f);
        if (share > 0.0f) {
            List<Board.Word> words = new ArrayList<>();
            if (chosen != null && !chosen.about.isEmpty()) {
                int argb = Board.colour("ice");
                words.add(new Board.Word(chosen.about, corner[0], corner[1] + 133.0f, -1.0f, "body_text",
                        Math.round((argb >>> 24) * share * 0.8f) << 24 | argb & 0xFFFFFF));
            }
            for (Entry e : small) {
                int argb = Board.colour(e == chosen ? "hilite" : "ice");
                words.add(new Board.Word(e.words, e.x, e.y, -1.0f, "body_text", Math.round((argb >>> 24) * share) << 24 | argb & 0xFFFFFF));
            }
            Board.say(target, CANVAS, words);
        }
    }

    private static void choose(Minecraft mc) {
        Entry next = screen.getFocused() instanceof Entry e ? e : null;
        int at = (int) mc.mouseHandler.xpos() * 31 + (int) mc.mouseHandler.ypos();
        if (at != mouse) {
            mouse = at;
            for (List<Entry> all : List.of(rows, small)) {
                for (Entry e : all) {
                    if (e.isHovered()) {
                        next = e;
                    }
                }
            }
        }
        if (next != null && next != chosen) {
            if (chosen != null) {
                chosen.left = System.nanoTime();
                HaloSound.ui(Board.sound("cursor sound up-down"));
            }
            chosen = next;
            screen.setFocused(next);
        }
    }
}
