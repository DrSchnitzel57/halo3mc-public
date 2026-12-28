package rig;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.match.Lobby;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** A complete spawn-view run for checkouts without the local interactive driver. */
public final class MapBenchmark implements ClientModInitializer {
    private enum Phase { START, JOIN, LOAD, WARM, CAPTURE, SETTLE, MEASURE, MOVE }

    private static final List<String> MAPS = List.of("floodgate", "guardian");
    private static Benchmark sampling;
    private Phase phase = Phase.START;
    private int index;
    private int ticks;
    private String pacing;
    private net.minecraft.world.phys.Vec3 start;
    private double travelled;
    private net.minecraft.world.phys.Vec3 previous;
    private CompletableFuture<Boolean> visit;
    private CompletableFuture<Void> capture;

    @Override
    public void onInitializeClient() {
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> mc.options.pauseOnLostFocus = false);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    public static void frame() {
        if (sampling != null && sampling.finished(System.nanoTime())) {
            sampling = null;
        }
    }

    private void enter(Phase next) {
        phase = next;
        ticks = 0;
    }

    private void tick(Minecraft mc) {
        if (index == MAPS.size()) {
            return;
        }
        String map = MAPS.get(index);
        if (++ticks > 2400) {
            throw new IllegalStateException("Rig timed out during " + phase + " for " + map);
        }
        if (phase == Phase.MEASURE || phase == Phase.MOVE) {
            // Keep Minecraft's inactivity limiter from throttling the automated benchmark to 30 FPS.
            mc.getFramerateLimitTracker().onInputReceived();
            if (ticks % 20 == 1) {
                var tracker = mc.getFramerateLimitTracker();
                String status = "active=" + mc.isWindowActive() + " limit=" + tracker.getFramerateLimit()
                        + " reason=" + tracker.getThrottleReason() + " vsync=" + mc.options.enableVsync().get();
                if (!status.equals(pacing)) {
                    System.out.println("[rig] " + status);
                    pacing = status;
                }
            }
        }
        switch (phase) {
            case START -> {
                if (mc.gui.overlay() != null || mc.gui.screen() == null) {
                    return;
                }
                var settings = new LevelSettings("benchmark-" + System.currentTimeMillis(), GameType.CREATIVE,
                        new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false), true, WorldDataConfiguration.DEFAULT);
                enter(Phase.JOIN);
                mc.createWorldOpenFlows().createFreshLevel(settings.levelName(), settings,
                        new WorldOptions(20071L, false, false), data -> data.lookupOrThrow(Registries.WORLD_PRESET)
                                .getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.gui.screen());
            }
            case JOIN -> {
                if (mc.player != null && mc.gui.screen() == null && mc.gui.overlay() == null) {
                    var server = mc.getSingleplayerServer();
                    var id = mc.player.getUUID();
                    visit = server.submit(() -> {
                        var player = server.getPlayerList().getPlayer(id);
                        if (player == null || !Lobby.visit(player, map)) {
                            return false;
                        }
                        // Lobby visits normally choose a random spawn.
                        var start = MapThings.get(map).starts.getFirst();
                        var pos = Arenas.stand(player.level(), start.at());
                        return player.teleportTo(player.level(), pos.x, pos.y, pos.z, java.util.Set.of(), start.yaw(), 0, true);
                    });
                    enter(Phase.LOAD);
                }
            }
            case LOAD -> {
                if (!visit.isDone()) {
                    return;
                }
                if (!visit.join()) {
                    throw new IllegalStateException("Cannot visit " + map + ". Check the converted library.");
                }
                if (mc.level != null && mc.level.dimension().identifier().toString().equals("halo3mc:" + map)
                        && mc.gui.screen() == null && mc.gui.overlay() == null) {
                    enter(Phase.WARM);
                }
            }
            case WARM -> {
                if (ticks < (index == 0 ? 300 : 200)) {
                    return;
                }
                var output = mc.gameDirectory.toPath().resolve(System.getProperty("rig.shots", "shots")).resolve(map + ".png");
                capture = new CompletableFuture<>();
                Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> Thread.startVirtualThread(() -> {
                    try (image) {
                        Files.createDirectories(output.getParent());
                        image.writeToFile(output);
                        capture.complete(null);
                    } catch (Exception e) {
                        capture.completeExceptionally(e);
                    }
                }));
                enter(Phase.CAPTURE);
            }
            case CAPTURE -> {
                if (capture.isDone()) {
                    capture.join();
                    enter(Phase.SETTLE);
                }
            }
            case SETTLE -> {
                if (ticks >= 40) {
                    System.out.println("[rig] measuring " + map + " at " + mc.player.position());
                    pacing = null;
                    sampling = new Benchmark(30);
                    enter(Phase.MEASURE);
                }
            }
            case MEASURE -> {
                if (sampling == null) {
                    if (Boolean.getBoolean("rig.walk")) {
                        start = previous = mc.player.position();
                        travelled = 0;
                        enter(Phase.MOVE);
                        sampling = new Benchmark(18);
                        System.out.println("[rig] moving " + map + " from " + start);
                    } else {
                        nextMap(mc);
                    }
                }
            }
            case MOVE -> {
                var position = mc.player.position();
                travelled += position.subtract(previous).horizontalDistance();
                previous = position;
                boolean running = sampling != null && mc.gui.screen() == null && mc.player.isAlive();
                mc.options.keyUp.setDown(running && ticks <= 120);
                mc.options.keyDown.setDown(running && ticks > 120 && ticks <= 240);
                mc.options.keyLeft.setDown(running && ticks > 240);
                if (sampling == null) {
                    System.out.println("[rig] route " + map + " ended at " + position + ", walked " + travelled + " blocks");
                    if (travelled < 2.0) {
                        throw new IllegalStateException("Movement blocked on " + map);
                    }
                    nextMap(mc);
                }
            }
        }
    }

    private void nextMap(Minecraft mc) {
        if (++index == MAPS.size()) {
            mc.stop();
        } else {
            enter(Phase.JOIN);
        }
    }
}
