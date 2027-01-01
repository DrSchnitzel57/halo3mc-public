package dev.halo3mc.client.sound;

import dev.halo3mc.client.menu.MainMenu;
import dev.halo3mc.mind.Mood;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;

/**
 * What Halo's music does when: nothing for minutes on end, something quiet while there is a world to walk through,
 * drums when it comes to a fight that deserves them, and the great pieces for the great battles. Every piece is one of
 * the campaign's own, with the beginnings, endings and heavier turns its levels use.
 */
public final class Score {
    private static final Map<String, String> LEVELS = Map.of("010", "010_jungle", "020", "020_base", "030", "030_outskirts", "040", "040_voi",
            "050", "050_floodvoi", "070", "070_waste", "100", "100_citadel", "110", "110_hc", "120", "120_halo");

    /** Which of the campaign's pieces go with what. */
    enum Part {
        /** Open land by day. */
        WALK("070_08 070_065 070_085 070_09 070_13 100_055 040_01 040_03 100_01 010_05 120_07 030_05 030_051 070_05 050_08 120_02 030_02"),
        /** Night, deep places, other worlds. */
        DARK("020_09 020_114 120_11 120_06 100_11 110_10 030_056 030_03 100_089 110_11 030_01 030_10 100_04 050_01"),
        /** Someone is about who has not seen him. */
        WARY("030_04 010_07 100_03 030_08 070_14 020_115 020_06 050_04"),
        EERIE("050_01 050_02 050_085 050_09 100_13 110_02 100_058 120_09"),
        FIGHT("010_02 010_04 010_065 010_06 010_08 020_04 020_08 020_11 020_13 030_02 030_06 030_055 040_05 040_06 040_16 070_02 070_086 070_10 100_05 100_059 100_08 100_12"),
        FLOOD("050_07 120_10 110_08 110_13 050_03 120_03 100_13"),
        BIG("070_06 040_12 100_06 100_09 120_15 050_03 040_08 030_06 070_10"),
        WON("040_13 020_105 070_08");

        final List<String> cues = new ArrayList<>();

        Part(String all) {
            for (String c : all.split(" ")) {
                cues.add(c);
            }
        }
    }

    static final String MENU = "sound/game_sfx/ui/main_menu_music/main_menu_music";
    static final String MENU_AIR = "sound/levels/riverworld/main_menu/the_world/the_world";
    /** Ticks of quiet between two pieces nobody asked for. */
    private static final int QUIET_LEAST = 20 * 110, QUIET_MOST = 20 * 330;
    /** How long a piece for walking goes on, and how long a fight's piece stays once it is over. */
    private static final int WALK_LEAST = 20 * 80, WALK_MOST = 20 * 210, LINGER = 20 * 7;
    /** After a piece for a fight, a small one has to do without for so long. */
    private static final int REST = 20 * 75;

    private static final Deque<String> LATELY = new ArrayDeque<>();
    private static final List<Piece> ENDING = new ArrayList<>();
    private static Piece playing;
    private static Part part;
    private static int until;
    private static int quiet = 20 * 12;
    private static int calmFor;
    private static int restFor;
    private static int hotFor;
    private static Mood.Kind mood = Mood.Kind.CALM;
    private static int heat;
    private static Piece menu;
    private static HaloSound.Going air;
    private static boolean off;
    private static String asked = "";
    private static boolean there;
    private static boolean cheered;

    private Score() {
    }

    /** What the server says it is like around the player. */
    public static void feel(Mood.Payload p) {
        mood = p.mood();
        heat = p.heat();
    }

    /** What the scripts of a level have playing, the latest last. */
    private static final Deque<String> TOLD = new ArrayDeque<>();

    /** Has a piece start or end because the scripts of a level say so. */
    public static void tell(String path, boolean plays) {
        TOLD.remove(path);
        if (plays) {
            TOLD.addLast(path);
        }
    }

    /** Whether the music is left to the scripts of a level. */
    private static boolean told(Minecraft mc) {
        String map = dev.halo3mc.arena.Arenas.mapOf(mc.level);
        if (map == null || !dev.halo3mc.arena.Arenas.LEVELS.containsKey(map)) {
            TOLD.clear();
            return false;
        }
        String want = TOLD.peekLast();
        if (playing != null && !playing.path.equals(want)) {
            end();
        }
        if (want != null && playing == null) {
            playing = new Piece(want, SoundSource.MUSIC, 0.0f);
            part = Part.WARY;
        }
        if (playing != null && !playing.tick()) {
            TOLD.remove(playing.path);
            playing = null;
        }
        return true;
    }

    static Mood.Kind mood() {
        return mood;
    }

    static String path(String cue) {
        return "levels/solo/" + LEVELS.get(cue.substring(0, 3)) + "/music/" + cue.substring(0, 3) + "_music_" + cue.substring(4);
    }

    // ------------------------------------------------------------------ asking for it

    /** Everything that can be asked for by name. */
    public static List<String> names() {
        List<String> out = new ArrayList<>(List.of("auto", "off"));
        for (Part p : Part.values()) {
            out.add(p.name().toLowerCase(Locale.ROOT));
        }
        for (Part p : Part.values()) {
            p.cues.stream().filter(c -> !out.contains(c)).forEach(out::add);
        }
        return out;
    }

    /** Plays something now, or leaves it to itself again; false when there is no such thing. */
    public static boolean ask(String name) {
        switch (name) {
            case "auto" -> {
                off = false;
                asked = "";
            }
            case "off" -> {
                off = true;
                asked = "";
                end();
            }
            default -> {
                Part p = java.util.Arrays.stream(Part.values()).filter(x -> x.name().equalsIgnoreCase(name)).findFirst().orElse(null);
                String cue = p != null ? pick(p) : java.util.Arrays.stream(Part.values()).anyMatch(x -> x.cues.contains(name)) ? name : null;
                if (cue == null) {
                    return false;
                }
                off = false;
                asked = cue;
                end();
                start(p == null ? Part.WALK : p, cue);
            }
        }
        return true;
    }

    /** What is playing, for whoever wants to know. */
    public static String now() {
        return playing == null ? "nothing, " + quiet / 20 + " s of quiet left" : part.name().toLowerCase(Locale.ROOT) + " " + playing.path;
    }

    // ------------------------------------------------------------------ playing

    private static String pick(Part p) {
        List<String> open = new ArrayList<>(p.cues);
        open.removeAll(LATELY);
        List<String> from = open.isEmpty() ? p.cues : open;
        return from.get(ThreadLocalRandom.current().nextInt(from.size()));
    }

    private static void start(Part p, String cue) {
        playing = new Piece(path(cue), SoundSource.MUSIC, p == Part.WALK || p == Part.DARK ? 2.0f : 0.0f);
        part = p;
        calmFor = 0;
        until = between(WALK_LEAST, WALK_MOST);
        LATELY.addLast(cue);
        while (LATELY.size() > 7) {
            LATELY.removeFirst();
        }
    }

    private static int between(int least, int most) {
        return ThreadLocalRandom.current().nextInt(least, most + 1);
    }

    private static void end() {
        if (playing != null) {
            playing.leave();
            ENDING.add(playing);
            if (part == Part.FIGHT || part == Part.FLOOD || part == Part.BIG) {
                restFor = REST;
            }
            playing = null;
            quiet = between(QUIET_LEAST, QUIET_MOST);
        }
    }

    /** Which pieces go with how things are; null when nothing more is called for than quiet. */
    private static Part called() {
        return switch (mood) {
            case BIG -> Part.BIG;
            case WON -> Part.WON;
            case FIGHT -> Part.FIGHT;
            case FLOOD -> Part.FLOOD;
            case EERIE -> Part.EERIE;
            case WARY -> Part.WARY;
            case CALM -> null;
        };
    }

    private static boolean loud(Part p) {
        return p == Part.FIGHT || p == Part.FLOOD || p == Part.BIG;
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        for (Iterator<Piece> it = ENDING.iterator(); it.hasNext(); ) {
            if (!it.next().tick()) {
                it.remove();
            }
        }
        if (!MainMenu.ready()) {
            return; // no files of Halo's: Minecraft's own music has it
        }
        if (!off) {
            mc.getMusicManager().stopPlaying();
        }
        if (mc.level == null) {
            outside();
            return;
        }
        if (menu != null) {
            leave(menu);
            if (air != null) {
                air.stop();
            }
            menu = null;
            air = null;
        }
        if (!there) {
            there = true;
            mood = Mood.Kind.CALM;
            heat = 0;
            quiet = between(20 * 8, 20 * 40);
        }
        if (mc.isPaused() || off) {
            return;
        }
        if (dev.halo3mc.client.film.Film.now() != null || dev.halo3mc.client.story.FallView.falls()) {
            // A film brings its own music, and what is heard in a falling ship is the ship.
            end();
            quiet = Math.max(quiet, 20 * 25);
            return;
        }
        if (told(mc)) {
            return;
        }
        if (playing != null && !playing.tick()) {
            playing = null;
            asked = "";
            quiet = between(QUIET_LEAST, QUIET_MOST);
        }
        if (!asked.isEmpty()) {
            return;
        }
        inside(mc);
    }

    private static void leave(Piece p) {
        if (p != null) {
            p.leave();
            ENDING.add(p);
        }
    }

    private static void outside() {
        if (there) {
            there = false;
            end();
            asked = "";
        }
        if (menu == null) {
            menu = new Piece(MENU, SoundSource.MUSIC, -2.0f);
        }
        if (!menu.tick()) {
            menu = null;
        }
        if (air == null && menu != null && menu.sounds()) {
            air = HaloSound.loop(MENU_AIR, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, 0);
        }
    }

    private static void inside(Minecraft mc) {
        restFor = Math.max(0, restFor - 1);
        Part want = called();
        want = want == null && dev.halo3mc.client.story.FallView.buried() ? Part.DARK : want;
        hotFor = want != null && loud(want) ? hotFor + 1 : 0;
        cheered &= want == Part.WON;
        if (playing != null) {
            if (loud(part)) {
                playing.heavy(heat >= 6 || part == Part.BIG && heat >= 4);
                boolean outgrown = want == Part.BIG && part != Part.BIG && hotFor > 40;
                calmFor = want != null && loud(want) ? 0 : calmFor + 1;
                if (outgrown || calmFor > LINGER || want == Part.WON) {
                    end();
                    quiet = outgrown || want == Part.WON ? 10 : quiet;
                }
            } else {
                boolean over = part == Part.WARY || part == Part.EERIE ? want != part && ++calmFor > 20 * 15 : part != Part.WON && --until <= 0;
                boolean broken = want != null && loud(want) && deserves(want);
                if (over || broken || part == Part.WON && --until <= 0) {
                    end();
                    quiet = broken ? 10 : quiet;
                }
            }
            return;
        }
        quiet = Math.max(0, quiet - 1);
        if (want != null && (loud(want) ? deserves(want) : want == Part.WON && !cheered)) {
            cheered = want == Part.WON;
            start(want, pick(want));
            return;
        }
        if (want == Part.WARY || want == Part.EERIE || want == Part.DARK) {
            // What lies ahead may be heard a good deal sooner than the quiet would be over.
            quiet = Math.min(quiet, 20 * 25);
        }
        if (quiet <= 0) {
            Part p = want != null && !loud(want) ? want : dark(mc) ? Part.DARK : Part.WALK;
            start(p, pick(p));
        }
    }

    /** Not every scuffle is worth a drum. */
    private static boolean deserves(Part want) {
        if (want == Part.BIG) {
            return hotFor > 20;
        }
        return hotFor > (heat >= 5 ? 20 : 60) && (restFor <= 0 || heat >= 6) && heat >= 2;
    }

    private static boolean dark(Minecraft mc) {
        if (mc.player == null) {
            return false;
        }
        var pos = mc.player.blockPosition();
        long time = mc.level.getOverworldClockTime() % 24000L;
        return !mc.level.dimensionType().hasSkyLight() || time > 13000L && time < 23000L
                || !mc.level.canSeeSky(pos) && pos.getY() < mc.level.getSeaLevel() - 8;
    }

    /** The sound engine starts over. */
    public static void clear() {
        for (Piece p : ENDING) {
            p.stop();
        }
        ENDING.clear();
        for (Piece p : new Piece[] {playing, menu}) {
            if (p != null) {
                p.stop();
            }
        }
        playing = null;
        menu = null;
        air = null;
    }
}
