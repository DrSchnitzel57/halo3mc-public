package dev.halo3mc.frontier;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.MapStock;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.frontier.Camps.Camp;
import dev.halo3mc.frontier.Camps.Thing;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Sets up a camp on the ground there is. */
public final class Pitch {
    /** What supplies are kept in. */
    private static final List<String> HOLDS = List.of("h_ammo_crate", "h_grenade_crate", "crate_packing", "resupply_capsule_fired", "crate_h_gun_rack", "crate_space", "cov_food_rations",
            "case", "crate_multi_single", "medical_crate");

    private Pitch() {
    }

    /** A place of a camp in the world, turned with the camp, on the ground below it. @param turn quarters of a circle */
    public static Vec3 place(ServerLevel level, Vec3 middle, int turn, Vec3 at) {
        Vec3 flat = middle.add(spin(at, turn));
        return new Vec3(flat.x, ground(level, flat.x, flat.z) + at.y, flat.z);
    }

    /** Turned about by quarters, the way Minecraft counts them: clockwise from above. */
    public static Vec3 spin(Vec3 at, int turn) {
        return switch (turn & 3) {
            case 1 -> new Vec3(-at.z, at.y, at.x);
            case 2 -> new Vec3(-at.x, at.y, -at.z);
            case 3 -> new Vec3(at.z, at.y, -at.x);
            default -> at;
        };
    }

    public static float spin(float yaw, int turn) {
        return Mth.wrapDegrees(yaw + 90.0f * (turn & 3));
    }

    public static double ground(ServerLevel level, double x, double z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
    }

    /**
     * Puts everything there that is part of a camp and no loot or machine to drive.
     *
     * @return what stands there now
     */
    public static List<Entity> props(ServerLevel level, Camp camp, Vec3 middle, int turn) {
        List<Entity> out = new ArrayList<>();
        Quaternionf about = new Quaternionf().rotationY((float) (-Math.PI / 2.0 * (turn & 3)));
        for (Thing t : camp.things()) {
            if (t.kind().equals("weapons") || t.kind().equals("equipment") || t.kind().equals("vehicles")) {
                continue;
            }
            Vec3 at = place(level, middle, turn, t.at());
            HaloProp prop = HaloProp.set(level, "map:" + t.what(), at, new Quaternionf(about).mul(t.turn()), -1);
            if (HOLDS.stream().anyMatch(t.name()::startsWith)) {
                prop.use("search");
            }
            out.add(prop);
        }
        return out;
    }

    /** Takes away what hangs in the air where trees have been cut: wood that stands on nothing any more, and leaves without wood. */
    static void tidy(ServerLevel level, BlockPos middle) {
        int reach = SitePiece.HALF + 14, wide = reach * 2 + 1, tall = 56, low = middle.getY() - 12;
        BitSet wood = new BitSet(wide * wide * tall), stands = new BitSet(wide * wide * tall), near = new BitSet(wide * wide * tall);
        List<BlockPos> leaves = new ArrayList<>();
        ArrayDeque<Integer> next = new ArrayDeque<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = 0; x < wide; x++) {
            for (int z = 0; z < wide; z++) {
                int px = middle.getX() + x - reach, pz = middle.getZ() + z - reach;
                int top = Math.min(tall - 1, level.getHeight(Heightmap.Types.MOTION_BLOCKING, px, pz) - low);
                boolean edge = x < 2 || z < 2 || x >= wide - 2 || z >= wide - 2; // the rest of that tree stands farther out
                BlockState below = null;
                for (int y = 0; y <= top; y++) {
                    BlockState state = level.getBlockState(at.set(px, low + y, pz));
                    if (state.is(BlockTags.LEAVES)) {
                        leaves.add(at.immutable());
                    } else if (state.is(BlockTags.LOGS)) {
                        int cell = (y * wide + z) * wide + x;
                        wood.set(cell);
                        if (edge || below != null && !below.isAir() && !below.is(BlockTags.LOGS) && !below.is(BlockTags.LEAVES) && below.isSolid()) {
                            stands.set(cell);
                            next.add(cell);
                        }
                    }
                    below = state;
                }
            }
        }
        while (!next.isEmpty()) {
            int cell = next.poll(), x = cell % wide, z = cell / wide % wide, y = cell / wide / wide;
            for (int i = 0; i < 27; i++) {
                int lx = x + i % 3 - 1, lz = z + i / 3 % 3 - 1, ly = y + i / 9 - 1, to = (ly * wide + lz) * wide + lx;
                if (lx >= 0 && lx < wide && lz >= 0 && lz < wide && ly >= 0 && ly < tall && wood.get(to) && !stands.get(to)) {
                    stands.set(to);
                    next.add(to);
                }
            }
        }
        for (int cell = wood.nextSetBit(0); cell >= 0; cell = wood.nextSetBit(cell + 1)) {
            int x = cell % wide, z = cell / wide % wide, y = cell / wide / wide;
            if (!stands.get(cell)) {
                level.setBlock(at.set(middle.getX() + x - reach, low + y, middle.getZ() + z - reach), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                continue;
            }
            for (int i = 0; i < 729; i++) {
                int lx = x + i % 9 - 4, lz = z + i / 9 % 9 - 4, ly = y + i / 81 - 4;
                if (lx >= 0 && lx < wide && lz >= 0 && lz < wide && ly >= 0 && ly < tall) {
                    near.set((ly * wide + lz) * wide + lx);
                }
            }
        }
        for (BlockPos p : leaves) {
            int x = p.getX() - middle.getX() + reach, z = p.getZ() - middle.getZ() + reach, y = p.getY() - low;
            boolean edge = x < 5 || z < 5 || x >= wide - 5 || z >= wide - 5;
            if (Math.hypot(x - reach, z - reach) < SitePiece.HALF - 4 || !edge && !near.get((y * wide + z) * wide + x)) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** What lies about in a camp for whoever takes it. */
    public static void loot(ServerLevel level, Camp camp, Vec3 middle, int turn) {
        Quaternionf about = new Quaternionf().rotationY((float) (-Math.PI / 2.0 * (turn & 3)));
        for (Thing t : camp.things()) {
            boolean gear = t.kind().equals("equipment");
            if (!gear && !t.kind().equals("weapons")) {
                continue;
            }
            ItemStack stack;
            if (gear) {
                Item item = t.name().endsWith("_grenade") ? HaloWeapons.get(t.name()) : MapStock.gear(t.name());
                stack = item == null ? ItemStack.EMPTY : new ItemStack(item);
            } else {
                String id = Squads.gun(t.name());
                stack = id == null ? ItemStack.EMPTY : HaloGroundWeaponEntity.freshStack(id);
            }
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            Vec3 at = place(level, middle, turn, t.at());
            Quaternionf lies = new Quaternionf(about).mul(t.turn());
            org.joml.Vector3f ahead = lies.transform(new org.joml.Vector3f(0, 0, -1));
            HaloGroundWeaponEntity e = HaloGroundWeaponEntity.create(level, at.x, at.y + 0.05, at.z, stack, HaloGroundWeaponEntity.MODE_LOOT, null,
                    (float) Math.toDegrees(Math.atan2(-ahead.x, ahead.z)));
            e.lie(lies);
            level.addFreshEntity(e);
        }
    }

    /** A machine of Halo's on level ground near the middle, or null when there is no room. */
    public static HaloVehicleEntity park(ServerLevel level, String id, Vec3 middle, double least, double most) {
        for (int i = 0; i < 20; i++) {
            double a = level.getRandom().nextDouble() * Math.PI * 2.0, far = least + level.getRandom().nextDouble() * (most - least);
            double x = middle.x + Math.cos(a) * far, z = middle.z + Math.sin(a) * far, y = ground(level, x, z);
            double low = y, high = y;
            for (int k = 0; k < 4; k++) {
                double g = ground(level, x + (k % 2 == 0 ? 2.5 : -2.5), z + (k < 2 ? 2.5 : -2.5));
                low = Math.min(low, g);
                high = Math.max(high, g);
            }
            AABB room = AABB.ofSize(new Vec3(x, y + 1.8, z), 6.0, 3.0, 6.0);
            if (high - low > 1.0 || !level.getEntities((Entity) null, room, e -> e instanceof HaloProp || e instanceof HaloVehicleEntity).isEmpty()) {
                continue;
            }
            return Dropships.machine(level, id, new Vec3(x, y + 0.2, z), level.getRandom().nextFloat() * 360.0f);
        }
        return null;
    }
}
