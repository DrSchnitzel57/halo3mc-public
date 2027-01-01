package dev.halo3mc.story;

import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mark.Marks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Mission 6, The Unveiling: Humble Corner's workshop below a hill. It is blocks at the top and older the deeper one gets, and at the very bottom it is not his
 * at all. Everything is counted from the threshold, with the halls going down along -x.
 */
final class Workshop extends Chapter {
    static final String ID = "cartographer_secret";
    private static final int TABLE = 0, GO = 1, HALLS = 2, DOWN = 3, SHOW = 4;
    private static final int SECOND = 20;
    private static final String TALL = "tall";
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    /** Where the floors of the halls lie, the middle of the round room, and the black frame in the lowest one. */
    static final int SHELVES = -7, LAMPS = -16, BUILDERS = -26, ROUND = -39, LOWEST = -54, MIDDLE = -137, FRAME = -187;
    static final int R = 3;
    private static final Vec3 GLOBE = new Vec3(MIDDLE - 6, ROUND + 8, 0);
    private static Rooms plan;
    private Raise raise;
    private final List<Enderman> builders = new ArrayList<>();
    private int shown = -1;

    Workshop(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can() {
        return Broken.can();
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "The Unveiling";
    }

    @Override
    Vec3 wakes() {
        return step() < HALLS || place("door") == null ? place(Foothold.ID, "base") : world(level, this, new Vec3(step() == HALLS ? 5.0 : -79.0, step() == HALLS ? 1.0 : BUILDERS + 11.0, 0.0));
    }

    @Override
    boolean fights() {
        return step() == HALLS && !over(TALL);
    }

    @Override
    boolean chats() {
        return false;
    }

    /** A place of the workshop in the world, for whichever mission asks. */
    static Vec3 world(ServerLevel level, Chapter of, Vec3 at) {
        Vec3 door = of.place(ID, "door");
        return door == null ? null : door.add(Raise.way(at, of.saga.kept(ID).getIntOr("turned", 0)));
    }

    private Vec3 world(double x, double y, double z) {
        return world(level, this, new Vec3(x + 0.0, y, z));
    }

    /** Which way -x is there, as a yaw. */
    static float inward(Chapter of) {
        return 90.0f + of.saga.kept(ID).getIntOr("turned", 0) * 90.0f;
    }

    // ------------------------------------------------------------------ the halls

    private static BlockState f(String name) {
        return Citadel.of(name);
    }

    static synchronized Rooms plan() {
        if (plan != null) {
            return plan;
        }
        Rooms r = new Rooms();
        var oak = Rooms.mix(Blocks.OAK_PLANKS, Blocks.OAK_PLANKS, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS);
        var spruce = Rooms.mix(Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS);
        var stone = Rooms.mix(Blocks.STONE_BRICKS, Blocks.STONE_BRICKS, Blocks.STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.ANDESITE);
        var old = Rooms.mix(Blocks.DEEPSLATE_BRICKS, Blocks.DEEPSLATE_BRICKS, Blocks.CRACKED_DEEPSLATE_BRICKS, Blocks.DEEPSLATE_TILES);
        var black = Rooms.of(Blocks.CONCRETE.pick(net.minecraft.world.item.DyeColor.BLACK));
        // The stairs first, so that the halls open on to them.
        r.down(-9, 0, 0, Direction.WEST, 7, 1, 3, Blocks.OAK_STAIRS, oak);
        r.down(-42, SHELVES, 0, Direction.WEST, 9, 1, 3, Blocks.SPRUCE_STAIRS, spruce);
        r.down(-75, LAMPS, 0, Direction.WEST, 10, 1, 4, Blocks.STONE_BRICK_STAIRS, stone);
        r.down(-113, BUILDERS, 0, Direction.WEST, 13, 1, 4, Blocks.DEEPSLATE_BRICK_STAIRS, old);
        r.down(MIDDLE - 13, ROUND, 0, Direction.WEST, 15, 1, 4, Blocks.POLISHED_BLACKSTONE_STAIRS, (x, y, z) -> f(Math.floorMod(x, 5) == 0 ? "forerunner_metal" : "forerunner_wall"));
        // His front door, and a mat.
        r.hall(-8, 0, -1, 3, 3, 1, oak, oak, oak);
        r.fill(4, 0, -1, 9, 4, 1, (x, y, z) -> AIR);
        r.fill(4, -1, -1, 9, -1, 1, Rooms.mix(Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.GRAVEL));
        for (int z : new int[] {-2, 2}) {
            r.fill(3, -1, z, 3, 4, z, Rooms.of(Blocks.STRIPPED_OAK_LOG));
            r.set(4, 2, z, Blocks.OAK_PLANKS).set(4, 3, z, Blocks.LANTERN);
        }
        r.fill(3, 4, -3, 3, 4, 3, Rooms.of(Blocks.STRIPPED_OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z)));
        r.fill(1, 0, -1, 2, 0, 1, Rooms.of(Blocks.CARPET.pick(net.minecraft.world.item.DyeColor.BROWN)));
        for (int x = -3; x >= -8; x -= 5) {
            r.set(x, 3, 0, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        }
        shelves(r, oak, spruce);
        lamps(r, spruce, stone);
        builders(r, stone, old);
        library(r, old);
        draft(r);
        round(r, black);
        lowest(r);
        r.lights(-7, 0, 2, 0, 0, 5, 7).lights(-15, -9, -3, 0, 0, 5, 6).lights(-50, -42, -11, 0, 0, 5, 6).lights(-84, -75, -20, 0, 0, 5, 6).lights(-125, -113, -30, 0, 0, 5, 6).lights(-164, MIDDLE - 13, -45, 0, 0, 5, 7);
        r.lights(-40, -17, SHELVES + 3, -9, 9, 6, 8).lights(-73, -52, LAMPS + 3, -8, 8, 6, 8).lights(-110, -86, BUILDERS + 4, -12, 12, 6, 9).lights(-107, -91, BUILDERS + 4, 20, 32, 5, 9).lights(-102, -96, BUILDERS + 2, 15, 17, 3, 7);
        r.lights(MIDDLE - 10, MIDDLE + 10, ROUND + 1, -10, 10, 5, 4).lights(-192, -167, LOWEST + 4, -11, 11, 5, 9).lights(FRAME - 4, FRAME - 4, LOWEST + 7, -4, 4, 2, 13);
        // And the Earth has a sun of its own.
        for (int[] l : new int[][] {{6, 1, 0}, {5, 3, 4}, {5, 3, -4}, {4, -1, 5}, {4, -1, -5}, {0, 6, 0}}) {
            r.set((int) GLOBE.x + l[0], (int) GLOBE.y + l[1], (int) GLOBE.z + l[2], Blocks.LIGHT.defaultBlockState());
        }
        plan = r;
        return r;
    }

    private static void shelves(Rooms r, Rooms.Stuff oak, Rooms.Stuff spruce) {
        int y = SHELVES;
        r.hall(-41, y, -10, -16, y + 8, 10, spruce, oak, spruce);
        for (int x = -41; x <= -16; x += 5) {
            for (int z : new int[] {-10, 10}) {
                r.fill(x, y, z, x, y + 8, z, Rooms.of(Blocks.STRIPPED_SPRUCE_LOG));
            }
            r.fill(x, y + 8, -10, x, y + 8, 10, Rooms.of(Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z)));
            for (int z : new int[] {-5, 0, 5}) {
                r.set(x, y + 7, z, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
            }
        }
        // Rows of them, with what he has thought of on top.
        net.minecraft.world.level.block.Block[] odd = {Blocks.CHISELED_BOOKSHELF, Blocks.FLOWER_POT, Blocks.CARVED_PUMPKIN, Blocks.BARREL, Blocks.NOTE_BLOCK, Blocks.CRAFTING_TABLE, Blocks.LOOM, Blocks.CAKE, Blocks.JUKEBOX, Blocks.MELON,
                Blocks.HAY_BLOCK, Blocks.TNT, Blocks.BEE_NEST, Blocks.SPONGE};
        for (int z : new int[] {-8, -4, 4, 8}) {
            for (int x = -38; x <= -20; x++) {
                if (x >= -30 && x <= -28) {
                    continue;
                }
                int h = Math.floorMod(x * 31 + z * 17, 7);
                r.fill(x, y, z, x, y + 1, z, Rooms.of(h == 3 ? Blocks.BARREL : Blocks.BOOKSHELF));
                r.set(x, y + 2, z, h < 2 ? Blocks.BOOKSHELF : h < 5 ? odd[Math.floorMod(x * 7 + z, odd.length)] : Blocks.OAK_SLAB);
            }
        }
    }

    /** A floor he was very fond of, and too many lamps. */
    private static void lamps(Rooms r, Rooms.Stuff spruce, Rooms.Stuff stone) {
        int y = LAMPS;
        net.minecraft.world.level.block.Block[] wood = {Blocks.OAK_PLANKS, Blocks.BIRCH_PLANKS, Blocks.ACACIA_PLANKS, Blocks.CHERRY_PLANKS, Blocks.JUNGLE_PLANKS, Blocks.MANGROVE_PLANKS};
        r.hall(-74, y, -9, -51, y + 9, 9, (x, yy, z) -> {
            int dx = x + 62, d = Math.max(Math.abs(dx), Math.abs(z)), e = Math.abs(dx) + Math.abs(z);
            return (d % 4 == 0 ? Blocks.QUARTZ_BLOCK : wood[Math.floorMod(e, wood.length)]).defaultBlockState();
        }, (x, yy, z) -> yy < y + 2 ? Blocks.DARK_OAK_PLANKS.defaultBlockState() : stone.at(x, yy, z), spruce);
        for (int x = -72; x <= -53; x += 4) {
            for (int z = -7; z <= 7; z += 3) {
                int h = Math.floorMod(x * 13 + z * 29, 5);
                for (int up = 9 - h; up <= 9; up++) {
                    r.set(x, y + up, z, up > 9 - h ? Blocks.IRON_CHAIN.defaultBlockState() : Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
                }
            }
        }
        for (int[] p : new int[][] {{-70, -6}, {-54, 6}, {-70, 6}, {-54, -6}, {-62, 8}, {-62, -8}}) {
            r.set(p[0], y, p[1], Blocks.SMOOTH_STONE).set(p[0], y + 1, p[1], Blocks.OCHRE_FROGLIGHT);
        }
    }

    /** What they have begun in it for no reason, and never end. */
    private static void builders(Rooms r, Rooms.Stuff stone, Rooms.Stuff old) {
        int y = BUILDERS;
        r.hall(-112, y, -14, -85, y + 14, 14, Rooms.mix(Blocks.STONE_BRICKS, Blocks.POLISHED_ANDESITE, Blocks.STONE_BRICKS), stone, old);
        for (int x : new int[] {-109, -99, -88}) {
            for (int z : new int[] {-10, 10}) {
                int h = 5 + Math.floorMod(x * 3 + z, 8);
                r.fill(x - 1, y, z - 1, x + 1, y + h, z + 1, (px, py, pz) -> py > y + h - 2 && Math.floorMod(px * 7 + py * 3 + pz * 5, 3) == 0 ? null : stone.at(px, py, pz));
            }
        }
        // An arch that goes nowhere.
        r.fill(-104, y, 0, -104, y + 6, 0, stone).fill(-94, y, 0, -94, y + 6, 0, stone).fill(-104, y + 7, 0, -98, y + 7, 0, stone).set(-95, y + 7, 0, Blocks.STONE_BRICKS);
        for (int[] p : new int[][] {{-91, -6}, {-91, 6}, {-106, 6}, {-106, -5}, {-98, -11}, {-97, 11}}) {
            r.set(p[0], y, p[1], Blocks.LANTERN);
        }
        for (int x : new int[] {-107, -98, -90}) {
            for (int z : new int[] {-7, 0, 7}) {
                int low = 7 + Math.floorMod(x + z, 4);
                for (int up = low; up <= 14; up++) {
                    if (r.at(x, y + up, z) != AIR) {
                        continue;
                    }
                    r.set(x, y + up, z, up > low ? Blocks.IRON_CHAIN.defaultBlockState() : Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
                }
            }
        }
        for (int i = 0; i < 26; i++) {
            int x = -110 + Math.floorMod(i * 7919, 24), z = -12 + Math.floorMod(i * 104729, 25);
            if (Math.abs(z) > 2 && r.at(x, y, z) == AIR) {
                r.set(x, y, z, i % 3 == 0 ? Blocks.GRASS_BLOCK : i % 3 == 1 ? Blocks.STONE_BRICKS : Blocks.DIRT);
            }
        }
    }

    /** One book for every day. */
    private static void library(Rooms r, Rooms.Stuff old) {
        int y = BUILDERS;
        r.hall(-102, y, 15, -96, y + 3, 17, old, old, old);
        r.hall(-108, y, 18, -90, y + 9, 33, Rooms.of(Blocks.DARK_OAK_PLANKS), old, old);
        for (int x = -108; x <= -90; x++) {
            for (int z = 18; z <= 33; z++) {
                boolean rim = x == -108 || x == -90 || z == 33 || z == 18 && (x < -102 || x > -96);
                if (rim) {
                    for (int up = 0; up < 9; up++) {
                        r.set(x, y + up, z, up % 4 == 3 ? Blocks.DARK_OAK_PLANKS : Blocks.BOOKSHELF);
                    }
                }
            }
        }
        for (int z = 22; z <= 30; z += 4) {
            r.fill(-105, y, z, -101, y + 3, z, Rooms.of(Blocks.BOOKSHELF)).fill(-97, y, z, -93, y + 3, z, Rooms.of(Blocks.BOOKSHELF));
        }
        for (int z : new int[] {20, 26, 31}) {
            r.set(-99, y + 8, z, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true)).set(-99, y + 9, z, Blocks.IRON_CHAIN);
        }
        for (int[] l : new int[][] {{-106, 20}, {-92, 20}, {-106, 31}, {-92, 31}, {-99, 24}, {-99, 28}}) {
            r.set(l[0], y, l[1], Blocks.LANTERN);
        }
        r.set(-102, y + 3, 16, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        r.set(-100, y, 31, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.NORTH)).set(-98, y, 31, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.NORTH));
    }

    /** Nobody is to see it. There are stars below the door. */
    private static void draft(Rooms r) {
        int y = BUILDERS;
        r.hall(-101, y, -19, -97, y + 4, -15, Rooms.of(Blocks.END_STONE_BRICKS), Rooms.of(Blocks.END_STONE_BRICKS), Rooms.of(Blocks.END_STONE_BRICKS));
        r.fill(-101, y, -19, -97, y + 4, -18, (x, yy, z) -> z == -19 ? Blocks.CONCRETE.pick(net.minecraft.world.item.DyeColor.BLACK).defaultBlockState()
                : yy == y && Math.abs(x + 99) < 2 ? Blocks.SEA_LANTERN.defaultBlockState() : Math.abs(x + 99) < 2 && yy < y + 4 ? Blocks.IRON_BLOCK.defaultBlockState() : Blocks.PURPUR_BLOCK.defaultBlockState());
        r.set(-101, y + 3, -15, Blocks.END_ROD).set(-97, y + 3, -15, Blocks.END_ROD);
    }

    /** Round and dark, with nothing in it but what he wants to show. */
    private static void round(Rooms r, Rooms.Stuff black) {
        int y = ROUND;
        for (int x = -13; x <= 13; x++) {
            for (int z = -13; z <= 13; z++) {
                for (int up = -1; up <= 15; up++) {
                    double off = Math.sqrt(x * x + z * z + Math.max(0, up - 3) * Math.max(0, up - 3) * 1.15);
                    if (off > 13.6) {
                        continue;
                    }
                    boolean in = off <= 12.3 && up >= 0;
                    BlockState is = r.at(MIDDLE + x, y + up, z);
                    if (in) {
                        r.set(MIDDLE + x, y + up, z, AIR);
                    } else if (is != AIR) {
                        boolean star = up > 2 && Math.floorMod((x * 73428767 ^ up * 9122371 ^ z * 42331) >>> 5, 23) == 0;
                        r.set(MIDDLE + x, y + up, z, up < 0 ? (Math.floorMod((int) Math.sqrt(x * x + z * z), 4) == 3 ? Blocks.GILDED_BLACKSTONE : Blocks.POLISHED_BLACKSTONE).defaultBlockState()
                                : star ? Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState() : black.at(x, up, z));
                    }
                }
            }
        }
        for (int[] l : new int[][] {{5, 5}, {5, -5}, {-9, 5}, {-9, -5}}) {
            r.set(MIDDLE + l[0], y, l[1], Blocks.SOUL_LANTERN);
        }
    }

    /** That was there before he was. */
    private static void lowest(Rooms r) {
        int y = LOWEST;
        Rooms.Stuff floor = (x, yy, z) -> f(Math.abs(z) == 4 || Math.floorMod(x, 7) == 0 ? "forerunner_metal" : Math.abs(z) < 4 ? "forerunner_floor" : "forerunner_dark_plate");
        Rooms.Stuff wall = (x, yy, z) -> Math.floorMod(x, 8) == 3 && yy > y + 1 && yy < y + 13 ? Blocks.SEA_LANTERN.defaultBlockState()
                : f(yy < y + 2 ? "forerunner_dark_plate" : Math.floorMod(x, 8) == 2 || Math.floorMod(x, 8) == 4 ? "forerunner_metal" : yy % 5 == 0 ? "forerunner_panel" : "forerunner_wall");
        r.hall(-193, y, -12, -166, y + 16, 12, floor, wall, (x, yy, z) -> f(Math.floorMod(x, 7) == 0 || z == 0 ? "forerunner_metal" : "forerunner_dark_plate"));
        for (int x = -189; x <= -170; x += 8) {
            for (int z : new int[] {-9, 9}) {
                int mx = x;
                r.fill(x - 1, y, z - 1, x + 1, y + 16, z + 1, (px, py, pz) -> f(py < y + 2 || py > y + 14 ? "forerunner_dark_plate" : px == mx && Math.abs(pz - z) == 1 ? "forerunner_metal" : "forerunner_plate"));
            }
        }
        // Two steps, and on them the frame.
        r.fill(FRAME - 3, y, -6, FRAME + 4, y, 6, (x, yy, z) -> f("forerunner_plate")).fill(FRAME - 2, y + 1, -4, FRAME + 2, y + 1, 4, (x, yy, z) -> f("forerunner_metal"));
        for (int z = -3; z <= 3; z++) {
            for (int up = 2; up <= 11; up++) {
                boolean rim = Math.abs(z) == 3 || up == 2 || up == 11;
                r.set(FRAME, y + up, z, rim ? Blocks.OBSIDIAN.defaultBlockState() : AIR);
            }
        }
    }

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (step() == SHOW) {
            turns();
        }
        if (all.isEmpty()) {
            return true;
        }
        Vec3 base = place(Foothold.ID, "base");
        if (base == null) {
            base = Vec3.atCenterOf(level.getRespawnData().pos());
        }
        Vec3 door = seeks(base);
        switch (step()) {
            case TABLE -> {
                goal("Talk to Commander Adeyemi at the base");
                Commander.stands(this, base);
                HaloMobEntity her = person("adeyemi");
                if (her != null) {
                    mark(her, 0.6f, "Adeyemi");
                } else {
                    mark(base.add(0.0, 5.0, 0.0), "Base");
                }
                if (near(her != null ? her.position() : base, her != null ? 8.0 : 18.0) != null || said("m06_invite")) {
                    if (says("m06_invite") && says("m06_goal") && door != null) {
                        step(GO);
                    }
                }
            }
            case GO -> {
                goal("Go to Humble Corner's workshop below the hill");
                mark(door.add(0.0, 4.0, 0.0), "Workshop");
                if (near(door, 200.0) != null && builds(door)) {
                    peoples();
                    if (near(door, 26.0) != null) {
                        shouts("m06_wipe");
                        step(HALLS);
                    }
                }
            }
            case HALLS -> {
                goal("Clear the workshop");
                if (!builds(door)) {
                    return true;
                }
                peoples();
                if (since > 14 * SECOND && since % (13 * SECOND) == 0 && count("next_m06_shelves") < 4 && inside(-76, -14, SHELVES) != null) {
                    saysNext("m06_shelves");
                }
                last(TALL, 4);
                mark(world(-62.0, LAMPS + 2.0, 0.0), "Deeper");
                if (over(TALL) || inside(-112, -80, BUILDERS) != null) {
                    step(DOWN);
                }
            }
            case DOWN -> down();
            default -> {
                goal("See what he has been saving");
                if (!plays("unveiling", new Scout.Stand(world(MIDDLE, ROUND, 0.0), inward(this)), "m06_surprise")) {
                    return true;
                }
                shapes(8.0, 0.0);
                return false;
            }
        }
        return true;
    }

    /** Somebody who is between two places along the way down, at about a height. */
    private ServerPlayer inside(double from, double to, double y) {
        for (ServerPlayer p : all) {
            Vec3 at = Raise.way(p.position().subtract(place("door")), -count("turned"));
            if (at.x >= from && at.x <= to && Math.abs(at.y - y) < 12.0 && Math.abs(at.z) < 36.0) {
                return p;
            }
        }
        return null;
    }

    private Vec3 seeks(Vec3 base) {
        if (place("door") != null) {
            return place("door");
        }
        Vec3 other = place(Broken.ID, "hill"), tower = place(Builder.ID, "tower");
        // The side on which nothing has been yet.
        Vec3 had = (other == null ? base : other).add(tower == null ? base : tower).scale(0.5);
        Vec3 hill = hill("hill", base, yaw(had, base), 80.0f, 520, 900, 26);
        if (hill == null) {
            return null;
        }
        Vec3 way = base.subtract(hill).multiply(1, 0, 1);
        int turned = Math.abs(way.x) > Math.abs(way.z) ? way.x > 0.0 ? 0 : 2 : way.z > 0.0 ? 1 : 3;
        Vec3 out = Raise.way(new Vec3(1.0, 0.0, 0.0), turned);
        // Down the slope until there is enough hill over the first hall.
        int top = Scout.high(level, hill.x, hill.z);
        Vec3 at = hill.add(out.scale(60.0));
        for (int far = 24; far < 78; far += 3) {
            Vec3 p = hill.add(out.scale(far));
            at = p;
            if (top - Scout.high(level, p.x, p.z) >= 13) {
                break;
            }
        }
        count("turned", turned);
        BlockPos p = BlockPos.containing(at.x, Scout.high(level, at.x, at.z), at.z);
        place("door", Vec3.atBottomCenterOf(p));
        dev.halo3mc.Halo3Mod.LOGGER.info("The Unveiling: the workshop's door is at {}", p);
        return place("door");
    }

    private boolean builds(Vec3 door) {
        if (flag("made_halls")) {
            return true;
        }
        if (!keeps(door.add(Raise.way(new Vec3(-95.0, 0.0, 0.0), count("turned"))), 8)) {
            return false;
        }
        Rooms r = plan();
        if (raise == null) {
            raise = new Raise(level, BlockPos.containing(door), count("turned"), r.low(), r.high(), r::at);
        }
        if (!raise.done()) {
            return false;
        }
        raise = null;
        flag("made_halls", true);
        // So that it is not only his.
        for (int i = 0; i < 2; i++) {
            BlockPos at = BlockPos.containing(world(i == 0 ? -100.0 : -98.0, BUILDERS, 31.0));
            if (level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.LecternBlockEntity l) {
                l.setBook(book(i));
                level.setBlock(at, level.getBlockState(at).setValue(LecternBlock.HAS_BOOK, true), 3);
            }
        }
        shapes(2.0, 0.0);
        return true;
    }

    private static net.minecraft.world.item.ItemStack book(int i) {
        var book = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WRITTEN_BOOK);
        List<net.minecraft.server.network.Filterable<net.minecraft.network.chat.Component>> pages = new ArrayList<>();
        String[] days = i == 0 ? new String[] {"Day nine million and six.\n\nNo visitors.", "Day nine million and six, evening.\n\nI moved one block. Then I moved it back."}
                : new String[] {"Day nine million and seven.\n\nNo visitors.", "I have thought about the steps again. Somebody might come who has legs."};
        for (String d : days) {
            pages.add(net.minecraft.server.network.Filterable.passThrough(net.minecraft.network.chat.Component.literal(d)));
        }
        book.set(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT, new net.minecraft.world.item.component.WrittenBookContent(
                net.minecraft.server.network.Filterable.passThrough(i == 0 ? "Day 9,000,006" : "Day 9,000,007"), "16807 Humble Corner", 0, pages, true));
        return book;
    }

    /** They were quicker. */
    private void peoples() {
        if (flag("made_tall") || !level.isPositionEntityTicking(BlockPos.containing(world(-30.0, SHELVES, 0.0))) || !level.isPositionEntityTicking(BlockPos.containing(world(-62.0, LAMPS, 0.0)))) {
            return;
        }
        flag("made_tall", true);
        sets(SHELVES, new double[][] {{-24, 0}, {-22, 6}, {-26, -6}, {-33, 2}, {-36, 6}, {-38, -2}}, "brute", "grunt", "grunt", "jackal", "grunt_major", "brute_major");
        sets(LAMPS, new double[][] {{-56, 3}, {-58, -4}, {-66, 0}, {-68, 5}, {-70, -4}, {-72, 1}, {-64, -6}}, "grunt", "grunt", "brute_captain", "brute", "brute", "grunt_heavy", "jackal");
        if (all.size() > 1) {
            sets(LAMPS, new double[][] {{-60, 6}, {-61, -2}}, "brute", "brute_ultra");
        }
        var random = level.getRandom();
        for (int i = 0; i < 6; i++) {
            Vec3 at = world(-108.0 + random.nextInt(20), BUILDERS, random.nextInt(17) - 8.0);
            if (EntityTypes.ENDERMAN.create(level, EntitySpawnReason.EVENT) instanceof Enderman e) {
                e.setPos(at);
                e.setPersistenceRequired();
                e.addTag("halo3mc.builder");
                e.setCarriedBlock((i % 3 == 0 ? Blocks.GRASS_BLOCK : i % 3 == 1 ? Blocks.STONE_BRICKS : Blocks.DIRT).defaultBlockState());
                level.addFreshEntity(e);
            }
        }
    }

    private void sets(double y, double[][] spots, String... kinds) {
        for (int i = 0; i < kinds.length; i++) {
            HaloMobEntity m = joins(TALL, dev.halo3mc.combat.HaloWeapons.spawnFaction(level, kinds[i], world(spots[i][0], y, spots[i][1])));
            if (m != null) {
                m.hold(m.position());
            }
        }
    }

    // ------------------------------------------------------------------ what he shows on the way

    /** The old builders carry something from here to there, for ever. */
    private void carry() {
        if (since % 20 == 1) {
            builders.clear();
            builders.addAll(level.getEntitiesOfClass(Enderman.class, AABB.ofSize(world(-98.0, BUILDERS + 4.0, 0.0), 50.0, 24.0, 50.0), e -> e.entityTags().contains("halo3mc.builder")));
            for (Enderman e : builders) {
                e.removeFreeWill();
                e.setPermanentlyInvulnerable(true);
            }
        }
        for (Enderman e : builders) {
            if ((level.getGameTime() + e.getId() * 37L) % 130 == 0) {
                Vec3 to = world(-110.0 + level.getRandom().nextInt(24), BUILDERS, level.getRandom().nextInt(23) - 11.0);
                e.getNavigation().moveTo(to.x, to.y, to.z, 0.55);
            }
        }
    }

    private void down() {
        goal("Follow Humble Corner down");
        carry();
        int at = count("way");
        // Where he waits, what he says there, and how near somebody has to be.
        double[][] spots = {{-90.0, BUILDERS + 2.2, 0.0}, {-100.0, BUILDERS + 2.2, 2.5}, {-109.0, BUILDERS + 2.2, 0.0}, {-122.0, BUILDERS - 6.0, 0.0}, {MIDDLE + 7.0, ROUND + 2.0, 0.0}};
        HaloMobEntity c = corner(world(spots[0][0], spots[0][1], spots[0][2]));
        if (c == null) {
            return;
        }
        Vec3 to = world(spots[at][0], spots[at][1], spots[at][2]);
        glides(c, to);
        mark(c, 0.5f, "Humble Corner");
        // By the way: two doors one may go to or not.
        if (near3(world(-99.0, BUILDERS, 31.0), 3.6)) {
            says("m06_library");
        }
        if (near3(world(-99.0, BUILDERS, -15.0), 4.5)) {
            says("m06_draft");
        }
        also(Marks.Mark.at("books", world(-99.0, BUILDERS + 2.5, 17.0), Marks.Icon.PLACE, Marks.Tone.NORMAL, said("m06_library") ? "" : "Library"));
        ServerPlayer with = near(c.position(), at == 1 ? 9.0 : 11.0);
        if (with == null || Math.abs(with.getY() - c.getY()) > 7.0 || c.position().distanceTo(to) > 2.5) {
            return;
        }
        if (at == 1 && !says("m06_builders")) {
            return;
        }
        if (!quiet()) {
            return;
        }
        if (at == spots.length - 1) {
            step(SHOW);
        } else {
            count("way", at + 1);
        }
    }

    private boolean near3(Vec3 at, double reach) {
        return all.stream().anyMatch(p -> p.position().distanceTo(at) < reach);
    }

    // ------------------------------------------------------------------ the Earth

    private static final String[] WORLD = {
            ".......wwww.wwwwww......ww..........", "..gggggggg.www.ww....gg.gggggggggggg", "..ggggggg..g.......gggggggggggggggg.", ".....gggggggg.....g.gggggggggggggg..",
            "......ggggggg......gggggggsssggggg..", "......gggg........ssssssssggggggg...", ".......ggg.......sssssss.s.gg.gg....", ".........gg......gssgggg...g..gg....",
            "..........gggg.....gggggg.....ggg...", "..........ggggg.....gggg......g.gg..", "..........ggggg.....gggg.g.....sssg.", "...........ggg......ggg........sssg.",
            "...........gg....................g.g", "...........g........................", "....................................", "....................................",
            "wwwwwww...wwwwwwwwwwwwwwwwwwwwwwwwww", "wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww"};

    /** It turns, and from some moment on it is not round any more. */
    private void turns() {
        if (!flag("saw_unveiling") && Cutscene.any()) {
            shown = Math.max(shown, 0) + 1;
            if (shown % 4 == 0) {
                double t = Math.clamp((shown / 20.0 - SQUARES) / 16.0, 0.0, 1.0);
                shapes(2.0 + t * t * 7.0, shown * 1.1);
            }
        }
    }

    /** Seconds into the scene at which he begins with it. */
    private static final double SQUARES = 12.0;

    /** How it is now. @param power 2 for a ball, and more for more corners; @param turned degrees */
    private void shapes(double power, double turned) {
        for (int x = -R - 1; x <= R + 1; x++) {
            for (int y = -R - 1; y <= R + 1; y++) {
                for (int z = -R - 1; z <= R + 1; z++) {
                    BlockPos at = BlockPos.containing(world(GLOBE.x + x, GLOBE.y + y, GLOBE.z + z));
                    BlockState now = globe(x, y, z, power, turned);
                    if (level.getBlockState(at) != now) {
                        level.setBlock(at, now, 2 | 16 | 32);
                    }
                }
            }
        }
    }

    private static boolean in(int x, int y, int z, double power) {
        return Math.pow(Math.abs(x), power) + Math.pow(Math.abs(y), power) + Math.pow(Math.abs(z), power) <= Math.pow(R + 0.35, power);
    }

    static BlockState globe(int x, int y, int z, double power, double turned) {
        if (!in(x, y, z, power)) {
            return AIR;
        }
        if (in(x + 1, y, z, power) && in(x - 1, y, z, power) && in(x, y + 1, z, power) && in(x, y - 1, z, power) && in(x, y, z + 1, power) && in(x, y, z - 1, power)) {
            return Blocks.SEA_LANTERN.defaultBlockState(); // nobody sees what is in it
        }
        double far = Math.sqrt(x * x + y * y + z * z), lat = Math.toDegrees(Math.asin(y / far)), lon = Math.toDegrees(Math.atan2(z, x)) + turned;
        int row = (int) Math.clamp((90.0 - lat) / 10.0, 0, 17), col = Math.floorMod((int) Math.floor((lon + 180.0) / 10.0), 36);
        return Blocks.CONCRETE.pick(switch (WORLD[row].charAt(col)) {
            case 'g' -> Math.abs(lat) < 12.0 ? net.minecraft.world.item.DyeColor.GREEN : net.minecraft.world.item.DyeColor.LIME;
            case 's' -> net.minecraft.world.item.DyeColor.YELLOW;
            case 'w' -> net.minecraft.world.item.DyeColor.WHITE;
            default -> Math.floorMod(row * 5 + col, 7) == 0 ? net.minecraft.world.item.DyeColor.LIGHT_BLUE : net.minecraft.world.item.DyeColor.BLUE;
        }).defaultBlockState();
    }
}
