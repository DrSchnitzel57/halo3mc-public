package dev.halo3mc.client.story;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arms.Arms.Jolt;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.arms.Jolts;
import dev.halo3mc.client.fx.FxHost;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.fx.FxPlace;
import dev.halo3mc.client.fx.FxWorld;
import dev.halo3mc.client.hud.HudFrontier;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.sky.HaloSky;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.story.Fall.Stage;
import dev.halo3mc.story.Blink;
import dev.halo3mc.story.Fall;
import dev.halo3mc.story.FallMessage;
import dev.halo3mc.story.FallReady;
import dev.halo3mc.story.Wreck;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** The falling ship as one sees, hears and feels it in there; {@link Fall} says how far it has come. */
public final class FallView {
    private static final String TORN = "film:halo3mc/torn/torn_", TUBE = "film:objects/cinematics/cryotube/cryotube",
            RACK = "film:objects/cinematics/human/gun_rack/gun_rack", BEAM = "film:objects/cinematics/human/frigate/frigate_debris/high_res/high_debris_b/high_debris_b",
            RIFLE = "film:objects/weapons/rifle/assault_rifle/assault_rifle", MOVES = "objects/cinematics/cryotube/cinematics/letterboxes/130lc_epilogue/130lc_epilogue",
            LAMP = "cinematics/ubercam_exports/130lc_epilogue/lights/space_bounce.light",
            FIRE = "levels/solo/050_floodvoi/fx/fire/fire_medium/fire_medium", SPARKS = "levels/solo/010_jungle/fx/sparks/sparks_medium/sparks_medium",
            STEAM = "levels/solo/010_jungle/fx/steam_burnoff/steam_burnoff_wall_small/steam_burnoff_wall_small",
            BLAST = "levels/solo/020_base/fx/shaft_explosion/shaft_explosion";
    private static final String RUMBLE = "sound/levels/110_hc/hc_escape_rumble/hc_escape_rumble", ALARM = "sound/device_machines/hc_reactor_pylons/hc_alarm",
            CRASH = "sound/materials/havok/big_metal_crashes", CREAK = "sound/levels/110_hc/hc_escape_rumble/details/crunchy_creaks",
            BOOM = "sound/visual_fx/h3_lrg_explosion";
    /** Which way the rack looks, and how Bungie stood the rifle in it. */
    private static final float RACKED = -2.5f;
    private static final Matrix4f HELD = new Matrix4f(0.01f, 0.003f, 1.0f, 0.0f, -0.993f, -0.119f, 0.01f, 0.0f, 0.119f, -0.993f, 0.002f, 0.0f, 0.0f, 0.536f, 0.0f, 1.0f);
    /** How high the middle of a piece lies, and where across. */
    private static final double HIGH = 67.051, ACROSS = -39.98;
    /** Where the scene with the tubes has its middle. */
    private static final Vec3 ROOM = new Vec3(5.126, 64.952, -31.307);

    /** A lamp under the ceiling. @param goes what takes it: a length of the torn corridor, or below 0 how many seconds of the run */
    private record Lamp(double x, double y, double z, double goes) {
    }

    private static final List<Lamp> LAMPS = List.of(new Lamp(-60, 68.4, ACROSS, 2), new Lamp(-51, 68.4, ACROSS, 6), new Lamp(-36, 68.4, ACROSS, 10),
            new Lamp(-25, 68.4, ACROSS, 14), new Lamp(-10, 68.4, ACROSS, -3), new Lamp(2.6, 67.3, -40.3, -24), new Lamp(5, 68.4, -29, -14), new Lamp(5, 68.4, -17, -21),
            new Lamp(5, 68.4, -5, -28), new Lamp(5, 68.4, 7, -34), new Lamp(4, 69.0, 22, -60), new Lamp(4, 69.0, 32, -60));

    /** Which of them still burn when it lies there. */
    private static final Set<Integer> LEFT = Set.of(5, 8, 10);

    /** What shines in the parts one gets to later: {@code deck.py} makes them. @param calm whether it never flickers */
    private record Deep(String light, double x, double y, double z, boolean calm) {
    }

    private static final String EMBER = "halo3mc/deck/ember.light";
    private static final List<Deep> DEEP = List.of(new Deep(EMBER, 19.0, 61.6, -54.2, false), new Deep(EMBER, 39.0, 59.4, -69.0, true), new Deep(EMBER, 45.5, 59.4, -78.5, false),
            new Deep(EMBER, 32.5, 59.4, -76.5, true), new Deep(EMBER, 52.0, 59.0, -82.0, false), new Deep(EMBER, 37.5, 59.0, -92.0, true),
            new Deep(LAMP, 24.5, 74.6, -9.47, false), new Deep(LAMP, 40.0, 81.3, -9.47, true), new Deep(LAMP, 46.5, 81.0, -9.47, true));

    /** Something that happens once somebody has come that far along the second corridor. */
    private record Event(double z, String effect, Vec3 at, float hard) {
    }

    private static final List<Event> EVENTS = List.of(new Event(-33, BLAST, new Vec3(1.4, 67, -25), 0.9f), new Event(-26, SPARKS, new Vec3(5, 69, -19), 0.3f),
            new Event(-12, BLAST, new Vec3(8.6, 66.5, -6), 1.1f), new Event(1, SPARKS, new Vec3(5, 69, 6), 0.4f), new Event(8, BLAST, new Vec3(5, 68, -4), 1.4f));

    /** Something that burns or blows all along. */
    private record Spot(String effect, double x, double y, double z) {
    }

    private static final List<Spot> SPOTS = List.of(new Spot(FIRE, 2.2, 65.4, -24.5), new Spot(FIRE, 8.0, 65.4, -6.5), new Spot(STEAM, 1.2, 66.6, -13),
            new Spot(SPARKS, 7.5, 68.5, -33), new Spot(FIRE, 12.5, 64.8, 17), new Spot(SPARKS, 1.5, 69, 3));

    private static FallMessage told;
    /** Ticks here when that came, and now. */
    private static int came, ticks;
    /** Whether everything needed is there. */
    private static boolean ready;
    private static Map<String, HaloAssembly> bodies = new HashMap<>();
    private static Map<Object, Runnable> going = new HashMap<>();
    private static Set<Object> done = new HashSet<>();
    private static HaloSound.Going rumble;
    private static float white, black;
    /** Whether what hides everything is the light out there. */
    private static boolean bright;
    private static final int DAYLIGHT = 0xE6EEF6;
    /** Ticks until he sees again after going from one place to another. */
    private static int blink, stuck, blinked = -1000;
    /** What he would fall through if it were not there yet, and where he stands meanwhile. */
    private static String waits = "";
    private static Vec3 held;
    private static final HaloInputs.Mood MOOD = new HaloInputs.Mood();

    private FallView() {
    }

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(FallMessage.TYPE, (m, c) -> c.client().execute(() -> take(m)));
        ClientPlayNetworking.registerGlobalReceiver(Blink.TYPE, (m, c) -> c.client().execute(() -> {
            blink = m.ticks();
            blinked = ticks;
            waits = m.waits();
            bright = m.bright();
            held = null;
        }));
        ClientTickEvents.END_CLIENT_TICK.register(FallView::tick);
        dev.halo3mc.client.Farewell.when(handler -> end());
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "fall"), FallView::cover);
    }

    private static void take(FallMessage m) {
        if (m.stage() < 0) {
            end();
            return;
        }
        boolean first = told == null;
        boolean lies = m.stage() == Stage.WRECK.ordinal();
        if (lies && m.equals(told)) {
            came = ready ? came : ticks;
            return;
        }
        if (first && !lies) {
            blink = 0;
        }
        if (first) {
            black = 1.0f;
        }
        if (first && !lies) {
            rumble = HaloSound.loop(RUMBLE, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, FxModels.FILM);
        }
        if (m.again()) {
            white = 1.0f;
            HaloSound.play(BOOM, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, FxModels.FILM);
            done.clear();
            put();
        }
        if (m.stage() == Stage.DARK.ordinal() && told != null && told.stage() != m.stage()) {
            white = 1.6f;
            HaloSound.play(BOOM, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, FxModels.FILM);
            HaloSound.play(CRASH, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, FxModels.FILM);
            if (rumble != null) {
                rumble.stop();
                rumble = null;
            }
        }
        if (told != null && told.rifle() && !m.rifle() && Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.playSound(net.minecraft.sounds.SoundEvents.ITEM_PICKUP, 0.4f, 0.8f);
        }
        if (told != null && told.floor() < 0 && m.floor() >= 0) {
            HaloSound.play(CRASH, HaloSound.at(Fall.HOLE + 3.0, Fall.FLOOR, Fall.MIDDLE), 1.0f, false, FxModels.FILM);
            shake(1.3f);
        }
        told = m;
        came = ticks;
    }

    /** Puts out whatever goes on. */
    private static void put() {
        going.values().forEach(Runnable::run);
        going.clear();
    }

    public static void end() {
        if (told == null) {
            return;
        }
        put();
        if (rumble != null) {
            rumble.stop();
            rumble = null;
        }
        told = null;
        ready = false;
        bodies.clear();
        done.clear();
        white = 0.0f;
    }

    /** Whether he is where all of this is. */
    private static boolean here(Minecraft mc) {
        return (stage() == Stage.WRECK ? dev.halo3mc.story.Deck.MAP : Fall.MAP).equals(dev.halo3mc.arena.Arenas.mapOf(mc.level));
    }

    /** How many chunks around him there have to be: when he comes out, as much of the land as one sees at once, if that does not take too long. */
    private static int seen(Minecraft mc) {
        return waits.isEmpty() || stuck > 80 ? 1 : Math.clamp(mc.options.getEffectiveRenderDistance() - 2, 1, 6);
    }

    /** How much further round everything out there is than in here, in radians. In here one goes out towards the west, and at the top towards the east. */
    public static float round() {
        boolean top = Minecraft.getInstance().gameRenderer.mainCamera().position().y > 74.0;
        return buried() ? (float) Math.toRadians(told.since() - (top ? 270.0 : 90.0)) : 0.0f;
    }

    /** What he sees while he is blind. */
    public static int blinding() {
        return 0xFF000000 | (bright ? DAYLIGHT : 0);
    }

    /** Whether what he is to stand on is there. */
    private static boolean stands(Minecraft mc) {
        if (waits.isEmpty()) {
            return true;
        }
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof dev.halo3mc.arena.HaloProp p && p.what().equals(waits) && p.tickCount > 2) {
                return loaded(waits);
            }
        }
        return false;
    }

    /** He sees nothing for a moment: after a film he is taken somewhere else, or sees the next. */
    static void blacken(int moment) {
        blink = Math.max(blink, moment);
        blinked = ticks;
        black = 1.0f;
        bright = false;
    }

    /** Whether he sees nothing just now because he goes from one place to another. */
    public static boolean blind() {
        return blink > 0 || ticks - blinked < 200;
    }

    public static boolean on() {
        return told != null;
    }

    /** Whether the ship still falls, or everything is black after it. */
    public static boolean falls() {
        return told != null && stage() != Stage.WRECK;
    }

    private static Stage stage() {
        return Stage.values()[told.stage()];
    }

    /** Ticks since something, counted on from what was told. */
    private static float since(int then) {
        return then + (ticks - came) + Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    private static void tick(Minecraft mc) {
        ticks++;
        if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.LevelLoadingScreen && ticks - blinked < 200) {
            blink = 3;
            blinked = ticks;
        }
        if (blink > 0 && mc.player != null && (!waits.isEmpty() || !mc.level.isLoaded(mc.player.blockPosition()))) {
            Vec3 at = mc.player.position();
            held = held == null || at.distanceToSqr(held) > 16.0 ? at : held;
            mc.player.setPos(held);
            mc.player.setDeltaMovement(Vec3.ZERO);
        }
        // Not before the land around him is there; but nobody waits for ever.
        if (blink > 1 || blink == 1 && mc.player != null && dev.halo3mc.arena.Terrain.arrived(mc.level, mc.player.blockPosition(), seen(mc)) && stands(mc) && (waits.isEmpty() || stuck > 120 || mc.levelRenderer.hasRenderedAllSections())) {
            blink = Math.max(0, blink - 1);
        } else if (blink == 1 && ++stuck > (waits.isEmpty() ? 100 : 900)) {
            blink = 0;
        }
        if (blink == 0) {
            stuck = 0;
            held = null;
            waits = ""; // whatever he was taken to, he is there; the next time he goes somewhere else
        }
        if (told == null || mc.player == null) {
            return;
        }
        if (!here(mc)) {
            if (ticks - came > 200) {
                end();
            }
            return;
        }
        if (!ready) {
            ready = there(mc);
            came = ticks;
            if (ready) {
                ClientPlayNetworking.send(new FallReady());
            }
            return;
        }
        Stage stage = stage();
        if (stage == Stage.WRECK && ticks % 20 == 0) {
            loaded(Wreck.SHIP); // so that it is there when he climbs out of it
        }
        float falling = since(told.falling());
        for (int i = 0; i < Fall.LENGTHS && stage != Stage.WRECK; i++) {
            if (falling > falls(i) && falling < falls(i) + 20.0f && done.add(i)) {
                double far = Math.max(0.0, mc.player.getX() - middle(i));
                HaloSound.play(i % 3 == 0 ? CREAK : CRASH, HaloSound.at(middle(i), HIGH, ACROSS), 1.0f, false, FxModels.FILM);
                shake((float) Math.exp(-far / 14.0) * 0.9f);
            }
        }
        if (stage == Stage.RUN) {
            for (Event e : EVENTS) {
                if (mc.player.getX() > 0.0 && mc.player.getZ() > e.z && done.add(e)) {
                    FxWorld.INSTANCE.play(e.effect, spot(e.at.x, e.at.y, e.at.z));
                    shake(e.hard);
                }
            }
            if (ticks % 62 == 0) {
                HaloSound.play(ALARM, HaloSound.at(5.0, 69.0, mc.player.getZ() + 6.0), 1.0f, false, FxModels.FILM);
            }
        }
        if (told.tube() >= 0) {
            Vec3 seat = Fall.seat(told.tube());
            mc.player.setPos(seat);
            mc.player.setDeltaMovement(Vec3.ZERO);
        } else if (stage == Stage.RUN && mc.player.onGround()) {
            // The deck leans, and everything on it slides.
            double lean = Math.sin(roll());
            mc.player.setDeltaMovement(mc.player.getDeltaMovement().add(mc.player.getX() > 0.0 && mc.player.getZ() > -35.0 ? lean * 0.06 : 0.0, 0.0, 0.0));
        }
        keep(stage, falling);
    }

    private static boolean there(Minecraft mc) {
        if (!dev.halo3mc.arena.Terrain.arrived(mc.level, mc.player.blockPosition()) || !HaloSky.uploaded() || HaloMotions.get(MOVES) == null) {
            return false;
        }
        List<String> all = new ArrayList<>(List.of(TORN + "floor", RACK, RIFLE, BEAM, TUBE));
        for (int i = 0; i < Fall.LENGTHS; i++) {
            all.add(length(i));
        }
        boolean out = true;
        for (String id : all) {
            out &= loaded(id);
        }
        return out;
    }

    /** Whether this can be drawn; asking is what makes it load. */
    private static boolean loaded(String id) {
        HaloAssembly made = HaloAssembly.of(id);
        boolean out = made != null;
        for (int i = 0; made != null && i < made.parts.size(); i++) {
            out &= made.parts.get(i).look().ready();
        }
        return out;
    }

    private static String length(int i) {
        return String.format(java.util.Locale.ROOT, "%s%02d", TORN, i);
    }

    /** When a length goes. */
    private static float falls(int length) {
        return Fall.FIRST + length * Fall.NEXT;
    }

    private static double middle(int length) {
        return Fall.END - (Fall.LENGTHS - length - 0.5) * Fall.RIB;
    }

    private static void shake(float hard) {
        if (hard > 0.05f) {
            Jolts.add(new Jolt(0.35f, "late", 0.02f, 0.1f, 0.0f, 0.05f, 0.9f, "late", 0.07f, 0.03f, "one", 1.0f, 0.0f), new Vec3(1.0, 0.0, 0.0), hard);
        }
    }

    private static FxHost spot(double x, double y, double z) {
        return new FxHost() {
            @Override
            public void places(String name, List<FxPlace> into) {
                into.add(out -> {
                    out.at(x, y, z);
                    out.turn.identity();
                    return true;
                });
            }
        };
    }

    /** Lamps and fires: lit and put out as it gets worse. */
    private static void keep(Stage stage, float falling) {
        float run = stage.ordinal() < Stage.RUN.ordinal() ? -1.0f : stage == Stage.RUN ? since(told.since()) / 20.0f : 100.0f;
        for (Lamp l : LAMPS) {
            boolean gone = stage == Stage.WRECK ? !LEFT.contains(LAMPS.indexOf(l)) : l.goes >= 0 ? falling > falls((int) l.goes) - 8 : run > -l.goes;
            // They flicker, each in its own time.
            int beat = (ticks + (int) (l.x * 7 + l.z * 13) & 0xFFFFFF) % (stage == Stage.WRECK ? 31 : 47);
            boolean lit = !gone && !(beat == 0 || beat == 3 || beat == 4) && stage != Stage.DARK;
            Runnable stops = going.get(l);
            if (lit && stops == null) {
                stops = FxWorld.INSTANCE.keep(LAMP, spot(l.x, l.y, l.z));
                if (stops != null) {
                    going.put(l, stops);
                }
            } else if (!lit && stops != null) {
                going.remove(l).run();
                if (gone && done.add(l)) {
                    FxWorld.INSTANCE.play(SPARKS, spot(l.x, l.y, l.z));
                }
            }
        }
        for (Deep d : DEEP) {
            int beat = (ticks + (int) (d.x * 11 + d.z * 5) & 0xFFFFFF) % 53;
            boolean lit = stage == Stage.WRECK && (d.calm || beat != 0 && beat != 2 && beat != 3);
            Runnable stops = going.get(d);
            if (lit && stops == null) {
                stops = FxWorld.INSTANCE.keep(d.light, spot(d.x, d.y, d.z));
                if (stops != null) {
                    going.put(d, stops);
                }
            } else if (!lit && stops != null) {
                going.remove(d).run();
            }
        }
        for (Spot s : SPOTS) {
            if ((stage != Stage.WRECK || s.effect.equals(SPARKS)) && run >= 0.0f && stage != Stage.DARK && !going.containsKey(s)) {
                Runnable stops = FxWorld.INSTANCE.keep(s.effect, spot(s.x, s.y, s.z));
                if (stops != null) {
                    going.put(s, stops);
                }
            }
        }
    }

    // ------------------------------------------------------------------ what the view does

    /** How hard it shakes all the time. */
    private static float rough() {
        float s = since(told.since()) / 20.0f;
        return switch (stage()) {
            case WAY -> 0.35f;
            case LOCKER -> 0.25f;
            case RUN -> 0.3f + Math.min(s / 40.0f, 1.0f) * 0.6f;
            case TUBE -> 0.9f + s * 0.25f;
            case DARK, WRECK -> 0.0f;
        };
    }

    private static float wave(float t, float speed, float off) {
        return (float) (Math.sin(t * speed + off) * 0.6 + Math.sin(t * speed * 2.3 + off * 1.7) * 0.4);
    }

    /** How far the ship leans, in radians. */
    private static float roll() {
        float t = ticks / 20.0f;
        return switch (stage()) {
            case WAY, LOCKER -> 0.035f * wave(t, 0.9f, 0.0f);
            case RUN -> 0.11f * wave(t, 0.8f, 1.0f) * Math.min(1.0f, since(told.since()) / 60.0f);
            case TUBE -> 0.06f * wave(t, 2.1f, 0.0f);
            case DARK, WRECK -> 0.0f;
        };
    }

    /** Turns of the view: about its own axes, in radians. Zero while nothing falls. */
    public static Vector3f sway() {
        if (told == null) {
            return new Vector3f();
        }
        float t = (ticks + Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false)) / 20.0f, hard = rough() * 0.008f;
        return new Vector3f(hard * wave(t, 31.0f, 0.0f), hard * wave(t, 27.0f, 2.0f), roll() + hard * wave(t, 23.0f, 4.0f));
    }

    /** Whether he is inside of the wreck, with earth around it: there is no sky behind the gaps. */
    public static boolean buried() {
        return told != null && stage() == Stage.WRECK;
    }

    /** Whether he looks out of it: along the corridor to where it ends in the daylight, or up there when the last door opens. */
    public static boolean outlook() {
        if (!buried()) {
            return false;
        }
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        // Only where he looks that way: the walls have chinks that lead nowhere.
        float look = new Vector3f(0.0f, 0.0f, -1.0f).rotate(camera.rotation()).x;
        return eye.x < 9.0 && eye.z < -34.0 && look < -0.3f || eye.y > 74.0 && eye.x > 30.0 && look > 0.0f;
    }

    /** The land comes up, out there. */
    public static HaloSky.Space space() {
        if (told == null || stage() == Stage.WRECK) {
            return null;
        }
        float s = since(told.since()) / 20.0f;
        float far = switch (stage()) {
            case WAY -> 92.0f - Math.min(s, 30.0f) * 0.6f;
            case LOCKER -> 74.0f - Math.min(s, 8.0f) * 0.5f;
            case RUN -> 70.0f - Math.min(s, 40.0f) * 1.4f;
            case TUBE, DARK, WRECK -> 14.0f - Math.min(s, 5.5f) * 1.8f;
        };
        final float radius = 420.0f;
        Vector3f down = new Vector3f(-0.66f, -0.75f, 0.05f).normalize();
        Vector3f side = new Vector3f(down).cross(0.0f, 1.0f, 0.0f).normalize(), over = new Vector3f(side).cross(down);
        Vector3f through = new Vector3f(side).mul(0.92f).add(over.mul(0.39f));
        return new HaloSky.Space(new Vector3f(0.55f, 0.55f, -0.60f), down.mul(far - radius), through, radius, 90.0f, s * 0.0006f, 1.0f, false);
    }

    // ------------------------------------------------------------------ what is seen

    private static HaloAssembly body(String key, String id) {
        return bodies.computeIfAbsent(key, k -> {
            HaloAssembly made = HaloAssembly.of(id);
            if (made != null) {
                made.parts.forEach(p -> p.machine.values.mood(MOOD));
            }
            return made;
        });
    }

    public static void draw(PoseStack pose, SubmitNodeCollector collector) {
        if (told == null || stage() == Stage.DARK || !here(Minecraft.getInstance())) {
            return;
        }
        Vec3 eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
        pose.pushPose();
        pose.translate(-eye.x, -eye.y, -eye.z);
        float falling = since(told.falling());
        double front = Math.max(Fall.front((int) falling), Fall.END - Fall.LENGTHS * Fall.RIB);
        for (int i = 0; i < Fall.LENGTHS && stage() != Stage.WRECK; i++) {
            float age = (falling - falls(i)) / 20.0f;
            if (age < 3.0f) {
                show(pose, collector, 1 + i, length(i), flies(middle(i), age, i), middle(i) - front);
            }
        }
        float floor = told.floor() < 0 ? -1.0f : since(told.floor()) / 20.0f;
        if (floor < 2.5f) {
            float a = Math.max(floor - 0.25f, 0.0f), early = floor > 0.0f && a <= 0.0f ? (float) Math.sin(floor * 90.0f) * 0.02f : 0.0f;
            show(pose, collector, 30, TORN + "floor", new Matrix4f().translation((float) (Fall.END - 8.0 * Fall.RIB), (float) (HIGH - 7.0 * a * a + early), (float) ACROSS)
                    .translate(0.0f, -1.7f, 0.0f).rotateXYZ(a * 0.5f, a * 0.2f, a * 0.35f).translate(0.0f, 1.7f, 0.0f), Fall.HOLE - front);
        }
        Matrix4f rack = new Matrix4f().translation((float) Fall.RIFLE.x, (float) Fall.FLOOR, (float) Fall.RIFLE.z).rotateY(RACKED);
        show(pose, collector, 31, RACK, rack, 2.0);
        if (told.rifle()) {
            show(pose, collector, 34, RIFLE, rack.mul(HELD, new Matrix4f()), 2.0);
        }
        double[][] bars = Fall.BARS;
        show(pose, collector, 32, BEAM, new Matrix4f().translation(4.9f, 65.75f, (float) bars[0][0] + 0.55f).rotateY(0.06f).rotateZ((float) Math.PI / 2.0f), 60.0);
        show(pose, collector, 33, BEAM, new Matrix4f().translation(5.1f, 68.0f, (float) bars[1][0] + 0.5f).rotateY(-0.1f).rotateZ((float) Math.PI / 2.0f + 0.10f), 60.0);
        tubes(pose, collector);
        pose.popPose();
    }

    /** Where a length is, so many seconds after it broke off. */
    private static Matrix4f flies(double x, float age, int n) {
        float y = (float) HIGH, z = (float) ACROSS;
        if (age <= 0.0f) {
            float early = Math.max(0.0f, age + 0.6f) * 0.05f;
            return new Matrix4f().translation((float) x + early * (float) Math.sin(age * 97.0f), y + early * (float) Math.sin(age * 83.0f + n), z);
        }
        float up = n % 2 == 0 ? 2.2f : -3.0f, aside = (n * 7 % 5 - 2) * 1.3f;
        return new Matrix4f().translation((float) x - 2.0f * age - 9.0f * age * age, y + up * age * age, z + aside * age * age)
                .rotateXYZ(age * (n % 3 - 1) * 0.9f, age * aside * 0.3f, age * (n % 2 == 0 ? 0.9f : -0.7f));
    }

    /** @param in how far behind the open end it is */
    private static void show(PoseStack pose, SubmitNodeCollector collector, int number, String id, Matrix4f at, double in) {
        HaloAssembly body = body(id + number, id);
        if (body == null) {
            return;
        }
        MOOD.reset();
        MOOD.room = 0.35f;
        float open = (float) Math.exp(-Math.max(in, 0.0) / 11.0);
        float heat = stage() == Stage.WAY ? 0.0f : 0.5f;
        MOOD.add(new Vector3f(-0.96f, -0.25f, 0.1f), new Vector3f(0.62f + heat, 0.70f, 0.80f - heat * 0.6f).mul(open), 0.25f);
        MOOD.add(new Vector3f(0.0f, 1.0f, 0.0f), new Vector3f(0.035f, 0.040f, 0.050f), 0.9f);
        body.update(Pictures.seconds());
        body.place(at);
        FxModels.begin(FxModels.FILM - 100 - number);
        body.draw(pose, collector, 0x00F00000);
        FxModels.end();
    }

    private static void tubes(PoseStack pose, SubmitNodeCollector collector) {
        HaloMotions moves = HaloMotions.get(MOVES);
        if (moves == null) {
            return;
        }
        for (int t = 0; t < Fall.TUBES.length; t++) {
            HaloAssembly body = body("tube" + t, TUBE);
            if (body == null) {
                return;
            }
            String which = t == 0 ? "" : String.valueOf(t);
            // It shuts as Halo shuts it, only faster.
            float shut = stage() == Stage.TUBE ? since(told.since()) / Fall.CLOSING * 215.0f : stage() == Stage.WRECK && t > 0 ? 215.0f : -1.0f;
            HaloMotions.Motion m = moves.named(shut < 0.0f ? "130lc03_cin_cryo_tube" + which + "_2" : shut < 46.0f ? "130lc04_cin_cryo_tube" + which + "_1"
                    : "130lc04_cin_cryo_tube" + which + "_2");
            if (m == null) {
                continue;
            }
            MOOD.reset();
            MOOD.room = 1.0f;
            MOOD.add(new Vector3f(0.5f, 0.8f, 0.2f), new Vector3f(0.18f, 0.24f, 0.34f), 0.5f);
            body.update(Pictures.seconds());
            HaloPose rest = new HaloPose(body.hull.machine.skeleton);
            Matrix4f[] bones = HaloPose.matrices(rest.skeleton.size());
            rest.rest().play(m, Math.clamp(shut < 46.0f ? shut : shut - 46.0f, 0.0f, m.frames - 1.0f))
                    .place(new Matrix4f().translation((float) ROOM.x, (float) ROOM.y, (float) ROOM.z), bones);
            body.place(bones);
            FxModels.begin(FxModels.FILM - 140 - t);
            body.draw(pose, collector, 0x00F00000);
            FxModels.end();
        }
    }

    // ------------------------------------------------------------------ over the picture

    private static void cover(GuiGraphicsExtractor gui) {
        if (told == null && blink <= 0 && black <= 0.0f) {
            return;
        }
        if (told == null) {
            black = blink > 0 ? 1.0f : Math.max(0.0f, black - Pictures.seconds() * (bright ? 0.7f : 1.2f));
            gui.fill(0, 0, gui.guiWidth(), gui.guiHeight(), Math.round(Math.min(black, 1.0f) * 255.0f) << 24 | (bright ? DAYLIGHT : 0));
            return;
        }
        float dt = Pictures.seconds();
        boolean here = here(Minecraft.getInstance());
        white = Math.max(0.0f, white - dt * (stage() == Stage.DARK ? 4.0f : 1.1f));
        black = stage() == Stage.DARK || blink > 0 ? 1.0f : here && ready ? Math.max(0.0f, black - dt * 0.8f) : 1.0f;
        int w = gui.guiWidth(), h = gui.guiHeight();
        if (black > 0.0f) {
            gui.fill(0, 0, w, h, Math.round(Math.min(black, 1.0f) * 255.0f) << 24);
        }
        if (white > 0.0f) {
            gui.fill(0, 0, w, h, Math.round(Math.min(white, 1.0f) * 255.0f) << 24 | 0xFFFFFF);
        }
        String says = HudFrontier.activeSubtitle();
        if (black >= 1.0f && says != null && !says.isEmpty()) {
            var font = Minecraft.getInstance().font;
            List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>(font.split(Component.literal(says), Math.clamp(w - 36, 80, 560)));
            for (int i = 0; i < lines.size(); i++) {
                gui.centeredText(font, lines.get(i), w / 2, h * 5 / 6 + i * 10, 0xFFF2F7FC);
            }
        }
    }
}
