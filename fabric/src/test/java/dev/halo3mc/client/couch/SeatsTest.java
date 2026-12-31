package dev.halo3mc.client.couch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class SeatsTest {
    /** Two on a couch shared a gun once because nobody had thought of it. Whoever adds a static that changes has to say whose it is. */
    @Test
    void everyStaticThatChangesIsSomebodys() throws IOException, URISyntaxException, ClassNotFoundException {
        Path root = Path.of(Seats.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        TreeSet<String> nobodys = new TreeSet<>();
        try (Stream<Path> all = Files.walk(root.resolve("dev/halo3mc/client"))) {
            for (Path file : all.filter(f -> f.toString().endsWith(".class")).toList()) {
                String name = root.relativize(file).toString().replace(java.io.File.separatorChar, '.').replaceAll("\\.class$", "");
                String own = name.substring("dev.halo3mc.".length());
                if (Seats.OWN.contains(own) || Seats.SHARED.contains(own)) {
                    continue;
                }
                Class<?> found = Class.forName(name, false, Seats.class.getClassLoader());
                for (Field field : found.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) && !Modifier.isFinal(field.getModifiers()) && !field.isSynthetic()
                            && !field.getType().getSimpleName().equals("RenderPipeline")) {
                        nobodys.add(name.substring("dev.halo3mc.client.".length()) + "." + field.getName());
                    }
                }
            }
        }
        assertEquals(new TreeSet<String>(), nobodys, "neither in Seats.OWN nor in Seats.SHARED");
        assertTrue(Seats.OWN.stream().noneMatch(Seats.SHARED::contains), "nothing is both");
    }

    /**
     * A final one can change inside as well: with two on a couch every creature once forgot its animation twice a picture. Whoever adds one
     * says in {@code couch-shared.txt} that it may be everybody's.
     */
    @Test
    void everyFinalThatMayChangeInsideHasBeenLookedAt() throws IOException {
        Path root = Path.of("src/main/java/dev/halo3mc/client");
        Pattern made = Pattern.compile("static final ([\\w.]+(?:<[^=;]*>)?(?:\\[])*) (\\w+)\\s*=\\s*new ([\\w.]+)");
        TreeSet<String> found = new TreeSet<>();
        try (Stream<Path> all = Files.walk(root)) {
            for (Path file : all.filter(f -> f.toString().endsWith(".java")).toList()) {
                String name = root.relativize(file).toString().replace(java.io.File.separatorChar, '.').replaceAll("\\.java$", "");
                Matcher m = made.matcher(Files.readString(file));
                while (m.find()) {
                    found.add(name + "." + m.group(2));
                }
            }
        }
        TreeSet<String> known = new TreeSet<>(Files.readAllLines(Path.of("src/test/resources/couch-shared.txt")));
        known.removeIf(line -> line.startsWith("#") || line.isBlank());
        assertEquals(known, found);
    }

    /** What is somebody's own can be changed over; a list that is final could not. */
    @Test
    void whatIsSomebodysOwnCanBeChangedOver() throws ClassNotFoundException {
        for (String owner : Seats.OWN) {
            assertTrue(!Seats.changing(Seats.named(owner)).isEmpty(), owner + " has nothing that could be anybody's");
        }
        for (String once : Seats.SHARED) {
            Seats.named(once); // is still called that
        }
    }

    @Test
    void whoeverSitsDownGetsNewThings() throws ReflectiveOperationException {
        Map<String, Integer> map = new HashMap<>();
        assertNotSame(map, Seats.another(map));
        assertNotSame(null, Seats.another(new ArrayDeque<>()));
        Vector3f way = new Vector3f(1.0f, 2.0f, 3.0f);
        assertNotSame(way, Seats.another(way));
        assertEquals(way, Seats.another(way));
        float[] trail = {1.0f, 2.0f};
        Object other = Seats.another(trail);
        assertNotSame(trail, other);
        assertEquals(2.0f, ((float[]) other)[1]);
        assertSame(Vec3.ZERO, Seats.another(Vec3.ZERO));
        assertSame(List.of(), Seats.another(List.of()));
        assertEquals(new ArrayList<>(), Seats.another(new ArrayList<>()));
    }
}
