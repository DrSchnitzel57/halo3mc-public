package dev.halo3mc.frontier;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.SafeGround;
import dev.halo3mc.entity.HaloFactions.Team;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** What server and players tell each other about the places out in the world. */
public final class FrontierNet {
    /** Something happened. @param what one of the words the client knows @param where the name of the place, or empty */
    public record News(String what, String where, String kind) implements CustomPacketPayload {
        public static final Type<News> TYPE = named("frontier_news");
        public static final StreamCodec<FriendlyByteBuf, News> CODEC = StreamCodec.of((b, n) -> {
            b.writeUtf(n.what);
            b.writeUtf(n.where);
            b.writeUtf(n.kind);
        }, b -> new News(b.readUtf(), b.readUtf(), b.readUtf()));

        @Override
        public Type<News> type() {
            return TYPE;
        }
    }

    /** How far a place has been taken, and whether somebody is in the way. */
    public record Taking(String where, float share, boolean contested) implements CustomPacketPayload {
        public static final Type<Taking> TYPE = named("frontier_taking");
        public static final StreamCodec<FriendlyByteBuf, Taking> CODEC = StreamCodec.of((b, t) -> {
            b.writeUtf(t.where);
            b.writeFloat(t.share);
            b.writeBoolean(t.contested);
        }, b -> new Taking(b.readUtf(), b.readFloat(), b.readBoolean()));

        @Override
        public Type<Taking> type() {
            return TYPE;
        }
    }

    /** How somebody with a name stands. @param shield -1 when he has none */
    public record Foe(String name, String epithet, float health, float shield) implements CustomPacketPayload {
        public static final Type<Foe> TYPE = named("frontier_foe");
        public static final StreamCodec<FriendlyByteBuf, Foe> CODEC = StreamCodec.of((b, f) -> {
            b.writeUtf(f.name);
            b.writeUtf(f.epithet);
            b.writeFloat(f.health);
            b.writeFloat(f.shield);
        }, b -> new Foe(b.readUtf(), b.readUtf(), b.readFloat(), b.readFloat()));

        @Override
        public Type<Foe> type() {
            return TYPE;
        }
    }

    /**
     * One place, for the map.
     *
     * @param holder 0 nobody, 1 ours, 2 the Covenant, 3 the Flood
     * @param boss   the name of whoever leads there, or empty
     * @param state  0 as usual, 1 there is a fight, 2 nothing left to do there
     */
    public record Row(long key, String name, String kind, int holder, int x, int y, int z, int level, int orders, int given, String boss, int state, boolean home) {
        private void write(FriendlyByteBuf b) {
            b.writeLong(key);
            b.writeUtf(name);
            b.writeUtf(kind);
            b.writeByte(holder);
            b.writeVarInt(x);
            b.writeVarInt(y);
            b.writeVarInt(z);
            b.writeByte(level);
            b.writeByte(orders);
            b.writeVarInt(given);
            b.writeUtf(boss);
            b.writeByte(state);
            b.writeBoolean(home);
        }

        private static Row read(FriendlyByteBuf b) {
            return new Row(b.readLong(), b.readUtf(), b.readUtf(), b.readByte(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readByte(), b.readByte(), b.readVarInt(), b.readUtf(), b.readByte(),
                    b.readBoolean());
        }
    }

    /** Everything a player knows of. @param open which screen that is for: map, guns, radio, or empty for none @param here the base he is in, or 0 */
    public record Places(String open, long here, List<Row> rows) implements CustomPacketPayload {
        public static final Type<Places> TYPE = named("frontier_places");
        public static final StreamCodec<FriendlyByteBuf, Places> CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.open);
            b.writeLong(p.here);
            b.writeVarInt(p.rows.size());
            p.rows.forEach(r -> r.write(b));
        }, b -> {
            String open = b.readUtf();
            long here = b.readLong();
            List<Row> rows = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) {
                rows.add(Row.read(b));
            }
            return new Places(open, here, rows);
        });

        @Override
        public Type<Places> type() {
            return TYPE;
        }
    }

    /** A player wants something: {@code map}, {@code travel}, {@code home}, {@code call}, {@code gun}, {@code supply}, {@code forge}. */
    public record Ask(String what, long key, String which) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = named("frontier_ask");
        public static final StreamCodec<FriendlyByteBuf, Ask> CODEC = StreamCodec.of((b, a) -> {
            b.writeUtf(a.what);
            b.writeLong(a.key);
            b.writeUtf(a.which);
        }, b -> new Ask(b.readUtf(32), b.readLong(), b.readUtf(64)));

        @Override
        public Type<Ask> type() {
            return TYPE;
        }
    }

    private FrontierNet() {
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> named(String name) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, name));
    }

    static void init() {
        PayloadTypeRegistry.clientboundPlay().register(News.TYPE, News.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Taking.TYPE, Taking.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Foe.TYPE, Foe.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Places.TYPE, Places.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Ask.TYPE, Ask.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Ask.TYPE, (ask, context) -> asked(context.player(), ask));
        ServerPlayerEvents.AFTER_RESPAWN.register((old, now, alive) -> {
            if (!alive) {
                wake(now);
            }
        });
    }

    private static void send(ServerPlayer p, CustomPacketPayload message) {
        if (ServerPlayNetworking.canSend(p, message.type())) {
            ServerPlayNetworking.send(p, message);
        }
    }

    public static void happens(ServerPlayer p, String what, Site where) {
        send(p, new News(what, where == null ? "" : where.name(), where == null ? "" : where.kind.id()));
        Feats.heard(p, what, where);
        if (what.equals("called")) {
            return; // whoever sent it tells what it was
        }
        dev.halo3mc.story.Moments.heard(p, what, where == null ? "" : where.kind.id(), where != null && !where.ours() && !where.done && where.holder != null);
    }

    /** His grappling hook is a better one now. */
    static void hook(ServerPlayer p, String better) {
        send(p, new News("hook", better, ""));
    }

    static void foe(ServerPlayer p, String name, String epithet, float health, float shield) {
        send(p, new Foe(name, epithet, health, shield));
    }

    /** News of somebody with a name. @param more where he is, or what he had */
    static void leader(ServerPlayer p, String what, Leaders.Leader who, String more) {
        send(p, new News(what, who.name() + "\n" + who.epithet(), more));
        Feats.heard(p, what, null);
        dev.halo3mc.story.Moments.heard(p, what, "", true);
    }

    static void taking(ServerPlayer p, Site s, float share, boolean contested) {
        send(p, new Taking(s.name(), share, contested));
    }

    /** Shows somebody what he knows of. */
    /** Somebody wants to change a mark he has set for a map. */
    static void stake(ServerPlayer p, int id) {
        send(p, new Places("stake " + id, 0L, List.of()));
    }

    static void open(ServerPlayer p, String screen, Site here) {
        ServerLevel world = p.level().getServer().getLevel(Level.OVERWORLD);
        Frontier f = Frontier.of(world);
        List<Row> rows = new ArrayList<>();
        for (Site s : f.sites()) {
            if (s.known.contains(p.getUUID())) {
                int holder = s.holder == null || s.done ? 0 : s.holder == Team.UNSC ? 1 : s.holder == Team.FLOOD ? 3 : 2;
                rows.add(new Row(s.key, s.name(), s.kind.id(), holder, s.middle.getX(), s.middle.getY(), s.middle.getZ(), s.level, s.orders, s.given, Leaders.of(s) == null ? "" : Leaders.of(s).name(),
                        s.fighting() ? 1 : s.done ? 2 : 0, f.home(p.getUUID()) == s.key));
            }
        }
        send(p, new Places(screen, here == null ? 0L : here.key, rows));
    }

    // ------------------------------------------------------------------ what players want

    private static void asked(ServerPlayer p, Ask ask) {
        Frontier f = Frontier.of(p.level().getServer().getLevel(Level.OVERWORLD));
        Site s = f.site(ask.key);
        switch (ask.what) {
            case "map" -> open(p, "map", p.level().dimension() == Level.OVERWORLD ? Bases.here(p) : null);
            case "travel" -> {
                String wrong = travel(p, s);
                if (wrong != null) {
                    happens(p, "travel_" + wrong, s);
                }
            }
            case "home" -> {
                if (s != null && s.ours() && s.known.contains(p.getUUID())) {
                    f.home(p.getUUID(), f.home(p.getUUID()) == s.key ? 0L : s.key);
                    happens(p, f.home(p.getUUID()) == 0L ? "home_off" : "home", s);
                }
            }
            case "call" -> {
                String wrong = Bases.call(p, ask.which);
                happens(p, wrong == null ? "called" : "call_" + wrong, Bases.here(p));
                if (wrong == null) {
                    dev.halo3mc.story.Moments.heard(p, "called", ask.which, false);
                }
            }
            case "gun" -> Bases.arm(p, ask.which);
            case "supply" -> {
                String wrong = Bases.supply(p, ask.which);
                happens(p, wrong == null ? "supplied" : "supply_" + wrong, null);
                open(p, "", Bases.here(p));
            }
            case "forge" -> {
                if (!dev.halo3mc.forge.Forge.ask(p, ask.which)) {
                    happens(p, "forge_room", null);
                }
            }
            default -> { }
        }
    }

    /** Takes somebody to a base of ours. @return why not, or null */
    static String travel(ServerPlayer p, Site s) {
        if (s == null || !s.ours() || !s.known.contains(p.getUUID())) {
            return "nowhere";
        }
        if (p.isPassenger() || p.isSpectator() || !p.isAlive()) {
            return "riding";
        }
        if (dev.halo3mc.match.Matches.of((ServerLevel) p.level()) != null || p.level().dimension() != Level.OVERWORLD) {
            return "far";
        }
        ServerLevel level = (ServerLevel) p.level();
        if (p.tickCount - p.getLastHurtByMobTimestamp() < 200 && p.getLastHurtByMob() != null || hunted(level, p)) {
            return "danger";
        }
        BlockPos to = landing(level, s, p);
        if (to == null) {
            return "blocked";
        }
        p.teleportTo(level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, java.util.Set.of(), p.getYRot(), 0.0f, true);
        happens(p, "arrived", s);
        return null;
    }

    private static boolean hunted(ServerLevel level, ServerPlayer p) {
        return !level.getEntitiesOfClass(dev.halo3mc.entity.HaloMobEntity.class, p.getBoundingBox().inflate(32.0), m -> m.isAlive() && m.getTarget() == p).isEmpty();
    }

    /** Firm ground near its middle. */
    static BlockPos landing(ServerLevel level, Site s, ServerPlayer p) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                level.getChunk((s.middle.getX() >> 4) + x, (s.middle.getZ() >> 4) + z);
            }
        }
        for (int ring = 3; ring < 14; ring++) {
            for (int i = 0; i < 12; i++) {
                double a = i * Math.PI / 6.0;
                double x = s.at().x + Math.cos(a) * ring, z = s.at().z + Math.sin(a) * ring;
                BlockPos at = BlockPos.containing(x, Pitch.ground(level, x, z), z);
                if (Math.abs(at.getY() - s.middle.getY()) < 10 && SafeGround.free(level, at, p)) {
                    return at;
                }
            }
        }
        return null;
    }

    /** Whoever died comes back at the base he chose, as long as it is ours. */
    private static void wake(ServerPlayer p) {
        ServerLevel level = p.level().getServer().getLevel(Level.OVERWORLD);
        if (p.level() != level) {
            return; // a match has its own places for that
        }
        Frontier f = Frontier.of(level);
        Site s = f.site(f.home(p.getUUID()));
        if (s == null || !s.ours()) {
            return;
        }
        BlockPos to = landing(level, s, p);
        if (to != null) {
            p.teleportTo(level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, java.util.Set.of(), p.getYRot(), 0.0f, true);
        }
    }

    /** A noise of the menus for one player. */
    public static void sound(ServerPlayer p, String what) {
        send(p, new News("sound", what, ""));
    }
}
