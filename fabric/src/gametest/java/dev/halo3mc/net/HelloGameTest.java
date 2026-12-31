package dev.halo3mc.net;

import dev.halo3mc.arena.Arenas;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;

/** What two games compare before one joins the other. */
public class HelloGameTest {
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void everyMessageCounts(GameTestHelper h) {
        Set<String> shapes = Hello.shapes();
        for (String one : new String[] {"dev.halo3mc.match.MatchNet$State ", "dev.halo3mc.arms.ShotEvents ", "dev.halo3mc.HaloNetworking$SettingsPayload destruction:java.lang.String on:int"}) {
            h.assertTrue(shapes.stream().anyMatch(s -> s.startsWith(one)), Component.literal(one + " is not among " + shapes));
        }
        h.assertTrue(shapes.size() > 25, Component.literal("only " + shapes.size()));
        h.assertTrue(shapes.stream().anyMatch(s -> s.contains("SPARTAN ELITE") || s.contains("SPARTAN") && s.contains("ARBITER")), Component.literal("and what is in them"));
        h.assertTrue(shapes.stream().noneMatch(s -> s.contains("?")), Component.literal("all of it could be read: " + shapes.stream().filter(s -> s.contains("?")).toList()));
        Hello mine = Hello.mine();
        h.assertTrue(mine.wire() == Hello.understood() && mine.wire() != 0 && !mine.build().isBlank(), Component.literal(mine.toString()));
        h.assertTrue(mine.maps().stream().allMatch(Arenas::has), Component.literal("maps that are there"));
        h.succeed();
    }
}
