package dev.halo3mc.client.story;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/**
 * Dedicated "Survival Campaign" world launcher from Halo's main menu: keeps the Halo 3.5
 * open-world campaign completely isolated from ordinary vanilla Singleplayer worlds.
 */
public final class CampaignWorld {
    public static final String PREFIX = "halo3mc-campaign-";

    private CampaignWorld() {
    }

    /** True if the given save directory name is a dedicated Halo 3.5 Survival Campaign world. */
    public static boolean isCampaignSave(String dirName) {
        return dirName != null && dirName.startsWith(PREFIX);
    }

    /** Resumes the most recent Survival Campaign world, or creates a fresh random-seed one. */
    public static void openOrCreate(Screen from) {
        Minecraft mc = Minecraft.getInstance();
        Path existing = latestCampaignWorld(mc);
        if (existing != null) {
            mc.createWorldOpenFlows().openWorld(existing.getFileName().toString(), () -> mc.gui.setScreen(from));
            return;
        }
        createNew(from);
    }

    /** Always creates a fresh random-seed Halo 3.5 Survival Campaign world. */
    public static void createNew(Screen from) {
        Minecraft mc = Minecraft.getInstance();
        long stamp = System.currentTimeMillis() / 1000L;
        String id = PREFIX + stamp;
        String title = "Halo 3.5 Campaign";
        LevelSettings settings = new LevelSettings(title, GameType.SURVIVAL,
                new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false),
                false, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(id, settings, WorldOptions.defaultWithRandomSeed(),
                all -> all.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions(), from);
    }

    public static Path latestCampaignWorld(Minecraft mc) {
        Path saves = mc.getLevelSource().getBaseDir();
        try (Stream<Path> all = Files.list(saves)) {
            return all.filter(p -> isCampaignSave(p.getFileName().toString()) && Files.isRegularFile(p.resolve("level.dat")))
                    .max(Comparator.comparingLong(CampaignWorld::modified))
                    .orElse(null);
        } catch (IOException | java.io.UncheckedIOException e) {
            return null;
        }
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p.resolve("level.dat")).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }
}
