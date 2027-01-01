package dev.halo3mc;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Reads the converted Halo files under {@code assets/halo3mc/halo} for both sides of the game. A client
 * reads them through its resource packs; a server takes them out of the jar, or out of the converter's
 * pack folder in the game's own folder ({@code -Dhalo3mc.library} names another place for it).
 */
public final class HaloFiles {
    /** Returns null when the file does not exist. */
    public interface Source {
        /** Null when it has no such file. */
        InputStream open(String path) throws IOException;
    }

    private static final String ROOT = "assets/" + Halo3Mod.MOD_ID + "/halo/";
    private static final String ELSEWHERE = System.getProperty("halo3mc.library", "");
    private static volatile Source client;

    private HaloFiles() {
    }

    /** Set once by the client, whose resource packs win over the jar's own copies. */
    public static void setClientSource(Source source) {
        client = source;
    }

    /** Whether there are any at all. */
    public static boolean present() {
        try (InputStream in = open("objects.json")) {
            return in != null;
        } catch (IOException e) {
            return false;
        }
    }

    /** @param path below {@code assets/halo3mc/halo}, such as {@code models/objects/.../scarab.hkm} */
    public static byte[] read(String path) throws IOException {
        try (InputStream in = open(path)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    /** Every object the game can show; those that only Halo's cutscenes need may lie in a file of their own, which came later. Null without any files. */
    public static com.google.gson.JsonObject objects() throws IOException {
        byte[] file = read("objects.json"), more = read("films/objects.json");
        if (file == null) {
            return null;
        }
        com.google.gson.JsonObject all = json(file);
        if (more != null) {
            for (String part : new String[] {"objects", "ids"}) {
                json(more).getAsJsonObject(part).entrySet().stream().filter(e -> !all.getAsJsonObject(part).has(e.getKey()))
                        .forEach(e -> all.getAsJsonObject(part).add(e.getKey(), e.getValue()));
            }
        }
        return all;
    }

    private static com.google.gson.JsonObject json(byte[] file) {
        return com.google.gson.JsonParser.parseString(new String(file, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
    }

    /** The same for what is too large to be held twice; null when there is no such file. */
    public static InputStream open(String path) throws IOException {
        path = path.replace(' ', '_').replace('&', '_'); // the converter does the same: the game takes no such names
        Source packs = client;
        InputStream found = packs == null ? null : packs.open(path);
        if (found == null) {
            found = HaloFiles.class.getResourceAsStream("/" + ROOT + path);
        }
        if (found != null) {
            return found;
        }
        if (!ELSEWHERE.isEmpty()) {
            return loose(Path.of(ELSEWHERE), path);
        }
        Path game = FabricLoader.getInstance().getGameDir();
        InputStream local = loose(game.resolve("halo3mc/assets"), path);
        return local != null ? local : loose(game.resolve("resourcepacks/Halo3-Converted").resolve(ROOT), path);
    }

    private static InputStream loose(Path folder, String path) throws IOException {
        Path file = folder.resolve(path).normalize();
        return file.startsWith(folder.normalize()) && Files.isRegularFile(file) ? Files.newInputStream(file) : null;
    }
}
