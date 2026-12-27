package dev.halo3mc.match;

import dev.halo3mc.arena.Wilds;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** Battle royale: from orbit to the last one alive. */
public final class RoyaleGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";
    private static final TicketType EYES = new TicketType(0L, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE);

    private static Match match(MinecraftServer server) {
        ServerLevel level = server.getLevel(Wilds.KEY);
        return level == null ? null : Matches.of(level);
    }

    /** Nobody looks, so it is over soon, and somebody has won. */
    @GameTest(structure = EMPTY, maxTicks = 900000)
    public void oneIsLeftInTheEnd(GameTestHelper h) {
        if (System.getProperty("halo3mc.royale") != null || !System.getProperty("halo3mc.maps", "").isEmpty()) {
            h.succeed();
            return;
        }
        MinecraftServer server = h.getLevel().getServer();
        MapLevels.get(server, "wilds/anywhere");
        boolean[] on = new boolean[1];
        h.onEachTick(() -> {
            Match m = match(server);
            if (!on[0]) {
                on[0] = m == null && h.getTick() > 40 && !OwnMapsGameTest.busy && Lobby.start(server, Setup.USUAL.playing(Royale.KIND, 1).with(24, 1), List.of()) == null;
                return;
            }
            if (m == null || m.stage != Match.Stage.OVER) {
                return;
            }
            h.assertTrue(m.seats.size() == 24, Component.literal(m.seats.size() + " came"));
            int best = m.order().getFirst().score;
            long first = m.seats.stream().filter(s -> s.score == best).map(s -> s.pack).distinct().count();
            Matches.end(m);
            h.assertTrue(first == 1, Component.literal(first + " squads won"));
            h.succeed();
        });
    }

    /** A whole one with somebody looking on from the middle of the ring, for whoever asks with {@code -Dhalo3mc.royale=<variant>}. */
    @GameTest(structure = EMPTY, maxTicks = 900000)
    public void aWholeOne(GameTestHelper h) {
        String asked = System.getProperty("halo3mc.royale");
        if (asked == null) {
            h.succeed();
            return;
        }
        MinecraftServer server = h.getLevel().getServer();
        MapLevels.get(server, "wilds/anywhere");
        ServerLevel level = server.getLevel(Wilds.KEY);
        boolean[] on = new boolean[1];
        long[] at = new long[4];
        ChunkPos[] eyes = new ChunkPos[1];
        Vec3[] was = new Vec3[128];
        int[] still = new int[128];
        h.onEachTick(() -> {
            Match m = match(server);
            if (!on[0]) {
                Setup s = Setup.USUAL.on("wilds/" + System.getProperty("halo3mc.land", "plains")).playing(Royale.KIND, Integer.parseInt(asked));
                s = MatchFile.get().variant(Royale.KIND, s.number()).suit(s, List.of());
                on[0] = m == null && Lobby.start(server, s, List.of()) == null;
                return;
            }
            if (m == null) {
                return;
            }
            Royale r = (Royale) m.mode;
            r.watcher = () -> new Vec3(r.nextX, 80.0, r.nextZ);
            long t = level.getGameTime();
            ChunkPos c = ChunkPos.containing(net.minecraft.core.BlockPos.containing(r.nextX, 80.0, r.nextZ));
            if (!c.equals(eyes[0])) {
                level.getChunkSource().addTicketWithRadius(EYES, c, 13);
                if (eyes[0] != null) {
                    level.getChunkSource().removeTicketWithRadius(EYES, eyes[0], 13);
                }
                eyes[0] = c;
            }
            if (!r.stash.ready(r.watcher.get())) {
                // The land is made on other threads, and a test does not wait for the clock.
                java.util.concurrent.locks.LockSupport.parkNanos(20_000_000L);
            }
            if (m.stage == Match.Stage.PLAY && t % 1200 == 0) {
                long now = System.nanoTime();
                StringBuilder what = new StringBuilder();
                for (Seat s : m.seats) {
                    if (s.body instanceof Rival b) {
                        int i = m.seats.indexOf(s);
                        still[i] = was[i] != null && was[i].distanceTo(b.position()) < 3.0 ? still[i] + 1 : 0;
                        was[i] = b.position();
                        what.append(' ').append(s.name).append('[').append(b.carried(0)).append('/').append(b.carried(1)).append(' ').append(b.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity v ? "in " + v.vehicleId() + (int) (v.getDeltaMovement().horizontalDistance() * 20) + " " : "").append(b.brain().doing()).append(still[i] > 0 ? " still" + still[i] + " " + b.blockPosition().toShortString() + " on " + b.getBlockStateOn().getBlock() + " in " + b.getInBlockState().getBlock() + " " + b.brain().describe() : "").append(']');
                    }
                }
                System.out.println("ROYALE minute " + (t - r.began) / 1200 + ": " + r.left() + " left, " + m.seats.stream().filter(Seat::alive).count() + " with a body, phase " + r.phase + " ring " + Math.round(r.wide)
                        + ", " + r.stash.spots.stream().filter(s -> s.there).count() + "/" + r.stash.spots.size() + " places, " + (at[0] == 0 ? 0 : (now - at[0]) / 1200 / 1000) + " us a tick;" + what);
                at[0] = now;
            }
            if (m.stage == Match.Stage.OVER) {
                System.out.println("ROYALE over after " + (t - r.began) / 1200 + " minutes: " + m.order().getFirst().name + " with " + m.order().getFirst().kills);
                Matches.end(m);
                h.succeed();
            }
        });
    }
}
