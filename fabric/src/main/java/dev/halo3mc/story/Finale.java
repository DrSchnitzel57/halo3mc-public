package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.mark.Marks;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Bases;
import dev.halo3mc.mission.MissionNet;
import dev.halo3mc.story.Story.Rank;
import dev.halo3mc.war.War;
import dev.halo3mc.war.Wars;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * How the story of the ring ends: somewhere far off stands the way into its control room, with a Scarab before it. Behind
 * the gate is Halo's own control room, and in it the Monitor, who can be talked out of it.
 */
public final class Finale {
    private static final String ROOM = "control_room", GATE = "halo3mc.gate", HOST = "halo3mc.host";
    private static final String DOOR = "map:objects/gear/forerunner/forerunner_door_grand/forerunner_door_grand", RING = "map:objects/halograms/120_halo/haloring_alpha/haloring_alpha";
    private static final TicketType KEEP = Registry.register(BuiltInRegistries.TICKET_TYPE, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "citadel"),
            new TicketType(100L, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION));
    /** Blocks from where it is looked for, and how uneven the ground may be there. */
    private static final double LEAST = 500.0, MOST = 1100.0;
    private static final int PLACES = 48;
    /** Blocks laid in a tick, about. */
    private static final int LAY = 7000;
    /** Where the Monitor waits, before the picture of his ring, and where one goes out again. */
    private static final Vec3 HOME = new Vec3(-28.6, 67.4, -11.0);
    private static final double WAY_OUT = 38.5;

    /** Looks for a place, a few columns of the world a tick. */
    private static final class Search {
        private final Vec3 from;
        private final double nearest, farthest;
        private int place, column;
        private double x, z;
        private final int[] high = new int[9];
        private boolean wet;
        private BlockPos best;
        private double least = Double.MAX_VALUE;

        Search(Vec3 from, double nearest, double farthest) {
            this.from = from;
            this.nearest = nearest;
            this.farthest = farthest;
        }

        /** @return whether it is over */
        boolean step(ServerLevel level) {
            var source = level.getChunkSource();
            for (int i = 0; i < 3; i++) {
                if (column == 0) {
                    double way = level.getRandom().nextDouble() * Math.PI * 2.0, far = nearest + (farthest - nearest) * level.getRandom().nextDouble();
                    x = from.x + Math.cos(way) * far;
                    z = from.z + Math.sin(way) * far;
                    wet = false;
                }
                int cx = (int) x + (column % 3 - 1) * 32, cz = (int) z + (column / 3 - 1) * 32 + (column / 3 == 2 ? 24 : 0);
                var state = source.randomState();
                high[column] = source.getGenerator().getFirstFreeHeight(cx, cz, Heightmap.Types.OCEAN_FLOOR_WG, level, state);
                wet |= source.getGenerator().getFirstFreeHeight(cx, cz, Heightmap.Types.WORLD_SURFACE_WG, level, state) > high[column] + 1;
                if (++column < high.length) {
                    continue;
                }
                column = 0;
                int[] all = high.clone();
                java.util.Arrays.sort(all);
                double how = all[8] - all[0] + (wet ? 60 : 0);
                if (how < least && all[4] + Citadel.HIGH + 30 < level.getMaxY()) {
                    least = how;
                    best = new BlockPos((int) x, all[4], (int) z);
                }
                if (++place >= PLACES || least <= 3) {
                    return true;
                }
            }
            return false;
        }
    }

    // Not kept: what is under way.
    private static Search search;
    private static int laid;
    private static long over = -1L;
    private static boolean struck;
    private static UUID struckBy;

    private Finale() {
    }

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            search = null;
            laid = 0;
            over = -1L;
            struck = false;
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            if (!victim.entityTags().contains(HOST)) {
                return true;
            }
            if (source.getEntity() instanceof ServerPlayer p) {
                struck = true;
                struckBy = p.getUUID();
            }
            return false;
        });
    }

    /** The Commander has found it. @return whether there is one to be found at all */
    static boolean call(Story story, ServerPlayer p) {
        if (Arenas.level(p.level().getServer(), ROOM) == null) {
            return false;
        }
        if (search == null && story.hall == null) {
            search = new Search(p.position(), LEAST, MOST);
        }
        return true;
    }

    /** Has it stand not far off, for who does not want to wait. */
    public static boolean here(ServerPlayer p) {
        ServerLevel level = p.level().getServer().overworld();
        if (p.level() != level || Arenas.level(level.getServer(), ROOM) == null) {
            return false;
        }
        Story.of(level.getServer()).forgetHall();
        laid = 0;
        search = new Search(p.position(), 120.0, 420.0);
        return true;
    }

    /** Takes somebody to the road before it. */
    public static boolean go(ServerPlayer p) {
        BlockPos hall = Story.of(p.level().getServer()).hall;
        if (hall == null) {
            return false;
        }
        Vec3 at = Vec3.atBottomCenterOf(hall).add(0.0, 0.1, 62.0);
        p.teleportTo(p.level().getServer().overworld(), at.x, at.y, at.z, java.util.Set.of(), 180.0f, 0.0f, true);
        return true;
    }

    private static void found(Story story, ServerPlayer p, BlockPos at) {
        story.hall = at;
        story.happened(p, "control");
        story.onceOf(p, "control", 0, Rank.STORY, l -> Talk.NOBODY);
    }

    static void tick(MinecraftServer server, Story story) {
        ServerLevel level = server.overworld();
        ServerPlayer chief = server.getPlayerList().getPlayers().stream().filter(Story::isChief).findFirst().orElse(null);
        if (search != null && chief != null && search.step(level)) {
            BlockPos at = search.best;
            search = null;
            if (at != null) {
                found(story, chief, at);
            }
        }
        if (story.hall == null) {
            return;
        }
        if (story.since("citadel") < 0) {
            lay(story, level, chief);
            return;
        }
        boolean open = story.since("open") >= 0, ended = story.since("end") >= 0;
        for (ServerPlayer p : level.players()) {
            if (!ended && Story.hears(p)) {
                Marks.show(p, Marks.Mark.at("citadel", Vec3.atCenterOf(story.hall).add(0.0, 34.0, 0.0), Marks.Icon.STAR, Marks.Tone.NORMAL, "Control Room"));
            }
        }
        if (server.getTickCount() % 5 == 0) {
            for (ServerPlayer p : List.copyOf(level.players())) {
                if (open && p.isAlive() && Citadel.through(p.getX() - story.hall.getX() - 0.5, p.getY() - story.hall.getY(), p.getZ() - story.hall.getZ() - 0.5)) {
                    p.stopRiding();
                    Arenas.visit(p, ROOM);
                }
            }
            if (level.players().stream().anyMatch(p -> far(story, p) < 160.0)) {
                door(story, level, open);
                if (!open) {
                    guard(story, level, chief);
                }
            }
        }
        ServerLevel room = server.getLevel(Arenas.key(ROOM));
        if (room != null && !room.players().isEmpty()) {
            inside(story, room, chief, ended);
        }
    }

    private static double far(Story story, ServerPlayer p) {
        return p.position().subtract(Vec3.atCenterOf(story.hall)).horizontalDistance();
    }

    // ------------------------------------------------------------------ outside

    private static void lay(Story story, ServerLevel level, ServerPlayer chief) {
        BlockPos hall = story.hall;
        if (chief == null) {
            return;
        }
        int lowX = hall.getX() - Citadel.WIDE >> 4, highX = hall.getX() + Citadel.WIDE >> 4, lowZ = hall.getZ() - Citadel.WIDE >> 4, highZ = hall.getZ() + Citadel.FRONT >> 4;
        if (level.getGameTime() % 20 == 0) {
            level.getChunkSource().addTicketWithRadius(KEEP, new ChunkPos(hall.getX() >> 4, hall.getZ() + 14 >> 4), 7);
        }
        for (int x = lowX; x <= highX; x++) {
            for (int z = lowZ; z <= highZ; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) {
                    return;
                }
                if (laid == 0 && chunk.getInhabitedTime() > 20 * 60 * 3 && far(story, chief) > 300.0) {
                    // Somebody has lived there: it stands somewhere else.
                    story.hall = null;
                    search = new Search(chief.position(), LEAST, MOST);
                    return;
                }
            }
        }
        int wide = Citadel.WIDE * 2 + 1, deep = Citadel.WIDE + Citadel.FRONT + 1, all = wide * deep * (Citadel.DEEP + Citadel.HIGH);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < LAY && laid < all; i++, laid++) {
            int y = laid / (wide * deep) - Citadel.DEEP, z = laid / wide % deep - Citadel.WIDE, x = laid % wide - Citadel.WIDE;
            BlockState state = Citadel.at(x, y, z);
            if (state != null && level.getBlockState(at.setWithOffset(hall, x, y, z)) != state) {
                level.setBlock(at, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
            }
        }
        if (laid >= all) {
            laid = 0;
            story.happened(chief, "citadel");
            HaloProp.set(level, RING, Vec3.atBottomCenterOf(hall).add(0.0, 31.0, 0.0), new Quaternionf(), -1);
            door(story, level, false);
        }
    }

    private static void door(Story story, ServerLevel level, boolean open) {
        Vec3 at = Vec3.atBottomCenterOf(story.hall).add(0.0, 0.0, Citadel.DOOR - 0.5);
        if (!level.isPositionEntityTicking(BlockPos.containing(at))) {
            return;
        }
        List<HaloProp> all = level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(at, 4.0, 4.0, 4.0), e -> e.entityTags().contains(GATE));
        HaloProp door = all.isEmpty() ? HaloProp.set(level, DOOR, at, new Quaternionf(), -1) : all.getFirst();
        door.addTag(GATE);
        door.alone(false);
        door.move(open ? 1.0f : 0.0f);
    }

    /** A Scarab stands before it until somebody brings it down. */
    private static void guard(Story story, ServerLevel level, ServerPlayer chief) {
        Vec3 field = Vec3.atCenterOf(story.hall).add(0.0, 0.0, 120.0);
        War war = Wars.in(level).stream().filter(w -> w.centre().subtract(field).horizontalDistance() < 220.0).findFirst().orElse(null);
        if (war == null) {
            boolean calm = level.getDifficulty() == Difficulty.PEACEFUL || !HaloSettings.naturalSpawns();
            if (calm || level.players().stream().anyMatch(p -> far(story, p) < 150.0 && p.isAlive() && !p.isSpectator()) && !Wars.start(level, field).isEmpty()) {
                opens(story, level, chief);
            }
            return;
        }
        if (chief != null && war.scarab() != null && far(story, chief) < 260.0) {
            story.onceOf(chief, "control", 1, Rank.STORY, l -> Talk.NOBODY);
        }
        if (war.stage() == War.Stage.WON) {
            opens(story, level, chief);
        }
    }

    private static void opens(Story story, ServerLevel level, ServerPlayer chief) {
        story.happened(level, "open");
        if (chief != null) {
            story.onceOf(chief, "control", 2, Rank.STORY, l -> Talk.NOBODY);
        }
        door(story, level, true);
    }

    // ------------------------------------------------------------------ inside

    private static void inside(Story story, ServerLevel room, ServerPlayer chief, boolean ended) {
        for (ServerPlayer p : List.copyOf(room.players())) {
            if (p.isAlive() && p.getZ() > WAY_OUT) {
                Arenas.leave(p);
                Vec3 out = Vec3.atBottomCenterOf(story.hall).add(0.0, 0.1, 46.0);
                p.teleportTo(room.getServer().overworld(), out.x, out.y, out.z, java.util.Set.of(), 0.0f, 0.0f, true);
            }
        }
        HaloMobEntity host = host(room);
        if (host == null) {
            return;
        }
        ServerPlayer near = room.players().stream().filter(p -> p.isAlive() && !p.isSpectator()).min(Comparator.comparingDouble(p -> p.distanceToSqr(host))).orElse(null);
        Vec3 want = HOME.add(Math.sin(host.tickCount * 0.021) * 0.7, Math.sin(host.tickCount * 0.05) * 0.25, Math.cos(host.tickCount * 0.017) * 0.5);
        if (near != null && near.distanceToSqr(HOME) < 15.0 * 15.0) {
            // He comes to whoever visits him.
            Vec3 to = HOME.subtract(near.position()).multiply(1.0, 0.0, 1.0);
            to = to.lengthSqr() < 1.0 ? new Vec3(0.0, 0.0, -1.0) : to.normalize();
            want = near.position().add(to.scale(3.6)).add(0.0, 1.9 + Math.sin(host.tickCount * 0.05) * 0.2, 0.0);
        }
        host.fly(want, 0.5f);
        if (near != null) {
            host.gaze(near.getEyePosition(), 1.0f);
        }
        if (ended || chief == null || chief.level() != room) {
            return;
        }
        long now = room.getServer().getTickCount();
        Function<Script.Line, Integer> by = l -> l.who().equals("corner") ? host.getId() : Talk.NOBODY;
        if (over < 0L) {
            Marks.show(chief, Marks.Mark.at("host", host.position().add(0.0, 0.6, 0.0), Marks.Icon.VOICE, Marks.Tone.NORMAL, ""));
        }
        if (struck) {
            struck = false;
            story.interrupt(chief, "end", 3, by);
            over = now + Script.scene("end").ticks(3);
            story.note(chief, "struck");
        } else if (over < 0L && chief.distanceTo(host) < 13.0) {
            story.interrupt(chief, "end", 0, by);
            over = now + Script.scene("end").ticks(0);
        } else if (over >= 0L && now >= over) {
            over = -1L;
            story.happened(room, "end");
            story.onceOf(chief, "end", 1, Rank.STORY, by);
            story.onceOf(chief, "end", 2, Rank.STORY, by);
            MissionNet.send(room.players(), new MissionNet.Cue("title", "The universe stays round\nOne ring, one meter to every edge", -1, 1.0f));
            for (ServerPlayer p : room.players()) {
                Bases.give(p, HaloGroundWeaponEntity.freshStack("sentinel_beam"));
                var feat = room.getServer().getAdvancements().get(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "war/round"));
                if (feat != null) {
                    p.getAdvancements().award(feat, "done");
                }
            }
        }
    }

    /** Humble Corner is always at home. */
    private static HaloMobEntity host(ServerLevel room) {
        List<HaloMobEntity> all = room.getEntitiesOfClass(HaloMobEntity.class, AABB.ofSize(HOME, 60.0, 40.0, 60.0), e -> e.entityTags().contains(HOST));
        if (!all.isEmpty()) {
            all.stream().skip(1).forEach(net.minecraft.world.entity.Entity::discard);
            return all.getFirst();
        }
        if (!room.isPositionEntityTicking(BlockPos.containing(HOME))) {
            return null;
        }
        HaloMobEntity who = HaloWeapons.spawnFaction(room, "monitor", HOME);
        if (who != null) {
            who.removeFreeWill();
            who.addTag(HOST);
            who.setPersistenceRequired();
            who.setCustomName(net.minecraft.network.chat.Component.literal(Script.name("corner")));
        }
        return who;
    }
}
