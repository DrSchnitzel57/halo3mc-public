package dev.halo3mc.story;

import dev.halo3mc.arena.Form;
import dev.halo3mc.arena.HaloBlock;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What stands over the ring's control room: four steps of Forerunner metal with a gate in the front, one block after the
 * other. Its middle is on the ground at zero, and its front looks along +z.
 */
final class Citadel {
    /** How far it reaches: to each side, behind and in front, down and up. */
    static final int WIDE = 46, FRONT = 74, DEEP = 14, HIGH = 48;
    /** The step each height belongs to: how far it reaches to each side, where it begins and how high it is. */
    private static final int[][] STEPS = {{34, 0, 8}, {27, 8, 8}, {20, 16, 8}, {13, 24, 6}};
    /** The way through the gate, by height: half as wide as the leaves of Halo's great door leave open. */
    private static final int[] GATE = {9, 10, 11, 11, 10, 9, 8, 7, 6};
    /** Where the gatehouse begins and ends, how wide and how high it is, and where the door stands in it. */
    private static final int BACK = 24, FACE = 40, SIDE = 22, ROOF = 15;
    static final double DOOR = 37.5;
    /** The road that leads up to it. */
    private static final int ROAD = 12, ROAD_END = 64;
    private static final Map<String, HaloBlock> OWN = new HashMap<>();

    private Citadel() {
    }

    private static BlockState of(String name) {
        return of(name, Form.FULL);
    }

    private static BlockState of(String name, Form form) {
        return OWN.computeIfAbsent(name, n -> HaloBlock.ALL.stream().filter(b -> b.name.equals(n)).findFirst().orElseThrow()).with(form);
    }

    /** A slope that falls to a side: 0 to +x, 1 to -x, 2 to +z, 3 to -z. */
    private static BlockState slope(String name, int to) {
        return of(name, switch (to) {
            case 0 -> Form.lean(0, 4, 0, 4, 0);
            case 1 -> Form.lean(0, 0, 4, 0, 4);
            case 2 -> Form.lean(0, 4, 4, 0, 0);
            default -> Form.lean(0, 0, 0, 4, 4);
        });
    }

    /** Whether somebody has gone through the gate, from the middle of the ground. */
    static boolean through(double x, double y, double z) {
        return Math.abs(x) < GATE[0] + 2 && y > -1.0 && y < GATE.length && z > BACK + 1 && z < 32.0;
    }

    /** What belongs there: null for whatever lies there already, air for what has to go. */
    static BlockState at(int x, int y, int z) {
        BlockState gate = gate(x, y, z);
        if (gate != null) {
            return gate;
        }
        int ax = Math.abs(x), az = Math.abs(z), far = Math.max(ax, az);
        for (int[] step : STEPS) {
            int v = y - step[1];
            if (v < 0 || v >= step[2] || far > step[0]) {
                continue;
            }
            return far == step[0] ? wall(x, z, v, step[0], step[2]) : v == step[2] - 1 ? roof(ax, az, step[0]) : of("forerunner_base_floor");
        }
        BlockState more = around(x, y, z, ax, az);
        if (more != null) {
            return more;
        }
        if (y < 0) {
            boolean under = far <= 36 || ax <= ROAD + 1 && z > 0 && z <= ROAD_END;
            return !under ? null : y == -1 ? far <= 36 && !(ax <= ROAD && z > 0) ? of("forerunner_dark_plate") : of("forerunner_floor") : of("forerunner_base_floor");
        }
        // Hills around it fall back, and nothing hangs over it.
        int off = Math.max(0, Math.min(Math.max(ax - 36, Math.max(z - 36, -z - 36)), Math.max(ax - ROAD - 1, z - ROAD_END)));
        return y >= off ? Blocks.AIR.defaultBlockState() : null;
    }

    private static BlockState wall(int x, int z, int v, int half, int high) {
        boolean alongX = Math.abs(z) == half;
        int u = Math.abs(alongX ? x : z), out = alongX ? z > 0 ? 2 : 3 : x > 0 ? 0 : 1;
        if (u >= half - 1) {
            return of("forerunner_dark_plate");
        }
        if (v == high - 1) {
            return slope("forerunner_plate", out);
        }
        if (v == 0) {
            return of("forerunner_dark_plate");
        }
        int k = u % 9;
        if (k == 0 || k == 8) {
            return of("forerunner_metal");
        }
        // A strip of light in every other field.
        if (v == high / 2 && u / 9 % 2 == 0 && k > 1 && k < 7) {
            return Blocks.SEA_LANTERN.defaultBlockState();
        }
        return of(u / 9 % 2 == 0 ? "forerunner_panel" : "forerunner_wall");
    }

    private static BlockState roof(int ax, int az, int half) {
        int far = Math.max(ax, az), next = half - 7;
        if (half == STEPS[3][0]) {
            // The top, with the light that goes up from it.
            if (far == 0) {
                return Blocks.BEACON.defaultBlockState();
            }
            return of(far < 4 ? "forerunner_metal" : far == 7 || far == half - 1 ? "forerunner_dark_plate" : "forerunner_floor");
        }
        return of(far == next + 3 ? "forerunner_dark_plate" : "forerunner_floor");
    }

    private static BlockState gate(int x, int y, int z) {
        int ax = Math.abs(x);
        // Iron under the light at the very top.
        if (y == STEPS[3][1] + STEPS[3][2] - 2 && ax <= 1 && Math.abs(z) <= 1) {
            return Blocks.IRON_BLOCK.defaultBlockState();
        }
        if (y < 0 || y >= ROOF || z < BACK || z > FACE || ax > SIDE) {
            return null;
        }
        int open = y < GATE.length ? GATE[y] : -1;
        if (z > BACK + 1 && ax <= open) {
            return Blocks.AIR.defaultBlockState();
        }
        if (z == BACK + 1 && ax <= open) {
            return Blocks.STAINED_GLASS.pick(net.minecraft.world.item.DyeColor.LIGHT_BLUE).defaultBlockState();
        }
        if (z == BACK && ax <= open) {
            return Blocks.SEA_LANTERN.defaultBlockState();
        }
        int frame = Math.max(open, y > 0 && y <= GATE.length ? GATE[y - 1] : -1);
        if (z >= FACE - 1 && frame >= 0 && ax <= frame + 2) {
            return z == FACE ? null : of("forerunner_dark_plate"); // the frame lies a little deeper than the wall
        }
        if (y == ROOF - 1 && (ax == SIDE || z == FACE)) {
            return ax == SIDE ? slope("forerunner_plate", x > 0 ? 0 : 1) : slope("forerunner_plate", 2);
        }
        if (ax == SIDE || z == FACE) {
            boolean light = z == FACE && (ax == 17 || ax == 18) && y > 2 && y < 11;
            return light ? Blocks.SEA_LANTERN.defaultBlockState() : y == 0 || ax >= SIDE - 1 && z >= FACE - 1 ? of("forerunner_dark_plate")
                    : of(y == ROOF - 3 ? "forerunner_metal" : z == FACE ? "forerunner_wall" : "forerunner_panel");
        }
        // Light along the way in.
        return ax <= open + 1 && y == 5 && z % 5 == 0 ? Blocks.SEA_LANTERN.defaultBlockState() : of(z < FACE - 1 && ax <= open + 1 ? "forerunner_plate" : "forerunner_base_floor");
    }

    /** Towers at the corners, and what stands along the road. */
    private static BlockState around(int x, int y, int z, int ax, int az) {
        if (y >= 8 && y < 17 && Math.abs(ax - 31) <= 2 && Math.abs(az - 31) <= 2) {
            return pillar(x, y - 8, z, ax - 31, az - 31, 9, 2);
        }
        if (y >= -1 && y < 13 && z > FACE && Math.abs(ax - 17) <= 1 && (Math.abs(z - 47) <= 1 || Math.abs(z - 60) <= 1)) {
            return pillar(x, y + 1, z, ax - 17, Math.abs(z - 47) <= 1 ? z - 47 : z - 60, 14, 1);
        }
        if (y == 0 && z > FACE && z <= ROAD_END && ax == ROAD + 1) {
            return of("forerunner_metal", Form.lean(0, 2, 2, 2, 2));
        }
        return null;
    }

    private static BlockState pillar(int x, int v, int z, int dx, int dz, int high, int half) {
        int ax = Math.abs(dx), az = Math.abs(dz);
        if (v == high - 1) {
            return Math.max(ax, az) < half ? Blocks.SEA_LANTERN.defaultBlockState() : of("forerunner_metal", Form.lean(0, 2, 2, 2, 2));
        }
        if (Math.max(ax, az) == half && Math.min(ax, az) == 0 && v > 1 && v < high - 3) {
            return Blocks.SEA_LANTERN.defaultBlockState();
        }
        return of(Math.max(ax, az) == half && ax == az ? "forerunner_dark_plate" : "forerunner_metal");
    }
}
