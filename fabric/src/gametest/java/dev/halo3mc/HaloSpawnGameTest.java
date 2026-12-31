package dev.halo3mc;

import dev.halo3mc.match.MapLevels;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.HaloScarabGameTest;
import dev.halo3mc.scarab.Scarabs;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/** {@code /spawn}: whatever is asked for stands there, wherever that is. */
public class HaloSpawnGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** @return how many the command says it has made */
    private static int spawn(ServerLevel level, Vec3 at, String what) {
        int[] made = new int[1];
        CommandSourceStack source = level.getServer().createCommandSourceStack().withLevel(level).withPosition(at).withRotation(new Vec2(0.0f, 0.0f))
                .withSuppressedOutput().withCallback((ok, result) -> made[0] = ok ? result : 0);
        level.getServer().getCommands().performPrefixedCommand(source, "spawn " + what);
        return made[0];
    }

    private static List<Entity> near(ServerLevel level, Vec3 at, double far) {
        return level.getEntities((Entity) null, AABB.ofSize(at, far * 2.0, far * 2.0, far * 2.0), e -> true);
    }

    @GameTest(structure = EMPTY, maxTicks = 200)
    public void everythingThatHasANameIsThere(GameTestHelper h) {
        if (!HaloScarabGameTest.ready(h)) {
            return;
        }
        ServerLevel level = h.getLevel();
        BlockPos floor = HaloScarabGameTest.arena(h, 9);
        Vec3 at = Vec3.atBottomCenterOf(floor.above(2));
        List<String> not = new ArrayList<>();
        for (String what : HaloSpawn.names()) {
            if (what.endsWith("scarab") || what.equals("pelican") || what.equals("phantom")) {
                continue;
            }
            int made = spawn(level, at, what);
            List<Entity> there = near(level, at, 12.0);
            if (made != 1 || there.isEmpty()) {
                not.add(what + " " + made + "/" + there.size());
            }
            there.forEach(Entity::discard);
        }
        h.assertTrue(not.isEmpty(), Component.literal("these do not come: " + not));
        h.assertTrue(spawn(level, at, "grunt 12") == 12, Component.literal("twelve at once"));
        near(level, at, 30.0).forEach(Entity::discard);
        h.assertTrue(spawn(level, at, "no_such_thing") == 0, Component.literal("and nothing else"));
        h.succeed();
    }

    @GameTest(structure = EMPTY, maxTicks = 500)
    public void aScarabOfHisOwnComesAnywhere(GameTestHelper h) {
        if (!HaloScarabGameTest.ready(h)) {
            return;
        }
        ServerLevel level = h.getLevel();
        // Boxed in on all sides, and on one of Halo's own maps.
        Vec3 at = Vec3.atBottomCenterOf(HaloScarabGameTest.arena(h, 10).above(1));
        for (int y = 0; y < 30; y++) {
            for (int x = -40; x <= 40; x += 8) {
                level.setBlock(BlockPos.containing(at.add(x, y, 34.0)), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2);
            }
        }
        h.assertTrue(spawn(level, at, "scarab") == 1, Component.literal("it comes where there is no room"));
        List<HaloScarab> there = level.getEntitiesOfClass(HaloScarab.class, AABB.ofSize(at, 200.0, 200.0, 200.0));
        h.assertTrue(there.size() == 1 && there.getFirst().taken(), Component.literal("one, and it is his"));
        HaloScarabGameTest.clear(level, there.getFirst());
        for (String map : new String[] {"guardian", "valhalla", "isolation", "floodgate", "control_room"}) {
            ServerLevel halo = MapLevels.get(h.getLevel().getServer(), map);
            if (halo == null) {
                continue;
            }
            Vec3 middle = Vec3.atBottomCenterOf(halo.getLevelData().getRespawnData().pos());
            h.assertTrue(spawn(halo, middle, "scarab") == 1, Component.literal("it comes to " + map));
            h.assertTrue(spawn(halo, middle.add(0.0, 2.0, 0.0), "marine") + spawn(halo, middle.add(0.0, 2.0, 0.0), "warthog") == 2, Component.literal("and all else, to " + map));
            near(halo, middle, 160.0).stream().filter(e -> e instanceof HaloScarab).forEach(e -> HaloScarabGameTest.clear(halo, (HaloScarab) e));
        }
        h.succeed();
    }

    /** Small arms do nothing to one that somebody has taken, a rocket does, and left alone it is as new after a while. */
    @GameTest(structure = EMPTY, maxTicks = 2400)
    public void hisOwnMends(GameTestHelper h) {
        if (!HaloScarabGameTest.ready(h)) {
            return;
        }
        ServerLevel level = h.getLevel();
        BlockPos at = HaloScarabGameTest.arena(h, 11);
        HaloScarab scarab = Scarabs.stand(level, at.getX(), at.getZ(), 180.0f);
        scarab.setQuiet(true);
        scarab.take(null);
        var foe = dev.halo3mc.combat.HaloWeapons.spawnFaction(level, "brute", at.getX() + 45, at.getY() + 1, at.getZ());
        foe.setNoAi(true);
        var arms = dev.halo3mc.arms.Arms.get();
        var leg = HaloScarab.Section.RIGHT_BACK_LEG;
        h.runAtTickTime(20, () -> {
            Vec3 shin = scarab.marker("indirect_rb_shin");
            var small = arms.hurts.values().stream().filter(x -> x.path.endsWith("frag_grenade_explosion")).findFirst().orElseThrow();
            for (int i = 0; i < 40; i++) {
                scarab.blast(level, foe, foe, small, shin.add(1.0, 0.0, 0.0), 1.0f);
            }
            h.assertTrue(scarab.left(leg) == 1.0f, Component.literal("forty grenades do nothing, left " + scarab.left(leg)));
            var rocket = arms.hurts.get(arms.rounds.get(arms.weapon("rocket_launcher").barrels.getFirst().round).burstHurt);
            scarab.blast(level, foe, foe, rocket, shin.add(1.0, 0.0, 0.0), 1.0f);
            scarab.blast(level, foe, foe, rocket, shin.add(1.0, 0.0, 0.0), 1.0f);
            h.assertTrue(scarab.left(leg) < 1.0f && !scarab.wrecked(), Component.literal("two rockets do something, left " + scarab.left(leg)));
        });
        h.runAtTickTime(300, () -> h.assertTrue(scarab.left(leg) < 1.0f, Component.literal("it does not mend in the middle of a fight")));
        h.runAtTickTime(2380, () -> {
            float left = scarab.left(leg);
            foe.discard();
            HaloScarabGameTest.clear(level, scarab);
            h.assertTrue(left == 1.0f, Component.literal("it has mended, left " + left));
            h.succeed();
        });
    }
}
