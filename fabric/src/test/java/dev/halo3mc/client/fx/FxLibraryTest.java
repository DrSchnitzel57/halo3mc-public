package dev.halo3mc.client.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Every effect among the player's own converted files can be read. One that cannot is simply missing in the game. */
class FxLibraryTest {
    private static final Path EFFECTS = Path.of("run/resourcepacks/Halo3-Converted/assets/halo3mc/halo/effects");

    @Test
    void everyEffectCanBeRead() throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(EFFECTS), "no converted files here");
        Map<String, Function<JsonObject, Object>> makers = Map.of(
                "effect", FxTags.Effect::new,
                "particle", FxTags.Look::new,
                "contrail_system", j -> FxLibrary.list(j, "trails", FxTags.Trail::new, FxTags.Trail[]::new),
                "beam_system", j -> FxLibrary.list(j, "beams", FxTags.Beam::new, FxTags.Beam[]::new),
                "light_volume_system", j -> FxLibrary.list(j, "volumes", FxTags.Glow::new, FxTags.Glow[]::new),
                "decal_system", FxTags.Marks::new,
                "light", FxTags.Lamp::new,
                "lens_flare", FxTags.Flare::new);
        List<String> broken = new ArrayList<>();
        int[] read = {0};
        try (var all = Files.walk(EFFECTS)) {
            for (Path p : all.filter(f -> f.toString().endsWith(".json")).toList()) {
                String[] name = p.getFileName().toString().split("\\.");
                Function<JsonObject, Object> maker = makers.get(name[name.length - 2]);
                if (maker == null) {
                    continue;
                }
                try {
                    maker.apply(JsonParser.parseString(Files.readString(p)).getAsJsonObject());
                    read[0]++;
                } catch (RuntimeException e) {
                    broken.add(EFFECTS.relativize(p) + ": " + e);
                }
            }
        }
        assertTrue(broken.isEmpty(), broken.size() + " cannot be read, " + read[0] + " can:\n" + String.join("\n", broken));
    }

    /** Trails and sparks fade when one looks along them. The files give that in degrees; as radians nothing would ever show. */
    @Test
    void nothingFadesFromEverySide() throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(EFFECTS), "no converted files here");
        List<String> gone = new ArrayList<>();
        try (var all = Files.walk(EFFECTS)) {
            for (Path p : all.filter(f -> f.toString().endsWith(".json")).toList()) {
                String name = p.getFileName().toString();
                JsonObject json = name.contains(".contrail_system.") || name.contains(".beam_system.") || name.contains(".particle.")
                        ? JsonParser.parseString(Files.readString(p)).getAsJsonObject() : null;
                if (json == null) {
                    continue;
                }
                float most = 0.0f;
                if (name.contains(".contrail_system.")) {
                    for (FxTags.Trail t : FxLibrary.list(json, "trails", FxTags.Trail::new, FxTags.Trail[]::new)) {
                        most = Math.max(most, t.edgeCutoff + t.edgeRange);
                    }
                } else if (name.contains(".beam_system.")) {
                    for (FxTags.Beam b : FxLibrary.list(json, "beams", FxTags.Beam::new, FxTags.Beam[]::new)) {
                        most = Math.max(most, b.edgeCutoff + b.edgeRange);
                    }
                } else {
                    FxTags.Look look = new FxTags.Look(json);
                    most = look.edgeCutoff + look.edgeRange;
                    if (name.equals("falling_drops_facing.particle.json")) {
                        // Halo's own numbers: 180 degrees from 40 on. The spray of two waterfalls is faint on purpose, but it is there.
                        assertEquals(Math.toRadians(220.0), most, 1.0e-3);
                        assertTrue(look.edgeCutoff < Math.PI * 0.5, name);
                        continue;
                    }
                }
                if (most > Math.PI * 0.5) {
                    gone.add(name);
                }
            }
        }
        assertTrue(gone.isEmpty(), "never seen in full: " + gone);
    }
}
