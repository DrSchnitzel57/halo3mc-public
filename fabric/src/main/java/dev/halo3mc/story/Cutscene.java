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
 * fuses, and supports skipping.
 */
public final class Cutscene {
    public record StartPayload(String id, double x, double y, double z, float yaw, int focusEntityId) implements CustomPacketPayload {
        public static final Type<StartPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "cutscene_start"));
        public static final StreamCodec<FriendlyByteBuf, StartPayload> CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.id, 64);
            b.writeDouble(p.x);
            b.writeDouble(p.y);
            b.writeDouble(p.z);
            b.writeFloat(p.yaw);
            b.writeVarInt(p.focusEntityId);
        }, b -> new StartPayload(b.readUtf(64), b.readDouble(), b.readDouble(), b.readDouble(), b.readFloat(), b.readVarInt()));

        @Override
        public Type<StartPayload> type() {
            return TYPE;
        }
    }

    public record SkipPayload(String id) implements CustomPacketPayload {
        public static final Type<SkipPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "cutscene_skip"));
        public static final StreamCodec<FriendlyByteBuf, SkipPayload> CODEC = StreamCodec.of(
                (b, p) -> b.writeUtf(p.id, 64), b -> new SkipPayload(b.readUtf(64)));

        @Override
        public Type<SkipPayload> type() {
            return TYPE;
        }
    }

    private static final class Active {
        final String id;
        final ServerLevel level;
        final Vec3 anchor;
        final Set<UUID> viewers = new HashSet<>();
        final Runnable onEnd;
        long endsAt;

        Active(String id, ServerLevel level, Vec3 anchor, long endsAt, Runnable onEnd) {
            this.id = id;
            this.level = level;
            this.anchor = anchor;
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
        PayloadTypeRegistry.serverboundPlay().register(SkipPayload.TYPE, SkipPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(SkipPayload.TYPE, (payload, ctx) ->
                ctx.server().execute(() -> finishViewer(ctx.player(), payload.id())));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayer p && watching(p)));
        ServerTickEvents.END_SERVER_TICK.register(Cutscene::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            WATCHING.clear();
            RUNNING.clear();
        });
    }

    public static boolean watching(ServerPlayer player) {
        return WATCHING.containsKey(player.getUUID());
    }

    /** Plays a data-driven cutscene live at {@code anchor} for the player and nearby co-op teammates. */
    public static boolean play(ServerPlayer lead, String id, Vec3 anchor, float yaw, int focusEntityId, Runnable onEnd) {
        CutsceneSpec.Definition def = CutsceneSpec.get(id);
        if (def == null || lead.isSpectator()) {
            if (onEnd != null) onEnd.run();
            return false;
        }
        ServerLevel level = lead.level();
        MinecraftServer server = level.getServer();
        long ticks = Math.max(20L, Math.round(def.duration() * 20.0));
        Active active = new Active(id, level, anchor, server.getTickCount() + ticks, onEnd);
        StartPayload packet = new StartPayload(id, anchor.x, anchor.y, anchor.z, yaw, focusEntityId);

        for (ServerPlayer p : level.players()) {
            if (p != lead && (p.isSpectator() || p.distanceToSqr(anchor) > 128.0 * 128.0)) {
                continue;
            }
            WATCHING.put(p.getUUID(), active);
            active.viewers.add(p.getUUID());
            if (ServerPlayNetworking.canSend(p, StartPayload.TYPE)) {
                ServerPlayNetworking.send(p, packet);
            }
        }
        RUNNING.add(active);

        if (!def.scene().isEmpty() && Script.scene(def.scene()) != null) {
            Story.of(server).once(lead, def.scene(), Story.Rank.STORY);
        }
        return true;
    }

    private static void finishViewer(ServerPlayer player, String id) {
        Active active = WATCHING.remove(player.getUUID());
        if (active == null || (!id.isEmpty() && !active.id.equals(id))) {
            return;
        }
        active.viewers.remove(player.getUUID());
        if (active.viewers.isEmpty() && RUNNING.remove(active) && active.onEnd != null) {
            active.onEnd.run();
        }
    }

    private static void tick(MinecraftServer server) {
        if (RUNNING.isEmpty()) {
            return;
        }
        long now = server.getTickCount();
        for (Active active : Set.copyOf(RUNNING)) {
            active.viewers.removeIf(uid -> server.getPlayerList().getPlayer(uid) == null);
            if (active.viewers.isEmpty() || now >= active.endsAt) {
                for (UUID uid : active.viewers) {
                    WATCHING.remove(uid);
                }
                RUNNING.remove(active);
                if (active.onEnd != null) {
                    active.onEnd.run();
                }
                continue;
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
