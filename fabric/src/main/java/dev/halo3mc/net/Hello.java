package dev.halo3mc.net;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.Arenas;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ConfigurationTask;

/**
 * What two games tell each other before one joins the other: from when their Halo 3.5 is, whether they understand each other, and which of
 * Halo's maps are there. Everybody makes his own copy of the maps, so nobody can take it for granted that another has them.
 *
 * @param build from when it is, for people to read
 * @param wire  the same number in two games that understand each other
 * @param maps  Halo's maps and levels that are there
 */
public record Hello(String build, int wire, List<String> maps) implements CustomPacketPayload {
    public static final Type<Hello> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "hello"));
    public static final StreamCodec<FriendlyByteBuf, Hello> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(80), Hello::build, ByteBufCodecs.INT, Hello::wire, ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list(256)), Hello::maps, Hello::new);

    /** What each player who came from another computer has said about his maps. */
    private static final Map<UUID, Set<String>> MAPS = new HashMap<>();
    private static final ConfigurationTask.Type ASKS = new ConfigurationTask.Type(Halo3Mod.MOD_ID + ":hello");
    private static final Pattern OURS = Pattern.compile("dev\\.halo3mc\\.[\\w.$]+");
    private static Integer number;

    @Override
    public Type<Hello> type() {
        return TYPE;
    }

    public static void register() {
        PayloadTypeRegistry.clientboundConfiguration().register(TYPE, CODEC);
        PayloadTypeRegistry.serverboundConfiguration().register(TYPE, CODEC);
        ServerConfigurationConnectionEvents.CONFIGURE.register((handler, server) -> {
            if (server.isSingleplayerOwner(new net.minecraft.server.players.NameAndId(handler.getOwner()))) {
                return; // it is the same game
            }
            if (ServerConfigurationNetworking.canSend(handler, TYPE)) {
                handler.addTask(new ConfigurationTask() {
                    @Override
                    public void start(Consumer<Packet<?>> sends) {
                        sends.accept(ServerConfigurationNetworking.createClientboundPacket(mine()));
                    }

                    @Override
                    public ConfigurationTask.Type type() {
                        return ASKS;
                    }
                });
            } else {
                Halo3Mod.LOGGER.info("{} has no Halo 3.5, or one from before December 2026", handler.getOwner().name());
                handler.disconnect(Component.literal("""
                        This server plays Halo 3.5, a Minecraft mod.

                        You need the same halo3mc.jar as the server in your mods folder,
                        and Halo's files made from your own copy of Halo 3."""));
            }
        });
        ServerConfigurationNetworking.registerGlobalReceiver(TYPE, (his, context) -> {
            Hello mine = mine();
            var who = context.packetListener().getOwner();
            if (his.wire != mine.wire) {
                Halo3Mod.LOGGER.info("{} has another Halo 3.5: his is from {}, ours from {}", who.name(), his.build, mine.build);
                context.packetListener().disconnect(Component.literal(apart(his.build, mine.build)));
                return;
            }
            context.server().execute(() -> MAPS.put(who.id(), Set.copyOf(his.maps)));
            context.packetListener().completeTask(ASKS);
        });
        ServerPlayerEvents.LEAVE.register(p -> MAPS.remove(p.getUUID()));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> MAPS.clear());
    }

    static String apart(String his, String ours) {
        return "You and this server have different versions of Halo 3.5.\n\nYours:  " + his + "\nThe server's:  " + ours
                + "\n\nPut the same halo3mc.jar into both mods folders. Your own Halo files can stay as they are.";
    }

    /** Whether somebody's own game does not have one of Halo's maps, so that he would fall into nothing there. */
    public static boolean lacks(ServerPlayer p, String map) {
        Set<String> his = MAPS.get(p.getUUID());
        return his != null && Arenas.all().contains(map) && !his.contains(map);
    }

    /** Why nobody goes to a map together, or null when all of them can. */
    public static String lacking(List<ServerPlayer> all, String map) {
        List<String> who = all.stream().filter(p -> lacks(p, map)).map(p -> p.getGameProfile().name()).toList();
        return who.isEmpty() ? null : String.join(" and ", who) + (who.size() == 1 ? " does" : " do") + " not have " + Arenas.title(map)
                + ". Everybody needs the maps in his own mods folder, made from his own copy of Halo 3.";
    }

    public static Hello mine() {
        return new Hello(built(), understood(), Arenas.all().stream().filter(Arenas::has).toList());
    }

    /** From when this one is. */
    public static String built() {
        ModContainer mod = FabricLoader.getInstance().getModContainer(Halo3Mod.MOD_ID).orElse(null);
        if (mod == null) {
            return "?";
        }
        var build = mod.getMetadata().getCustomValue("halo3mc:build");
        String says = build == null ? "" : build.getAsString();
        return says.isBlank() || says.startsWith("$") ? mod.getMetadata().getVersion().getFriendlyString() : says;
    }

    // ------------------------------------------------------------------ whether two understand each other

    /**
     * A number made from the shape of every message there is and from the talks and scenes that messages only name. It is the same in two
     * games that were built from different code as long as that part of it is the same.
     */
    static synchronized int understood() {
        if (number == null) {
            CRC32 sum = new CRC32();
            for (String line : shapes()) {
                sum.update(line.getBytes(StandardCharsets.UTF_8));
            }
            for (String file : new String[] {"story.json", "cutscenes.json"}) {
                try (InputStream in = Hello.class.getResourceAsStream("/halo3mc/" + file)) {
                    // Whoever builds it on Windows may have other ends of lines.
                    sum.update(in == null ? new byte[0] : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "").getBytes(StandardCharsets.UTF_8));
                } catch (IOException e) {
                    Halo3Mod.LOGGER.warn("Could not read {}: {}", file, e.toString());
                }
            }
            number = (int) sum.getValue();
        }
        return number;
    }

    /** One line for every message, in the same order everywhere. */
    static Set<String> shapes() {
        Set<String> out = new TreeSet<>();
        List<Path> roots = FabricLoader.getInstance().getModContainer(Halo3Mod.MOD_ID).map(ModContainer::getRootPaths).orElse(List.of());
        for (Path root : roots) {
            Path ours = root.resolve("dev/halo3mc");
            if (!Files.isDirectory(ours)) {
                continue;
            }
            try (Stream<Path> all = Files.walk(ours)) {
                for (Path p : all.filter(f -> f.toString().endsWith(".class")).toList()) {
                    String name = root.relativize(p).toString().replace('\\', '/').replace('/', '.');
                    if (!name.contains(".client.") && !name.contains(".mixin.")) {
                        shape(name.substring(0, name.length() - 6), out);
                    }
                }
            } catch (IOException e) {
                Halo3Mod.LOGGER.warn("Could not look through {}: {}", ours, e.toString());
            }
        }
        return out;
    }

    private static void shape(String name, Set<String> out) {
        try {
            Class<?> c = Class.forName(name, false, Hello.class.getClassLoader());
            if (c.isRecord() && CustomPacketPayload.class.isAssignableFrom(c)) {
                StringBuilder line = new StringBuilder();
                describe(c, line, new HashSet<>());
                out.add(line.toString());
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            // Not one that is there on a server.
        }
    }

    /** A record by what it is made of, and an enum by its names in order, since numbers are sent for them. */
    static void describe(Class<?> c, StringBuilder line, Set<Class<?>> seen) {
        line.append(c.getName());
        if (!seen.add(c)) {
            return;
        }
        if (c.isEnum()) {
            for (Object one : c.getEnumConstants()) {
                line.append(' ').append(((Enum<?>) one).name());
            }
        }
        for (RecordComponent part : c.isRecord() ? c.getRecordComponents() : new RecordComponent[0]) {
            String type = part.getGenericType().getTypeName();
            line.append(' ').append(part.getName()).append(':').append(type);
            for (Matcher m = OURS.matcher(type); m.find(); ) {
                try {
                    line.append('(');
                    describe(Class.forName(m.group(), false, c.getClassLoader()), line, seen);
                    line.append(')');
                } catch (ReflectiveOperationException | LinkageError e) {
                    line.append('?');
                }
            }
        }
        line.append(';');
    }
}
