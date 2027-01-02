package dev.halo3mc.story;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The run through the half ship while it comes down: along the torn corridor, whose lengths break away behind whoever runs there, to the rifle
 * at its end, and then in forty seconds to the cryo tubes. Everybody has to make it. There is one ship, so one party at a time.
 */
public final class Fall {
    public static final String MAP = "dawn";

    public enum Stage {
        /** Along the torn corridor. */
        WAY,
        /** At the rifle, until Cortana has said how long there is. */
        LOCKER,
        /** Forty seconds. */
        RUN,
        /** Everybody lies in his tube. */
        TUBE,
        /** The screen is black. */
        DARK,
        /** It lies there, and one can walk about in it. */
        WRECK
    }

    /** The torn corridor runs along x, {@link #LENGTHS} times as far as its ribs are apart, until {@link #END}. {@code wreck.py} says the same. */
    public static final double END = -18.243, RIB = 3.048, MIDDLE = -39.948, FLOOR = 65.36;
    public static final int LENGTHS = 17;
    /** What of the floor goes, along x. */
    public static final double HOLE = END - 9 * RIB, BEYOND = END - 7 * RIB;
    /** Ticks until the first length goes, and from one to the next. */
    public static final int FIRST = 70, NEXT = 19;
    /** Ticks there are to get to the tubes, and that the tubes take to close. */
    private static final int PATIENCE = 400;
    public static final int TIME = 800, CLOSING = 110;
    public static final Vec3 RIFLE = new Vec3(2.9, FLOOR, -40.5);
    private static final Vec3 START = new Vec3(-56.0, FLOOR + 0.02, MIDDLE), AGAIN = new Vec3(-3.0, FLOOR + 0.02, MIDDLE);
    /** Where the tubes stand, along z. */
    public static final double[] TUBES = {21.28, 24.32, 27.43, 30.46};
    public static final double TUBE = -0.67;
    /** What lies across the way: from z, to z, from y, to y. One jumps over the first and ducks under the second. */
    public static final double[][] BARS = {{-19.0, -18.0, FLOOR, 66.0}, {-4.0, -3.0, 67.0, 70.0}};

    private static Fall on;

    private static final class Runner {
        int tube = -1;
        boolean armed;
        /** Ticks he cannot be lost again. */
        int safe;
        /** Whether he sees it. Until all do, nobody falls and nothing breaks. */
        boolean ready;
    }

    private final ServerLevel level;
    private final Runnable then;
    private final Map<UUID, Runner> who = new LinkedHashMap<>();
    private final Set<BlockPos> put = new java.util.HashSet<>();
    private Stage stage = Stage.WAY;
    private int since;
    /** Ticks it has been waiting for somebody's files, or -1 once it has begun. */
    private int waits;
    private int falling;
    private boolean stopped;
    private int floor = -1;
    /** Whether it is still on the rack. */
    private boolean rifle = true;

    private Fall(ServerLevel level, Runnable then) {
        this.level = level;
        this.then = then;
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(FallMessage.TYPE, FallMessage.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(FallReady.TYPE, FallReady.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(FallReady.TYPE, (payload, ctx) -> ctx.server().execute(() -> {
            if (in(ctx.player())) {
                on.who.get(ctx.player().getUUID()).ready = true;
            }
        }));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !(entity instanceof ServerPlayer p && in(p)));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (on != null) {
                on.tick();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> on = null);
    }

    public static boolean in(ServerPlayer p) {
        return on != null && on.who.containsKey(p.getUUID());
    }

    /**
     * Puts them into the ship.
     *
     * @param then what comes after it, when everybody has made it
     * @return false when it cannot be: the files lack it, or others are in it
     */
    public static boolean begin(List<ServerPlayer> party, Runnable then) {
        if (on != null || party.isEmpty() || party.size() > TUBES.length) {
            return false;
        }
        for (ServerPlayer p : party) {
            if (!MAP.equals(Arenas.mapOf(p.level())) && !Arenas.visit(p, MAP)) {
                return false;
            }
        }
        on = new Fall(party.getFirst().level(), then);
        party.forEach(p -> on.who.put(p.getUUID(), new Runner()));
        on.bars(true);
        on.back(false);
        return true;
    }

    /** The same for somebody and whoever stands around him; they go back to where they came from after it. */
    public static boolean begin(ServerPlayer lead) {
        List<ServerPlayer> party = lead.level().getServer().getPlayerList().getPlayers().stream()
                .filter(o -> o == lead || o.level() == lead.level() && o.distanceTo(lead) < 64.0f).limit(TUBES.length).toList();
        return begin(party, () -> party.forEach(Arenas::leave));
    }

    private List<ServerPlayer> all() {
        List<ServerPlayer> out = new ArrayList<>();
        who.keySet().removeIf(id -> {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
            boolean here = p != null && p.level() == level && p.isAlive();
            if (here) {
                out.add(p);
            } else if (p != null) {
                ServerPlayNetworking.send(p, new FallMessage(-1, 0, 0, -1, -1, false, false));
            }
            return !here;
        });
        return out;
    }

    private void tell(List<ServerPlayer> to, boolean again) {
        for (ServerPlayer p : to) {
            if (ServerPlayNetworking.canSend(p, FallMessage.TYPE)) {
                ServerPlayNetworking.send(p, new FallMessage(stage.ordinal(), since, falling, floor, who.get(p.getUUID()).tube, rifle, again));
            }
        }
    }

    private void become(Stage next, List<ServerPlayer> all) {
        stage = next;
        since = 0;
        tell(all, false);
    }

    /** Puts everybody where the stage begins. */
    private void back(boolean again) {
        boolean way = stage == Stage.WAY;
        since = 0;
        if (way) {
            falling = 0;
            floor = -1;
        }
        Vec3 at = way ? START : AGAIN;
        List<ServerPlayer> all = all();
        int n = 0;
        for (ServerPlayer p : all) {
            Runner r = who.get(p.getUUID());
            r.tube = -1;
            r.safe = 20;
            p.teleportTo(level, at.x - n / 2 * 1.2, at.y, at.z + (n % 2 == 0 ? 0.0 : 1.2), Set.of(), -90.0f, 0.0f, true);
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0.0;
            n++;
        }
        tell(all, again);
    }

    /** Whoever comes by takes it. With friends there is one for everybody. */
    private boolean arms(ServerPlayer p, Runner r) {
        if (r.armed || p.distanceToSqr(RIFLE.x, p.getY(), RIFLE.z) > 2.3 * 2.3 || Math.abs(p.getY() - FLOOR) > 2.0) {
            return false;
        }
        r.armed = true;
        ItemStack gun = HaloGroundWeaponEntity.freshStack("assault_rifle");
        if (!gun.isEmpty() && !p.getInventory().contains(s -> s.is(gun.getItem()))) {
            if (p.getMainHandItem().isEmpty()) {
                p.setItemInHand(InteractionHand.MAIN_HAND, gun);
            } else {
                p.getInventory().add(gun);
            }
        }
        boolean news = rifle;
        rifle = false;
        return news;
    }

    /** What lies across the way can be seen; what stops one there is not. */
    private void bars(boolean there) {
        if (!there) {
            put.forEach(p -> level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState()));
            put.clear();
            return;
        }
        for (double[] b : BARS) {
            for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(1.0, b[2], b[0] + 0.01), BlockPos.containing(9.0, b[3] - 0.01, b[1] - 0.01))) {
                if (level.getBlockState(p).isAir()) {
                    level.setBlockAndUpdate(p, Blocks.BARRIER.defaultBlockState());
                    put.add(p.immutable());
                }
            }
        }
    }

    private void tick() {
        List<ServerPlayer> all = all();
        if (all.isEmpty()) {
            over();
            return;
        }
        if (waits >= 0) {
            boolean go = ++waits > PATIENCE || all.stream().allMatch(p -> who.get(p.getUUID()).ready);
            all.forEach(p -> p.setNoGravity(!go));
            if (go) {
                waits = -1;
                tell(all, false);
            }
            return;
        }
        since++;
        falling++;
        if (floor >= 0) {
            floor++;
        }
        boolean lost = false;
        for (ServerPlayer p : all) {
            Runner r = who.get(p.getUUID());
            if (r.safe > 0) {
                r.safe--;
            } else if (r.tube < 0 && stage.ordinal() <= Stage.RUN.ordinal()) {
                lost |= p.getY() < FLOOR - 4.0 || p.getX() < front() - 1.0;
            }
        }
        if (lost) {
            back(true);
            return;
        }
        boolean taken = false;
        for (ServerPlayer p : all) {
            taken |= arms(p, who.get(p.getUUID()));
        }
        if (taken) {
            tell(all, false);
        }
        switch (stage) {
            case WAY -> {
                double far = all.stream().mapToDouble(ServerPlayer::getX).max().orElse(START.x);
                if (floor < 0 && (since > 50 || far > HOLE - 9.0)) {
                    floor = 0;
                    tell(all, false);
                    Story.show(all.getFirst(), "m01_way", 0);
                }
                if (far > END + 12.0) {
                    Story.show(all.getFirst(), "m01_locker", 0);
                    become(Stage.LOCKER, all);
                }
            }
            case LOCKER -> {
                if (since > until()) {
                    become(Stage.RUN, all);
                }
            }
            case RUN -> {
                if (since > TIME) {
                    back(true);
                    return;
                }
                boolean news = false;
                for (ServerPlayer p : all) {
                    Runner r = who.get(p.getUUID());
                    news |= r.tube < 0 && climbs(p, r);
                }
                if (news) {
                    tell(all, false);
                }
                if (all.stream().allMatch(p -> who.get(p.getUUID()).tube >= 0)) {
                    become(Stage.TUBE, all);
                }
            }
            case TUBE -> {
                if (since > CLOSING) {
                    become(Stage.DARK, all);
                }
            }
            case WRECK -> over();
            case DARK -> {
                if (since == 50) {
                    Story.show(all.getFirst(), "m01_dark", 0);
                }
                if (since > 50 + Script.scene("m01_dark").ticks(0) + 20) {
                    over();
                }
            }
        }
        for (ServerPlayer p : all) {
            Runner r = who.get(p.getUUID());
            if (r.tube >= 0 && p.distanceToSqr(seat(r.tube)) > 0.04) {
                p.teleportTo(level, seat(r.tube).x, seat(r.tube).y, seat(r.tube).z, Set.of(), -90.0f, 0.0f, true);
            }
        }
    }

    /** Until she says where he has to go. */
    private static int until() {
        float ticks = 0.0f;
        for (Script.Line l : Script.scene("m01_locker").talks().getFirst()) {
            if (l.says().contains("cryo tube")) {
                break;
            }
            ticks += l.seconds() * 20.0f + 9.0f;
        }
        return Math.round(ticks);
    }

    /** Behind this nothing is left. */
    private double front() {
        return front(falling);
    }

    public static double front(int falling) {
        int gone = Math.clamp((falling - FIRST) / NEXT + (falling >= FIRST ? 1 : 0), 0, LENGTHS);
        return gone == 0 ? -1000.0 : END - (LENGTHS - gone) * RIB;
    }

    public static Vec3 seat(int tube) {
        return new Vec3(TUBE + 0.15, 65.0, TUBES[tube]);
    }

    /** The first free tube somebody has come to. */
    private boolean climbs(ServerPlayer p, Runner r) {
        for (int t = 0; t < TUBES.length; t++) {
            int tube = t;
            if (new AABB(TUBE - 1.0, 63.0, TUBES[t] - 1.2, TUBE + 2.0, 68.0, TUBES[t] + 1.2).contains(p.position())
                    && who.values().stream().noneMatch(o -> o.tube == tube)) {
                r.tube = t;
                p.setDeltaMovement(Vec3.ZERO);
                return true;
            }
        }
        return false;
    }

    private void over() {
        bars(false);
        boolean made = stage == Stage.DARK && !stopped;
        List<ServerPlayer> all = all();
        on = null;
        for (ServerPlayer p : all) {
            p.setNoGravity(false);
            ServerPlayNetworking.send(p, new FallMessage(-1, 0, 0, -1, -1, false, false));
        }
        if (made && then != null) {
            then.run();
        }
    }

    /** For tests, and for whoever wants to get out. */
    public static void stop(MinecraftServer server) {
        if (on != null) {
            on.stopped = true;
            on.over();
        }
    }
}
