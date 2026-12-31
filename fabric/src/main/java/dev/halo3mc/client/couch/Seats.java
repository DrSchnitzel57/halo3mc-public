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
            "client.hud.HudRoyale", "client.hud.HudSensor", "client.hud.HudWords", "client.fx.FxWorld", "client.fx.FxShots", "client.fx.FxMarks",
            "client.fx.FxRibbon", "client.fx.FxLights", "client.fx.FxWalls", "client.fx.FxZone", "client.loose.Dangles", "client.loose.Loose", "client.loose.Fallen",
            "client.mission.Flocks", "client.forge.ForgeHand", "client.forge.ForgeList", "client.frontier.FrontierClient", "client.match.MatchClient",
            "client.match.DeathCamera", "client.menu.ListScreen", "client.match.LobbyScreen", "client.sky.HaloSky", "client.map.Maps", "client.map.MapEye",
            "client.map.MapMist", "client.model.MapMirrors", "client.model.HaloLighting", "client.model.Ahead", "client.input.Gamepad");

    /** What there is once: files and pictures, the graphics card, the loudspeakers, the title screen, and what only lasts for one drawing. */
    static final List<String> SHARED = List.of(
            "client.couch.Seats", "client.Halo3Client", "client.Compat", "client.FrameLog", "client.FramePace", "client.Stalls", "client.hud.HudCanvas",
            "client.hud.HudFile", "client.hud.HudFont", "client.model.BlockMaterials", "client.model.Camo", "client.model.HaloModelDrawer",
            "client.model.HaloModelFeature", "client.model.HaloModels", "client.model.HaloTextures", "client.model.MapLook", "client.model.MapPlants",
            "client.model.Runs", "client.model.Shadows", "client.model.Shimmer", "client.fx.FxLibrary", "client.fx.FxModels", "client.fx.FxPicture",
            "client.fx.FxRenderer", "client.map.MapSky", "client.sky.Behind", "client.sky.Air", "client.sound.Air", "client.sound.Echo", "client.sound.HaloSound",
            "client.sound.MapAir", "client.sound.Noises", "client.sound.PodWind", "client.sound.Score", "client.match.Announcer", "client.story.Talks",
            "client.item.Showcase", "client.render3d.Halo3Models", "client.input.PadMenu", "client.menu.Board", "client.menu.Loading",
            "client.menu.MainMenu", "client.menu.MenuLetters", "client.menu.Stage");

    /** One static, and what it holds when nobody has done anything yet. */
    private record Own(Field field, Object idle) {
    }

    private static final List<Own> ALL = new ArrayList<>();
    private static final Map<Object, Object[]> SEATS = new IdentityHashMap<>();
    private static boolean couch;
    private static boolean first = true;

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
                        ALL.add(new Own(field, field.get(null)));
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
        return first;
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
        Field primary = seat.getField("primary");
        Object ours = Proxy.newProxyInstance(told.getClassLoader(), new Class<?>[] {told}, (self, method, with) -> {
            switch (method.getName()) {
                case "create" -> SEATS.put(with[0], fresh());
                case "save" -> save(SEATS.computeIfAbsent(with[0], s -> new Object[ALL.size()]));
                case "load" -> {
                    first = primary.getBoolean(with[0]);
                    Object[] his = SEATS.get(with[0]);
                    if (his != null) {
                        load(his);
                    }
                }
                case "destroy" -> SEATS.remove(with[0]);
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

    /** One like it for somebody else: itself if it never changes inside, or else a new one. */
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
            Constructor<?> made = type.getDeclaredConstructor();
            made.setAccessible(true);
            return made.newInstance();
        }
        return idle; // numbers, words, and what is Minecraft's
    }
}
