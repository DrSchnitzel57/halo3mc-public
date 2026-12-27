package dev.halo3mc.match;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.halo3mc.Halo3Mod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * A server that runs matches by itself: one after the other from a list, with everybody who is there and bots for the
 * rest. What it plays stands in {@code config/halo3mc/matches.json}; it does nothing until {@code enabled} is set there or
 * somebody turns it on with a command.
 */
public final class Rotation {
    /**
     * @param enabled whether it starts with the server
     * @param empty   whether bots play on when nobody is there
     * @param pause   seconds between two matches
     * @param shuffle whether it takes them in any order
     */
    private record Plan(boolean enabled, boolean empty, int pause, boolean shuffle, List<Setup> matches) {
        static final Plan USUAL = new Plan(false, false, 15, false, List.of(
                Setup.USUAL.on("the_pit").playing("slayer", 1), Setup.USUAL.on("guardian").playing("oddball", 1),
                Setup.USUAL.on("valhalla").playing("ctf", 0).with(12, 1), Setup.USUAL.on("last_resort").playing("koth", 1),
                Setup.USUAL.on("guardian").playing("slayer", 0), Setup.USUAL.on("the_pit").playing("infection", 0),
                Setup.USUAL.on("valhalla").playing("slayer", 1).with(12, 1), Setup.USUAL.on("last_resort").playing("firefight", 0).with(4, 1)));
        static final Codec<Plan> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.optionalFieldOf("enabled", false).forGetter(Plan::enabled),
                Codec.BOOL.optionalFieldOf("play_when_empty", false).forGetter(Plan::empty),
                Codec.INT.optionalFieldOf("pause_seconds", 15).forGetter(Plan::pause),
                Codec.BOOL.optionalFieldOf("shuffle", false).forGetter(Plan::shuffle),
                Setup.CODEC.listOf().optionalFieldOf("matches", List.of()).forGetter(Plan::matches)
        ).apply(i, Plan::new));
    }

    private static Plan plan = Plan.USUAL;
    private static boolean runs;
    private static int turn;
    private static int waits;
    private static int bad;

    private Rotation() {
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (server.isDedicatedServer()) {
                read();
                runs = plan.enabled;
                turn = 0;
                waits = 100;
                bad = 0;
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> runs = false);
        ServerTickEvents.END_SERVER_TICK.register(Rotation::tick);
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("halo3mc").resolve("matches.json");
    }

    private static void read() {
        Path file = file();
        try {
            if (Files.exists(file)) {
                plan = Plan.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(Files.readString(file)))
                        .resultOrPartial(e -> Halo3Mod.LOGGER.error("{}: {}", file, e)).orElse(Plan.USUAL);
            } else {
                plan = Plan.USUAL;
                JsonElement json = Plan.CODEC.encodeStart(JsonOps.INSTANCE, plan).getOrThrow();
                Files.createDirectories(file.getParent());
                Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n");
            }
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.error("Could not read {}", file, e);
        }
    }

    /** Turns it on or off. */
    public static void run(boolean on) {
        read();
        runs = on && !plan.matches.isEmpty();
        waits = 40;
        bad = 0;
    }

    public static boolean runs() {
        return runs;
    }

    private static void tick(MinecraftServer server) {
        if (!runs || !Matches.all(server).isEmpty()) {
            waits = Math.max(waits, plan.pause * 20);
            return;
        }
        List<ServerPlayer> all = List.copyOf(server.getPlayerList().getPlayers());
        if (all.isEmpty() && !plan.empty || --waits > 0) {
            return;
        }
        Setup next = plan.matches.get(plan.shuffle ? server.overworld().getRandom().nextInt(plan.matches.size()) : turn++ % plan.matches.size());
        String wrong = Lobby.start(server, next, all);
        waits = plan.pause * 20;
        if (wrong == null) {
            bad = 0;
        } else {
            Halo3Mod.LOGGER.warn("Could not play {} on {}: {}", next.kind(), next.map(), wrong);
            waits = 20;
            if (++bad >= plan.matches.size() * 2) {
                runs = false;
            }
        }
    }

    /** Takes whoever comes along into the match. */
    static boolean welcomes(ServerPlayer p) {
        return runs && Lobby.join(p);
    }
}
