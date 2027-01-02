package dev.halo3mc.combat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.frontier.Kind;
import dev.halo3mc.match.Matches;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Halo's skulls. Each lies somewhere high up near a place of its own kind until somebody climbs there; whoever has found one can turn it on and off, and
 * the fights out in the world and in the campaign go by it. Matches never do.
 */
public final class Skulls extends SavedData {
    /** What each does, and about which places it lies. */
    public enum Skull {
        IRON("Iron", true, Kind.FIREBASE, "If you fall during a mission, what you were doing starts over.", "Near a firebase of ours that somebody else holds."),
        BLACK_EYE("Black Eye", true, Kind.CAMP, "Your shield does not come back by itself. Hit somebody with your fist and it does.", "Near one of their camps."),
        TOUGH_LUCK("Tough Luck", true, Kind.LOOKOUT, "Nobody over there ever runs, and everybody sees a grenade coming.", "Near one of their lookouts."),
        CATCH("Catch", true, Kind.LOOKOUT, "They throw grenades. Then they throw some more.", "Near one of their lookouts."),
        FOG("Fog", true, Kind.WRECK, "No motion tracker.", "Near a Pelican that came down."),
        FAMINE("Famine", true, Kind.CAMP, "Guns they drop have half as much left in them.", "Near one of their camps."),
        THUNDERSTORM("Thunderstorm", true, Kind.BATTERY, "Everybody has been promoted.", "Near one of their big guns."),
        TILT("Tilt", true, Kind.FIREBASE, "What was strong against them is stronger still, and what was weak is useless.", "Near a firebase of ours that somebody else holds."),
        MYTHIC("Mythic", true, Kind.HULK, "They take twice as much.", "Near a Phantom that came down."),
        BLIND("Blind", false, Kind.WRECK, "No display, no gun in sight. You know where you left your hands.", "Near a Pelican that came down."),
        GRUNT_BIRTHDAY("Grunt Birthday Party", false, Kind.DROP, "Hit a Grunt in the head and see.", "Near a supply drop nobody picked up."),
        COWBELL("Cowbell", false, Kind.BATTERY, "Whatever blows up throws things three times as far.", "Near one of their big guns."),
        IWHBYD("IWHBYD", false, Kind.NEST, "They say the things they usually keep to themselves.", "Near a Flood nest.");

        public final String title, about, where;
        /** Whether it makes the fight harder, and not just stranger. */
        public final boolean gold;
        final Kind kind;

        Skull(String title, boolean gold, Kind kind, String about, String where) {
            this.title = title;
            this.gold = gold;
            this.kind = kind;
            this.about = about;
            this.where = where;
        }

        public int bit() {
            return 1 << ordinal();
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** What a game has to know: which are found, which are on, and which one was found just now; -1 for none. */
    public record Payload(int found, int on, int just) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "skulls"));
        public static final StreamCodec<FriendlyByteBuf, Payload> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.found);
            b.writeVarInt(p.on);
            b.writeVarInt(p.just + 1);
        }, b -> new Payload(b.readVarInt(), b.readVarInt(), b.readVarInt() - 1));

        @Override
        public Type<Payload> type() {
            return TYPE;
        }
    }

    public static final String USE = "skull:";
    private static final String MODEL = "oddball";
    private static final Codec<Skulls> SAVED = RecordCodecBuilder.create(i -> i.group(Codec.INT.optionalFieldOf("found", 0).forGetter(s -> s.found),
            Codec.INT.optionalFieldOf("on", 0).forGetter(s -> s.on)).apply(i, Skulls::new));
    private static final SavedDataType<Skulls> KIND = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "skulls"), () -> new Skulls(0, 0), SAVED, null);

    private int found, on;

    private Skulls(int found, int on) {
        this.found = found;
        this.on = on & found;
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((who, source) -> {
            if (who instanceof ServerPlayer p) {
                dev.halo3mc.story.Saga.fell(p);
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            Skulls s = of(server);
            sender.sendPacket(new Payload(s.found, s.on, -1));
        });
    }

    public static Skulls of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(KIND);
    }

    /** Whether one is on where this is. */
    public static boolean on(Level level, Skull which) {
        return level instanceof ServerLevel here && (of(here.getServer()).on & which.bit()) != 0 && Matches.of(level) == null;
    }

    public boolean found(Skull which) {
        return (found & which.bit()) != 0;
    }

    /** Turns one on or off. @return whether it has been found */
    public boolean turn(MinecraftServer server, Skull which, boolean now) {
        if (!found(which)) {
            return false;
        }
        on = now ? on | which.bit() : on & ~which.bit();
        tell(server, -1);
        return true;
    }

    /** Somebody picks one up. */
    public static void take(ServerPlayer p, HaloProp prop) {
        Skull which = of(prop.use().substring(USE.length()));
        prop.discard();
        MinecraftServer server = p.level().getServer();
        if (which != null) {
            find(server, which);
        }
    }

    public static void find(MinecraftServer server, Skull which) {
        Skulls s = of(server);
        boolean first = !s.found(which);
        s.found |= which.bit();
        s.tell(server, first ? which.ordinal() : -1);
    }

    private void tell(MinecraftServer server, int just) {
        setDirty();
        Payload says = new Payload(found, on, just);
        server.getPlayerList().getPlayers().forEach(p -> ServerPlayNetworking.send(p, says));
    }

    public static Skull of(String id) {
        for (Skull s : Skull.values()) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ where they lie

    /** Lays one down near a place where one of them belongs, unless one is there already. @return whether that place needs no more looking at */
    public static boolean lay(ServerLevel level, Kind kind, Vec3 middle) {
        return lay(level, kind, middle, false);
    }

    /** @param sure whether there is one for certain */
    public static boolean lay(ServerLevel level, Kind kind, Vec3 middle, boolean sure) {
        Skulls s = of(level.getServer());
        List<Skull> here = java.util.Arrays.stream(Skull.values()).filter(k -> k.kind == kind && !s.found(k)).toList();
        if (here.isEmpty() || !level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(middle, 90.0, 120.0, 90.0), p -> p.use().startsWith(USE)).isEmpty()) {
            return true;
        }
        // The same place always has the same one, and about every other has none.
        long seed = Mth.getSeed(BlockPos.containing(middle));
        if (!sure && Math.floorMod(seed >> 7, 5) > 2) {
            return true;
        }
        BlockPos best = null;
        double most = Double.NEGATIVE_INFINITY;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 220; i++) {
            double a = i * 2.399963, far = 9.0 + 25.0 * Math.sqrt(i / 220.0);
            int x = Mth.floor(middle.x + Math.cos(a) * far), z = Mth.floor(middle.z + Math.sin(a) * far);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                return false; // not all of it is there yet
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            var under = level.getBlockState(at.set(x, y - 1, z));
            if (!under.getFluidState().isEmpty() || under.is(BlockTags.LOGS) || !level.canSeeSky(at.set(x, y, z))) {
                continue;
            }
            // High up, best of all where one has to climb; the top of a tree will do.
            double worth = y + (under.is(BlockTags.LEAVES) ? -1.5 : 0.0) + Math.floorMod(seed + i * 31L, 7) * 0.2;
            if (worth > most) {
                most = worth;
                best = new BlockPos(x, y, z);
            }
        }
        if (best != null) {
            Skull which = here.get((int) Math.floorMod(seed, (long) here.size()));
            set(level, which, Vec3.atBottomCenterOf(best), Math.floorMod(seed, 628L) / 100.0f);
        }
        return true;
    }

    /** Now and then the sun catches one. */
    public static void glint(ServerLevel level, Vec3 middle) {
        for (HaloProp p : level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(middle, 90.0, 120.0, 90.0), p -> p.use().startsWith(USE))) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, p.getX(), p.getY() + 0.35, p.getZ(), 1, 0.05, 0.05, 0.05, 0.004);
        }
    }

    public static HaloProp set(ServerLevel level, Skull which, Vec3 at, float turn) {
        HaloProp prop = HaloProp.set(level, MODEL, at.add(0.0, 0.09, 0.0), new Quaternionf().rotateY(turn), -1);
        prop.use(USE + which.id());
        return prop;
    }
}
