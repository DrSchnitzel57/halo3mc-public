package rig;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.client.story.CutsceneScreen;
import dev.halo3mc.match.Lobby;
import dev.halo3mc.story.Cutscene;
import dev.halo3mc.story.CutsceneStage;
import java.nio.file.Files;
import java.util.Arrays;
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
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;

/** A complete spawn-view and live-cutscene verification run on the local GPU. */
public final class MapBenchmark implements ClientModInitializer {
    private enum Phase { START, JOIN, LOAD, WARM, CAPTURE, SETTLE, MEASURE, MOVE }

    private static final boolean PILOT = Boolean.getBoolean("rig.pilot");
    private static final List<String> MAPS = List.of(System.getProperty("rig.maps", "floodgate,guardian").split(","));
    private static final List<String> CUTSCENES = parseCutscenes();
    private static Benchmark sampling;
    private final BotWatch bots = BotWatch.wanted() ? new BotWatch() : null;
    private final LandWatch land = LandWatch.wanted() ? new LandWatch() : null;
    private Phase phase = Phase.START;
    private int index;
    private int ticks;
    private String pacing;
    private Vec3 start;
    private double travelled;
    private Vec3 previous;
    private CompletableFuture<Boolean> visit;
    private CompletableFuture<Void> capture;

    private int sample;
    private static final double[] SAMPLES = {0.15, 0.55, 0.91};

    private static List<String> parseCutscenes() {
        String raw = System.getProperty("rig.cutscene", "").trim();
        if (raw.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Override
    public void onInitializeClient() {
        // In a folder of its own, so these are nobody's settings but the test's. What waits for the screen cannot be measured.
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> {
            mc.options.pauseOnLostFocus = false;
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        });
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
        if (PILOT && phase != Phase.START) {
            tickPilot(mc);
            return;
        }
        if (!CUTSCENES.isEmpty()) {
            tickCutscenes(mc);
            return;
        }
        if (bots != null && phase != Phase.START) {
            Benchmark now = bots.tick(mc);
            sampling = now == null ? sampling : now;
            return;
        }
        if (land != null && phase != Phase.START) {
            Benchmark now = land.tick(mc);
            sampling = now == null ? sampling : now;
            return;
        }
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
                dev.halo3mc.story.Campaign.prepareNextWorld(false, true);
                enter(Phase.JOIN);
                mc.createWorldOpenFlows().createFreshLevel(settings.levelName(), settings,
                        new WorldOptions(20071L, false, false), data -> data.lookupOrThrow(Registries.WORLD_PRESET)
                                .getOrThrow(land == null ? WorldPresets.FLAT : WorldPresets.NORMAL).value().createWorldDimensions(), mc.gui.screen());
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

    /** Live GPU verification of in-world Halo 3.5 cutscenes (stage structures/actors, camera, letterbox, subtitles). */
    private void tickCutscenes(Minecraft mc) {
        if (index == CUTSCENES.size()) {
            return;
        }
        String cutsceneId = CUTSCENES.get(index);
        boolean opening = cutsceneId.equals("opening");
        if (++ticks > 2400) {
            throw new IllegalStateException("Cutscene rig timed out during " + phase + " for " + cutsceneId);
        }
        mc.getFramerateLimitTracker().onInputReceived();
        switch (phase) {
            case START -> {
                if (mc.gui.overlay() != null || mc.gui.screen() == null) {
                    return;
                }
                var settings = new LevelSettings("cutscene-rig-" + System.currentTimeMillis(), GameType.SURVIVAL,
                        new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false), true, WorldDataConfiguration.DEFAULT);
                dev.halo3mc.story.Campaign.prepareNextWorld(opening, true);
                enter(Phase.JOIN);
                // Normal plains/overworld generation so every cutscene is tested in a real Minecraft world!
                mc.createWorldOpenFlows().createFreshLevel(settings.levelName(), settings,
                        new WorldOptions(20071L, true, false), data -> data.lookupOrThrow(Registries.WORLD_PRESET)
                                .getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions(), mc.gui.screen());
            }
            case JOIN -> {
                if (opening) {
                    if (mc.gui.screen() instanceof CutsceneScreen) enter(Phase.WARM);
                    return;
                }
                if (mc.player != null && mc.gui.screen() == null && mc.gui.overlay() == null) {
                    var server = mc.getSingleplayerServer();
                    var id = mc.player.getUUID();
                    int slot = index;
                    visit = server.submit(() -> {
                        var player = server.getPlayerList().getPlayer(id);
                        if (player == null) {
                            return false;
                        }
                        var level = server.overworld();
                        var src = server.createCommandSourceStack().withSuppressedOutput();
                        server.getCommands().performPrefixedCommand(src, "time set 2600");
                        server.getCommands().performPrefixedCommand(src, "weather clear");
                        int tx = slot * 160;
                        int tz = 0;
                        level.getChunk(tx >> 4, tz >> 4);
                        int ty = Math.max(level.getSeaLevel() + 1,
                                level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz));
                        player.teleportTo(level, tx + 0.5, ty, tz + 0.5, java.util.Set.of(), 0.0f, 0.0f, true);
                        return true;
                    });
                    enter(Phase.LOAD);
                }
            }
            case LOAD -> {
                if (!visit.isDone()) {
                    return;
                }
                if (!visit.join()) {
                    throw new IllegalStateException("Failed to position player for cutscene " + cutsceneId);
                }
                // Wait 40 ticks for chunks around the teleport spot to stream to the client before staging the cutscene.
                if (ticks >= 40) {
                    var server = mc.getSingleplayerServer();
                    var id = mc.player.getUUID();
                    server.execute(() -> {
                        var player = server.getPlayerList().getPlayer(id);
                        if (player == null) return;
                        Vec3 anchor = player.position();
                        var staged = CutsceneStage.stage(player.level(), player, cutsceneId, anchor, 0.0f);
                        Cutscene.play(player, cutsceneId, anchor, staged.yaw(), staged.focusEntityId(), staged::cleanup);
                    });
                    enter(Phase.WARM);
                }
            }
            case WARM -> {
                if (!(mc.gui.screen() instanceof CutsceneScreen screen)) {
                    if (sample == 0 && ticks < 100) return;
                    throw new IllegalStateException("Missing cutscene " + cutsceneId + " at sample " + sample);
                }
                String expected = opening ? sample < SAMPLES.length ? "dawn_orbit" : "dawn_interior" : cutsceneId;
                if (!screen.sceneId().equals(expected) || screen.progress() < SAMPLES[sample % SAMPLES.length]) return;
                var output = mc.gameDirectory.toPath().resolve(System.getProperty("rig.shots", "shots"))
                        .resolve("cutscene-" + expected + "-" + sample + ".png");
                System.out.println("[rig] capturing live cutscene " + cutsceneId + " -> " + output);
                capture(mc, output);
                enter(Phase.CAPTURE);
            }
            case CAPTURE -> {
                if (capture.isDone()) {
                    capture.join();
                    if (++sample < SAMPLES.length * (opening ? 2 : 1)) {
                        enter(Phase.WARM);
                        return;
                    }
                    sample = 0;
                    if (!opening && mc.gui.screen() instanceof CutsceneScreen screen) {
                        screen.onClose();
                    }
                    enter(Phase.SETTLE);
                }
            }
            case SETTLE -> {
                if (opening && mc.gui.screen() instanceof CutsceneScreen) return;
                if (ticks >= 15) {
                    if (opening) {
                        var ship = mc.level.getEntitiesOfClass(dev.halo3mc.arena.HaloProp.class,
                                mc.player.getBoundingBox().inflate(8), prop -> prop.what().endsWith("/frigate/frigate"))
                                .stream().findFirst().orElseThrow(() -> new IllegalStateException("No persistent frigate"));
                        start = ship.position();
                        System.out.println("[rig] hangar deck " + start + " feet " + mc.player.position());
                        if (!dev.halo3mc.physics.hull.Hulls.hasHull(ship.hullId())
                                || mc.player.position().distanceToSqr(start) > 0.04 || !mc.player.onGround())
                            throw new IllegalStateException("Player did not wake on the hangar deck");
                        mc.options.keyUp.setDown(true);
                        enter(Phase.MOVE);
                        return;
                    }
                    if (++index == CUTSCENES.size()) {
                        mc.stop();
                    } else {
                        enter(Phase.JOIN);
                    }
                }
            }
            case MOVE -> {
                double walked = mc.player.position().subtract(start).horizontalDistance();
                if (walked < 27 && Math.abs(mc.player.getY() - start.y) > 0.25)
                    throw new IllegalStateException("Left the deck early at " + walked + " blocks");
                if (walked < 31 && ticks < 210) return;
                mc.options.keyUp.setDown(false);
                if (walked < 31) throw new IllegalStateException("Blocked inside the hangar at " + walked);
                System.out.println("[rig] walked off deck " + walked + " blocks, feet " + mc.player.position());
                if (++index == CUTSCENES.size()) mc.stop();
                else enter(Phase.JOIN);
            }
            default -> { }
        }
    }

    private void capture(Minecraft mc, java.nio.file.Path output) {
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
    }

    /** Verify both scopes on a real mounted pilot in the isolated flat benchmark world. */
    private void tickPilot(Minecraft mc) {
        if (++ticks > 600) throw new IllegalStateException("Pilot timeout " + phase);
        mc.getFramerateLimitTracker().onInputReceived();
        if (mc.player == null || mc.gui.screen() != null) return;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        switch (phase) {
            case JOIN -> {
                visit = server.submit(() -> {
                    var p = server.getPlayerList().getPlayer(id);
                    var walker = dev.halo3mc.scarab.Scarabs.stand(p.level(), p.getX(), p.getZ() + 40, 0);
                    if (walker == null) return false;
                    walker.take(null);
                    walker.setQuiet(true);
                    return true;
                });
                enter(Phase.LOAD);
            }
            case LOAD -> {
                if (ticks < 40 || !visit.isDone()) return;
                if (!visit.join()) throw new IllegalStateException("No walker");
                visit = server.submit(() -> {
                    var p = server.getPlayerList().getPlayer(id);
                    var walker = dev.halo3mc.scarab.Scarabs.in(p.level()).getFirst();
                    var helm = p.level().getEntitiesOfClass(dev.halo3mc.vehicle.HaloVehicleEntity.class,
                            walker.getBoundingBox().inflate(45), v -> dev.halo3mc.vehicle.Machines.isHelm(v.vehicleId())).getFirst();
                    var floor = walker.place(0, 11.6f, -10.5f);
                    p.teleportTo(floor.x, floor.y, floor.z);
                    return helm.crew().climb(p);
                });
                enter(Phase.SETTLE);
            }
            case SETTLE -> {
                if (!visit.isDone() || ticks < 50) return;
                if (!visit.join()) throw new IllegalStateException("Could not mount helm");
                if (!dev.halo3mc.client.HaloInputHandler.pilotingScarab(mc)) return;
                mc.player.setXRot(8);
                mc.player.setYRot(0);
                capture(mc, mc.gameDirectory.toPath().resolve(System.getProperty("rig.shots", "shots"))
                        .resolve("pilot-overview.png"));
                sample = -1;
                enter(Phase.CAPTURE);
            }
            case WARM -> {
                if (ticks < 25) return;
                var helm = dev.halo3mc.client.HaloInputHandler.riddenVehicle(mc);
                if (helm == null || !(helm.carrier() instanceof dev.halo3mc.scarab.HaloScarab walker)
                        || walker.autoTurret() != (sample == 0)
                        || dev.halo3mc.client.HaloVehicleCameraController.cannonZoom() < 0.99f)
                    throw new IllegalStateException("Wrong weapon or scope state at sample " + sample);
                capture(mc, mc.gameDirectory.toPath().resolve(System.getProperty("rig.shots", "shots"))
                        .resolve(sample == 0 ? "pilot-cannon.png" : "pilot-turret.png"));
                enter(Phase.CAPTURE);
            }
            case CAPTURE -> {
                if (!capture.isDone()) return;
                capture.join();
                if (++sample == 0) {
                    dev.halo3mc.client.HaloVehicleCameraController.toggleScope();
                    enter(Phase.WARM);
                } else if (sample == 1) {
                    mc.player.setXRot(22);
                    dev.halo3mc.client.HaloInputHandler.swapScarabWeapon(mc);
                    enter(Phase.WARM);
                } else {
                    dev.halo3mc.client.HaloVehicleCameraController.toggleScope();
                    enter(Phase.MEASURE);
                }
            }
            case MEASURE -> {
                if (ticks < 10) return;
                if (dev.halo3mc.client.HaloVehicleCameraController.cannonZoom() > 0.01f)
                    throw new IllegalStateException("Scope stayed active");
                System.out.println("[rig] both mounted scopes passed");
                mc.stop();
            }
            default -> throw new IllegalStateException(phase.name());
        }
    }
}
