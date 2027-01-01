package dev.halo3mc.client.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.halo3mc.HaloFiles;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What Halo's music, its rooms and its air are made of. */
class SoundTest {
    @BeforeAll
    static void files() {
        Path library = Path.of(System.getProperty("halo3mc.library", "run/resourcepacks/Halo3-Converted/assets/halo3mc/halo"));
        HaloFiles.setClientSource(path -> Files.isRegularFile(library.resolve(path)) ? Files.newInputStream(library.resolve(path)) : null);
    }

    @AfterAll
    static void done() {
        HaloFiles.setClientSource(null);
    }

    private static boolean there(String file) throws Exception {
        return Files.isRegularFile(Path.of(System.getProperty("halo3mc.library", "run/resourcepacks/Halo3-Converted/assets/halo3mc/halo")).resolve(file));
    }

    @Test
    void everyPieceBelongsToALevelAndIsThere() throws Exception {
        Set<String> all = new HashSet<>();
        for (Score.Part p : Score.Part.values()) {
            assertFalse(p.cues.isEmpty(), p.name());
            assertEquals(p.cues.size(), new HashSet<>(p.cues).size(), p + " names a piece twice");
            all.addAll(p.cues);
        }
        assertTrue(all.size() > 60, "enough to go for hours without a repeat");
        boolean files = there("sounds/classes.json");
        for (String cue : all) {
            assertFalse(Score.path(cue).contains("null"), cue);
            assertTrue(!files || there("sounds/" + Score.path(cue) + ".loop.json"), cue + " is not in the files");
        }
        assertTrue(Score.names().containsAll(List.of("auto", "off", "fight", "big")));
    }

    private static Noise noise(String path, int channels) throws Exception {
        byte[] head = ("{\"groups\":[{\"sounds\":[{\"at\":0,\"size\":0,\"samples\":480,\"ch\":" + channels + ",\"rate\":48000}]}]}").getBytes(StandardCharsets.UTF_8);
        return new Noise(path, ByteBuffer.allocate(8 + head.length).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(0x31534B48).putInt(head.length).put(head).array(), java.util.Map.of());
    }

    @Test
    void whatComesFromFourSidesIsKnownEvenInOldFiles() throws Exception {
        String music = "sound/cinematics/130_epilogue/130lc/130lc_music_1_231";
        assertEquals(4, noise(music, 1).takes().getFirst().channels());
        assertEquals(4, noise("halo3mc:" + music, 4).takes().getFirst().channels());
        assertEquals(1, noise("sound/weapons/magnum/fire", 1).takes().getFirst().channels());
        List<String> names = new String(SoundTest.class.getResourceAsStream("/halo3mc/quad.txt").readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        assertEquals(names.stream().sorted().distinct().toList(), names);
        assertTrue(names.stream().allMatch(n -> n.matches("sound/[a-z0-9_./-]+")));
    }

    @Test
    void aTuneBendsWhereItWouldClip() {
        assertEquals(0, Tune.sample(0.0f));
        assertEquals(Math.round(0.5f * 32767), Tune.sample(0.5f));
        short loud = Tune.sample(3.0f);
        assertTrue(loud > Tune.sample(1.0f) && loud <= 32767 && loud > 30000);
        assertEquals(-loud, Tune.sample(-3.0f), 1);
    }

    @Test
    void aBlendIsTheSumOfItsStrands() throws Exception {
        String wind = "sound/levels/riverworld/halo_ext/halo_ext/loop";
        Assumptions.assumeTrue(there("sounds/" + wind + ".hks"));
        Noise n = Noise.read(wind, Noise.kinds());
        Blend quiet = new Blend(List.of(new Blend.Strand(CompletableFuture.completedFuture(n), 0.0f)));
        ByteBuffer none = quiet.read(48000 * 4);
        assertEquals(48000 * 4, none.remaining());
        for (int i = 0; i < 48000; i++) {
            assertEquals(0, none.getShort(i * 4));
        }
        Blend two = new Blend(List.of(new Blend.Strand(CompletableFuture.completedFuture(n), 8.0f), new Blend.Strand(CompletableFuture.completedFuture(null), 8.0f)));
        long sum = 0;
        for (int second = 0; second < 20; second++) {
            ByteBuffer some = two.read(48000 * 4);
            assertEquals(48000 * 4, some.remaining(), "it goes on for as long as it is wanted");
            for (int i = 0; i < 48000; i++) {
                sum += Math.abs(some.getShort(i * 4));
            }
        }
        assertTrue(sum / 960000 > 20, "there is something to be heard");
        two.close();
        assertEquals(0, two.read(4096).remaining());
    }

    @Test
    void roomsAndTheirAirAreAllThere() throws Exception {
        Assumptions.assumeTrue(there("air.json"));
        JsonObject air = Echo.read();
        JsonObject rooms = air.getAsJsonObject("echoes");
        for (String room : List.of("underwater", "mountains", "city", "arena", "room", "cave", "cpaul_jungle4", "cpaul_jungle4_canyon", "cpaul_jungle4_cave", "cpaul_waste_exterior",
                "cpaul_waste_cave", "cpaul_tight_hallway", "jay_hallway", "jay_stone_room", "jay_stone_room_larger", "jay_cave", "jay_hangar", "jay_auditorium", "jay_voi_tight",
                "cave_salvation_cpaul")) {
            assertTrue(rooms.has(room), room);
        }
        for (String bed : Air.beds()) {
            byte[] file = HaloFiles.read("sounds/" + bed + ".loop.json");
            assertTrue(file != null, bed + " is not in the files");
            assertTrue(new String(file, StandardCharsets.UTF_8).contains("tracks"), bed);
        }
        assertTrue(air.getAsJsonObject("levels").has("guardian") && air.getAsJsonObject("levels").has("riverworld"));
        assertNull(rooms.get("nowhere"));
    }

    @Test
    void whatSwallowsSoundMakesARoomDuller() {
        Echo.Room hall = new Echo.Room(-9.0f, -3.8f, 3.3f, 0.6f, -10.0f, 0.1f, -0.9f, 0.03f, 1.0f, 0.6f, 3000.0f);
        Echo.Room soft = hall.softer(1.0f);
        assertTrue(soft.room() < hall.room() && soft.decay() < hall.decay() && soft.roomHigh() < hall.roomHigh());
        assertTrue(hall.softer(0.0f).near(hall));
        assertEquals(hall.decay(), Echo.Room.NONE.toward(hall, 1.0f).decay(), 1.0e-4f);
    }
}
