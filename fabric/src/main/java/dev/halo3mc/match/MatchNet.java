package dev.halo3mc.match;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.MapThings.Thing;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

/** What server and players tell each other about matches. */
public final class MatchNet {
    /** How the match stands; nothing when it is over and gone. */
    public record State(Optional<MatchView> view) implements CustomPacketPayload {
        public static final Type<State> TYPE = named("match");
        public static final StreamCodec<FriendlyByteBuf, State> CODEC = StreamCodec.of((b, s) -> {
            b.writeBoolean(s.view.isPresent());
            s.view.ifPresent(v -> v.write(b));
        }, b -> new State(b.readBoolean() ? Optional.of(MatchView.read(b)) : Optional.empty()));

        @Override
        public Type<State> type() {
            return TYPE;
        }
    }

    /**
     * Something happened, by the name Halo's own files have for it.
     *
     * @param cause  the seat of whoever did it, less than 0 for nobody
     * @param effect the seat of whomever it was done to
     */
    /** @param number which territory it is about, or 0 */
    public record Happens(String kind, String what, int cause, int effect, int number) implements CustomPacketPayload {
        public static final Type<Happens> TYPE = named("match_news");
        public static final StreamCodec<FriendlyByteBuf, Happens> CODEC = StreamCodec.of((b, h) -> {
            b.writeUtf(h.kind);
            b.writeUtf(h.what);
            b.writeByte(h.cause);
            b.writeByte(h.effect);
            b.writeByte(h.number);
        }, b -> new Happens(b.readUtf(), b.readUtf(), b.readByte(), b.readByte(), b.readByte()));

        @Override
        public Type<Happens> type() {
            return TYPE;
        }
    }

    /** The land a battle royale is played on, for the map of it. */
    public record Land(dev.halo3mc.arena.Chart chart) implements CustomPacketPayload {
        public static final Type<Land> TYPE = named("match_land");
        public static final StreamCodec<FriendlyByteBuf, Land> CODEC = StreamCodec.of((b, l) -> l.chart.write(b), b -> new Land(dev.halo3mc.arena.Chart.read(b)));

        @Override
        public Type<Land> type() {
            return TYPE;
        }
    }

    /** He has picked something up. */
    public record Took(String item) implements CustomPacketPayload {
        public static final Type<Took> TYPE = named("match_took");
        public static final StreamCodec<FriendlyByteBuf, Took> CODEC = StreamCodec.of((b, t) -> b.writeUtf(t.item), b -> new Took(b.readUtf()));

        @Override
        public Type<Took> type() {
            return TYPE;
        }
    }

    /** A player wants something: {@code swap}, {@code left}, {@code drop}, {@code leave}. */
    public record Ask(String what) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = named("match_ask");
        public static final StreamCodec<FriendlyByteBuf, Ask> CODEC = StreamCodec.of((b, a) -> b.writeUtf(a.what), b -> new Ask(b.readUtf(32)));

        @Override
        public Type<Ask> type() {
            return TYPE;
        }
    }

    private MatchNet() {
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> named(String name) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, name));
    }

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Happens.TYPE, Happens.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Took.TYPE, Took.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Land.TYPE, Land.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Ask.TYPE, Ask.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Ask.TYPE, (ask, context) -> Matches.ask(context.player(), ask.what()));
    }

    private static void send(ServerPlayer p, CustomPacketPayload message) {
        if (p != null && ServerPlayNetworking.canSend(p, message.type())) {
            ServerPlayNetworking.send(p, message);
        }
    }

    private static ServerPlayer player(Match m, Seat s) {
        return s.bot || !s.here ? null : m.level.getServer().getPlayerList().getPlayer(s.id);
    }

    /** Whether somebody's game can say what it sees. */
    static boolean hears(Match m, Seat s) {
        ServerPlayer p = player(m, s);
        return p != null && ServerPlayNetworking.canSend(p, State.TYPE);
    }

    /** Something everybody hears about. */
    static void happens(Match m, String what, Seat cause, Seat effect) {
        happens(m, what, cause, effect, 0);
    }

    static void happens(Match m, String what, Seat cause, Seat effect, int number) {
        if (m.listener != null) {
            m.listener.accept(what);
        }
        Happens h = new Happens(m.rules.kind, what, m.seats.indexOf(cause), m.seats.indexOf(effect), number);
        for (Seat s : m.seats) {
            send(player(m, s), h);
        }
    }

    /** Something only one of them is told. */
    static void tell(Match m, Seat to, String what, Seat cause, Seat effect) {
        send(player(m, to), new Happens(m.rules.kind, what, m.seats.indexOf(cause), m.seats.indexOf(effect), 0));
    }

    static void took(ServerPlayer p, Item item) {
        send(p, new Took(BuiltInRegistries.ITEM.getKey(item).getPath()));
    }

    static void land(ServerPlayer p, dev.halo3mc.arena.Chart chart) {
        send(p, new Land(chart));
    }

    static void closed(Match m) {
        for (Seat s : m.seats) {
            send(player(m, s), new State(Optional.empty()));
        }
    }

    static void nothing(ServerPlayer p) {
        send(p, new State(Optional.empty()));
    }

    /** Tells everybody how it stands. */
    static void state(Match m) {
        List<MatchView.Chair> chairs = new ArrayList<>();
        for (Seat s : m.seats) {
            chairs.add(new MatchView.Chair(s.id, s.name, s.bot, s.team < 0 && m.rules.kind.equals(Royale.KIND) ? s.pack : s.team, s.colour(), s.total(), s.kills, s.deaths, s.assists, s.best, s.here, s.alive() || s.away,
                    s.zombie, s.crowned, s.alive() ? s.body.getId() : -1, s.medals.values().stream().mapToInt(i -> i).sum(),
                    s.traits.first == null || s.traits.first.isEmpty() ? "assault_rifle" : s.traits.first));
        }
        int[] points = new int[m.teams];
        for (int i = 0; i < points.length; i++) {
            points[i] = m.points[i] + m.earlier[i];
        }
        int clock = m.stage == Match.Stage.PLAY ? m.mode.clock() : -1;
        int left = clock >= 0 ? clock : m.until == 0 ? -1 : (int) Math.max(0, m.until - m.now());
        for (int i = 0; i < m.seats.size(); i++) {
            Seat s = m.seats.get(i);
            ServerPlayer p = player(m, s);
            if (p == null) {
                continue;
            }
            List<MatchView.Sign> signs = new ArrayList<>();
            if (m.stage == Match.Stage.PLAY) {
                List<Mode.Mark> marks = new ArrayList<>();
                m.mode.marks(s, marks);
                for (Mode.Mark k : marks) {
                    signs.add(new MatchView.Sign(k.kind(), k.at(), k.team(), m.seats.indexOf(k.who()), k.share(), k.label().isEmpty() ? 0 : Integer.parseInt(k.label()),
                            0, 0, 0, 0, 0, 0));
                }
                if (m.field != null && !m.wide()) {
                    signs.add(new MatchView.Sign("edge", new net.minecraft.world.phys.Vec3(m.field.x, m.field.low, m.field.z), -1, -1, s.strays > 0 ? 1.0f - (float) s.strays / Match.STRAYS : -1.0f,
                            (Match.STRAYS - s.strays + 19) / 20, 2, m.field.reach, 0, 0, 0, 0));
                }
                List<Mode.Place> places = new ArrayList<>();
                m.mode.places(places);
                for (Mode.Place at : places) {
                    signs.add(new MatchView.Sign("place", at.at(), at.team(), -1, -1.0f, 0, at.shape(), at.wide(), at.deep(), at.up(), at.down(), at.turn()));
                }
            }
            int back = s.alive() || s.away ? 0 : s.back == Long.MAX_VALUE || s.back == 0 ? -1 : (int) Math.max(1, s.back - m.now());
            Spawns.Place shown = m.shown(s);
            send(p, new State(Optional.of(new MatchView(m.map, m.rules.kind, m.rules.title, m.stage.ordinal(), left, m.goal(), m.round,
                    Math.max(1, m.rules.whole("miscellaneous_options/number_of_rounds", 1)), m.teams, points, chairs, signs, i, back,
                    m.seats.indexOf(s.killer), s.corpse, m.mode.carries(s), s.traits.tracker, m.mode.note(), m.where(s), m.setup.survival(),
                    shown == null ? null : shown.at(), shown == null ? 0.0f : shown.yaw()))));
        }
    }
}
