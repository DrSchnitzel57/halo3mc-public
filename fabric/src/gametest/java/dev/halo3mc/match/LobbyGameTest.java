package dev.halo3mc.match;

import dev.halo3mc.arena.Arenas;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Whatever somebody starts is what he gets, and nothing he did before takes him back. */
public final class LobbyGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static void is(GameTestHelper h, boolean so, String what) {
        h.assertTrue(so, Component.literal(what));
    }

    private static Setup slayer(String map) {
        return Setup.USUAL.on(map).playing("slayer", 0).with(4, 1);
    }

    @SuppressWarnings("removal")
    @GameTest(structure = EMPTY, maxTicks = 1600)
    public void oneThingAtATime(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerLevel one = MapLevels.get(server, "isolation"), two = MapLevels.get(server, "heretic");
        if (one == null || two == null) {
            h.succeed();
            return;
        }
        ServerPlayer first = h.makeMockServerPlayerInLevel();
        Vec3 home = h.absoluteVec(new Vec3(1.5, 1.0, 1.5));
        first.teleportTo(home.x, home.y, home.z);
        first.setGameMode(GameType.SURVIVAL);
        java.util.UUID id = first.getUUID();
        java.util.function.Supplier<ServerPlayer> p = () -> server.getPlayerList().getPlayer(id);
        Runnable back = () -> is(h, p.get().level() == h.getLevel() && p.get().position().distanceTo(home) < 1.5 && !p.get().isSpectator() && !Matches.busy(p.get()),
                "he is at home: " + p.get().level().dimension().identifier() + " " + p.get().position());
        h.runAtTickTime(10, () -> {
            is(h, Lobby.start(server, slayer("isolation"), List.of(p.get())) == null, "a match begins");
            is(h, p.get().level() == one && Matches.busy(p.get()), "he is in it");
        });
        h.runAtTickTime(520, () -> {
            is(h, Matches.of(one).stage == Match.Stage.PLAY, "it is being played");
            is(h, Lobby.start(server, slayer("heretic"), List.of(p.get())) == null, "another begins");
            is(h, p.get().level() == two && Matches.of(one) == null, "the first is over with that");
        });
        h.runAtTickTime(540, () -> {
            is(h, Matches.of(two).stage == Match.Stage.COUNT, "it has not begun yet");
            p.get().hurtServer(two, two.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
            is(h, p.get().isAlive() && p.get().level() == two && Matches.busy(p.get()), "who falls while he waits is still in it");
        });
        h.runAtTickTime(1100, () -> {
            is(h, Matches.of(two).stage == Match.Stage.PLAY && p.get().level() == two, "now it is");
            p.get().hurtServer(two, two.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
            is(h, p.get().isAlive() && p.get().level() == two, "who dies comes back in the same match");
        });
        h.runAtTickTime(1240, () -> {
            is(h, p.get().level() == two && Matches.of(two).seat(p.get()).alive(), "and here he is");
            is(h, Lobby.quit(p.get()), "he leaves");
            back.run();
            is(h, Matches.of(two) == null, "nobody plays on without him");
            is(h, Lobby.visit(p.get(), "isolation") && p.get().level() == one, "he looks around");
            is(h, Lobby.start(server, slayer("heretic"), List.of(p.get())) == null && p.get().level() == two, "and starts from there");
        });
        h.runAtTickTime(1280, () -> {
            is(h, Lobby.quit(p.get()), "he leaves again");
            back.run();
            is(h, !Lobby.quit(p.get()), "there is nothing left to leave");
            server.getPlayerList().remove(p.get());
            h.succeed();
        });
    }

    @GameTest(structure = EMPTY)
    public void whoComesInForgetsWhereHeWas(GameTestHelper h) {
        CompoundTag was = new CompoundTag();
        was.putString("Dimension", Arenas.key("cortana").identifier().toString());
        was.putFloat("Health", 0.0f);
        was.putInt("playerGameType", GameType.SPECTATOR.getId());
        was.putInt("XpLevel", 7);
        CompoundTag now = Lobby.arrives(was);
        is(h, now.get("Dimension") == null && now.get("Health") == null && now.getIntOr("playerGameType", -1) == 0 && now.getIntOr("XpLevel", 0) == 7,
                "only what he owns is left: " + now);
        h.succeed();
    }
}
