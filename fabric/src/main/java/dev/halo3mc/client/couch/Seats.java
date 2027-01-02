package dev.halo3mc.client.couch;

import dev.halo3mc.Halo3Mod;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Several players in one window, with Couchcraft. That mod ticks and draws the game once for everybody on the couch and tells
 * others when it goes from one to the next. What a player has for himself, his guns, his visor, his seat, lies in statics here;
 * they are changed over then, so that the rest of the client never has to ask whose they are.
 *
 * <p>Every class of the client with statics that change is in one of the two lists. A test sees to that.</p>
 */
public final class Seats {
    /** What belongs to whoever is playing just now. Someone who sits down begins with what these hold when the game has just started. */
    static final List<String> OWN = List.of(
            "client.HaloCameraOwner", "client.HaloClientState", "client.HaloFooting", "client.HaloHitReactions", "client.HaloHullView", "client.HaloInputHandler",
            "client.HaloSteps", "client.HaloVehicleCameraController", "client.Pictures", "client.RemoteSettings", "HaloSpartanMode", "grapple.Grapple",
            "client.grapple.Tether", "client.arms.Aim", "client.arms.Hands", "client.arms.Jolts", "client.render3d.HaloFPRenderer", "client.render3d.HaloGrip",
            "client.hud.HaloVisor", "client.hud.HudFrontier", "client.hud.HudGrapple", "client.hud.HudHits", "client.hud.HudMarks", "client.hud.HudMatch",
            "client.hud.HudRoyale", "client.hud.HudSensor", "client.hud.SkullNews", "client.hud.HudWords", "client.hud.Hints", "client.fx.FxWorld", "client.fx.FxShots", "client.fx.FxMarks",
            "client.fx.FxRibbon", "client.fx.FxModels", "client.fx.FxLights", "client.fx.FxWalls", "client.fx.FxZone", "client.fx.Daylight", "client.loose.Dangles", "client.loose.Loose", "client.loose.Fallen",
            "client.mission.Flocks", "client.forge.ForgeHand", "client.forge.ForgeList", "client.frontier.FrontierClient", "client.match.MatchClient",
            "client.match.DeathCamera", "client.match.Curtain", "client.film.Film", "client.story.FallView", "client.menu.ListScreen", "client.match.LobbyScreen", "client.sky.HaloSky", "client.sky.Round", "client.map.Maps", "client.map.Giants", "client.map.MapEye",
            "client.map.MapMist", "client.model.MapMirrors", "client.model.HaloLighting", "client.model.Ahead", "client.input.Gamepad");

    /** What there is once: files and pictures, the graphics card, the loudspeakers, the title screen, and what only lasts for one drawing. */
    static final List<String> SHARED = List.of(
            "client.couch.Seats", "client.input.Pads", "client.Halo3Client", "client.Looks", "client.GpuPass", "client.Compat", "client.FrameLog", "client.FramePace", "client.Stalls", "client.hud.HudCanvas",
            "client.hud.HudFile", "client.hud.HudFont", "client.model.BlockMaterials", "client.model.Camo", "client.model.HaloModelDrawer",
            "client.model.HaloModelFeature", "client.model.HaloModels", "client.model.HaloTextures", "client.model.MapLook", "client.model.MapPlants",
            "client.model.Runs", "client.model.Shadows", "client.model.Shimmer", "client.fx.FxLibrary", "client.fx.FxPicture",
            "client.fx.FxRenderer", "client.map.MapSky", "client.sky.Behind", "client.sky.Air", "client.sound.Air", "client.sound.Echo", "client.sound.HaloSound",
            "client.sound.MapAir", "client.sound.Noises", "client.sound.PodWind", "client.sound.Cannons", "client.sound.Score", "client.match.Announcer", "client.story.Talks", "client.film.act.InPlay",
            "client.item.Showcase", "client.render3d.Halo3Models", "client.input.PadMenu", "client.menu.Board", "client.menu.Loading",
            "client.menu.MainMenu", "client.menu.MenuLetters", "client.menu.Stage");

    /** One static, and what it holds when nobody has done anything yet. */
    private record Own(Field field, Object idle) {
    }

    private static final List<Own> ALL = new ArrayList<>();
    private static final Map<Object, Seat> SEATS = new IdentityHashMap<>();

    /** What somebody on the couch has while it is not his turn, and from where he hears. */
    private static final class Seat {
        private final Object[] things;
        private final int number;
        private Vec3 ear = Vec3.ZERO;
        private Object where;

        private Seat(Object[] things, int number) {
            this.things = things;
            this.number = number;
        }
    }

    private static boolean couch;
    /** Couchcraft's own way to give one of them the whole window for a while, to share it again, and to tell whether somebody is out of sight. */
    private static Method gives, shares, hides;
    private static boolean gave;
    /** Seconds the first player has been playing. Whoever is out of sight draws no pictures, and his own clock stands still. */
    private static double clock;
    /** Whose turn it is; the first one is 0. */
    private static int turn;

    private Seats() {
    }

    public static void init() {
        if (!FabricLoader.getInstance().isModLoaded("couchcraft")) {
            return;
        }
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            try {
                for (String owner : OWN) {
                    for (Field field : changing(named(owner))) {
                        Own own = new Own(field, field.get(null));
                        if (alike(own.idle) && another(own.idle) == own.idle) {
                            Halo3Mod.LOGGER.warn("Halo 3: everybody on the couch has the same {}.{}", owner, field.getName());
                        }
                        ALL.add(own);
                    }
                }
                join();
                couch = true;
                Halo3Mod.LOGGER.info("Halo 3: everybody on the couch has {} things of his own", ALL.size());
            } catch (ReflectiveOperationException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Halo 3: this Couchcraft is another one than we know; split screen will not work with Halo in it", e);
            }
        });
    }

    /** Whether several may be playing in this window. */
    public static boolean couch() {
        return couch;
    }

    /** Whether it is the first player's turn. The loudspeakers are his: what is heard once is heard from where he is. */
    public static boolean first() {
        return turn == 0;
    }

    public static int turn() {
        return turn;
    }

    /** A thing's number as a key of whoever's turn it is: two on a couch may see it differently, or each mean his own by it. */
    public static long mine(int number) {
        return (long) turn << 32 | number & 0xFFFFFFFFL;
    }

    /** Whether more than one plays here now. */
    public static boolean several() {
        return SEATS.size() > 1;
    }

    /** How many play in this window. */
    public static int size() {
        return Math.max(1, SEATS.size());
    }

    /** Whether the first player has the whole window just now because everybody here looks at the same. */
    public static boolean oneScreen() {
        return gave;
    }

    /** Everybody here looks at the same, or no longer does: one big picture says more than two small ones, as in Halo. */
    public static void oneScreen(boolean same) {
        if (!couch || gives == null || !same && !gave) {
            return;
        }
        try {
            Object host = null, guest = null;
            for (Map.Entry<Object, Seat> s : SEATS.entrySet()) {
                if (s.getValue().number == 0) {
                    host = s.getKey();
                } else {
                    guest = s.getKey();
                }
            }
            if (same && host != null && guest != null) {
                // Somebody who comes or goes has it shared again without asking us.
                if (!(boolean) hides.invoke(null, guest)) {
                    gives.invoke(null, host);
                }
                gave = true;
            } else if (gave) {
                gave = false;
                shares.invoke(null);
            }
        } catch (ReflectiveOperationException e) {
            gives = null;
            gave = false;
            Halo3Mod.LOGGER.warn("Halo 3: everybody on the couch keeps his own part of the window", e);
        }
    }

    /** The first player has drawn another picture. */
    public static void beat(float seconds) {
        if (turn == 0) {
            clock += seconds;
        }
    }

    /** One clock for all who play here, for what they look at together. */
    public static double clock() {
        return clock;
    }

    /** What world the one whose turn it is is in. */
    public static Object where() {
        var level = Minecraft.getInstance().level;
        return level == null ? null : level.dimension();
    }

    /** From where somebody on the couch hears. */
    public static Vec3 ear(int number) {
        if (number != turn) {
            for (Seat s : SEATS.values()) {
                if (s.number == number) {
                    return s.ear;
                }
            }
        }
        return Minecraft.getInstance().gameRenderer.mainCamera().position();
    }

    /** The ear nearest to a place in a world. */
    public static Vec3 nearest(Vec3 at, Object where) {
        Vec3 best = where == where() || where == null ? ear(turn) : null;
        if (several()) {
            for (Seat s : SEATS.values()) {
                if (s.number != turn && s.where == where && (best == null || s.ear.distanceToSqr(at) < best.distanceToSqr(at))) {
                    best = s.ear;
                }
            }
        }
        return best == null ? ear(turn) : best;
    }

    static Class<?> named(String owner) throws ClassNotFoundException {
        return Class.forName("dev.halo3mc." + owner, false, Seats.class.getClassLoader());
    }

    /** The statics of a class that are not the same for ever. Pipelines are: the graphics card knows them by name. */
    static List<Field> changing(Class<?> owner) {
        List<Field> out = new ArrayList<>();
        for (Field field : owner.getDeclaredFields()) {
            int is = field.getModifiers();
            if (Modifier.isStatic(is) && !Modifier.isFinal(is) && !field.isSynthetic() && !field.getType().getSimpleName().equals("RenderPipeline")) {
                field.setAccessible(true);
                out.add(field);
            }
        }
        return out;
    }

    /** Couchcraft tells {@code dev.couchcraft.compat.ContextCompat}s; it is no part of what this is built with. */
    private static void join() throws ReflectiveOperationException {
        Class<?> told = Class.forName("dev.couchcraft.compat.ContextCompat"), seat = Class.forName("dev.couchcraft.context.PlayerContext");
        Field slot = seat.getField("slot");
        Object ours = Proxy.newProxyInstance(told.getClassLoader(), new Class<?>[] {told}, (self, method, with) -> {
            switch (method.getName()) {
                case "create" -> SEATS.put(with[0], new Seat(fresh(), slot.getInt(with[0])));
                case "save" -> {
                    Seat his = SEATS.get(with[0]);
                    if (his == null) {
                        SEATS.put(with[0], his = new Seat(new Object[ALL.size()], slot.getInt(with[0])));
                    }
                    save(his.things);
                    his.ear = ear(turn);
                    his.where = where();
                }
                case "load" -> {
                    turn = slot.getInt(with[0]);
                    Seat his = SEATS.get(with[0]);
                    if (his != null) {
                        load(his.things);
                    }
                }
                case "destroy" -> {
                    Seat gone = SEATS.remove(with[0]);
                    if (gone != null) {
                        dev.halo3mc.client.sound.HaloSound.leaves(gone.number);
                    }
                }
                case "equals" -> {
                    return self == with[0];
                }
                case "hashCode" -> {
                    return System.identityHashCode(self);
                }
                default -> {
                    return "Halo 3 on the couch";
                }
            }
            return null;
        });
        Method register = Class.forName("dev.couchcraft.compat.Compat").getMethod("register", told);
        register.invoke(null, ours);
        try {
            Class<?> window = Class.forName("dev.couchcraft.context.ScreenLayout");
            hides = window.getMethod("isHidden", seat);
            shares = window.getMethod("share");
            gives = window.getMethod("giveWindowTo", seat);
        } catch (NoSuchMethodException | ClassNotFoundException e) {
            Halo3Mod.LOGGER.warn("Halo 3: this Couchcraft cannot give anybody the whole window; scenes stay in everybody's own part", e);
        }
    }

    private static void save(Object[] into) throws IllegalAccessException {
        for (int i = 0; i < into.length; i++) {
            into[i] = ALL.get(i).field.get(null);
        }
    }

    private static void load(Object[] from) throws IllegalAccessException {
        for (int i = 0; i < from.length; i++) {
            ALL.get(i).field.set(null, from[i]);
        }
    }

    private static Object[] fresh() throws ReflectiveOperationException {
        Object[] out = new Object[ALL.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = another(ALL.get(i).idle);
        }
        return out;
    }

    /** Whether it is a thing of ours that may change inside, and none of the constants of its own class. */
    private static boolean alike(Object idle) throws IllegalAccessException {
        if (idle == null || idle instanceof Enum<?> || idle instanceof Record || idle.getClass().isHidden() || !idle.getClass().getPackageName().startsWith("dev.halo3mc")) {
            return false;
        }
        Class<?> home = idle.getClass().getEnclosingClass() == null ? idle.getClass() : idle.getClass().getEnclosingClass();
        for (Field field : home.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers()) && !field.getType().isPrimitive()) {
                field.setAccessible(true);
                if (field.get(null) == idle) {
                    return false;
                }
            }
        }
        return true;
    }

    /** One like it for somebody else: itself if it never changes inside or cannot be made again, or else a new one. */
    static Object another(Object idle) throws ReflectiveOperationException {
        if (idle == null || idle instanceof Enum<?> || idle instanceof Record || idle.getClass().isHidden()) {
            return idle;
        }
        Class<?> type = idle.getClass();
        if (type.isArray()) {
            int length = Array.getLength(idle);
            Object out = Array.newInstance(type.getComponentType(), length);
            for (int i = 0; i < length; i++) {
                Array.set(out, i, another(Array.get(idle, i)));
            }
            return out;
        }
        if (idle instanceof Cloneable) {
            return type.getMethod("clone").invoke(idle);
        }
        String home = type.getPackageName();
        if (home.startsWith("dev.halo3mc") || idle instanceof java.util.Collection<?> || idle instanceof Map<?, ?>) {
            if (idle instanceof java.util.Collection<?> c && c.isEmpty() && !Modifier.isPublic(type.getModifiers()) || idle instanceof Map<?, ?> m && m.isEmpty() && !Modifier.isPublic(type.getModifiers())) {
                return idle; // List.of() and the like
            }
            Constructor<?> made;
            try {
                made = type.getDeclaredConstructor();
            } catch (NoSuchMethodException e) {
                return idle; // one of several it can be, as a pose of the hand is; the log says so if it is not
            }
            made.setAccessible(true);
            return made.newInstance();
        }
        return idle; // numbers, words, and what is Minecraft's
    }
}
