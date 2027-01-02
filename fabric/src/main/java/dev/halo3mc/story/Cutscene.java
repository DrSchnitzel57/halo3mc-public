package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server-driven live in-world cutscene coordinator: pulls co-op players in the same dimension
 * into the shared shot, keeps watching players invulnerable, pauses nearby mob aggro and Creeper
 * fuses. They begin together, and it is cut short when all of them want that.
 */
public final class Cutscene {
    public record StartPayload(String id, double x, double y, double z, float yaw, int focusEntityId, UUID session) implements CustomPacketPayload {
        public static final Type<StartPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "cutscene_start"));
        public static final StreamCodec<FriendlyByteBuf, StartPayload> CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.id, 64);
            b.writeDouble(p.x);
            b.writeDouble(p.y);
            b.writeDouble(p.z);
            b.writeFloat(p.yaw);
            b.writeVarInt(p.focusEntityId);
            b.writeUUID(p.session);
        }, b -> new StartPayload(b.readUtf(64), b.readDouble(), b.readDouble(), b.readDouble(), b.readFloat(), b.readVarInt(), b.readUUID()));

        @Override
        public Type<StartPayload> type() {
            return TYPE;
        }
    }

    /** What somebody who watches says: that he can see it all, that he wants to get on, or that he is through. */
    public record SayPayload(UUID session, int what) implements CustomPacketPayload {
        public static final int READY = 0, SKIP = 1, DONE = 2;
        public static final Type<SayPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "cutscene_say"));
        public static final StreamCodec<FriendlyByteBuf, SayPayload> CODEC = StreamCodec.of((b, p) -> {
            b.writeUUID(p.session);
            b.writeByte(p.what);
        }, b -> new SayPayload(b.readUUID(), b.readByte()));

        @Override
        public Type<SayPayload> type() {
            return TYPE;
        }
    }

    /**
     * How a scene stands for everybody who watches it.
     *
     * @param going whether everybody can see it by now
     * @param over  whether all of them wanted to get on
     * @param votes how many do
     * @param of    how many there are
     */
    public record StandsPayload(UUID session, boolean going, boolean over, int votes, int of) implements CustomPacketPayload {
        public static final Type<StandsPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "cutscene_stands"));
        public static final StreamCodec<FriendlyByteBuf, StandsPayload> CODEC = StreamCodec.of((b, p) -> {
            b.writeUUID(p.session);
            b.writeBoolean(p.going);
            b.writeBoolean(p.over);
            b.writeVarInt(p.votes);
            b.writeVarInt(p.of);
        }, b -> new StandsPayload(b.readUUID(), b.readBoolean(), b.readBoolean(), b.readVarInt(), b.readVarInt()));

        @Override
        public Type<StandsPayload> type() {
            return TYPE;
        }
    }

    /** What is likely to be shown before long: whoever gets this reads it while he still walks, and nobody waits for it later. */
    public record SoonPayload(java.util.List<String> ids) implements CustomPacketPayload {
        public static final Type<SoonPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "cutscene_soon"));
        public static final StreamCodec<FriendlyByteBuf, SoonPayload> CODEC = StreamCodec.of((b, p) -> b.writeUtf(String.join(" ", p.ids), 2048),
                b -> new SoonPayload(java.util.List.of(b.readUtf(2048).split(" "))));

        @Override
        public Type<SoonPayload> type() {
            return TYPE;
        }
    }

    /** Ticks after which it begins without whoever still loads the place; a little more than a client takes to give up. */
    private static final int WAITS = 200;

    private static final class Active {
        final UUID session = UUID.randomUUID();
        final ServerLevel level;
        final Vec3 anchor;
        final Audience viewers = new Audience();
        final Runnable onEnd;
        final long beginsBy;
        final long endsAt;
        /** From when on whoever is far away is sent the land where it plays instead of that about him, or never. */
        final long eyesFrom;

        Active(ServerLevel level, Vec3 anchor, long beginsBy, long endsAt, Runnable onEnd, long eyesFrom) {
            this.eyesFrom = eyesFrom;
            this.level = level;
            this.anchor = anchor;
            this.beginsBy = beginsBy;
            this.endsAt = endsAt;
            this.onEnd = onEnd;
        }
    }

    private static final Map<UUID, Active> WATCHING = new HashMap<>();
    private static final Set<Active> RUNNING = new HashSet<>();

    private Cutscene() {
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(StartPayload.TYPE, StartPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StandsPayload.TYPE, StandsPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SoonPayload.TYPE, SoonPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SayPayload.TYPE, SayPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(SayPayload.TYPE, (payload, ctx) -> ctx.server().execute(() -> hears(ctx.player(), payload)));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayer p && watching(p)));
        ServerTickEvents.END_SERVER_TICK.register(Cutscene::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            WATCHING.clear();
            RUNNING.clear();
        });
    }

    /** Tells somebody which ones may come. */
    static void soon(ServerPlayer p, java.util.List<String> ids) {
        if (!ids.isEmpty() && ServerPlayNetworking.canSend(p, SoonPayload.TYPE)) {
            ServerPlayNetworking.send(p, new SoonPayload(ids));
        }
    }

    /** Whether anybody at all watches one. */
    static boolean any() {
        return !WATCHING.isEmpty();
    }

    public static boolean watching(ServerPlayer player) {
        return WATCHING.containsKey(player.getUUID());
    }

    /** Plays a data-driven cutscene live at {@code anchor} for the player and nearby co-op teammates. */
    public static boolean play(ServerPlayer lead, String id, Vec3 anchor, float yaw, int focusEntityId, Runnable onEnd) {
        CutsceneSpec.Definition def = CutsceneSpec.get(id);
        if (def == null || lead.isSpectator() || watching(lead)) {
            if (onEnd != null) onEnd.run();
            return false;
        }
        ServerLevel level = lead.level();
        MinecraftServer server = level.getServer();
        var sequence = def.sequence();
        double seconds = sequence.stream().mapToDouble(CutsceneSpec.Definition::playbackSeconds).sum();
        // Clients end on their actual final frame. Bound protection if a client never responds.
        long deadline = server.getTickCount() + (long) Math.ceil((seconds * 2 + 60) * 20);
        Active active = new Active(level, anchor, server.getTickCount() + WAITS, deadline, onEnd,
                def.film().isEmpty() || !def.room().isEmpty() ? Long.MAX_VALUE : server.getTickCount() + 9L);
        StartPayload packet = new StartPayload(id, anchor.x, anchor.y, anchor.z, yaw, focusEntityId, active.session);
        Story story = Story.of(server);
        for (ServerPlayer p : level.players()) {
            if (watching(p) || p.isSpectator() || !p.isAlive() || !ServerPlayNetworking.canSend(p, StartPayload.TYPE)
                    || (p != lead && p.distanceToSqr(anchor) > 128.0 * 128.0)) continue;
            WATCHING.put(p.getUUID(), active);
            active.viewers.joins(p.getUUID());
            story.startPlayback(p, sequence);
            ServerPlayNetworking.send(p, packet);
        }
        if (active.viewers.over()) {
            if (onEnd != null) onEnd.run();
            return false;
        }
        if (!def.film().isEmpty() && level.isRaining()) {
            server.setWeatherParameters(6000, 0, false, false); // it lets up; nobody would see or hear much of it
        }
        RUNNING.add(active);
        return true;
    }

    /** Shows somebody one of Halo's own, in the rooms it plays in, and brings him back afterwards. */
    public static boolean film(ServerPlayer player, String id) {
        if (CutsceneSpec.get(id).room().isEmpty()) {
            // On the nearest even ground. Where he stands just now may be a hole, or a wood.
            Scout.Stand stand = player.level() != player.level().getServer().overworld() ? null
                    : Scout.stands(player.level(), player.position(), 70.0, new Vec3(-10.0, 0.0, -9.0), new Vec3(10.0, 0.0, 10.0));
            return stand == null ? play(player, id, player.position(), player.getYRot(), -1, () -> { })
                    : play(player, id, stand.at(), stand.yaw(), -1, () -> { });
        }
        if (!dev.halo3mc.arena.Arenas.visit(player, CutsceneSpec.get(id).room())) {
            return false;
        }
        return play(player, id, player.position(), player.getYRot(), -1, () -> dev.halo3mc.arena.Arenas.leave(player));
    }

    /** The opening of the story: how the ship is found, and then the run through it. */
    public static boolean crash(ServerPlayer player) {
        Inside.again(player.level().getServer());
        return Opening.begin(player, true, at -> { });
    }

    /** Whether everybody there has to keep quiet because one of our scenes plays near by: no fight goes on behind people who talk, nor about somebody who only watches. */
    public static boolean quiet(net.minecraft.world.entity.Entity who) {
        for (Active active : RUNNING) {
            if (active.eyesFrom == Long.MAX_VALUE || active.level != who.level()) {
                continue;
            }
            if (who.distanceToSqr(active.anchor) < 130.0 * 130.0) {
                return true;
            }
            for (UUID uid : active.viewers.all()) {
                ServerPlayer p = active.level.getServer().getPlayerList().getPlayer(uid);
                if (p != null && p.level() == active.level && who.distanceToSqr(p) < 80.0 * 80.0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a scene plays so far from somebody that he would not see the land there. */
    public static boolean far(Vec3 from, Vec3 stage) {
        return Math.max(Math.abs(from.x - stage.x), Math.abs(from.z - stage.z)) > 56.0;
    }

    /** From where somebody sees the world just now, when that is not where he stands: a scene may play anywhere, and he himself stays. Null for where he stands. */
    public static net.minecraft.world.level.ChunkPos eyes(ServerPlayer player) {
        Active active = WATCHING.isEmpty() ? null : WATCHING.get(player.getUUID());
        return active == null || active.level != player.level() || player.level().getServer().getTickCount() < active.eyesFrom || !far(player.position(), active.anchor) ? null
                : net.minecraft.world.level.ChunkPos.containing(net.minecraft.core.BlockPos.containing(active.anchor));
    }

    private static net.minecraft.server.level.ServerChunkCache level(Active active) {
        return active.level.getChunkSource();
    }

    private static void hears(ServerPlayer player, SayPayload said) {
        UUID uid = player.getUUID();
        Active active = WATCHING.get(uid);
        if (active == null || !active.session.equals(said.session())) return;
        switch (said.what()) {
            case SayPayload.READY -> active.viewers.sees(uid);
            case SayPayload.SKIP -> active.viewers.wantsOn(uid);
            default -> {
                WATCHING.remove(uid);
                active.viewers.leaves(uid);
            }
        }
        settle(player.level().getServer(), active);
    }

    /** Something about who watches has changed. */
    private static void settle(MinecraftServer server, Active active) {
        if (active.viewers.over()) {
            end(active);
            return;
        }
        boolean over = active.viewers.skipped();
        StandsPayload stands = new StandsPayload(active.session, active.viewers.going(), over, active.viewers.votes(), active.viewers.size());
        for (UUID uid : active.viewers.all()) {
            ServerPlayer p = server.getPlayerList().getPlayer(uid);
            if (p != null && ServerPlayNetworking.canSend(p, StandsPayload.TYPE)) {
                ServerPlayNetworking.send(p, stands);
            }
        }
        if (over) end(active);
    }

    private static void end(Active active) {
        if (!RUNNING.remove(active)) return;
        for (UUID uid : active.viewers.all()) WATCHING.remove(uid, active);
        if (active.onEnd != null) active.onEnd.run();
    }

    private static void tick(MinecraftServer server) {
        if (RUNNING.isEmpty()) return;
        long now = server.getTickCount();
        for (Active active : Set.copyOf(RUNNING)) {
            boolean changed = false;
            for (UUID uid : active.viewers.all()) {
                ServerPlayer p = server.getPlayerList().getPlayer(uid);
                if (p == null || p.level() != active.level || !p.isAlive()) {
                    WATCHING.remove(uid, active);
                    active.viewers.leaves(uid);
                    changed = true;
                }
            }
            if (now >= active.beginsBy && !active.viewers.going()) {
                active.viewers.beginAnyway();
                changed = true;
            }
            if (changed) settle(server, active);
            if (!RUNNING.contains(active)) continue;
            if (now >= active.endsAt) {
                end(active);
                continue;
            }
            if (active.eyesFrom != Long.MAX_VALUE && now % 20 == 0) {
                level(active).addTicketWithRadius(Finale.KEEP, net.minecraft.world.level.ChunkPos.containing(net.minecraft.core.BlockPos.containing(active.anchor)), 6);
            }
            // Keep watching players steady so sprinting into a trigger never slides them off a ledge.
            for (UUID uid : active.viewers.all()) {
                ServerPlayer viewer = server.getPlayerList().getPlayer(uid);
                if (viewer != null) {
                    viewer.setDeltaMovement(Vec3.ZERO);
                }
            }
            // Freeze nearby hostile aggro and Creeper fuses so nobody gets ambushed mid-cutscene.
            if (now % 5 == 0) {
                AABB zone = AABB.ofSize(active.anchor, 96.0, 48.0, 96.0);
                for (Mob mob : active.level.getEntitiesOfClass(Mob.class, zone, Mob::isAlive)) {
                    if (mob.getTarget() instanceof ServerPlayer target && WATCHING.containsKey(target.getUUID())) {
                        mob.setTarget(null);
                    }
                    if (mob instanceof Creeper creeper) {
                        creeper.setSwellDir(-1);
                    }
                }
            }
        }
    }
}
