package dev.halo3mc.match;

import dev.halo3mc.arena.Build;
import dev.halo3mc.arena.HaloBlock;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.Stake;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.scarab.HaloScarabGameTest;
import java.nio.file.Files;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Maps somebody builds: they are saved as they are, and every game can be played on them. */
public final class OwnMapsGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static void check(GameTestHelper h, boolean good, String what) {
        h.assertTrue(good, Component.literal(what));
    }

    private static HaloProp stake(ServerLevel level, BlockPos at, double x, double y, double z, float yaw, String kind, int team, int number, float size, String name) {
        HaloProp p = Stake.set(level, kind, new Vec3(at.getX() + 0.5 + x, at.getY() + y, at.getZ() + 0.5 + z), yaw);
        p.use(new Stake(kind, team, number, size, name).use());
        return p;
    }

    /** Whether it needs the only field there is. */
    static volatile boolean busy;

    /** Two huts across from one another, a gun between them, and marks for two teams. */
    @GameTest(structure = EMPTY, maxTicks = 9000)
    public void aMapIsSavedAndPlayedOn(GameTestHelper h) {
        busy = true;
        ServerLevel level = h.getLevel();
        if (MapThings.get("guardian") == null) {
            busy = false;
            h.succeed();
            return;
        }
        BlockPos at = HaloScarabGameTest.arena(h, 21);
        for (int side : new int[] {-1, 1}) {
            for (int x = -3; x <= 3; x++) {
                for (int z = -3; z <= 3; z++) {
                    boolean wall = Math.abs(x) == 3 || Math.abs(z) == 3, door = z == 0 || x == 0;
                    level.setBlock(at.offset(side * 22 + x, 3, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                    for (int y = 0; wall && !door && y < 3; y++) {
                        level.setBlock(at.offset(side * 22 + x, y, z), Blocks.COBBLESTONE.defaultBlockState(), 2);
                    }
                }
            }
        }
        level.setBlock(at.offset(0, 0, 6), Blocks.CHEST.defaultBlockState(), 2);
        stake(level, at, -22, 0, 0, -90.0f, "start", 0, 0, 0, "");
        stake(level, at, 22, 0, 0, 90.0f, "start", 1, 0, 0, "");
        stake(level, at, -26, 0, 0, -90.0f, "flag", 0, 0, 0, "");
        stake(level, at, 26, 0, 0, 90.0f, "flag", 1, 0, 0, "");
        stake(level, at, 0, 0, 0, 0.0f, "hill", 8, 0, 6, "");
        stake(level, at, 0, 0, 0, 0.0f, "area", 8, 0, 10, "The Middle");
        level.addFreshEntity(HaloGroundWeaponEntity.create(level, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 3.5, HaloGroundWeaponEntity.freshStack("shotgun"), HaloGroundWeaponEntity.MODE_LOOT, null, 0.0f));
        // What has just been set down is there for others from the next ticks on.
        int[] ticks = new int[1];
        Match[] m = new Match[1];
        long[] played = new long[1];
        h.onEachTick(() -> {
            if (++ticks[0] == 20) {
                begins(h, level, at);
            } else if (ticks[0] > 20) {
                goesOn(h, level, m, played);
            }
        });
    }

    private static void begins(GameTestHelper h, ServerLevel level, BlockPos at) {
        String wrong = Build.save(level, at, 36, "A Test of Maps", "nobody");
        check(h, wrong == null, "it is saved: " + wrong);
        Build b = Build.get("a_test_of_maps");
        check(h, b != null && b.title.equals("A Test of Maps") && b.reach == 36, "it is there");
        check(h, Build.all().containsKey("a_test_of_maps"), "it is in the list");
        List<MapThings.Thing> things = b.things;
        check(h, things.stream().filter(t -> t.name().equals("ctf_flag_spawn_point")).count() == 2, "two flags");
        check(h, things.stream().anyMatch(t -> t.what().equals("item:shotgun")), "the shotgun");
        check(h, things.stream().anyMatch(t -> t.what().equals("area:The Middle")), "the name of the middle");
        MapLevels.get(level.getServer(), "mine/a_test_of_maps");
        wrong = Matches.begin(level.getServer(), Setup.USUAL.on("mine/a_test_of_maps").with(6, 2).playing("ctf", 0).to(1, 0), List.of(), java.util.Map.of());
        check(h, wrong == null, "it begins: " + wrong);
    }

    private static void goesOn(GameTestHelper h, ServerLevel level, Match[] m, long[] played) {
        ServerLevel fields = level.getServer().getLevel(dev.halo3mc.arena.Wilds.FIELDS);
        m[0] = m[0] == null ? Matches.of(fields) : m[0];
        if (m[0] == null) {
            check(h, dev.halo3mc.arena.Wilds.share(level.getServer()) >= 0.0f, "the land is made");
            return;
        }
        if (m[0].stage == Match.Stage.PLAY && ++played[0] == 1) {
            BlockPos middle = BlockPos.containing(m[0].field.x, 100, m[0].field.z);
            check(h, fields.getBlockState(middle.offset(22, 3, 2)).is(Blocks.OAK_PLANKS), "the hut stands");
            check(h, fields.getBlockState(middle.offset(0, 0, 6)).is(Blocks.CHEST), "the chest stands");
            check(h, m[0].seats.stream().allMatch(Seat::alive), "all are there");
        }
        if (played[0] == 500) {
            double walked = m[0].seats.stream().filter(Seat::alive).mapToDouble(s -> s.body.position().distanceTo(s.place.at())).average().orElse(0.0);
            check(h, walked > 5.0, "they go about: " + walked);
            Matches.end(m[0]);
            Build.delete("a_test_of_maps");
            check(h, !Files.exists(Build.folder().resolve("a_test_of_maps.halomap")), "it is gone again");
            played[0]++;
            busy = false;
            h.succeed();
        }
    }

    // ------------------------------------------------------------------ a court for Grifball

    private static BlockState halo(String name) {
        return HaloBlock.ALL.stream().filter(b -> b.name.equals(name)).findFirst().orElseThrow().defaultBlockState();
    }

    /** Builds the court that comes with the game, when {@code -Dhalo3mc.court=true} asks for it; it is then in the folder of maps. */
    @GameTest(structure = EMPTY, maxTicks = 200)
    public void theCourtIsBuilt(GameTestHelper h) {
        if (!Boolean.getBoolean("halo3mc.court")) {
            h.succeed();
            return;
        }
        ServerLevel level = h.getLevel();
        BlockPos at = HaloScarabGameTest.arena(h, 22);
        BlockState floor = halo("forerunner_floor"), side = halo("forerunner_plate"), wall = halo("forerunner_wall"), post = halo("forerunner_metal"), rail = halo("forerunner_rail"),
                light = Blocks.SEA_LANTERN.defaultBlockState(), none = Blocks.AIR.defaultBlockState(), keep = Blocks.BARRIER.defaultBlockState();
        BlockState[] team = {Blocks.CONCRETE.red().defaultBlockState(), Blocks.CONCRETE.blue().defaultBlockState()}, glass = {Blocks.STAINED_GLASS.red().defaultBlockState(), Blocks.STAINED_GLASS.blue().defaultBlockState()};
        int length = 32, broad = 14, back = 40, high = 7;
        for (int x = -64; x <= 64; x++) {
            for (int z = -64; z <= 64; z++) {
                for (int y = -4; y <= 40; y++) {
                    level.setBlock(at.offset(x, y, z), none, 2);
                }
            }
        }
        for (int x = -back - 1; x <= back + 1; x++) {
            for (int z = -broad - 1; z <= broad + 1; z++) {
                int ax = Math.abs(x), az = Math.abs(z), t = x < 0 ? 0 : 1;
                boolean court = ax <= length && az <= broad, room = ax > length && ax <= back && az <= 7;
                boolean edge = !court && !room && (ax <= length + 1 && az <= broad + 1 || ax > length && az <= 8);
                if (!court && !room && !edge) {
                    continue;
                }
                level.setBlock(at.offset(x, -2, z), side, 2);
                double middle = Math.hypot(x, z);
                boolean line = court && (x == 0 && middle > 5.5 || Math.abs(middle - 5.0) < 0.55 || ax == 24 || az == broad);
                BlockState ground = edge ? post : room ? side : ax == 28 && az <= 1 || ax == 29 && az == 0 || ax == 27 && az == 0 ? light : ax >= 26 && ax <= 30 && az <= 2 ? team[t] : line ? ax >= 24 ? team[t] : Blocks.QUARTZ_BLOCK.defaultBlockState()
                        : ax > 24 ? side : floor;
                level.setBlock(at.offset(x, -1, z), ground, 2);
                if (edge) {
                    // Doors from the rooms behind, open as wide as the goal; glass in the colours of the team above them.
                    boolean door = ax == length + 1 && az <= 5;
                    boolean pillar = az == broad + 1 && ax % 8 == 0 || ax == length + 1 && (az == 6 || az == 7);
                    for (int y = 0; y < high; y++) {
                        level.setBlock(at.offset(x, y, z), door && y < 4 ? none : door ? glass[t] : pillar ? post : y == 0 || y == high - 1 ? side : wall, 2);
                    }
                    level.setBlock(at.offset(x, high, z), pillar ? light : rail, 2);
                    for (int y = high + 1; y < 22; y++) {
                        level.setBlock(at.offset(x, y, z), keep, 2);
                    }
                } else if (room) {
                    level.setBlock(at.offset(x, high, z), ax % 4 == 0 && az == 4 ? light : side, 2);
                } else {
                    level.setBlock(at.offset(x, 22, z), keep, 2);
                }
            }
        }
        for (int t = 0; t < 2; t++) {
            int s = t == 0 ? -1 : 1;
            float in = t == 0 ? -90.0f : 90.0f;
            stake(level, at, s * 36, 0, 0, in, "start", t, 0, 0, "");
            for (int i = 0; i < 9; i++) {
                stake(level, at, s * (35 + i / 3 * 2), 0, (i % 3 - 1) * 3.0, in, "spawn", 8, 0, 0, "");
            }
            stake(level, at, s * 28, 0, 0, in, "goal", t, 0, 0, "");
            stake(level, at, s * 28, 0, 0, in, "flag", t, 0, 0, "");
            stake(level, at, s * 14, 0, s * 7, 0.0f, "hill", 8, 1 + t, 4, "");
            stake(level, at, s * 14, 0, 0, 0.0f, "territory", 8, 1 + t, 4, "");
            stake(level, at, s * 14, 0, 0, 0.0f, "goalpost", 8, 1 + t, 0, "");
        }
        stake(level, at, 0, 0, 0, 0.0f, "bomb", 8, 0, 0, "");
        stake(level, at, 0, 0, 0, 0.0f, "ball", 8, 0, 0, "");
        stake(level, at, 0, 0, 0, 0.0f, "hill", 8, 0, 5, "");
        stake(level, at, 0, 0, 0, 0.0f, "territory", 8, 0, 4, "");
        stake(level, at, 0, 0, 0, 0.0f, "goalpost", 8, 0, 0, "");
        h.runAfterDelay(20, () -> {
            String wrong = Build.save(level, at, 44, "Grifball Court", "Halo 3 MC");
            check(h, wrong == null, "it is saved: " + wrong);
            h.succeed();
        });
    }
}
