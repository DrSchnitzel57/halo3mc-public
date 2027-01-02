package dev.halo3mc.story;

import com.mojang.serialization.Codec;
import dev.halo3mc.Halo3Mod;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

/**
 * The missions of the campaign that are played, one after the other; {@link Chapter} is what each of them is. Those which are not made yet are still
 * steps of the {@link Campaign}, and it asks here first.
 */
public final class Saga extends SavedData {
    private static final Codec<Saga> CODEC = CompoundTag.CODEC.xmap(Saga::new, s -> s.all);
    private static final SavedDataType<Saga> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "saga"), () -> new Saga(new CompoundTag()), CODEC, null);

    /** Every mission's own, by its name. */
    private final CompoundTag all;

    private static Chapter now;
    private static int stumbled = -9999;

    private Saga(CompoundTag all) {
        this.all = all;
    }

    static Saga of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Goal.TYPE, Goal.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(Saga::tick);
        ServerPlayerEvents.LEAVE.register(p -> TOLD.remove(p.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            close();
            TOLD.clear();
            KNOWS.clear();
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((old, now, alive) -> {
            if (!alive) {
                TOLD.remove(now.getUUID());
            }
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DEATH.register((who, source, amount) -> {
            if (!who.entityTags().contains(Chapter.LASTS)) {
                return true;
            }
            who.setHealth(1.0f);
            return false;
        });
        ServerEntityEvents.ENTITY_LOAD.register((e, level) -> {
            if (e.entityTags().stream().anyMatch(t -> t.startsWith(Chapter.NAMED)) && (now == null ? !named(level.getServer(), e) : now.stray(e))) {
                e.discard(); // somebody else is him by now
            }
        });
    }

    /** Whether one of them still is who he was, by what any mission has kept. */
    private static boolean named(MinecraftServer server, Entity e) {
        return of(server).all.keySet().stream().map(k -> of(server).all.getCompoundOrEmpty(k)).anyMatch(t -> t.keySet().stream()
                .anyMatch(k -> k.startsWith("is_") && t.getStringOr(k, "").equals(e.getStringUUID())));
    }

    /** What a mission has kept. */
    CompoundTag kept(String id) {
        return all.getCompoundOrEmpty(id);
    }

    /** Remembers that something has been done in this world, campaign or not, which somebody may speak of later. */
    public static void notes(MinecraftServer server, String what) {
        if (!noted(server, what)) {
            of(server).own("notes").putBoolean(what, true);
            of(server).setDirty();
        }
    }

    public static boolean noted(MinecraftServer server, String what) {
        return of(server).kept("notes").getBooleanOr(what, false);
    }

    private static void close() {
        if (now != null) {
            now.ends();
            now = null;
        }
    }

    CompoundTag own(String id) {
        if (!all.contains(id)) {
            all.put(id, new CompoundTag());
        }
        return all.getCompoundOrEmpty(id);
    }

    /** The mission instead of a step of the old campaign, or null while there is none. */
    private static Chapter chapter(ServerLevel level, String step) {
        Saga saga = of(level.getServer());
        return switch (step) {
            case Foothold.ID -> Foothold.can() ? new Foothold(level, saga, saga.own(step)) : null;
            case Builder.ID -> Builder.can() ? new Builder(level, saga, saga.own(step)) : null;
            case Broken.ID -> Broken.can() ? new Broken(level, saga, saga.own(step)) : null;
            case Below.ID -> Below.can() ? new Below(level, saga, saga.own(step)) : null;
            case Under.ID -> Under.can(level) ? new Under(level.getServer().getLevel(net.minecraft.world.level.Level.NETHER), saga, saga.own(step)) : null;
            case Outbreak.ID -> Outbreak.can() ? new Outbreak(level, saga, saga.own(step)) : null;
            case Road.ID -> Road.can(level.getServer()) ? new Road(level, saga, saga.own(step)) : null;
            case Core.ID -> Road.can(level.getServer()) ? Core.of(level, saga, saga.own(step)) : null;
            case Flight.ID -> Flight.can(level) ? new Flight(level, saga, saga.own(step)) : null;
            case Home.ID -> new Home(level, saga, saga.own(step));
            case Draft.ID -> Draft.of(level, saga, saga.own(step));
            case Workshop.ID -> Workshop.can() ? new Workshop(level, saga, saga.own(step)) : null;
            case Yard.ID -> Yard.can() ? new Yard(level, saga, saga.own(step)) : null;
            case Gate.ID -> Gate.can() ? new Gate(level, saga, saga.own(step)) : null;
            default -> null;
        };
    }

    /** @return whether a mission of its own is what the campaign is about now */
    public static boolean tells(MinecraftServer server) {
        if (!Campaign.active(server)) {
            close();
            return false;
        }
        Campaign.Milestone step = Campaign.of(server).current();
        if (step == null || Deck.busy(server)) {
            close();
            return false;
        }
        if (now == null || !now.id().equals(step.id())) {
            close();
            now = chapter(server.overworld(), step.id());
        }
        return now != null;
    }

    /** Of which mission everybody has the scenes ready. */
    private static final Map<UUID, String> KNOWS = new HashMap<>();

    /** Whether they have walked off from a mission that is under way, and for how long nobody has been near it. */
    private static boolean left;
    private static int off;

    /** It keeps, and is there when they come back. */
    private static void walks(MinecraftServer server, List<ServerPlayer> awake, Vec3 about) {
        if (now.step() == 0 || about == null || awake.isEmpty()) {
            off = 0;
            return;
        }
        double near = awake.getFirst().position().subtract(about).horizontalDistance();
        if (!left && near > 420.0 && ++off > 20 * 25) {
            left = true;
            off = 0;
            Story.of(server).some(awake.getFirst(), "m_leave", Story.Rank.FIRST, 20 * 60 * 10);
        } else if (near < 180.0) {
            off = 0;
            if (left) {
                left = false;
                Story.of(server).some(awake.getFirst(), "m_back", Story.Rank.FIRST, 20 * 60 * 10);
            }
        }
    }

    private static void tick(MinecraftServer server) {
        if (Campaign.active(server) && noted(server, "ended")) {
            try {
                After.tick(server.overworld(), of(server), server.getPlayerList().getPlayers().stream().filter(p -> p.isAlive() && !p.isSpectator() && !Cutscene.watching(p)).toList());
            } catch (RuntimeException e) {
                if (server.getTickCount() - stumbled > 1200) {
                    dev.halo3mc.Halo3Mod.LOGGER.error("What comes after it all stumbled", e);
                    stumbled = server.getTickCount();
                }
            }
        }
        if (!tells(server)) {
            return;
        }
        List<ServerPlayer> awake = new ArrayList<>(), others = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level().dimension() == net.minecraft.world.level.Level.NETHER) {
                notes(server, "nether");
            }
            if (p.isAlive() && !p.isSpectator() && p.connection.hasClientLoaded() && !Cutscene.watching(p)) {
                (p.level() == now.level ? awake : others).add(p);
            }
        }
        Vec3 about = now.wakes();
        if (about != null) {
            awake.sort(Comparator.comparingDouble(p -> p.position().distanceToSqr(about)));
        }
        for (ServerPlayer p : awake) {
            String he = now.id() + "@" + System.identityHashCode(p.connection);
            if (!he.equals(KNOWS.put(p.getUUID(), he))) {
                String mission = now.id();
                Cutscene.soon(p, CutsceneSpec.all().values().stream().filter(d -> d.mission().equals(mission)).map(CutsceneSpec.Definition::id).toList());
            }
        }
        boolean on = true;
        try {
            walks(server, awake, about);
            now.elsewhere(others);
            on = now.tick(awake);
        } catch (RuntimeException e) {
            // Whatever goes wrong in a story, the world it happens in is his.
            if (server.getTickCount() - stumbled > 1200) {
                dev.halo3mc.Halo3Mod.LOGGER.error("{} stumbled at goal {}", now.title(), now.step(), e);
                stumbled = server.getTickCount();
            }
        }
        if (!on) {
            Chapter over = now;
            over.ends();
            now = null;
            Campaign.of(server).told(over.id(), awake);
        }
    }

    /** Where somebody who has died near what the story is about wakes up again, or null. */
    static BlockPos wakes(ServerPlayer p, Vec3 died, ServerLevel in) {
        Vec3 at = now == null || now.level != in ? null : now.wakes();
        if (at == null || at.subtract(died).horizontalDistance() > now.reach()) {
            return null;
        }
        now.floors();
        return BlockPos.containing(at);
    }

    /** What everybody has been shown last. */
    private static final Map<UUID, String> TOLD = new HashMap<>();

    /** Shows somebody what is to be done, when it is something new to him; whoever has been dead is told again. */
    static void aim(ServerPlayer p, String goal) {
        if (!goal.isEmpty() && !goal.equals(TOLD.put(p.getUUID(), goal)) && ServerPlayNetworking.canSend(p, Goal.TYPE)) {
            ServerPlayNetworking.send(p, new Goal(goal));
        }
    }

    /** Somebody has put his hand on something that belongs to the story. */
    public static void uses(ServerPlayer p, dev.halo3mc.arena.HaloProp what) {
        if (now != null) {
            now.uses(p, what);
        }
    }

    /** Whether the story has a fight on near somebody. */
    public static boolean fights(ServerPlayer p) {
        Vec3 at = now == null || !now.fights() ? null : now.wakes();
        return at != null && at.subtract(p.position()).horizontalDistance() < 260.0;
    }

    /** Whether somebody may talk about this and that; whom a mission is about has something else on his mind. */
    static boolean chats(Entity who) {
        return now == null || now.chats() || who.entityTags().stream().noneMatch(t -> t.startsWith(Chapter.NAMED));
    }

    /** One of them has fallen; with the Iron skull on, what they were doing starts over. */
    public static void fell(ServerPlayer p) {
        if (now != null && p.level() == now.level && dev.halo3mc.combat.Skulls.on(p.level(), dev.halo3mc.combat.Skulls.Skull.IRON)) {
            int step = now.step();
            now.again();
            now.step(step);
        }
    }

    /** What is to be done, for whoever asks. */
    static String goal(MinecraftServer server) {
        return tells(server) ? now.title() + ": " + now.goal() : "";
    }

    /** For trying things out: goes on to a goal of the mission that is on. */
    public static boolean skip(MinecraftServer server, int step) {
        if (!tells(server)) {
            return false;
        }
        now.again();
        now.step(step);
        return true;
    }

    /** The same: begins the mission that is on as if nothing of it had ever been, its places too. */
    public static boolean forget(MinecraftServer server) {
        if (!tells(server)) {
            return false;
        }
        String id = now.id();
        close();
        of(server).all.remove(id);
        of(server).setDirty();
        return tells(server);
    }

    /** The Scarabs a mission had are gone again, as it has not been yet. */
    private static void tidy(MinecraftServer server, net.minecraft.nbt.CompoundTag own) {
        for (String key : List.copyOf(own.keySet())) {
            String id = own.getStringOr(key, "");
            if (id.length() != 36) {
                continue;
            }
            for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
                if (level.getEntity(java.util.UUID.fromString(id)) instanceof dev.halo3mc.scarab.HaloScarab scarab) {
                    scarab.discard();
                }
            }
        }
    }

    /** The same, back to a mission that is over already, by its number among the steps of the campaign. */
    public static boolean back(MinecraftServer server, int mission) {
        if (!Campaign.active(server) || !Campaign.of(server).back(mission)) {
            return false;
        }
        close();
        if (mission > 0) {
            Deck.past(server);
        }
        Saga saga = of(server);
        List<Campaign.Milestone> steps = Campaign.milestones();
        for (int i = mission; i < steps.size(); i++) {
            tidy(server, saga.own(steps.get(i).id()));
            Chapter.again(saga.own(steps.get(i).id())); // all of them are still to come
            if (steps.get(i).id().equals(Flight.ID) && saga.own(Flight.ID).getBooleanOr("made_field", false)) {
                // Where the citadel was there is grass by now, so it is built again.
                saga.own(Flight.ID).remove("made_field");
                saga.own(Flight.ID).remove("made_road");
                saga.own(Road.ID).remove("made_citadel");
            }
        }
        saga.setDirty();
        return tells(server);
    }
}
