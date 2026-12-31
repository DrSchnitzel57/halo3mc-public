package dev.halo3mc;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A server has no client on it: one name of a client class anywhere in what it loads, and it dies. This reads the
 * compiled classes and finds such names before a server does.
 */
class ServerSafetyTest {
    @Test
    void nothingAServerLoadsNamesTheClient() throws IOException, URISyntaxException {
        Path classes = classesRoot();
        Path ours = classes.resolve("dev/halo3mc");
        // Of everything the mod registers, only what stands under "client" may name it.
        StringBuilder client = new StringBuilder();
        for (var config : JsonParser.parseString(resource("/fabric.mod.json")).getAsJsonObject().getAsJsonArray("mixins")) {
            var only = JsonParser.parseString(resource("/" + config.getAsString())).getAsJsonObject().getAsJsonArray("client");
            assertNotNull(only, config + " has no client part");
            client.append(only);
        }
        List<String> offenders = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(ours)) {
            files = walk.filter(f -> f.toString().endsWith(".class") && !f.startsWith(ours.resolve("client"))).toList();
        }
        assertTrue(files.size() > 300, "it must find the classes: " + files.size());
        for (Path file : files) {
            String name = file.getFileName().toString().replaceAll("[$.].*", "");
            if (file.startsWith(ours.resolve("mixin")) && client.indexOf("\"" + name + "\"") >= 0) {
                continue;
            }
            for (String reference : clientReferences(Files.readAllBytes(file))) {
                offenders.add(ours.relativize(file) + " -> " + reference);
            }
        }
        assertTrue(offenders.isEmpty(), "a server would die of these: " + offenders);
    }

    private static String resource(String name) throws IOException {
        try (var in = Halo3Mod.class.getResourceAsStream(name)) {
            assertNotNull(in, name + " must be on the classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Path classesRoot() throws URISyntaxException {
        Path root = Path.of(Halo3Mod.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        assertTrue(Files.isDirectory(root),
                "this guard reads compiled classes from the build directory, got " + root);
        return root;
    }

    /** Every UTF-8 constant that names a client-only package, in class-file order. */
    private static List<String> clientReferences(byte[] classFile) throws IOException {
        List<String> references = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(classFile))) {
            if (in.readInt() != 0xCAFEBABE) {
                throw new IOException("not a class file");
            }
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            int count = in.readUnsignedShort();
            for (int i = 1; i < count; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> { // Utf8
                        String value = in.readUTF();
                        if (isClientOnly(value)) {
                            references.add(value);
                        }
                    }
                    case 3, 4 -> in.skipBytes(4); // Integer, Float
                    case 5, 6 -> { // Long, Double take two constant-pool slots
                        in.skipBytes(8);
                        i++;
                    }
                    case 7, 8, 16, 19, 20 -> in.skipBytes(2); // Class, String, MethodType, Module, Package
                    case 9, 10, 11, 12, 17, 18 -> in.skipBytes(4); // Field/Method/InterfaceMethod, NameAndType, Dynamic, InvokeDynamic
                    case 15 -> in.skipBytes(3); // MethodHandle
                    default -> throw new IOException("unknown constant pool tag " + tag + " at #" + i);
                }
            }
        }
        return references;
    }

    private static boolean isClientOnly(String value) {
        return value.contains("net/minecraft/client/")
                || value.contains("net/fabricmc/fabric/api/client/")
                || value.contains("com/mojang/blaze3d/");
    }
}
