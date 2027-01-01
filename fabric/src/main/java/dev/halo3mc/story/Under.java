package dev.halo3mc.story;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mark.Marks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Mission 7, Under the Floor: what Humble Corner calls the lower level. Bridges over the fire, a fortress from which everybody has gone, a way that is overgrown,
 * and the vault; then Gorvane, and the way out that he came in by. Everything is counted from the frame one comes out of, and goes on along -x.
 */
final class Under extends Chapter {
    static final String ID = "nether_index_raid";
    private static final int ENTER = 0, BRIDGE = 1, FORT = 2, SECOND_BRIDGE = 3, CORRIDOR = 4, DOOR = 5, TAKE = 6, FIGHT = 7, RUN = 8;
    private static final int SECOND = 20, HEIGHT = 70;
    private static final String GUARDS = "guards", FLOOD = "flood";
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    /** Where things begin, along the way. */
    private static final int WALL = -15, HALL = -96, HALL_END = -130, OVER = -166, GROWN = -216, SILVER = -241, VAULT = -242, VAULT_END = -266, END = -428;
    private static Rooms plan;
    private Raise raise;
    private int falls;

    Under(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can(ServerLevel level) {
        return Workshop.can() && level.getServer().getLevel(Level.NETHER) != null;
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "Under the Floor";
    }

    @Override
    boolean chats() {
        return false;
    }

    @Override
    boolean fights() {
        return step() != CORRIDOR && step() != DOOR;
    }

    @Override
    Vec3 wakes() {
        double x = switch (step()) {
            case ENTER, BRIDGE -> -6.0;
            case FORT -> -98.0;
            case SECOND_BRIDGE -> -128.0;
            case CORRIDOR -> -164.0;
            case DOOR, TAKE, FIGHT -> -222.0;
            default -> -263.0;
        };
        return place("origin") == null ? null : world(x, 0.0, 0.0);
    }

    private Vec3 world(double x, double y, double z) {
        return place("origin").add(Raise.way(new Vec3(x, y, z), count("turned")));
    }

    private Vec3 local(Vec3 at) {
        return Raise.way(at.subtract(place("origin")), -count("turned"));
    }

    private float inward() {
        return 90.0f + count("turned") * 90.0f;
    }

    /** Whoever has come farthest along the way. */
    private double farthest() {
        double far = 0.0;
        for (ServerPlayer p : all) {
            Vec3 at = local(p.position());
            if (Math.abs(at.z) < 24.0 && at.y > -20.0 && at.y < 24.0) {
                far = Math.min(far, at.x);
            }
        }
        return far;
    }

    // ------------------------------------------------------------------ the way in and out

    @Override
    void elsewhere(List<ServerPlayer> others) {
        ServerLevel over = level.getServer().overworld();
        Vec3 frame = Workshop.world(over, this, new Vec3(Workshop.FRAME, Workshop.LOWEST + 3.0, 0.0));
        boolean ready = builds(frame);
        for (ServerPlayer p : others) {
            if (p.level() != over || frame == null) {
                continue;
            }
            guides(p, ready ? "Go through the black frame" : "Get ready. Something moves behind it", frame.add(0.0, 4.0, 0.0), "Under the floor");
            if (p.position().distanceTo(frame) > 9.0) {
                continue;
            }
            p.setPortalCooldown(60); // Minecraft would bring him somewhere else
            if (!ready) {
                continue;
            }
            Vec3 in = Raise.way(p.position().subtract(place(Workshop.ID, "door")), -saga.kept(Workshop.ID).getIntOr("turned", 0));
            if (Math.abs(in.x - Workshop.FRAME) < 0.9 && Math.abs(in.z) < 2.6 && in.y > Workshop.LOWEST + 1.5) {
                goes(p, level, world(-4.0, 0.1, level.getRandom().nextInt(5) - 2.0), inward());
            }
        }
    }

    private static void goes(ServerPlayer p, ServerLevel to, Vec3 at, float yaw) {
        p.stopRiding();
        p.teleportTo(to, at.x, at.y, at.z, java.util.Set.of(), yaw, 0.0f, true);
        p.resetFallDistance();
        p.setPortalCooldown(100);
        to.playSound(null, p.blockPosition(), net.minecraft.sounds.SoundEvents.PORTAL_TRAVEL, net.minecraft.sounds.SoundSource.PLAYERS, 0.25f, 1.0f);
    }

    // ------------------------------------------------------------------ what it is made of

    private static BlockState f(String name) {
        return Citadel.of(name);
    }

    private static boolean chance(int x, int y, int z, int of, int seed) {
        return Math.floorMod((x * 73428767 ^ y * 9122371 ^ z * 42331 ^ seed * 7919) >>> 5, of) == 0;
    }

    private static synchronized Rooms plan() {
        if (plan != null) {
            return plan;
        }
        Rooms r = new Rooms();
        var brick = Rooms.mix(Blocks.NETHER_BRICKS, Blocks.NETHER_BRICKS, Blocks.NETHER_BRICKS, Blocks.CRACKED_NETHER_BRICKS, Blocks.RED_NETHER_BRICKS);
        var black = Rooms.mix(Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE, Blocks.BLACKSTONE);
        // Where one comes out, and the wall one meter thick.
        r.hall(WALL + 1, 0, -7, 0, 9, 7, black, black, black);
        for (int z = -3; z <= 3; z++) {
            for (int up = -1; up <= 7; up++) {
                boolean rim = Math.abs(z) == 3 || up == -1 || up == 7;
                r.set(-1, up, z, rim ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.Z));
            }
        }
        for (int y = -2; y <= 12; y++) {
            for (int z = -12; z <= 12; z++) {
                double hole = Math.hypot(z * 0.9, y - 2.6) + Math.sin(z * 2.1 + y) * 0.5;
                r.set(WALL, y, z, y >= 0 && hole < 3.9 ? AIR : brick.at(WALL, y, z));
            }
        }
        for (int i = 0; i < 16; i++) {
            r.set(WALL - 1 - i % 4, 0, i * 7 % 7 - 3, i % 3 == 0 ? Blocks.NETHER_BRICK_SLAB : AIR.getBlock());
        }
        for (int z : new int[] {-5, 5}) {
            r.set(-7, 0, z, Blocks.SOUL_LANTERN).set(-12, 0, z, Blocks.SOUL_LANTERN);
        }
        bridge(r, WALL - 1, HALL + 1, 3, brick);
        gate(r, -47, brick);
        gate(r, -77, brick);
        // The fortress, and what has been shot to pieces in it.
        r.hall(HALL_END, 0, -12, HALL, 12, 12, brick, (x, y, z) -> Math.hypot(Math.floorMod(x, 17) - 8, y - 4) < 2.6 && x < HALL && x > HALL_END ? AIR : brick.at(x, y, z), brick);
        for (int x = HALL - 6; x > HALL_END; x -= 7) {
            for (int z : new int[] {-7, 7}) {
                int h = chance(x, 0, z, 3, 1) ? 3 : 12;
                r.fill(x, 0, z, x, h, z, brick);
                if (h == 12) {
                    r.set(x, 4, z + (z > 0 ? -1 : 1), Blocks.LANTERN);
                }
            }
        }
        for (int i = 0; i < 60; i++) {
            int x = HALL - 1 - Math.floorMod(i * 7919, 33), z = Math.floorMod(i * 104729, 23) - 11;
            r.set(x, 0, z, i % 4 == 0 ? Blocks.NETHER_BRICKS : i % 4 == 1 ? Blocks.NETHER_BRICK_SLAB : i % 4 == 2 ? Blocks.SOUL_SOIL : AIR.getBlock());
        }
        r.fill(HALL, 0, -2, HALL + 1, 6, 2, (x, y, z) -> AIR).fill(HALL_END - 1, 0, -2, HALL_END, 6, 2, (x, y, z) -> AIR);
        bridge(r, HALL_END - 1, OVER + 1, 3, brick);
        // A narrow way, and the farther one goes the less of it one sees.
        BlockState flesh = f("flood_flesh"), growth = f("flood_growth");
        for (int x = OVER; x >= GROWN; x--) {
            double grown = Math.clamp((OVER - x - 4) / 30.0, 0.0, 0.94);
            for (int y = -1; y <= 6; y++) {
                for (int z = -4; z <= 4; z++) {
                    boolean in = y >= 0 && y <= 5 && Math.abs(z) <= 3;
                    // In patches that run into each other, not one block here and one there.
                    double patch = Math.sin(x * 0.55 + z * 0.9) + Math.sin(y * 0.95 - x * 0.37 + 1.3) + Math.sin(z * 0.7 + y * 0.6 + x * 0.21) + (Math.floorMod((x * 73428767 ^ y * 9122371 ^ z * 42331) >>> 6, 10) - 4.5) * 0.09;
                    boolean taken = (patch + 3.0) / 6.0 < grown;
                    if (!in) {
                        r.set(x, y, z, taken ? flesh : black.at(x, y, z));
                        continue;
                    }
                    // It hangs from above and comes out of the corners, but leaves a way.
                    boolean rim = Math.abs(z) == 3 && (y == 0 || y == 5 || chance(x, y, z, 3, 4)) || y == 5 && chance(x, y, z, 2, 2);
                    r.set(x, y, z, rim && taken ? growth : AIR);
                }
            }
            if (Math.floorMod(x, 9) == 0) {
                r.set(x, 5, 0, grown < 0.5 ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true) : Blocks.SHROOMLIGHT.defaultBlockState());
            }
        }
        r.lights(GROWN, OVER, 2, 0, 0, 5, 7);
        // Before the silver door.
        r.hall(SILVER + 1, 0, -11, GROWN - 1, 11, 11, (x, y, z) -> chance(x, y, z, 3, 5) ? flesh : f("forerunner_floor"),
                (x, y, z) -> y < 4 && chance(x, y, z, 2, 6) ? flesh : f(y < 2 ? "forerunner_dark_plate" : y % 4 == 0 ? "forerunner_panel" : "forerunner_wall"), (x, y, z) -> f("forerunner_dark_plate"));
        r.fill(GROWN, 0, -3, GROWN, 5, 3, (x, y, z) -> AIR);
        // Where it rests, over a floor that is older than it looks.
        r.hall(VAULT_END, -7, -14, VAULT, -2, 14, Rooms.of(Blocks.BASALT), Rooms.of(Blocks.POLISHED_BASALT), (x, y, z) -> f("forerunner_floor"));
        r.hall(VAULT_END, 0, -14, VAULT, 15, 14, (x, y, z) -> f(Math.hypot(x + 254, z) < 4.5 || Math.floorMod((int) Math.hypot(x + 254, z), 6) == 5 ? "forerunner_metal" : "forerunner_floor"),
                (x, y, z) -> Math.floorMod(z, 7) == 0 && y > 2 && y < 13 || Math.floorMod(x, 8) == 2 && y > 2 && y < 13 && Math.abs(z) > 13 ? Blocks.SEA_LANTERN.defaultBlockState() : f(y < 2 ? "forerunner_dark_plate" : y % 5 == 0 ? "forerunner_metal" : "forerunner_wall"),
                (x, y, z) -> f("forerunner_dark_plate"));
        for (int i = 0; i < 7; i++) {
            // Whoever falls through finds a way up again.
            r.fill(VAULT - 1 - i, -7, 12, VAULT - 1 - i, -7 + i, 14, Rooms.of(Blocks.BASALT));
            r.fill(VAULT - 1 - i, -7 + i + 1, 12, VAULT - 1 - i, -1, 14, (x, y, z) -> AIR);
        }
        for (int y = -1; y <= 9; y++) {
            for (int z = -5; z <= 5; z++) {
                boolean in = Math.abs(z) <= 2 && y >= 0 && y <= 6;
                r.set(SILVER, y, z, in ? Blocks.IRON_BLOCK.defaultBlockState() : f("forerunner_dark_plate"));
            }
        }
        r.fill(-256, 0, -2, -252, 0, 2, (x, y, z) -> f("forerunner_plate")).fill(-255, 1, -1, -253, 1, 1, (x, y, z) -> f("forerunner_metal"));
        r.lights(SILVER + 2, GROWN - 2, 5, -9, 9, 6, 9).lights(VAULT_END + 2, VAULT - 2, 6, -12, 12, 6, 15).lights(VAULT_END + 3, VAULT - 3, 2, -10, 10, 5, 13).lights(VAULT_END + 2, VAULT - 2, -4, -12, 12, 6, 9);
        bridge(r, VAULT_END - 2, END - 4, 6, black);
        for (int z = -6; z <= 6; z++) {
            for (int up = -1; up <= 9; up++) {
                boolean rim = Math.abs(z) == 6 || up == -1 || up == 9;
                r.set(END, up, z, rim ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.Z));
            }
        }
        plan = r;
        return r;
    }

    /** From one place to another, on pillars that go down into the fire. @param half to either side */
    private static void bridge(Rooms r, int from, int to, int half, Rooms.Stuff of) {
        for (int x = from; x >= to; x--) {
            for (int z = -half - 1; z <= half + 1; z++) {
                r.set(x, -1, z, of.at(x, -1, z)).set(x, -2, z, Math.abs(z) < half + 1 ? of.at(x, -2, z) : AIR);
                if (Math.abs(z) == half + 1) {
                    boolean gap = chance(x / 3, 1, z, 6, 9);
                    r.set(x, 0, z, gap ? AIR : of.at(x, 0, z));
                    if (!gap && Math.floorMod(x, 4) == 0) {
                        r.set(x, 1, z, Blocks.NETHER_BRICK_FENCE);
                    }
                    if (!gap && Math.floorMod(x, 16) == 0) {
                        r.set(x, 2, z, Blocks.LANTERN);
                    }
                }
            }
            if (Math.floorMod(x, 18) < 3) {
                r.fill(x, -21, -2, x, -3, 2, of);
            }
        }
    }

    private static void gate(Rooms r, int x, Rooms.Stuff of) {
        r.fill(x - 3, 0, -6, x + 3, 9, 6, (px, y, z) -> Math.abs(z) <= 3 && y < 6 ? null : of.at(px, y, z));
        r.fill(x - 3, 10, -6, x + 3, 10, 6, (px, y, z) -> Math.floorMod(px + z, 2) == 0 ? of.at(px, y, z) : null);
        for (int z : new int[] {-3, 3}) {
            r.set(x - 4, 3, z * 2, Blocks.GOLD_BLOCK).set(x + 4, 3, z * 2, Blocks.GOLD_BLOCK).set(x, 5, z, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        }
        r.fill(x - 3, -21, -6, x + 3, -1, 6, (px, y, z) -> Math.abs(z) < 5 && y > -3 ? null : of.at(px, y, z));
    }

    /** All of it: what is thought out, and around the bridges a great hollow over the fire. */
    private static BlockState at(int x, int y, int z) {
        BlockState s = plan().at(x, y, z);
        if (s != null) {
            return s;
        }
        boolean open = x <= WALL - 1 && x >= OVER + 1 || x <= VAULT_END - 2 && x >= END - 8;
        if (!open) {
            return null;
        }
        double rough = Math.sin(x * 0.23 + z * 0.11) * 2.0 + Math.sin(x * 0.07 - y * 0.19) * 2.5, side = 19.0 + rough, top = 19.0 + Math.sin(x * 0.13) * 2.5 + Math.sin(z * 0.31 + x * 0.05) * 2.0;
        if (Math.abs(z) > side || y > top - z * z * 0.018) {
            return Math.abs(z) > side + 2 || y > top + 3 ? null : chance(x, y, z, 9, 3) ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.NETHERRACK.defaultBlockState();
        }
        return y < -21 ? Blocks.NETHERRACK.defaultBlockState() : y < -18 ? Blocks.LAVA.defaultBlockState() : AIR;
    }

    /** Builds it while there is still time, somewhere below where the workshop is. @return whether it stands */
    private boolean builds(Vec3 frame) {
        if (flag("made_under")) {
            return true;
        }
        if (place("origin") == null) {
            if (frame == null) {
                return false;
            }
            count("turned", saga.kept(Workshop.ID).getIntOr("turned", 0));
            place("origin", Vec3.atBottomCenterOf(BlockPos.containing(frame.x / 8.0, HEIGHT, frame.z / 8.0)));
        }
        // It is long, so its ground has to be there in pieces.
        boolean there = true;
        for (int x = -20; x >= END; x -= 90) {
            there &= keeps(world(x, 0.0, 0.0), 4);
        }
        if (!there) {
            return false;
        }
        if (raise == null) {
            raise = new Raise(level, BlockPos.containing(place("origin")), count("turned"), new BlockPos(END - 8, -23, -25), new BlockPos(3, 27, 25), Under::at);
        }
        if (!raise.done()) {
            return false;
        }
        raise = null;
        flag("made_under", true);
        dresses();
        dev.halo3mc.Halo3Mod.LOGGER.info("Under the Floor: it stands, from {} on", place("origin"));
        return true;
    }

    /** What lies about: his weapons, and the Index where it belongs. */
    private void dresses() {
        String[] guns = {"spiker", "brute_shot", "mauler", "gravity_hammer", "spiker", "plasma_rifle", "brute_shot", "carbine", "spiker", "mauler"};
        for (int i = 0; i < guns.length; i++) {
            var stack = HaloGroundWeaponEntity.freshStack(guns[i]);
            if (stack != null && !stack.isEmpty()) {
                Vec3 at = world(HALL - 5.0 - i * 2.8, 0.4, (i * 5 % 17) - 8.0);
                level.addFreshEntity(HaloGroundWeaponEntity.create(level, at.x, at.y, at.z, stack, HaloGroundWeaponEntity.MODE_LOOT, null, i * 67.0f));
            }
        }
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < 6; i++) {
            HaloProp.set(level, "map:objects/gear/covenant/military/cov_barrier/cov_barrier", world(HALL - 8.0 - i * 4.0, 0.0, i % 2 == 0 ? -4.0 : 4.5), new Quaternionf().rotationY(i * 1.3f), -1);
        }
        HaloProp index = HaloProp.set(level, INDEX, world(-254.0, 2.9, 0.0), q, -1);
        index.addTag("halo3mc.index");
    }

    private static final String INDEX = "film:objects/cinematics/forerunner/index_holo_human/index_holo_human";

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (place("origin") == null || all.isEmpty()) {
            return true;
        }
        for (int x = -20; x >= END; x -= 90) {
            keeps(world(x, 0.0, 0.0), 4);
        }
        double far = farthest();
        if (step() >= CORRIDOR) {
            Outbreak.cave(level.getServer().overworld(), this); // it takes its time
        }
        for (ServerPlayer p : all) {
            Vec3 at = local(p.position());
            if (at.x > -3.0 && Math.abs(at.z) < 4.0 || at.x < END + 8) {
                p.setPortalCooldown(60);
            }
        }
        HaloMobEntity he = step() == RUN ? person("arbiter") : company(all.getFirst());
        switch (step()) {
            case ENTER -> {
                goal("Find the Index");
                step(BRIDGE);
            }
            case BRIDGE -> {
                goal("Find the Index");
                says("m07_goal");
                sets("made_guards", far < -6.0, () -> {
                    beasts(-42.0, EntityTypes.PIGLIN, EntityTypes.PIGLIN, EntityTypes.PIGLIN_BRUTE, EntityTypes.PIGLIN);
                    beasts(-72.0, EntityTypes.PIGLIN, EntityTypes.PIGLIN, EntityTypes.PIGLIN, EntityTypes.PIGLIN_BRUTE);
                    beasts(-60.0, EntityTypes.BLAZE, EntityTypes.BLAZE);
                });
                mark(world(HALL + 1.0, 3.0, 0.0), "Fortress");
                if (far < -30.0) {
                    says("m07_guards");
                }
                if (far < HALL - 2.0) {
                    step(FORT);
                }
            }
            case FORT -> {
                goal("Search the fortress");
                mark(world(HALL_END, 3.0, 0.0), "Onward");
                if (far < HALL - 14.0) {
                    says("m07_nobody");
                }
                if (far < HALL_END - 1.0) {
                    step(SECOND_BRIDGE);
                }
            }
            case SECOND_BRIDGE -> {
                goal("Cross the long bridge");
                mark(world(OVER, 3.0, 0.0), "Onward");
                sets("made_late", true, () -> beasts(-158.0, EntityTypes.PIGLIN_BRUTE, EntityTypes.PIGLIN, EntityTypes.PIGLIN, EntityTypes.BLAZE));
                if (far < HALL_END - 8.0) {
                    says("m07_late");
                }
                if (far < OVER - 1.0) {
                    step(CORRIDOR);
                }
            }
            case CORRIDOR -> {
                goal("Go on");
                mark(world(GROWN - 2.0, 3.0, 0.0), "");
                if (far < OVER - 16.0) {
                    says("m07_corridor");
                }
                sets("made_dead", far < OVER - 26.0, () -> {
                    for (int i = 0; i < 8; i++) {
                        HaloMobEntity m = HaloWeapons.spawnFaction(level, i % 3 == 0 ? "flood_combat_elite" : "flood_combat_human", world(GROWN - 5.0 - i * 2.2, 0.0, i * 5 % 15 - 7.0));
                        if (m != null) {
                            m.removeFreeWill();
                            m.kill(level);
                        }
                    }
                });
                if (far < GROWN - 3.0) {
                    step(DOOR);
                }
            }
            case DOOR -> {
                goal(quiet() && said("m07_vault") ? "Put your hand on the silver door" : "Find a way into the vault");
                mark(world(SILVER + 1.0, 3.5, 0.0), "Vault");
                if (far < GROWN - 7.0 && says("m07_vault") && near(world(SILVER + 1.0, 0.0, 0.0), 3.6) != null) {
                    for (int z = -2; z <= 2; z++) {
                        for (int y = 0; y <= 6; y++) {
                            level.setBlock(BlockPos.containing(world(SILVER, y, z)), AIR, 2);
                        }
                    }
                    Shots.of(level).heard("sound/device_machines/terminals/activation", world(SILVER, 3.0, 0.0));
                    level.playSound(null, BlockPos.containing(world(SILVER, 3.0, 0.0)), net.minecraft.sounds.SoundEvents.IRON_DOOR_OPEN, net.minecraft.sounds.SoundSource.BLOCKS, 2.0f, 0.5f);
                    step(TAKE);
                }
            }
            case TAKE -> {
                goal("Take the Index");
                if (flag("taken")) {
                    HaloProp index = index();
                    if (index != null) {
                        index.discard();
                    }
                    if (plays("thanks", new Scout.Stand(world(-254.0, 0.0, 0.0), inward()), "m07_thanks")) {
                        step(FIGHT);
                    }
                    return true;
                }
                HaloProp index = index();
                if (index == null) {
                    if (since > 5 * SECOND) {
                        HaloProp.set(level, INDEX, world(-254.0, 2.9, 0.0), new Quaternionf(), -1).addTag("halo3mc.index");
                    }
                    return true;
                }
                if (!index.use().equals("index")) {
                    index.use("index");
                }
                mark(index, 0.8f, "Index");
                if (since % 4 == 0) {
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, index.getX(), index.getY() + 0.1, index.getZ(), 1, 0.16, 0.2, 0.16, 0.004);
                }
            }
            case FIGHT -> fight(he);
            default -> {
                return runs(far);
            }
        }
        return true;
    }

    private void sets(String flag, boolean when, Runnable what) {
        if (when && !flag(flag)) {
            flag(flag, true);
            what.run();
        }
    }

    @SafeVarargs
    private void beasts(double x, EntityType<? extends Mob>... kinds) {
        for (int i = 0; i < kinds.length; i++) {
            Mob m = kinds[i].create(level, EntitySpawnReason.EVENT);
            if (m == null) {
                continue;
            }
            Vec3 at = world(x - i * 1.7, 0.2, i * 2 % 5 - 2.0);
            m.setPos(at);
            m.finalizeSpawn(level, level.getCurrentDifficultyAt(BlockPos.containing(at)), EntitySpawnReason.EVENT, null);
            m.setPersistenceRequired();
            level.addFreshEntity(m);
        }
    }

    private HaloProp index() {
        for (HaloProp p : level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(world(-254.0, 3.0, 0.0), 8.0, 8.0, 8.0), e -> e.entityTags().contains("halo3mc.index"))) {
            return p;
        }
        return null;
    }

    private HaloMobEntity company(ServerPlayer with) {
        HaloMobEntity he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> {
            Vec3 at = local(with.position());
            return world(Math.min(at.x + 6.0, -4.0), 0.1, 0.0);
        });
        if (he != null) {
            he.setPermanentlyInvulnerable(true);
            if (!he.joined()) {
                he.join(with);
            }
            if (he.distanceTo(with) > 60.0 || he.getY() < place("origin").y - 9.0) {
                Vec3 at = local(with.position());
                he.teleportTo(world(at.x + 5.0, 0, 0).x, place("origin").y + 0.1, world(at.x + 5.0, 0, 0).z);
            }
        }
        return he;
    }

    @Override
    void uses(ServerPlayer p, HaloProp what) {
        if (step() == TAKE && what.use().equals("index")) {
            what.use("");
            flag("taken", true);
            hole();
        }
    }

    // ------------------------------------------------------------------ Gorvane

    private void fight(HaloMobEntity he) {
        goal("Fight Gorvane");
        HaloMobEntity boss = person("gorvane", "brute_chieftain", "gravity_hammer", Script.name("gorvane"), () -> world(VAULT_END + 4.0, 0.1, 0.0));
        if (boss == null) {
            return;
        }
        if (!boss.entityTags().contains(LASTS)) {
            boss.addTag(LASTS);
            var life = boss.getAttribute(Attributes.MAX_HEALTH);
            life.setBaseValue(life.getBaseValue() * (3.4 + Math.min(4, all.size() - 1) * 1.4));
            boss.setHealth(boss.getMaxHealth());
            boss.hold(world(-254.0, 0.1, 0.0));
        }
        mark(boss, 0.8f, "Gorvane");
        if (since % 60 == 0) {
            boss.order(all.getFirst().position());
        }
        Vec3 at = local(boss.position());
        if (at.x > VAULT || at.x < VAULT_END || Math.abs(at.z) > 14.0 || at.y < -2.0) {
            Vec3 back = world(-254.0, 2.1, 0.0);
            boss.teleportTo(back.x, back.y, back.z);
        }
        if (since % (15 * SECOND) == 5 * SECOND) {
            saysNext("m07_fight");
        }
        // Where his hammer comes down the floor goes.
        if (since % (4 * SECOND) == 0 && falls < 26 && since > 4 * SECOND) {
            ServerPlayer near = near(boss.position(), 9.0);
            if (near != null) {
                breaks(boss.position().add(Vec3.directionFromRotation(0.0f, boss.getYRot()).scale(3.0)), 1.9);
                falls++;
            }
        }
        if (boss.getHealth() > boss.getMaxHealth() * 0.16f) {
            return;
        }
        boss.setPermanentlyInvulnerable(true);
        boss.removeFreeWill();
        if (!flag("edge")) {
            flag("edge", true);
            edge();
        }
        if (!plays("always", new Scout.Stand(world(-254.0, 0.0, 0.0), inward()), "m07_always")) {
            return;
        }
        boss.discard();
        for (int i = 0; i < 9; i++) {
            breaks(world(-246.0 - i * 2.0, 0.0, i * 7 % 23 - 11.0), 2.3);
        }
        Dropships.machine(level, "chopper", world(VAULT_END - 6.0, 0.4, 2.6), inward());
        Dropships.machine(level, "chopper", world(VAULT_END - 6.0, 0.4, -2.6), inward());
        for (int i = 1; i < (all.size() + 1) / 2; i++) {
            Dropships.machine(level, "chopper", world(VAULT_END - 6.0 - i * 5.0, 0.4, 0.0), inward());
        }
        if (he != null) {
            he.discard(); // he has the other one, and is ahead
        }
        step(RUN);
    }

    /** His way in, and theirs out. */
    private void hole() {
        for (int y = 0; y <= 9; y++) {
            for (int z = -7; z <= 7; z++) {
                if (Math.hypot(z * 0.8, y - 3.0) + Math.sin(z * 1.7 + y * 1.3) * 0.5 < 4.6) {
                    level.setBlock(BlockPos.containing(world(VAULT_END - 1, y, z)), AIR, 2);
                }
            }
        }
        Vec3 at = world(VAULT_END, 3.0, 0.0), in = Raise.way(new Vec3(1.0, 0.0, 0.0), count("turned"));
        Shots.of(level).show("objects/gear/covenant/military/battery/fx/trans_battery_destroyed", null, at, in, in);
        level.playSound(null, BlockPos.containing(at), net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.BLOCKS, 3.0f, 0.6f);
    }

    /** What the last blow leaves: the stand is gone, and the Arbiter hangs over an edge. */
    private void edge() {
        for (int x = VAULT_END + 1; x < VAULT; x++) {
            for (int z = -13; z <= 13; z++) {
                boolean gone = Math.hypot((x + 252) * 0.8, z - 7.6) < 4.1, floor = z < 5;
                BlockPos p = BlockPos.containing(world(x, -1.0, z));
                if (gone) {
                    level.setBlock(p, AIR, 2);
                } else if (floor && level.getBlockState(p).isAir()) {
                    level.setBlock(p, f("forerunner_floor"), 2);
                }
                for (int y = 0; y < 2; y++) {
                    level.setBlock(p.above(y + 1), AIR, 2);
                }
            }
        }
    }

    private void breaks(Vec3 at, double reach) {
        Vec3 o = place("origin");
        int r = (int) Math.ceil(reach);
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                if (x * x + z * z > reach * reach) {
                    continue;
                }
                BlockPos p = BlockPos.containing(at.x + x, o.y - 1.0, at.z + z);
                Vec3 in = local(Vec3.atBottomCenterOf(p));
                if (in.x < VAULT - 0.5 && in.x > VAULT_END + 0.5 && Math.abs(in.z) < 14.0 && Math.hypot(in.x + 254.0, in.z) > 3.5 && !level.getBlockState(p).isAir()) {
                    level.destroyBlock(p, false);
                }
            }
        }
        Shots.of(level).show("objects/gear/covenant/military/battery/fx/trans_battery_destroyed", null, at.add(0.0, 0.3, 0.0), new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, 1.0, 0.0));
    }

    /** Everything that was asleep here is awake. @return false when they are out */
    private boolean runs(double far) {
        goal("Take a Chopper and get out");
        says("m07_run");
        mark(world(END, 4.0, 0.0), "Way out");
        if (far < -345.0) {
            says("m07_back");
        }
        // It comes out of the vault, and out of the fire on both sides, always behind the last of them.
        if (since > SECOND && since % 30 == 0 && left(FLOOD).size() < 20) {
            double last = all.stream().mapToDouble(p -> local(p.position()).x).max().orElse(-262.0), behind = Math.min(VAULT - 2.0, Math.max(last + 24.0, far + 30.0));
            String[] kinds = {"flood_combat_human", "flood_combat_elite", "flood_infection", "flood_combat_brute", "flood_infection", "flood_pure_stalker"};
            for (int i = 0; i < 3; i++) {
                HaloMobEntity m = joins(FLOOD, HaloWeapons.spawnFaction(level, kinds[level.getRandom().nextInt(kinds.length)], world(Math.min(behind, -244.0), 0.1, level.getRandom().nextInt(9) - 4.0)));
                if (m != null) {
                    m.order(all.getFirst().position());
                }
            }
        }
        for (HaloMobEntity m : left(FLOOD)) {
            if (since % 40 == 0) {
                m.order(all.getFirst().position());
            }
        }
        boolean out = false;
        for (ServerPlayer p : all) {
            Vec3 at = local(p.position());
            out |= at.x < END + 2.5 && at.y > -3.0;
        }
        if (!out) {
            return true;
        }
        Vec3 cave = Outbreak.cave(level.getServer().overworld(), this);
        if (cave == null) {
            goal("Hold on");
            return true; // it is being dug
        }
        float yaw = saga.kept(Outbreak.ID).getFloatOr("cave_yaw", 0.0f);
        for (ServerPlayer p : all) {
            goes(p, level.getServer().overworld(), cave.add(level.getRandom().nextInt(3) - 1.0, 0.1, level.getRandom().nextInt(3) - 1.0), yaw);
        }
        for (HaloMobEntity m : left(FLOOD)) {
            m.discard();
        }
        return false;
    }
}
