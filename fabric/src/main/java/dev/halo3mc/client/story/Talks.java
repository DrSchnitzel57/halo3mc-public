package dev.halo3mc.client.story;

import dev.halo3mc.client.couch.Seats;
import dev.halo3mc.client.fx.FxPlace;
import dev.halo3mc.client.hud.HudFrontier;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.client.sound.Noises;
import dev.halo3mc.story.Script;
import dev.halo3mc.story.Talk;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * Has the talks of the story heard, one line after the other. A line whose sound nobody has made yet is read on the visor,
 * for as long as it would take to say it.
 */
public final class Talks {
    /** Where their sounds are. */
    private static final String FOLDER = "story/";
    /** Seconds between two lines. */
    private static final float BREATH = 0.35f;

    private record Next(Script.Line line, int by) {
    }

    private static final Deque<Next> COMING = new ArrayDeque<>();
    /** Whole talks that wait until the one before is over, and when they were to begin. */
    private static final Deque<Waiting> LATER = new ArrayDeque<>();
    private static final long STALE = 25_000_000_000L;

    private record Waiting(Talk talk, long since) {
    }

    /** Everybody on a couch is told of the same talk; it is said once, and everybody can read it. */
    private static Waiting newest;
    private static final long SAME = 3_000_000_000L;

    /**
     * What is being said, for the visor of whoever has not read it yet.
     *
     * @param until when it has been said
     */
    public record Said(int number, String who, String what, long until) {
    }

    private static Said said = new Said(0, "", "", 0L);

    /** The scene somebody watches just now, how many on this couch do, and what has been said of it. */
    private static UUID scene;
    private static int watching;
    /** How many of them have a picture by now, and since when each of them holds the button to get on. */
    private static int showing;
    private static double[] holds = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    private static Set<String> cued = new HashSet<>();

    /** Seconds until the next line, and whether there is a sound to wait for. */
    private static float rest;

    private Talks() {
    }

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(Talk.TYPE, (talk, context) -> {
            if (!(context.client().gui.screen() instanceof CutsceneScreen) && !again(talk)) begins(talk);
        });
        CutsceneScreen.register();
        ClientTickEvents.END_CLIENT_TICK.register(Talks::tick);
    }

    /** Whether somebody of the story speaks just now, or is about to go on. */
    public static boolean on() {
        return !COMING.isEmpty() || rest > BREATH;
    }

    /** Whether a sound is one of the story's. */
    public static boolean told(String path) {
        return path.contains(FOLDER);
    }

    /** Clears queued ambient chatter so a live cutscene's dialogue begins cleanly on tick 1. */
    public static void clearForCutscene() {
        COMING.clear();
        LATER.clear();
        rest = 0.0f;
        HaloSound.stopDialogue();
        HudFrontier.clearSubtitle();
    }

    /** How many lines have been said since the game began. */
    public static int count() {
        return said.number;
    }

    static void prepare(Script.Scene scene) {
        if (scene != null) for (var lines : scene.talks()) {
            for (var line : lines) Noises.prepare(FOLDER + line.file());
        }
    }

    /** Somebody begins to watch a scene: whatever else was being said ends, unless it is said in that scene. */
    static void opens(UUID session) {
        if (!session.equals(scene)) {
            scene = session;
            watching = 0;
            showing = 0;
            java.util.Arrays.fill(holds, Double.NaN);
            cued = new HashSet<>();
            clearForCutscene();
        } else {
            HudFrontier.clearSubtitle();
        }
        watching++;
    }

    /** Somebody sees it now. As soon as everybody on the couch does, one of them has the whole window. */
    static void shows(UUID session) {
        if (session.equals(scene)) {
            showing++;
        }
    }

    static void holds(UUID session, double since) {
        if (session.equals(scene) && Seats.turn() < holds.length) {
            holds[Seats.turn()] = since;
        }
    }

    /** Since when somebody here has been holding the button to get on, or no number. */
    static double held() {
        double first = Double.NaN;
        for (double since : holds) {
            if (Double.isNaN(first) || since < first) {
                first = since;
            }
        }
        return first;
    }

    /** Somebody has seen enough; the last one ends what is being said. */
    static void closes(UUID session, boolean shown) {
        HudFrontier.clearSubtitle();
        if (session.equals(scene) && shown) {
            showing--;
        }
        if (session.equals(scene) && --watching <= 0) {
            scene = null;
            clearForCutscene();
        }
    }

    /** Several on a couch see the same scene, each on his own screen; it is said once. */
    static void cue(UUID session, Script.Scene told, int talk, int focus) {
        if (session.equals(scene) && !cued.add(told.name() + talk)) {
            return;
        }
        cue(told, talk, focus);
    }

    static void cue(Script.Scene scene, int talk, int focus) {
        int[] speakers = scene.talks().get(talk).stream()
                .mapToInt(line -> line.who().equals("corner") ? focus : Talk.NOBODY).toArray();
        begins(new Talk(scene.name(), talk, speakers));
    }

    private static boolean again(Talk talk) {
        long now = System.nanoTime();
        boolean same = Seats.couch() && newest != null && now - newest.since < SAME
                && newest.talk.scene().equals(talk.scene()) && newest.talk.talk() == talk.talk();
        newest = new Waiting(talk, now);
        return same;
    }

    private static void begins(Talk talk) {
        // Nobody is talked over: what comes in the middle of something waits for its end.
        if (on()) {
            if (LATER.size() < 3) {
                LATER.add(new Waiting(talk, System.nanoTime()));
            }
            return;
        }
        Script.Scene scene = Script.scene(talk.scene());
        if (scene == null || talk.talk() >= scene.talks().size()) {
            return;
        }
        COMING.clear();
        var lines = scene.talks().get(talk.talk());
        for (int i = 0; i < lines.size() && i < talk.by().length; i++) {
            if (talk.by()[i] != Talk.LEFT_OUT) {
                COMING.add(new Next(lines.get(i), talk.by()[i]));
                Noises.prepare(FOLDER + lines.get(i).file());
            }
        }
        rest = 0.0f;
    }

    private static void tick(Minecraft mc) {
        if (Seats.first()) {
            Seats.oneScreen(scene != null && Seats.several() && watching >= Seats.size() && showing >= Seats.size());
            goOn(mc);
        }
        HudFrontier.reads(said);
    }

    private static void goOn(Minecraft mc) {
        if (mc.level == null) {
            COMING.clear();
            LATER.clear();
            rest = 0.0f;
            return;
        }
        if (mc.isPaused() || (rest = Math.max(0.0f, rest - 0.05f)) > 0.0f) {
            return;
        }
        if (COMING.isEmpty()) {
            for (Waiting w = LATER.poll(); w != null; w = LATER.poll()) {
                if (System.nanoTime() - w.since < STALE) {
                    begins(w.talk);
                    break;
                }
            }
            return;
        }
        Next next = COMING.peek();
        String path = FOLDER + next.line.file();
        Boolean spoken = HaloSound.there(path);
        if (spoken == null) {
            return; // it is being read
        }
        COMING.poll();
        float seconds = next.line.seconds();
        if (spoken) {
            seconds = Math.max(0.4f, HaloSound.seconds(path));
            dev.halo3mc.client.film.act.InPlay.says(next.by, dev.halo3mc.client.sound.Lips.own(next.line.file()), next.line.says(), seconds, dev.halo3mc.client.render3d.HaloAnimClock.frameSeconds(mc));
            Entity from = next.by < 0 ? null : mc.level.getEntity(next.by);
            switch (next.line.who()) {
                case "chief", "cortana" -> HaloSound.play(path, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, 0);
                case "adeyemi" -> HaloSound.play(Noises.RADIO + path, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, 0);
                case "corner" -> HaloSound.play(Noises.MACHINE + path, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, 0);
                case "arbiter", "gorvane" -> HaloSound.play(path, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, 0);
                default -> {
                    FxPlace place = from == null ? HaloSound.at(0.0, 0.0, 0.0) : HaloSound.at(from.getX(), from.getEyeY(), from.getZ());
                    HaloSound.play(path, place, 1.0f, from == null, next.by);
                }
            }
        }
        // Who speaks, and what he says, can always be read: guns are loud.
        said = new Said(said.number + 1, Script.name(next.line.who()), next.line.says(), System.nanoTime() + (long) (seconds * 1.0e9f));
        rest = seconds + BREATH + next.line.rest();
    }
}
