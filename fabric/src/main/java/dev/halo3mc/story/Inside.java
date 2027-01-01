package dev.halo3mc.story;

import dev.halo3mc.arena.Arenas;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The rooms of the wreck: Halo's own, in a level of their own, with a way out through the earth the ship pushed into itself. One
 * comes out on a deck of the {@link Wreck} and goes back in there.
 */
public final class Inside {
    /** Where the earth begins, along x, and how far the way through it goes. */
    private static final int EARTH = -19, LONG = 9;
    private static final double OUT = EARTH - LONG - 0.4;
    /** Beside the first tube. */
    private static final Vec3 WAKES = new Vec3(1.1, 64.8, Fall.TUBES[0]);
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Said without the campaign, too. */
    private static final String TEST = "test";

    /** Who is in there, and since how many ticks. */
    private static final Map<UUID, Integer> IN = new HashMap<>();
    /** Who has just come through, and how many ticks he cannot go back. */
    private static final Map<UUID, Integer> THROUGH = new HashMap<>();
    /** Where each of them stood last, and who has died in there and is to come back to that place. */
    private static final Map<UUID, Vec3> STOOD = new HashMap<>();
    private static final Set<UUID> DIED = new HashSet<>();
    /** Below the lowest floor there is. */
    private static final double BOTTOM = 50.0;

    /** They lie in the dark until the land is ready. */
    private static final class Sleep {
        final List<UUID> who;
        final Consumer<BlockPos> out;
        int ticks;

        Sleep(List<UUID> who, Consumer<BlockPos> out) {
            this.who = who;
            this.out = out;
        }
    }

    private static Sleep sleep;
    /** What is to happen when the first of them steps out. */
    private static Consumer<BlockPos> first;
    /** Ticks they wait for it at most. */
    private static final int ENOUGH = 20 * 90;

    private Inside() {
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Blink.TYPE, Blink.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(Inside::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            IN.clear();
            THROUGH.clear();
            STOOD.clear();
            DIED.clear();
            Deck.forget();
            sleep = null;
            first = null;
        });
    }

    /** They wake in there as soon as the ship lies where it will. @param out with where they come out, when somebody does */
    public static void wakes(List<ServerPlayer> party, Consumer<BlockPos> out) {
        sleep = new Sleep(party.stream().map(ServerPlayer::getUUID).toList(), out);
    }

    /** @return whether somebody lies there and has not woken yet */
    private static boolean sleeps(ServerPlayer p) {
        return sleep != null && sleep.who.contains(p.getUUID());
    }

    private static void dream(MinecraftServer server) {
        List<ServerPlayer> all = sleep.who.stream().map(id -> server.getPlayerList().getPlayer(id)).filter(p -> p != null && Deck.aboard(p.level())).toList();
        if (all.isEmpty()) {
            sleep = null;
            return;
        }
        if (Wreck.of(server).there() && sleep.ticks > 20) {
            Consumer<BlockPos> out = sleep.out;
            sleep = null;
            Wreck.of(server).saysAgain();
            wake(all);
            first = out;
            Opening.home(server, Wreck.of(server));
            return;
        }
        if (sleep.ticks++ % 20 == 0) {
            all.forEach(p -> {
                ServerPlayNetworking.send(p, new Blink(45, ""));
                p.setNoGravity(true);
                p.setDeltaMovement(Vec3.ZERO);
            });
        }
        if (sleep.ticks > ENOUGH) {
            dev.halo3mc.Halo3Mod.LOGGER.warn("The land for the wreck never got ready");
            sleep = null;
            all.forEach(p -> {
                p.setNoGravity(false);
                Arenas.leave(p);
            });
        }
    }

    /** Somebody wakes up in there. @return false when there is no wreck */
    public static boolean wake(List<ServerPlayer> party) {
        if (party.isEmpty() || !Wreck.of(party.getFirst().level().getServer()).there()) {
            return false;
        }
        int n = 0;
        for (ServerPlayer p : party) {
            if (!Deck.MAP.equals(Arenas.mapOf(p.level())) && !Arenas.visit(p, Deck.MAP)) {
                return false;
            }
            go(p, p.level(), WAKES.add(0.0, 0.0, Fall.TUBES[n++ % Fall.TUBES.length] - Fall.TUBES[0]), -90.0f, 50);
        }
        return true;
    }

    /** Somebody is back from the dead. @return whether that happened in the rooms, where he wakes again */
    static boolean again(ServerPlayer old, ServerPlayer now) {
        return Deck.MAP.equals(Arenas.mapOf(old.level())) && Wreck.of(now.level().getServer()).there() && !dev.halo3mc.match.Matches.plays(now) && DIED.add(now.getUUID());
    }

    /** Back to where he stood, or beside the first tube. */
    private static void back(ServerPlayer p, ServerLevel rooms, int black) {
        go(p, rooms, STOOD.getOrDefault(p.getUUID(), WAKES), p.getYRot(), black);
    }

    private static void go(ServerPlayer p, ServerLevel to, Vec3 at, float yaw, int black) {
        ServerPlayNetworking.send(p, new Blink(black, to == p.level().getServer().overworld() ? Wreck.SHIP : ""));
        p.setNoGravity(false);
        p.teleportTo(to, at.x, at.y, at.z, Set.of(), yaw, 0.0f, true);
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0.0;
        THROUGH.put(p.getUUID(), 30);
    }

    private static void tick(MinecraftServer server) {
        if (sleep != null) {
            dream(server);
        }
        Wreck wreck = Wreck.of(server);
        if (!wreck.there()) {
            return;
        }
        THROUGH.replaceAll((id, t) -> t - 1);
        THROUGH.values().removeIf(t -> t <= 0);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isAlive() && DIED.remove(p.getUUID())) {
                ServerLevel rooms = Arenas.level(server, Deck.MAP);
                if (rooms != null) {
                    back(p, rooms, 30);
                }
                continue;
            }
            boolean rooms = Deck.MAP.equals(Arenas.mapOf(p.level())) && !Fall.in(p) && !Cutscene.watching(p) && !sleeps(p);
            if (!rooms) {
                if (IN.remove(p.getUUID()) != null && !Fall.in(p)) {
                    ServerPlayNetworking.send(p, new FallMessage(-1, 0, 0, -1, -1, false, false));
                }
                if (p.level() == server.overworld() && !p.isSpectator() && !THROUGH.containsKey(p.getUUID()) && Deck.enters(wreck, p.position())) {
                    ServerLevel dawn = Arenas.level(server, Deck.MAP);
                    if (dawn != null) {
                        Arenas.forget(p);
                        go(p, dawn, Deck.inside(), 90.0f, 12);
                    }
                } else if (p.level() == server.overworld() && !p.isSpectator() && !THROUGH.containsKey(p.getUUID()) && enters(wreck, p)) {
                    ServerLevel dawn = Arenas.level(server, Deck.MAP);
                    if (dawn != null) {
                        earth(dawn);
                        Arenas.forget(p);
                        go(p, dawn, new Vec3(OUT + 1.6, Fall.FLOOR + 0.05, Fall.MIDDLE + 0.45 + bend(EARTH - LONG)), -90.0f, 12);
                    }
                }
                continue;
            }
            int since = IN.merge(p.getUUID(), 1, Integer::sum);
            if (since == 1) {
                earth(p.level());
                Deck.furnish(p.level(), wreck);
                ServerPlayNetworking.send(p, new FallMessage(Fall.Stage.WRECK.ordinal(), 0, 100000, 100000, -1, false, false));
            }
            if (p.isSpectator()) {
                continue;
            }
            if (p.onGround() && p.getY() > BOTTOM) {
                STOOD.put(p.getUUID(), p.position());
            } else if (p.getY() < BOTTOM && p.isAlive() && !p.getAbilities().flying) {
                back(p, p.level(), 12);
                continue;
            }
            if (p.getX() < OUT && !THROUGH.containsKey(p.getUUID())) {
                IN.remove(p.getUUID());
                ServerPlayNetworking.send(p, new FallMessage(-1, 0, 0, -1, -1, false, false));
                Arenas.forget(p);
                go(p, server.overworld(), wreck.in(new Vec3(Wreck.DEEP - 1.6, 0.05, 0.0)), wreck.yaw(), 12);
                if (first != null) {
                    first.accept(BlockPos.containing(wreck.sill()));
                    first = null;
                }
                if (say(p, "m01_outside")) {
                    Arrival.follows(p, Script.scene("m01_outside").ticks(0));
                }
                continue;
            }
            if (Deck.leaves(p, wreck) && !THROUGH.containsKey(p.getUUID())) {
                IN.remove(p.getUUID());
                ServerPlayNetworking.send(p, new FallMessage(-1, 0, 0, -1, -1, false, false));
                Arenas.forget(p);
                go(p, server.overworld(), Deck.outside(wreck), wreck.yaw(), 12);
                continue;
            }
            talk(p, since);
        }
        Deck.tick(server);
    }

    /** What they say in there, each once. */
    private static void talk(ServerPlayer p, int since) {
        if (!Campaign.active(p.level().getServer()) && !Wreck.of(p.level().getServer()).hasSaid(TEST)) {
            return;
        }
        if (since == 90) {
            say(p, "m01_exit");
        }
        if (p.distanceToSqr(Fall.RIFLE) < 16.0) {
            say(p, "m01_armory");
        }
        if (p.getX() < EARTH + 7.0) {
            say(p, "m01_torn");
        }
        if (p.getInventory().contains(s -> s.is(Items.DIRT))) {
            say(p, "m01_dirt");
        }
    }

    private static boolean say(ServerPlayer p, String scene) {
        if (Script.scene(scene) == null || !Wreck.of(p.level().getServer()).says(scene)) {
            return false;
        }
        Story.show(p, scene, 0);
        return true;
    }

    /** For {@code /halo3 campaign crash wake}: they talk even without the campaign, and say everything again. */
    public static void again(MinecraftServer server) {
        Wreck.of(server).saysAgain();
        Wreck.of(server).says(TEST);
    }

    /** Wakes somebody in there, as soon as there is a wreck. @return false when there will be none, or the files lack the rooms */
    public static boolean again(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        if (Wreck.share(server) <= 0.0f || !Deck.aboard(p.level()) && !Arenas.visit(p, Deck.MAP)) {
            return false;
        }
        Fall.stop(server);
        wakes(List.of(p), at -> again(server));
        return true;
    }

    private static boolean enters(Wreck wreck, ServerPlayer p) {
        if (p.position().distanceToSqr(wreck.sill()) > 900.0) {
            return false;
        }
        Vec3 in = wreck.from(p.position());
        return in.x > Wreck.DEEP - 0.7 && in.x < Wreck.DEEP + 2.0 && Math.abs(in.z) < 4.0 && in.y > -1.0 && in.y < 4.0;
    }

    /** The earth that filled the open end, with a way through it. It is there as soon as somebody comes. */
    private static void earth(ServerLevel level) {
        BlockPos mark = new BlockPos(EARTH - 2, 70, Math.round((float) Fall.MIDDLE));
        level.getChunkAt(mark);
        if (!level.getBlockState(mark).isAir()) {
            return;
        }
        int middle = (int) Math.floor(Fall.MIDDLE + 0.45);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = EARTH - LONG - 4; x <= EARTH + 6; x++) {
            for (int z = middle - 7; z <= middle + 7; z++) {
                for (int y = 64; y <= 70; y++) {
                    level.getChunkAt(at.set(x, y, z));
                    int from = middle + bend(x);
                    boolean way = z >= from - 1 && z <= from + 1 && x > OUT - 2.2;
                    BlockState put;
                    if (x <= EARTH) {
                        boolean corner = z != from && dice(x * 3, z) > 0.5;
                        put = !way || y < 65 || y > 68 || corner && y == 68 ? soil(x, y, z) : y == 67 && z == from
                                ? Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.LEVEL, Math.clamp(3 + (EARTH - x), 3, 12)) : null;
                    } else {
                        // What of it came in.
                        int reach = x - EARTH, side = Math.abs(z - middle);
                        int high = side <= 1 ? 0 : Math.max(0, Math.min(3, side - 1) - reach / 2 + (dice(x, z) > 0.6 ? 1 : 0));
                        put = y == 65 || y > 65 && y < 65 + high ? side <= 1 || high == 0 ? null : soil(x, y, z) : null;
                    }
                    if (put != null) {
                        level.setBlock(at, put, QUIET);
                    }
                }
            }
        }
    }

    /** The way does not go straight: one sees no end. */
    private static int bend(int x) {
        int in = EARTH - x;
        return in < 3 ? 0 : in < 6 ? 1 : 2;
    }

    private static BlockState soil(int x, int y, int z) {
        double d = dice(x * 5 + y, z * 3 - y);
        return (d > 0.94 ? Blocks.STONE : d > 0.88 ? Blocks.GRAVEL : d > 0.78 ? Blocks.COARSE_DIRT : d > 0.74 ? Blocks.ROOTED_DIRT : Blocks.DIRT).defaultBlockState();
    }

    private static double dice(int x, int z) {
        long n = x * 341873128712L + z * 132897987541L;
        n = (n ^ n >>> 27) * 0x94D049BB133111EBL;
        return ((n ^ n >>> 31) & 0xFFFF) / 65535.0;
    }
}
