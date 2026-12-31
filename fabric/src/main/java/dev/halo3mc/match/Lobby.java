package dev.halo3mc.match;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.Build;
import dev.halo3mc.arena.Wilds;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/** Where people meet before a match: one of them chooses what is played, everybody chooses his team, and off they go. */
public final class Lobby {
    /**
     * The lobby as one of those in it sees it.
     *
     * @param team   less than 0 for wherever there is room
     * @param maps   the maps this world has
     * @param around who else is on the server and could be asked
     * @param opens  whether to show it even when it is not on the screen
     * @param going  a match that can be joined, in words; empty for none
     * @param making how far the land for the next one is, less than 0 when none is being made
     */
    public record View(Setup setup, UUID host, List<Member> members, List<String> maps, List<String> around, boolean opens, String going, float making)
            implements CustomPacketPayload {
        public record Member(UUID id, String name, int team) {
        }

        public static final Type<View> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "lobby"));
        public static final StreamCodec<FriendlyByteBuf, View> CODEC = StreamCodec.of((b, v) -> {
            Setup.STREAM.encode(b, v.setup);
            b.writeUUID(v.host);
            b.writeVarInt(v.members.size());
            for (Member m : v.members) {
                b.writeUUID(m.id);
                b.writeUtf(m.name);
                b.writeByte(m.team);
            }
            names(b, v.maps);
            names(b, v.around);
            b.writeBoolean(v.opens);
            b.writeUtf(v.going);
            b.writeFloat(v.making);
        }, b -> {
            Setup setup = Setup.STREAM.decode(b);
            UUID host = b.readUUID();
            List<Member> members = new ArrayList<>();
            for (int n = Math.min(256, b.readVarInt()); n > 0; n--) {
                members.add(new Member(b.readUUID(), b.readUtf(), b.readByte()));
            }
            return new View(setup, host, members, names(b), names(b), b.readBoolean(), b.readUtf(), b.readFloat());
        });

        /** Takes note of what maps are called that somebody built. */
        public View named() {
            List<String> ids = new ArrayList<>();
            for (String m : maps) {
                int cut = m.indexOf('\t');
                if (cut > 0) {
                    Arenas.TITLES.put(m.substring(0, cut), m.substring(cut + 1));
                }
                ids.add(cut > 0 ? m.substring(0, cut) : m);
            }
            return new View(setup, host, members, ids, around, opens, going, making);
        }

        private static void names(FriendlyByteBuf b, List<String> all) {
            b.writeVarInt(all.size());
            all.forEach(b::writeUtf);
        }

        private static List<String> names(FriendlyByteBuf b) {
            List<String> all = new ArrayList<>();
            for (int n = Math.min(256, b.readVarInt()); n > 0; n--) {
                all.add(b.readUtf());
            }
            return all;
        }

        @Override
        public Type<View> type() {
            return TYPE;
        }
    }

    /** What somebody does in the lobby. {@code name} is a player or a number, as it goes with the act. */
    public record Act(String what, String name, Setup setup) implements CustomPacketPayload {
        public static final Type<Act> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "lobby_act"));
        public static final StreamCodec<FriendlyByteBuf, Act> CODEC = StreamCodec.of((b, a) -> {
            b.writeUtf(a.what);
            b.writeUtf(a.name);
            Setup.STREAM.encode(b, a.setup);
        }, b -> new Act(b.readUtf(32), b.readUtf(64), Setup.STREAM.decode(b)));

        @Override
        public Type<Act> type() {
            return TYPE;
        }
    }

    /** The world that is there for nothing but matches. */
    public static final String WORLD = "Halo 3 Matches";

    private static final Map<UUID, Integer> MEMBERS = new LinkedHashMap<>();
    private static Setup setup = Setup.USUAL;
    private static UUID host;
    /** What they have been told of the land that is being made. */
    private static float told = -1.0f;

    private Lobby() {
    }

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(View.TYPE, View.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Act.TYPE, Act.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Act.TYPE, (act, context) -> act(context.player(), act));
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.LEAVE.register(Lobby::leave);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> {
            if (!server.getPlayerList().getPlayers().contains(handler.player)) {
                return;
            }
            if (ours(server)) {
                enter(handler.player); // there is nothing else to do in that world
            } else if (host != null) {
                tell(server, null); // he can be asked now
            }
        }));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            float now = Wilds.share(server);
            if (server.getTickCount() % 5 == 0 && now != told) {
                told = now;
                tell(server, null);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            boolean ours = ours(server);
            dev.halo3mc.HaloSettings.quiet(ours);
            if (ours) {
                // Who waits for a match is left in peace.
                server.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, false, server);
                server.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MONSTERS, false, server);
            }
        });
        // Where people wait for a match nobody lives, and nobody comes to harm.
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((who, level) -> {
            if (who instanceof net.minecraft.world.entity.Mob && waiting(level)) {
                who.discard();
            }
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.register((who, source, amount) ->
                !(who instanceof ServerPlayer && waiting(who.level())));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            dev.halo3mc.HaloSettings.quiet(false);
            told = -1.0f;
            MEMBERS.clear();
            host = null;
            setup = Setup.USUAL;
        });
    }

    private static List<ServerPlayer> here(MinecraftServer server) {
        return MEMBERS.keySet().stream().map(id -> server.getPlayerList().getPlayer(id)).filter(java.util.Objects::nonNull).toList();
    }

    /** Whether he is waiting for a match, or in the world that is there for nothing else. */
    public static boolean holds(ServerPlayer p) {
        return MEMBERS.containsKey(p.getUUID()) || ours(p.level().getServer());
    }

    /** Whether a level is the one people wait in, in the world for matches. */
    private static boolean waiting(net.minecraft.world.level.Level level) {
        return level.dimension() == net.minecraft.world.level.Level.OVERWORLD && level.getServer() != null && ours(level.getServer());
    }

    /** Whether this is the world that is there for nothing but matches. */
    public static boolean ours(MinecraftServer server) {
        return server.getWorldData().getLevelName().equals(WORLD);
    }

    /**
     * What is known of somebody who comes into the world for matches: what he owns, but nothing of what he was doing. He
     * always begins in the lobby, alive, wherever he was when he left.
     */
    public static CompoundTag arrives(CompoundTag saved) {
        CompoundTag now = saved.copy();
        for (String what : List.of("Pos", "Dimension", "Motion", "RootVehicle", "Health", "DeathTime", "fall_distance", "respawn", "active_effects")) {
            now.remove(what);
        }
        if (now.getIntOr("playerGameType", 0) == GameType.SPECTATOR.getId()) {
            now.putInt("playerGameType", GameType.SURVIVAL.getId());
        }
        return now;
    }

    /**
     * Takes somebody out of whatever he is doing, back to where he lives and as he was there. Everything new begins with
     * this, so that nothing he did before can reach for him again.
     *
     * @return him, who is somebody new when he was dead
     */
    public static ServerPlayer home(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        if (p.isDeadOrDying()) {
            p = server.getPlayerList().respawn(p, false, net.minecraft.world.entity.Entity.RemovalReason.KILLED);
        }
        for (Match m : Matches.all(server)) {
            Matches.leave(m, p);
        }
        Kept.give(p);
        Arenas.leave(p);
        return p;
    }

    /** Takes somebody to one of Halo's places, whatever he was doing. @return false when it is not there or others play on it */
    public static boolean visit(ServerPlayer p, String map) {
        net.minecraft.server.level.ServerLevel level = Arenas.level(p.level().getServer(), map);
        Match m = level == null ? null : Matches.of(level);
        if (level == null || m != null && !(m.holds(p) && m.seats.stream().noneMatch(s -> s.here && !s.bot && !s.id.equals(p.getUUID())))) {
            return false;
        }
        ServerPlayer visitor = home(p);
        if (!Arenas.MAPS.containsKey(map) && !Arenas.LEVELS.containsKey(map)) {
            return Arenas.visit(visitor, map);
        }
        // Return any stack on the cursor before saving the home inventory.
        visitor.closeContainer();
        Kept.take(visitor);
        if (!Arenas.visit(visitor, map)) {
            Kept.give(visitor);
            return false;
        }
        visitor.getInventory().clearContent();
        visitor.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        visitor.inventoryMenu.broadcastFullState();
        return true;
    }

    /** Somebody has had enough of a match or a map. @return false when he is in none */
    public static boolean quit(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        if (!Arenas.apart(p.level()) && Matches.in(server, p) == null) {
            return false;
        }
        p = home(p);
        if (ours(server)) {
            enter(p);
        }
        return true;
    }

    /** Somebody comes in; the first one is in charge. */
    public static void enter(ServerPlayer p) {
        MEMBERS.putIfAbsent(p.getUUID(), -1);
        host = host == null || !MEMBERS.containsKey(host) ? p.getUUID() : host;
        tell(p.level().getServer(), p);
    }

    private static void leave(ServerPlayer p) {
        if (MEMBERS.remove(p.getUUID()) == null) {
            return;
        }
        if (p.getUUID().equals(host)) {
            host = MEMBERS.isEmpty() ? null : MEMBERS.keySet().iterator().next();
        }
        if (MEMBERS.isEmpty()) {
            Wilds.drop(p.level().getServer());
        }
        tell(p.level().getServer(), null);
    }

    private static void act(ServerPlayer p, Act a) {
        MinecraftServer server = p.level().getServer();
        boolean leads = p.getUUID().equals(host);
        switch (a.what) {
            case "enter" -> enter(p);
            case "leave" -> leave(p);
            case "setup" -> {
                if (leads) {
                    Wilds.drop(server); // land for what nobody wants any more
                    setup = a.setup.sane();
                    tell(server, null);
                }
            }
            case "team" -> {
                if (MEMBERS.containsKey(p.getUUID())) {
                    MEMBERS.put(p.getUUID(), Math.clamp(Integer.parseInt(a.name.matches("-?\\d") ? a.name : "-1"), -1, 3));
                    tell(server, null);
                }
            }
            case "invite" -> {
                ServerPlayer other = server.getPlayerList().getPlayerByName(a.name);
                if (other != null && MEMBERS.containsKey(p.getUUID())) {
                    invite(p, other);
                }
            }
            case "start" -> {
                if (leads) {
                    String wrong = start(server);
                    if (wrong != null) {
                        p.sendSystemMessage(Component.literal(wrong).withStyle(ChatFormatting.RED));
                    }
                }
            }
            case "join" -> join(p);
            default -> { }
        }
    }

    private static void invite(ServerPlayer from, ServerPlayer to) {
        MatchFile file = MatchFile.get();
        Variant v = file == null ? null : file.variant(setup.kind(), setup.number());
        String what = (setup.along() ? "the campaign" : v == null ? "a match" : v.title) + " on " + Arenas.title(setup.map());
        to.sendSystemMessage(Component.literal(from.getGameProfile().name() + " wants you for " + what + "  ").append(Component.literal("[Join]")
                .withStyle(s -> s.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.RunCommand("/halo3 match lobby"))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("To the lobby"))))));
        from.sendSystemMessage(Component.literal("Asked " + to.getGameProfile().name()));
    }

    /** @return what is wrong, or null */
    private static String start(MinecraftServer server) {
        String lacks = dev.halo3mc.net.Hello.lacking(here(server), setup.map());
        if (lacks != null) {
            return lacks;
        }
        List<ServerPlayer> all = here(server).stream().map(Lobby::home).toList();
        if (setup.along()) {
            net.minecraft.server.level.ServerLevel level = Arenas.level(server, setup.map());
            dev.halo3mc.mission.Mission mission = level == null ? null : dev.halo3mc.mission.Mission.of(level);
            boolean alone = setup.number() == Setup.ALONE || !Arenas.STORIED.contains(setup.map());
            if (mission != null) {
                server.setDifficulty(setup.skill() == 0 ? net.minecraft.world.Difficulty.EASY : setup.skill() == 1 ? net.minecraft.world.Difficulty.NORMAL
                        : net.minecraft.world.Difficulty.HARD, true);
                dev.halo3mc.HaloDifficulty.setLegendary(setup.skill() == 3);
                if (alone) {
                    mission.alone(); // and whatever has been built there stays
                } else {
                    if (setup.number() > 0 || mission.ended()) {
                        Arenas.restore(level);
                        mission.again(setup.number() - 1);
                    }
                    mission.rest(false);
                }
            }
            for (ServerPlayer p : all) {
                p.closeContainer();
                Kept.take(p);
                if (!Arenas.visit(p, setup.map())) {
                    Kept.give(p);
                    return (level != null && Matches.of(level) != null ? "Somebody is playing on " : "This world does not have ") + Arenas.title(setup.map()) + ".";
                }
                p.getInventory().clearContent();
                p.setGameMode(alone ? GameType.CREATIVE : GameType.SURVIVAL);
                p.inventoryMenu.broadcastFullState();
            }
            return null;
        }
        return Matches.begin(server, setup, all, MEMBERS);
    }

    /** The land for a match could not be made. */
    static void failed(MinecraftServer server, String wrong) {
        Halo3Mod.LOGGER.warn("No match: {}", wrong);
        here(server).forEach(p -> p.sendSystemMessage(Component.literal(wrong).withStyle(ChatFormatting.RED)));
    }

    /** Begins one without a lobby, for commands and servers that run by themselves. */
    public static String start(MinecraftServer server, Setup what, List<ServerPlayer> who) {
        return Matches.begin(server, what.sane(), who, Map.of());
    }

    /** The match others play that somebody could join, or null; none when he is in it himself. */
    private static Match going(ServerPlayer p) {
        return Matches.all(p.level().getServer()).stream().filter(m -> m.stage != Match.Stage.OVER && !m.holds(p) && (m.peopled() || Rotation.runs()))
                .findFirst().orElse(null);
    }

    /** Takes somebody into the match that is being played. @return false when there is none */
    public static boolean join(ServerPlayer p) {
        Match m = going(p);
        String lacks = m == null ? null : dev.halo3mc.net.Hello.lacking(List.of(p), m.map);
        if (lacks != null) {
            p.sendSystemMessage(Component.literal(lacks).withStyle(ChatFormatting.RED));
        }
        if (m == null || lacks != null) {
            return false;
        }
        m.join(p, MEMBERS.getOrDefault(p.getUUID(), -1));
        return true;
    }

    /** After a match everybody who came from the lobby and stayed to the end is back in it. */
    static void finished(MinecraftServer server, List<UUID> stayed) {
        for (ServerPlayer p : here(server)) {
            send(server, p, stayed.contains(p.getUUID()));
        }
    }

    private static void tell(MinecraftServer server, ServerPlayer opens) {
        for (ServerPlayer p : here(server)) {
            send(server, p, p == opens);
        }
    }

    private static void send(MinecraftServer server, ServerPlayer p, boolean opens) {
        if (!ServerPlayNetworking.canSend(p, View.TYPE) || host == null) {
            return;
        }
        List<View.Member> members = new ArrayList<>();
        for (ServerPlayer o : here(server)) {
            members.add(new View.Member(o.getUUID(), o.getGameProfile().name(), MEMBERS.get(o.getUUID())));
        }
        List<String> around = server.getPlayerList().getPlayers().stream().filter(o -> !MEMBERS.containsKey(o.getUUID()))
                .map(o -> o.getGameProfile().name()).toList();
        List<String> maps = new ArrayList<>(Arenas.all().stream().filter(m -> server.getLevel(Arenas.key(m)) != null && Arenas.has(m)).toList());
        if (server.getLevel(Wilds.KEY) != null) {
            Wilds.LANDS.keySet().forEach(l -> maps.add(Wilds.NAME + l));
        }
        if (server.getLevel(Wilds.FIELDS) != null) {
            Build.all().forEach((id, title) -> {
                Arenas.TITLES.put(Build.NAME + id, title);
                maps.add(Build.NAME + id + "\t" + title);
            });
        }
        Match going = going(p);
        ServerPlayNetworking.send(p, new View(setup, host, members, maps, around, opens,
                going == null ? "" : going.rules.title + " on " + Arenas.title(going.map), Wilds.share(server)));
    }
}
