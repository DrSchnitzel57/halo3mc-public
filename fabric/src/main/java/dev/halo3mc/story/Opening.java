package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.net.Hello;
import dev.halo3mc.physics.hull.Hulls;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelData;

/** How the campaign begins: one sees how Halo 3 ended and, seven months later, how the ship is found, runs through it while it falls, and wakes in what is left. Meanwhile the land gets ready. */
public final class Opening {
    private Opening() {
    }

    /** Whether everything it takes is here, and with everybody who would see it. */
    static boolean can(List<ServerPlayer> party) {
        if (party.isEmpty() || !Arenas.has(Fall.MAP) || !Arenas.has(Deck.MAP) || !Hulls.hasHull(Wreck.SHIP) || Hello.lacking(party, Deck.MAP) != null) {
            return false;
        }
        try {
            return HaloFiles.read("films/epilogue.json") != null;
        } catch (IOException e) {
            return false;
        }
    }

    /** Whoever is near enough to come along. */
    static List<ServerPlayer> party(ServerPlayer lead) {
        return lead.level().players().stream().filter(p -> p == lead || p.isAlive() && !p.isSpectator() && p.distanceToSqr(lead) < 128.0 * 128.0)
                .sorted(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(lead))).limit(Fall.TUBES.length).toList();
    }

    /**
     * @param shows whether they see it and run; otherwise they wake in the wreck
     * @param out what is to happen as soon as somebody stands in the world, with where that is
     * @return false when it cannot be, and nothing has happened
     */
    public static boolean begin(ServerPlayer lead, boolean shows, Consumer<BlockPos> out) {
        List<ServerPlayer> party = party(lead);
        ServerLevel world = lead.level().getServer().overworld();
        if (!can(party)) {
            return false;
        }
        BlockPos near = lead.level() == world ? lead.blockPosition() : world.getRespawnData().pos();
        for (ServerPlayer p : party) {
            if (!Arenas.visit(p, Fall.MAP)) {
                return false;
            }
        }
        Wreck.comes(world, near);
        if (!shows) {
            Inside.wakes(party, out);
            return true;
        }
        party.forEach(p -> Cutscene.soon(p, List.of("adrift")));
        Runnable ours = () -> Cutscene.play(lead, "adrift", lead.position(), lead.getYRot(), -1, () -> {
            List<ServerPlayer> there = party.stream().filter(p -> !p.hasDisconnected() && Fall.MAP.equals(Arenas.mapOf(p.level()))).toList();
            if (!Fall.begin(there, () -> Inside.wakes(there, out))) {
                Inside.wakes(there, out);
            }
        });
        // Each can be skipped for itself.
        if (told()) {
            Cutscene.play(lead, "halo_epilogue", lead.position(), lead.getYRot(), -1, ours);
        } else {
            ours.run();
        }
        return true;
    }

    /** Whether Halo 3's own ending can come first; without its voices nobody would know what it is about. */
    private static boolean told() {
        try {
            if (HaloFiles.read("sounds/sound/dialog/130_epilogue/letterbox/130lc_010_cor.hks") != null) {
                return true;
            }
        } catch (IOException e) {
            // As good as not there.
        }
        Halo3Mod.LOGGER.info("The ending of Halo 3 is left out: the film files have no voices. See docs/CUTSCENES.md");
        return false;
    }

    /** From now on the world begins at the wreck. */
    static void home(MinecraftServer server, Wreck wreck) {
        BlockPos at = BlockPos.containing(wreck.in(new net.minecraft.world.phys.Vec3(3.0, 0.3, 0.0)));
        ServerLevel world = server.overworld();
        world.setRespawnData(LevelData.RespawnData.of(world.dimension(), at, wreck.yaw(), 0.0f));
    }
}
