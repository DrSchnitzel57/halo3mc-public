package dev.halo3mc.mark;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.vehicle.Carrier;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The waypoints of Halo's HUD. Whoever wants a player to see one says so every tick; it goes away by itself once
 * nobody does. The game draws them where the thing is that very picture.
 */
public final class Marks {
    /** The pictures on Halo's waypoint sheet: which row, and which in it. */
    public enum Icon {
        PLACE(1, 0), GEM(1, 1), ARROW(1, 2), VOICE(0, 0), CROSS(0, 1), CHECK(0, 2), TARGET(0, 3), DEFEND(0, 4), BOMB(0, 5), FLAG(0, 6),
        SKULL(0, 7), CROWN(0, 8), STAR(0, 9), LOCK(0, 10), ONE(0, 11), TWO(0, 12), THREE(0, 13), FOUR(0, 14), FIVE(0, 15), SIX(0, 16),
        SEVEN(0, 17), EIGHT(0, 18), NINE(0, 19);

        public final int row;
        public final int at;

        Icon(int row, int at) {
            this.row = row;
            this.at = at;
        }
    }

    /** What it is to the one who sees it, which is its colour. */
    public enum Tone { NORMAL, NEUTRAL, ENEMY, DEAD,
        /** Where the story goes on. */
        STORY }

    /**
     * One waypoint.
     *
     * @param entity what it hangs on, or -1 for a place
     * @param marker where on that, by the name of one of its markers; empty for the middle
     * @param at     the place; for one on something, roughly where that is, for when it is too far off to be there
     * @param up     blocks above it
     * @param word   what stands under it, translated where it can be
     * @param far    whether the distance is shown
     */
    public record Mark(String key, int entity, String marker, Vec3 at, float up, Icon icon, Tone tone, String word, boolean far) {
        static final StreamCodec<ByteBuf, Mark> CODEC = StreamCodec.of((buf, m) -> {
            ByteBufCodecs.STRING_UTF8.encode(buf, m.key);
            buf.writeInt(m.entity);
            ByteBufCodecs.STRING_UTF8.encode(buf, m.marker);
            Vec3.STREAM_CODEC.encode(buf, m.at);
            buf.writeFloat(m.up);
            buf.writeByte(m.icon.ordinal());
            buf.writeByte(m.tone.ordinal());
            ByteBufCodecs.STRING_UTF8.encode(buf, m.word);
            buf.writeBoolean(m.far);
        }, buf -> new Mark(ByteBufCodecs.STRING_UTF8.decode(buf), buf.readInt(), ByteBufCodecs.STRING_UTF8.decode(buf),
                Vec3.STREAM_CODEC.decode(buf), buf.readFloat(), Icon.values()[Math.clamp(buf.readByte(), 0, Icon.values().length - 1)],
                Tone.values()[Math.clamp(buf.readByte(), 0, Tone.values().length - 1)], ByteBufCodecs.STRING_UTF8.decode(buf), buf.readBoolean()));

        /** On a thing that may move about. */
        public static Mark on(String key, Entity what, String marker, float up, Icon icon, Tone tone, String word) {
            Vec3 p = what.position();
            if (!marker.isEmpty() && what instanceof Carrier c) {
                double[] from = new double[3];
                Matrix4f m = c.spot(marker, from, new Matrix4f());
                p = m == null ? p : new Vec3(from[0] + m.m30(), from[1] + m.m31(), from[2] + m.m32());
            }
            // Only whoever cannot see the thing needs this, and never to the block.
            Vec3 about = new Vec3(Math.round(p.x / 8.0) * 8.0, Math.round(p.y / 8.0) * 8.0, Math.round(p.z / 8.0) * 8.0);
            return new Mark(key, what.getId(), marker, about, up, icon, tone, word, true);
        }

        public static Mark at(String key, Vec3 where, Icon icon, Tone tone, String word) {
            return new Mark(key, -1, "", where, 0.0f, icon, tone, word, true);
        }
    }

    /** Server to client: everything one player is shown. */
    public record Payload(List<Mark> marks) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "marks"));
        static final StreamCodec<ByteBuf, Payload> CODEC = Mark.CODEC.apply(ByteBufCodecs.list(128)).map(Payload::new, Payload::marks);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static final Map<UUID, Map<String, Mark>> SAID = new HashMap<>();
    private static final Map<UUID, List<Mark>> SENT = new HashMap<>();

    private Marks() {
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Map<String, Mark> said = SAID.remove(player.getUUID());
                List<Mark> now = said == null ? List.of() : new ArrayList<>(said.values());
                if (!now.equals(SENT.getOrDefault(player.getUUID(), List.of()))) {
                    SENT.put(player.getUUID(), now);
                    ServerPlayNetworking.send(player, new Payload(now));
                }
            }
            SAID.clear();
            SENT.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        });
    }

    /** Shows this to a player for the tick. */
    public static void show(ServerPlayer player, Mark mark) {
        SAID.computeIfAbsent(player.getUUID(), id -> new LinkedHashMap<>()).put(mark.key(), mark);
    }

    /** What a player was last shown; for tests. */
    public static List<Mark> shown(ServerPlayer player) {
        return SENT.getOrDefault(player.getUUID(), List.of());
    }
}
