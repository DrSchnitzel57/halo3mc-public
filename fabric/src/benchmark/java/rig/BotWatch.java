package rig;

import dev.halo3mc.client.match.MatchClient;
import dev.halo3mc.match.Lobby;
import dev.halo3mc.match.Matches;
import dev.halo3mc.match.Rival;
import dev.halo3mc.match.Setup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Matches with bots, played by themselves: whether the bots are seen to run as evenly as the server has them run, how fast it is, and
 * pictures of whoever comes by. {@code -Drig.bots=guardian,wilds/savanna}, {@code -Drig.places=12}.
 */
final class BotWatch {
    private static final List<String> MAPS = Arrays.stream(System.getProperty("rig.bots", "").split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    private static final int WATCHES = 1200, BURST = 4, BURSTS = 5;

    /** How somebody's way looks from tick to tick. */
    private static final class Way {
        private final ArrayDeque<Double> last = new ArrayDeque<>();
        private Vec3 was;
        private int runs, halts, leaps;

        private void at(Vec3 p) {
            if (was != null) {
                last.add(Math.hypot(p.x - was.x, p.z - was.z));
                if (last.size() > 3) {
                    last.poll();
                }
                if (last.size() == 3) {
                    Double[] v = last.toArray(new Double[0]);
                    if (v[0] > 0.08 && v[2] > 0.08) {
                        runs++;
                        halts += v[1] < 0.55 * Math.min(v[0], v[2]) ? 1 : 0;
                        leaps += v[1] > 1.5 * Math.max(v[0], v[2]) ? 1 : 0;
                    }
                }
            }
            was = p;
        }
    }

    private enum Phase { BEGIN, WAIT, WARM, WATCH }

    private Phase phase = Phase.BEGIN;
    private int index, ticks, taken, burst, rests;
    private CompletableFuture<String> begun;
    private final Map<Integer, Way> seen = new HashMap<>(), real = new HashMap<>();

    static boolean wanted() {
        return !MAPS.isEmpty();
    }

    BotWatch() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            synchronized (real) {
                if (phase != Phase.WATCH) {
                    return;
                }
                for (var level : server.getAllLevels()) {
                    for (Entity e : level.getAllEntities()) {
                        if (e instanceof Rival r && r.isAlive() && !r.isPassenger()) {
                            real.computeIfAbsent(r.getId(), id -> new Way()).at(r.position());
                        }
                    }
                }
            }
        });
    }

    /** @return the measuring of pictures that has to begin now, or null */
    Benchmark tick(Minecraft mc) {
        if (index == MAPS.size() || mc.player == null) {
            return null;
        }
        String map = MAPS.get(index);
        if (++ticks > 4000) {
            throw new IllegalStateException("Bots timed out during " + phase + " on " + map);
        }
        mc.getFramerateLimitTracker().onInputReceived();
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        switch (phase) {
            case BEGIN -> {
                if (mc.gui.screen() != null || mc.gui.overlay() != null) {
                    return null;
                }
                begun = server.submit(() -> {
                    Matches.stop(server);
                    var player = server.getPlayerList().getPlayer(id);
                    player.setPermanentlyInvulnerable(true); // he is here to look
                    return String.valueOf(Lobby.start(server, Setup.USUAL.on(map).playing("slayer", 0).with(Integer.getInteger("rig.places", 12), 2).to(0, -1), List.of(player)));
                });
                enter(Phase.WAIT);
            }
            case WAIT -> {
                if (!begun.isDone()) {
                    return null;
                }
                if (!begun.join().equals("null")) {
                    throw new IllegalStateException("No match on " + map + ": " + begun.join());
                }
                var view = MatchClient.view();
                if (view != null && view.map().equals(map) && view.stage() == 1 && mc.gui.screen() == null && mc.gui.overlay() == null) {
                    enter(Phase.WARM);
                }
            }
            case WARM -> {
                if (ticks < 160) {
                    return null;
                }
                taken = burst = rests = 0;
                seen.clear();
                synchronized (real) {
                    real.clear();
                    enter(Phase.WATCH);
                }
                System.out.println("[rig] watching bots on " + map);
                return new Benchmark(WATCHES / 20.0 - 2.0);
            }
            case WATCH -> {
                watch(mc, map);
                if (ticks >= WATCHES) {
                    say(mc, map);
                    enter(Phase.BEGIN);
                    if (++index == MAPS.size()) {
                        mc.stop();
                    }
                }
            }
        }
        return null;
    }

    private void watch(Minecraft mc, String map) {
        Rival near = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof Rival r && r.isAlive() && !r.isPassenger()) {
                seen.computeIfAbsent(r.getId(), id -> new Way()).at(r.position());
                double far = r.distanceTo(mc.player);
                if (far > 3.0 && far < 28.0 && (near == null || far < near.distanceTo(mc.player)) && mc.player.hasLineOfSight(r)) {
                    near = r;
                }
            }
        }
        if (near == null || !mc.player.isAlive()) {
            burst = 0;
            return;
        }
        Vec3 to = near.position().add(0.0, 1.1, 0.0).subtract(mc.player.getEyePosition());
        mc.player.setYRot((float) Math.toDegrees(Math.atan2(-to.x, to.z)));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z))));
        if (rests > 0) {
            rests--;
        } else if (taken < BURST * BURSTS && ticks % 3 == 0) {
            // A few right after one another: they show whether the feet go with the way.
            picture(mc, map.replace('/', '-') + "-bots-" + (char) ('a' + taken / BURST) + taken % BURST);
            taken++;
            if (++burst % BURST == 0) {
                rests = 160;
            }
        }
    }

    private void say(Minecraft mc, String map) {
        synchronized (real) {
            System.out.println("[rig] bots on " + map + ": " + sum(seen) + " as seen, " + sum(real) + " on the server; " + mc.getFps() + " pictures a second, a server tick takes "
                    + String.format(Locale.ROOT, "%.1f", mc.getSingleplayerServer().getAverageTickTimeNanos() / 1.0e6) + " ms");
        }
    }

    private static String sum(Map<Integer, Way> all) {
        int runs = 0, halts = 0, leaps = 0;
        for (Way w : all.values()) {
            runs += w.runs;
            halts += w.halts;
            leaps += w.leaps;
        }
        return String.format(Locale.ROOT, "%d ticks of running, %.1f of 100 halted, %.1f of 100 leapt", runs, 100.0 * halts / Math.max(1, runs), 100.0 * leaps / Math.max(1, runs));
    }

    private void enter(Phase next) {
        phase = next;
        ticks = 0;
    }

    static void picture(Minecraft mc, String name) {
        Path output = mc.gameDirectory.toPath().resolve(System.getProperty("rig.shots", "shots")).resolve(name + ".png");
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> Thread.startVirtualThread(() -> {
            try (image) {
                Files.createDirectories(output.getParent());
                image.writeToFile(output);
            } catch (java.io.IOException e) {
                System.out.println("[rig] no picture " + output + ": " + e);
            }
        }));
    }
}
