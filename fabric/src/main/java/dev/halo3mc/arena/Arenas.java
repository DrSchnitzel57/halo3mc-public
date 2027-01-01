package dev.halo3mc.arena;

import dev.halo3mc.Halo3Mod;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Halo's maps as places in a world: each is a dimension of its own, made of its own blocks and walked on as it is. */
public final class Arenas {
    /** Maps for matches: name in files, and what players call it. */
    public static final Map<String, String> MAPS = new LinkedHashMap<>();
    /** The same for levels that are played along. */
    public static final Map<String, String> LEVELS = new LinkedHashMap<>();

    /** Those of them whose story is told; the others are worlds to be in. */
    public static final java.util.Set<String> STORIED = java.util.Set.of("the_covenant");

    /** And for rooms the world outside leads to; no list shows them. */
    public static final Map<String, String> ROOMS = Map.of("control_room", "Control Room", "dawn", "Forward Unto Dawn", "wreck", "The Wreck");

    static {
        MAPS.put("guardian", "Guardian");
        MAPS.put("the_pit", "The Pit");
        MAPS.put("valhalla", "Valhalla");
        MAPS.put("last_resort", "Last Resort");
        MAPS.put("narrows", "Narrows");
        MAPS.put("high_ground", "High Ground");
        MAPS.put("isolation", "Isolation");
        MAPS.put("epitaph", "Epitaph");
        MAPS.put("sandtrap", "Sandtrap");
        MAPS.put("snowbound", "Snowbound");
        MAPS.put("construct", "Construct");
        MAPS.put("foundry", "Foundry");
        MAPS.put("rats_nest", "Rat's Nest");
        MAPS.put("standoff", "Standoff");
        MAPS.put("avalanche", "Avalanche");
        MAPS.put("blackout", "Blackout");
        MAPS.put("ghost_town", "Ghost Town");
        MAPS.put("cold_storage", "Cold Storage");
        MAPS.put("assembly", "Assembly");
        MAPS.put("orbital", "Orbital");
        MAPS.put("sandbox", "Sandbox");
        MAPS.put("citadel", "Citadel");
        MAPS.put("heretic", "Heretic");
        MAPS.put("longshore", "Longshore");
        LEVELS.put("sierra_117", "Sierra 117");
        LEVELS.put("crows_nest", "Crow's Nest");
        LEVELS.put("tsavo_highway", "Tsavo Highway");
        LEVELS.put("the_storm", "The Storm");
        LEVELS.put("floodgate", "Floodgate");
        LEVELS.put("the_ark", "The Ark");
        LEVELS.put("the_covenant", "The Covenant");
        LEVELS.put("cortana", "Cortana");
        LEVELS.put("halo", "Halo");
    }

    /** What has to be told to everybody in a level at the end of the tick. */
    private record News(LongOpenHashSet touched, LongOpenHashSet mended) {
    }

    private static final Map<ServerLevel, News> NEWS = new WeakHashMap<>();

    private Arenas() {
    }

    public static void register() {
        HaloBlock.register();
        ShapeMessage.register();
        dev.halo3mc.mission.Mission.register();
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "map"), MapGenerator.CODEC);
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "build"), BuildGenerator.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(GroundMessage.TYPE, GroundMessage.CODEC);
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            MapGround map = open(level);
            if (map != null) {
                MapFit.chunk(level, map, chunk, generated);
            }
            Terrain.chunk(level, chunk.getPos().x(), chunk.getPos().z());
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> Terrain.chunk(level, chunk.getPos().x(), chunk.getPos().z()));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> tell(handler.player));
        // Who dies in a map comes back in it.
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((old, now, alive) -> {
            String map = alive || dev.halo3mc.match.Matches.busy(now) ? null : mapOf(old.level());
            if (map != null && mapOf(now.level()) == null) {
                WayBack back = now.level().getServer().overworld().getDataStorage().computeIfAbsent(WayBack.TYPE);
                net.minecraft.core.GlobalPos kept = back.from.get(now.getUUID());
                visit(now, map);
                if (kept != null) {
                    back.from.put(now.getUUID(), kept);
                }
            }
        });
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> tell(player));
        ServerTickEvents.END_SERVER_TICK.register(Wilds::tick);
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            spread(level);
            MapStock stock = level.players().isEmpty() && dev.halo3mc.match.Matches.of(level) == null ? null : MapStock.of(level);
            if (stock != null) {
                stock.tick();
                dev.halo3mc.mission.Mission mission = dev.halo3mc.mission.Mission.of(level);
                if (mission != null) {
                    mission.tick();
                }
                if (level.getGameTime() % 5 == 0) {
                    fall(level);
                }
            }
        });
    }

    /** Whoever falls out of a map is lost, and whatever does is gone. */
    private static void fall(ServerLevel level) {
        for (net.minecraft.world.phys.AABB pit : Terrain.mapOf(level) == null ? java.util.List.<net.minecraft.world.phys.AABB>of() : MapThings.get(Terrain.mapOf(level).name).falls) {
            if (dev.halo3mc.mission.Mission.spares(level, pit)) {
                continue;
            }
            for (net.minecraft.world.entity.Entity e : level.getEntities((net.minecraft.world.entity.Entity) null, pit, e -> pit.contains(e.position()))) {
                if (e instanceof net.minecraft.world.entity.LivingEntity who) {
                    if (who.isAlive() && !(who instanceof ServerPlayer p && (p.isCreative() || p.isSpectator()))) {
                        who.stopRiding();
                        who.hurtServer(level, level.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
                    }
                } else if (!(e instanceof HaloProp) && !e.hasExactlyOnePlayerPassenger()) {
                    e.discard();
                }
            }
        }
    }

    public static ResourceKey<Level> key(String map) {
        return ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, map));
    }

    /** All of them, maps first. */
    public static java.util.List<String> all() {
        return java.util.stream.Stream.concat(MAPS.keySet().stream(), LEVELS.keySet().stream()).toList();
    }

    /** Whether the player's files have a map at all. */
    public static boolean has(String map) {
        if (HAS.contains(map)) {
            return true;
        }
        try (java.io.InputStream in = dev.halo3mc.HaloFiles.open("maps/" + map + ".ground")) {
            if (in != null) {
                HAS.add(map);
            }
            return in != null;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    private static final java.util.Set<String> HAS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public static void clearMapCache() {
        HAS.clear();
        MapGround.clear();
        MapThings.clear();
    }

    /** What maps are called that somebody built; whoever is a guest hears of it from his host. */
    public static final Map<String, String> TITLES = new java.util.concurrent.ConcurrentHashMap<>();

    /** What players call a map or a level. */
    public static String title(String map) {
        if (Wilds.is(map)) {
            return Wilds.land(map).title();
        }
        if (Build.is(map)) {
            return TITLES.getOrDefault(map, map.substring(Build.NAME.length()));
        }
        return MAPS.getOrDefault(map, LEVELS.getOrDefault(map, ROOMS.getOrDefault(map, map)));
    }

    /** Which map a level is by its name, or null. */
    public static String mapOf(Level level) {
        Identifier id = level.dimension().identifier();
        return id.getNamespace().equals(Halo3Mod.MOD_ID) && (MAPS.containsKey(id.getPath()) || LEVELS.containsKey(id.getPath()) || ROOMS.containsKey(id.getPath())) ? id.getPath() : null;
    }

    /** Whether a level is there for Halo's own places or for matches, and none that people live in. */
    public static boolean apart(Level level) {
        return mapOf(level) != null || Wilds.is(level);
    }

    /** What stands in a level that a match can be played in, or null. */
    public static MapThings things(ServerLevel level) {
        Field field = Field.of(level);
        MapGround map = Terrain.mapOf(level);
        return field != null ? field.things : map == null ? null : MapThings.get(map.name);
    }

    /** The level of a map, with its ground in place; null when this world or the player's files do not have it. */
    public static ServerLevel level(MinecraftServer server, String map) {
        ServerLevel level = server.getLevel(key(map));
        return level != null && open(level) != null ? level : null;
    }

    /** Has a map's level know that it is one. */
    private static MapGround open(ServerLevel level) {
        MapGround map = Terrain.mapOf(level);
        if (map != null || !(level.getChunkSource().getGenerator() instanceof MapGenerator generator)) {
            return map;
        }
        map = MapGround.get(generator.map);
        if (map == null) {
            return null;
        }
        Terrain terrain = Terrain.open(level, map);
        level.getDataStorage().computeIfAbsent(MapChanges.TYPE).touched
                .forEach(at -> terrain.touch(BlockPos.getX(at), BlockPos.getY(at), BlockPos.getZ(at), true));
        return map;
    }

    // ------------------------------------------------------------------ what is done to them

    /** Every write to a level's blocks comes by here. */
    public static void changed(ServerLevel level, BlockPos pos, BlockState before, BlockState after) {
        MapGround map = Terrain.mapOf(level);
        Field field = map == null ? Field.of(level) : null;
        if (field != null) {
            field.touch(pos, before, after);
        }
        if (map == null || !map.covers(pos.getX(), pos.getY(), pos.getZ())) {
            return;
        }
        MapChanges changes = level.getDataStorage().computeIfAbsent(MapChanges.TYPE);
        long at = pos.asLong();
        BlockState own = map.block(pos.getX(), pos.getY(), pos.getZ());
        boolean same = own == null ? after.isAir() : after == own;
        if (!(same ? changes.touched.remove(at) : changes.touched.add(at))) {
            return;
        }
        changes.setDirty();
        Terrain.at(level).touch(pos.getX(), pos.getY(), pos.getZ(), !same);
        News news = NEWS.computeIfAbsent(level, l -> new News(new LongOpenHashSet(), new LongOpenHashSet()));
        (same ? news.mended : news.touched).add(at);
        (same ? news.touched : news.mended).remove(at);
    }

    /**
     * Takes somebody to a map and sets him down where Bungie starts people.
     *
     * @return false when there is no such map here
     */
    public static boolean visit(ServerPlayer player, String map) {
        String lacks = dev.halo3mc.net.Hello.lacking(java.util.List.of(player), map);
        if (lacks != null) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(lacks));
            return false;
        }
        ServerLevel level = level(player.level().getServer(), map);
        MapThings things = level == null ? null : MapThings.get(map);
        if (things == null || dev.halo3mc.match.Matches.of(level) != null) {
            return false;
        }
        MapThings.Start far = dev.halo3mc.mission.Mission.arrives(level, player);
        MapThings.Start at = far != null ? far : things.starts.isEmpty() ? new MapThings.Start(new net.minecraft.world.phys.Vec3(0, 90, 0), 0.0f)
                : things.starts.get(player.getRandom().nextInt(things.starts.size()));
        net.minecraft.world.phys.Vec3 spot = stand(level, at.at());
        if (Terrain.mapOf(player.level()) == null) {
            WayBack back = level.getServer().overworld().getDataStorage().computeIfAbsent(WayBack.TYPE);
            back.from.put(player.getUUID(), net.minecraft.core.GlobalPos.of(player.level().dimension(), player.blockPosition()));
            back.setDirty();
        }
        player.teleportTo(level, spot.x, spot.y, spot.z, java.util.Set.of(), at.yaw(), 0.0f, true);
        return true;
    }

    /**
     * Whether somebody who dies where he is keeps what he carries: on Halo's maps one goes back to where one had got, as one was, and in the
     * campaign one wakes up at the nearest base.
     */
    public static boolean keeps(net.minecraft.world.entity.player.Player who) {
        return !dev.halo3mc.match.Matches.plays(who) && (mapOf(who.level()) != null
                || who.level() instanceof ServerLevel level && dev.halo3mc.story.Campaign.active(level.getServer()));
    }

    /**
     * Takes somebody back to where he was before he came to a map, or to where the world begins.
     *
     * @return false when he is not in one
     */
    public static boolean leave(ServerPlayer player) {
        if (!apart(player.level())) {
            return false;
        }
        MinecraftServer server = player.level().getServer();
        WayBack back = server.overworld().getDataStorage().computeIfAbsent(WayBack.TYPE);
        net.minecraft.core.GlobalPos to = back.from.remove(player.getUUID());
        back.setDirty();
        ServerLevel level = to == null ? null : server.getLevel(to.dimension());
        BlockPos at = level == null ? server.overworld().getRespawnData().pos() : to.pos();
        level = level == null ? server.overworld() : level;
        player.teleportTo(level, at.getX() + 0.5, at.getY() + 0.1, at.getZ() + 0.5, java.util.Set.of(), player.getYRot(), 0.0f, true);
        return true;
    }

    /** He has found his own way out of there: nothing takes him back to where he once came from. */
    public static void forget(ServerPlayer player) {
        WayBack back = player.level().getServer().overworld().getDataStorage().computeIfAbsent(WayBack.TYPE);
        back.from.remove(player.getUUID());
        back.setDirty();
    }

    /**
     * The place on the ground nearest to a mark where somebody has room to stand; what is made of blocks lies a little off
     * from where it was, and may have swallowed the mark.
     */
    public static net.minecraft.world.phys.Vec3 stand(ServerLevel level, net.minecraft.world.phys.Vec3 at) {
        level.getChunkAt(BlockPos.containing(at));
        for (double aside = 0.0; aside < 2.5; aside += 0.6) {
            for (int way = 0; way < (aside == 0.0 ? 1 : 8); way++) {
                double x = at.x + Math.cos(way * Math.PI / 4.0) * aside, z = at.z + Math.sin(way * Math.PI / 4.0) * aside;
                for (double up = 1.0; up < 4.5; up += 0.5) {
                    Terrain.Meeting m = Terrain.at(level).meet(new net.minecraft.world.phys.Vec3(x, at.y + up, z), new net.minecraft.world.phys.Vec3(x, at.y - 1.5, z), true);
                    double y = m == null ? at.y : m.at().y + 0.02;
                    if (level.noBlockCollision(null, new net.minecraft.world.phys.AABB(x - 0.32, y, z - 0.32, x + 0.32, y + 1.9, z + 0.32))) {
                        return new net.minecraft.world.phys.Vec3(x, y, z);
                    }
                }
            }
        }
        return at;
    }

    /** Makes a map what it was when it was new. */
    public static int restore(ServerLevel level) {
        MapGround map = open(level);
        if (map == null) {
            return 0;
        }
        long[] all = level.getDataStorage().computeIfAbsent(MapChanges.TYPE).touched.toLongArray();
        for (long at : all) {
            BlockPos pos = BlockPos.of(at);
            BlockState own = map.block(pos.getX(), pos.getY(), pos.getZ());
            level.setBlock(pos, own == null ? Blocks.AIR.defaultBlockState() : own, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        return all.length;
    }

    private static void spread(ServerLevel level) {
        News news = NEWS.remove(level);
        if (news == null) {
            return;
        }
        GroundMessage message = new GroundMessage(Terrain.mapOf(level).name, false, news.touched.toLongArray(), news.mended.toLongArray());
        for (ServerPlayer p : level.players()) {
            ServerPlayNetworking.send(p, message);
        }
    }

    private static void tell(ServerPlayer player) {
        ServerLevel level = player.level();
        MapGround map = open(level);
        if (map != null) {
            ServerPlayNetworking.send(player, new GroundMessage(map.name, true,
                    level.getDataStorage().computeIfAbsent(MapChanges.TYPE).touched.toLongArray(), new long[0]));
        }
    }
}
