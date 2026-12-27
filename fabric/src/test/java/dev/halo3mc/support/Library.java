package dev.halo3mc.support;

import dev.halo3mc.HaloFiles;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.vehicle.VehicleSpec;
import java.nio.file.Files;
import java.nio.file.Path;

/** Lets unit tests read what the player's own Halo files were converted to, when it is there. */
public final class Library {
    public static final Path USUAL = Path.of(System.getProperty("halo3mc.library", "run/resourcepacks/Halo3-Converted/assets/halo3mc/halo"));

    private Library() {
    }

    /** @return whether there is anything to read */
    public static boolean open() {
        from(USUAL);
        return Files.isRegularFile(USUAL.resolve("objects.json"));
    }

    /** Reads another folder instead. */
    public static void from(Path folder) {
        HaloFiles.setClientSource(path -> Files.isRegularFile(folder.resolve(path)) ? Files.newInputStream(folder.resolve(path)) : null);
        HullLibrary.forget();
        VehicleSpec.forget();
    }
}
