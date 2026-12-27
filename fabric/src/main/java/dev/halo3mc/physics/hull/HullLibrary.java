package dev.halo3mc.physics.hull;

import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What things are solid as, by Halo's own physics models; each read once. */
public final class HullLibrary {
    private static final Logger LOG = LoggerFactory.getLogger("halo3mc.hull");
    private static final Map<String, Optional<HullSpec>> LOADED = new ConcurrentHashMap<>();

    private HullLibrary() {
    }

    /** The files may have changed. */
    public static void forget() {
        LOADED.clear();
    }

    /** The hull for this id, or null when the player's converted files do not include it. */
    public static HullSpec get(String id) {
        return LOADED.computeIfAbsent(id, HullLibrary::load).orElse(null);
    }

    private static Optional<HullSpec> load(String id) {
        try {
            byte[] file = HaloFiles.read("hulls/" + (id.startsWith("map:") ? id.substring(4) : id) + ".json");
            return file == null ? Optional.empty() : Optional.of(HullSpec.read(new StringReader(new String(file, StandardCharsets.UTF_8))));
        } catch (IOException | RuntimeException e) {
            LOG.warn("halo3mc: could not read the {} hull", id, e);
            return Optional.empty();
        }
    }
}
