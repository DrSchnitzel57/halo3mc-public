package dev.halo3mc.grapple;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Frontier;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** The server's side of grappling hooks: it tells everybody else, fetches what is to be fetched, and shakes whoever is hit. */
public final class Grapples {
    /** What a hook does: nothing any more, it flies, or it holds. */
    public static final int LOOSE = 0, FLIES = 1, HOLDS = 2;

    /** @param who  whose it is; from a player always his own @param what the entity it holds, or -1 @param at where, on that entity or in the world */
    public record Cable(int who, int does, int what, Vec3 at) implements CustomPacketPayload {
        public static final Type<Cable> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "cable"));
        public static final StreamCodec<FriendlyByteBuf, Cable> CODEC = StreamCodec.of((b, c) -> {
            b.writeVarInt(c.who);
            b.writeByte(c.does);
            b.writeVarInt(c.what);
            b.writeDouble(c.at.x);
            b.writeDouble(c.at.y);
            b.writeDouble(c.at.z);
        }, b -> new Cable(b.readVarInt(), b.readByte(), b.readVarInt(), new Vec3(b.readDouble(), b.readDouble(), b.readDouble())));

        @Override
        public Type<Cable> type() {
            return TYPE;
        }
    }

    /** Something on its way to somebody. */
    private record Fetch(ServerLevel level, UUID who, ItemEntity what, long since) {
    }

    private static final Map<UUID, Fetch> FETCHES = new HashMap<>();
    /** When somebody's hook last took hold. */
    private static final Map<UUID, Long> HELD = new HashMap<>();

    /** How good somebody's hook is; both sides have to go by the same. */
    private static final class Seen {
        static final AttachmentType<Integer> STEP = AttachmentRegistry.<Integer>builder().syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.all())
                .copyOnDeath().buildAndRegister(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "hook"));

        static void init() {
        }
    }

    private Grapples() {
    }

    static int step(Player p) {
        Integer step = p.getAttached(Seen.STEP);
        return step == null ? 0 : step;
    }

    /** So many bases have been taken in his world by now. @return what is new about his hook, or null */
    public static String earned(ServerPlayer p, int bases) {
        int before = step(p), now = Grapple.step(bases);
        if (now != before) {
            p.setAttached(Seen.STEP, now);
        }
        return now > before ? Grapple.REELS.get(now).news() : null;
    }

    public static void init() {
        Seen.init();
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> earned(handler.getPlayer(), Frontier.of(server.overworld()).taken()));
        PayloadTypeRegistry.serverboundPlay().register(Cable.TYPE, Cable.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Cable.TYPE, Cable.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Cable.TYPE, (cable, context) -> heard(context.player(), cable));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            FETCHES.remove(handler.getPlayer().getUUID());
            HELD.remove(handler.getPlayer().getUUID());
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> FETCHES.values().removeIf(f -> !fetch(f)));
    }

    /** Whether his hook has taken hold a moment ago. */
    public static boolean holds(ServerPlayer p) {
        return p.level().getGameTime() - HELD.getOrDefault(p.getUUID(), Long.MIN_VALUE / 2) < 40;
    }

    static void heard(ServerPlayer p, Cable c) {
        ServerLevel level = p.level();
        if (c.does < LOOSE || c.does > HOLDS || !Double.isFinite(c.at.x + c.at.y + c.at.z)) {
            return;
        }
        Cable told = new Cable(p.getId(), c.does, c.what, c.at);
        if (c.does == HOLDS) {
            long now = level.getGameTime(), last = HELD.getOrDefault(p.getUUID(), Long.MIN_VALUE / 2);
            Entity what = c.what < 0 ? null : level.getEntity(c.what);
            Vec3 at = what == null ? c.at : Grapple.off(what, c.at, 1.0f);
            if (!Grapple.ready(p) || c.what >= 0 && what == null || at.distanceTo(p.getEyePosition()) > Grapple.reel(p).reach() + 8.0 || now >= last && now - last < Grapple.GAP) {
                return;
            }
            HELD.put(p.getUUID(), now);
            if (what instanceof ItemEntity item && item.isAlive()) {
                FETCHES.put(p.getUUID(), new Fetch(level, p.getUUID(), item, now));
            } else if (what instanceof HaloMobEntity mob && mob.foe(p)) {
                mob.stagger(p.position());
                mob.setTarget(p);
            }
        }
        for (ServerPlayer other : PlayerLookup.tracking(p)) {
            if (other != p) {
                ServerPlayNetworking.send(other, told);
            }
        }
    }

    /** Brings it a tick nearer. @return whether it still is on its way */
    private static boolean fetch(Fetch f) {
        ItemEntity it = f.what;
        ServerPlayer p = f.level.getServer().getPlayerList().getPlayer(f.who);
        if (p == null || !p.isAlive() || p.level() != f.level || !it.isAlive() || f.level.getGameTime() - f.since > 60) {
            return false;
        }
        Vec3 to = p.position().add(0.0, 1.0, 0.0), off = to.subtract(it.position());
        double far = off.length();
        if (far < 1.8) {
            it.setDeltaMovement(Vec3.ZERO);
            it.setNoPickUpDelay();
            it.playerTouch(p);
            return false;
        }
        it.setDeltaMovement(off.scale(Math.min(1.1, far) / far).add(0.0, 0.04, 0.0));
        it.needsSync = true;
        it.syncVelocity = true;
        return true;
    }
}
