package dev.halo3mc.client.film;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.client.film.act.Screenplay;
import dev.halo3mc.story.CutsceneSpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/** Every one of our scenes can be read, and lasts as long as the server thinks it does. */
class FilmsTest {
    private static Reel read(String name, String words, String text) {
        return Screenplay.read(name, words, text, path -> new Reel.Scene("", Vec3.ZERO, new Quaternionf(), List.of(), List.of()));
    }

    private static String text(String name) throws IOException {
        try (var in = FilmsTest.class.getResourceAsStream("/halo3mc/films/" + name + ".film")) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static double seconds(Reel film) {
        return film.scenes.stream().mapToInt(Reel.Scene::frames).sum() / (double) Reel.RATE;
    }

    @Test
    void everyOneLastsAsLongAsIsWrittenDown() throws IOException {
        int read = 0;
        for (var scene : CutsceneSpec.all().values()) {
            String[] film = scene.film().split(":");
            String text = film[0].isEmpty() ? null : text(film[0]);
            if (text == null) {
                continue;
            }
            double long_ = seconds(read(scene.film(), film.length > 1 ? film[1] : "", text));
            assertTrue(scene.duration() >= long_ && scene.duration() < long_ + 2.5, scene.id() + " lasts " + long_ + " and not " + scene.duration());
            read++;
        }
        assertTrue(read > 25, "only " + read);
    }

    @Test
    void everySceneComesOutOfTheDarkAndGoesBackIntoIt() throws IOException {
        for (Reel.Scene s : read("adrift", "", text("adrift")).scenes) {
            assertFalse(s.shots().isEmpty());
            assertTrue(s.shots().getFirst().fades().stream().anyMatch(f -> f.at() == 0 && f.out() && f.over() == 0), s.name());
        }
    }

    @Test
    void whatNobodyKnowsIsSaid() {
        for (String wrong : List.of("cast a marine\na does nonsense", "cast a marine\nb walks to 1 2", "cast a marine\na looks nowhere", "lamp a dims 0", "cast a marine\na walks to there")) {
            assertThrows(IllegalArgumentException.class, () -> read("test", "", wrong), wrong);
        }
    }

    @Test
    void timeGoesOnAsItIsWritten() {
        Reel film = read("test", "", """
                cast a marine
                cast b marine
                mark there 5 -5
                a at 0 0 facing b
                b at 0 -2 facing a
                wait 1
                a walks to there
                +0.5 cut close a
                wait 2
                <0.5 cut over a b
                wait 1
                """);
        assertEquals(4.0, seconds(film), 0.05);
        assertEquals(List.of(45, 30, 45), film.scenes.getFirst().shots().stream().map(Reel.Shot::frames).toList());
    }
}
