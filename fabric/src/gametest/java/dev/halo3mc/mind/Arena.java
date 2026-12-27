package dev.halo3mc.mind;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.gametest.Awake;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** A closed hall away from the test grid, which gets swept, one for each test, so that nobody sees or shoots into another one. */
final class Arena {
    static final int SIZE = 40;
    static final int TALL = 11;
    final GameTestHelper helper;
    final ServerLevel level;
    final BlockPos corner;

    private static String hall(net.minecraft.world.entity.Entity e) {
        return e.entityTags().stream().filter(t -> t.startsWith("hall")).findFirst().orElse("");
    }

    Arena(GameTestHelper helper, int number) {
        Field.apart = (a, b) -> !hall(a).equals(hall(b));
        this.helper = helper;
        level = helper.getLevel();
        BlockPos at = helper.absolutePos(BlockPos.ZERO);
        corner = new BlockPos(at.getX() - SIZE / 2 + 4, 20 + number * (TALL + 2), at.getZ() - SIZE / 2 + 4);
        Awake.around(helper);
        helper.onEachTick(() -> {
            if (helper.getTick() % 10 == 0) {
                Awake.around(helper); // a test next door lets go of its chunks when it is done
            }
        });
        BlockState wall = Blocks.OBSIDIAN.defaultBlockState();
        for (int x = 0; x <= SIZE; x++) {
            for (int z = 0; z <= SIZE; z++) {
                for (int y = 0; y <= TALL; y++) {
                    boolean edge = x == 0 || z == 0 || y == 0 || x == SIZE || z == SIZE || y == TALL;
                    level.setBlock(corner.offset(x, y, z), edge ? wall : Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
    }

    Vec3 at(double x, double z) {
        return new Vec3(corner.getX() + x, corner.getY() + 1, corner.getZ() + z);
    }

    void wall(int x, int z, int wide, int tall, int deep) {
        for (int i = 0; i < wide; i++) {
            for (int j = 0; j < deep; j++) {
                for (int y = 1; y <= tall; y++) {
                    level.setBlock(corner.offset(x + i, y, z + j), Blocks.OBSIDIAN.defaultBlockState(), 2);
                }
            }
        }
    }

    HaloMobEntity spawn(String kind, double x, double z, float yaw) {
        HaloMobEntity m = HaloWeapons.spawnFaction(level, kind, at(x, z));
        m.turnTo(yaw);
        m.addTag("hall" + corner.getY());
        return m;
    }

    /** One that stands there and does nothing, whatever is done to it. */
    HaloMobEntity target(String kind, double x, double z) {
        HaloMobEntity m = dummy(kind, x, z);
        m.setPermanentlyInvulnerable(true);
        return m;
    }

    /** One that stands there and does nothing. */
    HaloMobEntity dummy(String kind, double x, double z) {
        HaloMobEntity m = spawn(kind, x, z, 0.0f);
        m.setNoAi(true);
        return m;
    }
}
