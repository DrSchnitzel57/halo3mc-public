package dev.halo3mc.mind;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.entity.Giant;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.war.War;
import dev.halo3mc.war.Wars;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;

/** What it feels like around a player right now, for the music: who fights him, who has not seen him yet, what is near. */
public final class Mood {
    /** From quiet to loud. */
    public enum Kind { CALM, WARY, EERIE, FIGHT, FLOOD, BIG, WON }

    private static final double NEAR = 56.0;
    private static final double GIANT = 240.0;
    private static final int EVERY = 10;

    /** Server to client: the mood, and how heavy the fight is, 0 to 10. */
    public record Payload(byte kind, byte heat) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "mood"));
        static final StreamCodec<ByteBuf, Payload> CODEC = StreamCodec.of((buf, p) -> buf.writeByte(p.kind).writeByte(p.heat),
                buf -> new Payload(buf.readByte(), buf.readByte()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public Kind mood() {
            return Kind.values()[Math.clamp(kind, 0, Kind.values().length - 1)];
        }
    }

    private static final Map<UUID, Payload> SENT = new HashMap<>();

    private Mood() {
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % EVERY != 0) {
                return;
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Payload now = around(player);
                if ((!now.equals(SENT.get(player.getUUID())) || server.getTickCount() % 100 == 0) && ServerPlayNetworking.canSend(player, Payload.TYPE)) {
                    SENT.put(player.getUUID(), now);
                    ServerPlayNetworking.send(player, now);
                }
            }
            SENT.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        });
    }

    /** What a fighter of this size counts for. */
    private static float weight(HaloMobEntity mob) {
        return Math.clamp(mob.getMaxHealth() / 30.0f, 0.4f, 4.0f);
    }

    public static Payload around(ServerPlayer player) {
        ServerLevel level = player.level();
        float fight = 0.0f;
        float flood = 0.0f;
        float unaware = 0.0f;
        boolean flooded = false;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(NEAR, NEAR * 0.6, NEAR), Entity::isAlive)) {
            if (mob instanceof HaloMobEntity halo) {
                if (!halo.engagesPlayer()) {
                    continue;
                }
                boolean isFlood = halo.team() == HaloFactions.Team.FLOOD;
                flooded |= isFlood;
                Brain.Status status = halo.brain().status();
                if (status == Brain.Status.FIGHT || status == Brain.Status.SEARCH) {
                    float w = weight(halo) * (status == Brain.Status.FIGHT ? 1.0f : 0.35f);
                    fight += w;
                    flood += isFlood ? w : 0.0f;
                } else {
                    unaware += weight(halo);
                }
            } else if (mob instanceof Enemy && mob.getTarget() == player) {
                fight += Math.clamp(mob.getMaxHealth() / 40.0f, 0.3f, 5.0f);
            }
        }
        boolean big = false;
        for (Entity giant : Field.of(level).giants()) {
            big |= giant instanceof HaloScarab && giant.isAlive() && giant.distanceToSqr(player) < GIANT * GIANT && ((Giant) giant).side() != null;
        }
        boolean won = false;
        for (War war : Wars.in(level)) {
            if (war.near(player.position())) {
                War.Stage s = war.stage();
                won |= s == War.Stage.WON;
                big |= s == War.Stage.SCARAB || s == War.Stage.FIGHT || s == War.Stage.MELTDOWN;
            }
        }
        int heat = Math.clamp(Math.round(fight), 0, 10);
        Kind kind = won ? Kind.WON : big ? Kind.BIG : fight >= 1.5f && flood > fight * 0.5f ? Kind.FLOOD : fight >= 1.5f ? Kind.FIGHT
                : flooded ? Kind.EERIE : unaware + fight >= 1.0f ? Kind.WARY : Kind.CALM;
        return new Payload((byte) kind.ordinal(), (byte) heat);
    }
}
