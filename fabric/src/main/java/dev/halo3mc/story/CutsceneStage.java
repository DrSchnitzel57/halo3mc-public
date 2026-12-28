package dev.halo3mc.story;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.Scarabs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Stages real in-world Halo 3.5 set-pieces, structures, dropships, Scarabs, and named NPC actors
 * directly inside the player's generated Minecraft world for each live campaign cutscene.
 */
public final class CutsceneStage {
    /** Result of staging a live cutscene: optional camera focus entity and temporary actors to clean up on finish. */
    public record Staged(int focusEntityId, List<Entity> temporaryActors) {
        public static final Staged NONE = new Staged(-1, List.of());

        public void cleanup() {
            for (Entity e : temporaryActors) {
                if (e != null && e.isAlive()) {
                    e.discard();
                }
            }
        }
    }

    private CutsceneStage() {
    }

    /** Builds the landmark set-piece and spawns live actors ahead of {@code anchor} facing {@code yaw}. */
    public static Staged stage(ServerLevel level, ServerPlayer player, String cutsceneId, Vec3 anchor, float yaw) {
        Vec3 fwd = Vec3.directionFromRotation(0.0f, yaw);
        Vec3 right = new Vec3(-fwd.z, 0.0, fwd.x);
        List<Entity> temp = new ArrayList<>();
        int focusId = -1;

        switch (cutsceneId) {
            case "dawn_orbit", "dawn_interior", "dawn_hatch" -> {
                buildDawnWreck(level, BlockPos.containing(anchor), fwd, right);
                if (cutsceneId.equals("dawn_hatch")) {
                    // Brute scouts patrolling outside the breach for immediate combat.
                    Vec3 patrol = groundAt(level, anchor.add(fwd.scale(26.0)));
                    spawnMob(level, "brute", patrol, false, null);
                    spawnMob(level, "grunt", patrol.add(right.scale(4.0)), false, null);
                    spawnMob(level, "grunt", patrol.subtract(right.scale(4.0)), false, null);
                }
            }
            case "fob_drop" -> {
                Vec3 lz = groundAt(level, anchor.add(fwd.scale(24.0)));
                clearPad(level, BlockPos.containing(lz), 7);
                if (Dropships.ready("pelican")) {
                    Dropships.Load load = Dropships.Load.of("marine", false, "marine", "marine_sgt", "marine");
                    HaloDropship pelican = Dropships.send(level, "pelican", Team.UNSC, lz, yaw + 180.0f, load, 160);
                    if (pelican != null) {
                        focusId = pelican.getId();
                    }
                } else {
                    Entity marine = spawnMob(level, "marine_sgt", lz, true, "Sgt. Vance");
                    if (marine != null) focusId = marine.getId();
                }
            }
            case "spire_meeting" -> {
                Vec3 spireAt = groundAt(level, anchor.add(fwd.scale(14.0)));
                buildSurveySpire(level, BlockPos.containing(spireAt));
                Entity corner = spawnMonitor(level, spireAt.add(0.0, 3.2, 0.0).subtract(fwd.scale(3.5)), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            case "gorvane_relay" -> {
                Vec3 relayAt = groundAt(level, anchor.add(fwd.scale(18.0)));
                buildCovenantRelay(level, BlockPos.containing(relayAt));
                Entity brute = spawnMob(level, "brute_captain", relayAt.add(0.0, 1.0, 0.0).subtract(fwd.scale(4.0)), false, null);
                spawnMob(level, "grunt_major", relayAt.add(right.scale(4.0)), false, null);
                spawnMob(level, "jackal", relayAt.subtract(right.scale(4.0)), false, null);
                if (brute != null) focusId = brute.getId();
            }
            case "arbiter_rally" -> {
                Vec3 rally = groundAt(level, anchor.add(fwd.scale(14.0)));
                buildPhantomCrash(level, BlockPos.containing(rally.add(fwd.scale(6.0))));
                Entity arbiter = spawnMob(level, "arbiter", rally, true, Script.name("arbiter"));
                spawnMob(level, "elite", rally.add(right.scale(3.5)), true, Script.name("orna"));
                spawnMob(level, "elite", rally.subtract(right.scale(3.5)), true, Script.name("kesh"));
                if (arbiter != null) focusId = arbiter.getId();
            }
            case "scarab_yard" -> {
                Vec3 yard = groundAt(level, anchor.add(fwd.scale(34.0)));
                Scarabs.drop(level, yard, yaw + 180.0f, false);
                spawnMob(level, "brute_major", yard.subtract(fwd.scale(14.0)), false, null);
                spawnMob(level, "brute", yard.subtract(fwd.scale(14.0)).add(right.scale(6.0)), false, null);
            }
            case "nether_early_warn" -> {
                Vec3 hover = anchor.add(fwd.scale(5.5)).add(0.0, 2.2, 0.0);
                Entity corner = spawnMonitor(level, hover, player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            case "cartographer_secret" -> {
                Vec3 spireAt = groundAt(level, anchor.add(fwd.scale(14.0)));
                buildSurveySpire(level, BlockPos.containing(spireAt));
                Entity corner = spawnMonitor(level, spireAt.add(0.0, 3.0, 0.0).subtract(fwd.scale(3.5)), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            case "vault_breach" -> {
                Vec3 vaultAt = groundAt(level, anchor.add(fwd.scale(15.0)));
                buildBreachedVault(level, BlockPos.containing(vaultAt), fwd, right);
                Entity corner = spawnMonitor(level, vaultAt.add(0.0, 3.6, 0.0).subtract(fwd.scale(4.0)), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
                spawnMob(level, "flood_combat_brute", vaultAt.subtract(fwd.scale(3.0)), false, null);
                spawnMob(level, "flood_infection", vaultAt.add(right.scale(3.0)), false, null);
            }
            case "nether_raid_enter" -> {
                Vec3 ahead = anchor.add(fwd.scale(14.0));
                spawnMob(level, "flood_combat_brute", ahead, false, null);
                spawnMob(level, "flood_combat_elite", ahead.add(right.scale(3.0)), false, null);
                spawnMob(level, "flood_infection", ahead.subtract(right.scale(3.0)), false, null);
            }
            case "citadel_two_scarabs" -> {
                Vec3 gate = groundAt(level, anchor.add(fwd.scale(36.0)));
                buildCitadelArch(level, BlockPos.containing(gate), right);
                for (double side : new double[] {-26.0, 26.0}) {
                    Vec3 drop = groundAt(level, anchor.add(fwd.scale(68.0)).add(right.scale(side)));
                    Scarabs.drop(level, drop, yaw + 180.0f, false);
                }
                HaloMobEntity gorvane = spawnMob(level, "brute_chieftain", gate.subtract(fwd.scale(6.0)), false, Script.name("gorvane"));
                spawnMob(level, "arbiter", anchor.add(right.scale(4.0)), true, Script.name("arbiter"));
                spawnMob(level, "marine_sgt", anchor.subtract(right.scale(4.0)), true, Script.name("vance"));
                // Leave focusId unset so the wide shot frames the Citadel Arch, Gorvane, and BOTH dropping Scarabs.
                if (gorvane != null) gorvane.setPersistenceRequired();
            }
            case "control_room_end" -> {
                Entity corner = spawnMonitor(level, anchor.add(fwd.scale(7.0)).add(0.0, 2.5, 0.0), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            case "draft_void_gate" -> {
                Vec3 gateAt = groundAt(level, anchor.add(fwd.scale(14.0)));
                buildEndSlipspaceGate(level, BlockPos.containing(gateAt));
                Entity corner = spawnMonitor(level, gateAt.add(0.0, 3.8, 0.0).subtract(fwd.scale(3.5)), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            default -> { }
        }
        return new Staged(focusId, temp);
    }

    private static Vec3 groundAt(ServerLevel level, Vec3 pos) {
        int x = (int) Math.floor(pos.x);
        int z = (int) Math.floor(pos.z);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return new Vec3(x + 0.5, Math.max(level.getMinY() + 2, y), z + 0.5);
    }

    private static HaloMobEntity spawnMonitor(ServerLevel level, Vec3 at, ServerPlayer player) {
        HaloMobEntity who = HaloWeapons.spawnFaction(level, "monitor", at);
        if (who != null) {
            who.removeFreeWill();
            who.setPermanentlyInvulnerable(true);
            who.setCustomName(Component.literal(Script.name("corner")));
            who.gaze(player.getEyePosition(), 1.0f);
        }
        return who;
    }

    private static HaloMobEntity spawnMob(ServerLevel level, String kind, Vec3 at, boolean friendly, String name) {
        HaloMobEntity mob = HaloWeapons.spawnFaction(level, kind, at);
        if (mob != null) {
            if (friendly) {
                mob.befriend();
            }
            if (name != null && !name.isEmpty()) {
                mob.setCustomName(Component.literal(name));
            }
        }
        return mob;
    }

    // ------------------------------------------------------------------ live in-world structures

    private static void clearPad(ServerLevel level, BlockPos center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                level.setBlockAndUpdate(center.offset(dx, -1, dz), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                for (int dy = 0; dy <= 5; dy++) {
                    level.setBlockAndUpdate(center.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    /** Playable Forward Unto Dawn aft hull crash-site base with breach ramp and emergency lighting. */
    private static void buildDawnWreck(ServerLevel level, BlockPos center, Vec3 fwd, Vec3 right) {
        // Place deck floor + side hull plating + overhead ribs, leaving front breach open toward fwd.
        for (int s = -5; s <= 5; s++) {
            for (int f = -7; f <= 5; f++) {
                BlockPos floor = offset(center, right, fwd, s, -1, f);
                level.setBlockAndUpdate(floor, (Math.abs(s) == 5 || f == -7)
                        ? Blocks.IRON_BLOCK.defaultBlockState()
                        : Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                for (int y = 0; y <= 4; y++) {
                    BlockPos p = offset(center, right, fwd, s, y, f);
                    boolean wall = (Math.abs(s) == 5 && f <= 3) || (f == -7 && Math.abs(s) <= 5);
                    boolean roof = (y == 4 && f <= 2 && Math.abs(s) <= 5);
                    if (wall || roof) {
                        BlockState hull = (f % 3 == 0 && y == 2 && Math.abs(s) == 5)
                                ? Blocks.SHROOMLIGHT.defaultBlockState()
                                : ((Math.abs(s) == 5 && y == 3) ? Blocks.IRON_BLOCK.defaultBlockState()
                                : Blocks.DEEPSLATE_TILES.defaultBlockState());
                        level.setBlockAndUpdate(p, hull);
                    } else {
                        level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
        // Central holographic War-Table beacon inside the aft bay.
        level.setBlockAndUpdate(offset(center, right, fwd, 0, 0, -3), Blocks.SEA_LANTERN.defaultBlockState());
        level.setBlockAndUpdate(offset(center, right, fwd, -3, 0, -4), Blocks.CRAFTING_TABLE.defaultBlockState());
        level.setBlockAndUpdate(offset(center, right, fwd, 3, 0, -4), Blocks.CHEST.defaultBlockState());
        // Clear crash skid trench in front of the open breach so hillside spawns never obscure the hull.
        for (int s = -6; s <= 6; s++) {
            for (int f = 6; f <= 13; f++) {
                for (int y = 0; y <= 7; y++) {
                    level.setBlockAndUpdate(offset(center, right, fwd, s, y, f), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    /** Tall Forerunner Survey Spire monument with glowing blue energy channel. */
    private static void buildSurveySpire(ServerLevel level, BlockPos base) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(base.offset(dx, -1, dz), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
            }
        }
        for (int y = 0; y < 14; y++) {
            level.setBlockAndUpdate(base.offset(0, y, 0), Blocks.SEA_LANTERN.defaultBlockState());
            if (y < 10) {
                for (int[] off : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                    level.setBlockAndUpdate(base.offset(off[0], y, off[1]),
                            (y % 3 == 0 ? Blocks.SMOOTH_QUARTZ : Blocks.POLISHED_DEEPSLATE).defaultBlockState());
                }
            }
        }
    }

    /** Covenant Jamming Relay tower. */
    private static void buildCovenantRelay(ServerLevel level, BlockPos base) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(base.offset(dx, -1, dz), Blocks.OBSIDIAN.defaultBlockState());
            }
        }
        for (int y = 0; y < 10; y++) {
            level.setBlockAndUpdate(base.offset(0, y, 0),
                    (y % 2 == 0 ? Blocks.AMETHYST_BLOCK : Blocks.CRYING_OBSIDIAN).defaultBlockState());
        }
    }

    /** Smoking downed Sangheili Phantom hull silhouette. */
    private static void buildPhantomCrash(ServerLevel level, BlockPos base) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), Blocks.CRYING_OBSIDIAN.defaultBlockState());
                if (Math.abs(dx) <= 2 && Math.abs(dz) <= 1) {
                    level.setBlockAndUpdate(base.offset(dx, 1, dz), Blocks.POLISHED_BLACKSTONE.defaultBlockState());
                }
            }
        }
        level.setBlockAndUpdate(base.offset(0, 2, 0), Blocks.CAMPFIRE.defaultBlockState());
    }

    /** Forerunner Index Vault chamber breached from behind by a lit Nether Portal. */
    private static void buildBreachedVault(ServerLevel level, BlockPos base, Vec3 fwd, Vec3 right) {
        for (int s = -4; s <= 4; s++) {
            for (int f = -2; f <= 3; f++) {
                level.setBlockAndUpdate(offset(base, right, fwd, s, -1, f), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                for (int y = 0; y <= 5; y++) {
                    level.setBlockAndUpdate(offset(base, right, fwd, s, y, f), Blocks.AIR.defaultBlockState());
                }
            }
        }
        // Build complete 4x5 obsidian frame FIRST, then fill lit Nether Portal blocks so updateShape() keeps it lit!
        boolean alongX = Math.abs(right.x) >= Math.abs(right.z);
        for (int i = -1; i <= 2; i++) {
            for (int y = 0; y <= 4; y++) {
                if (i == -1 || i == 2 || y == 0 || y == 4) {
                    BlockPos p = alongX ? base.offset(i, y, 0) : base.offset(0, y, i);
                    level.setBlockAndUpdate(p, Blocks.OBSIDIAN.defaultBlockState());
                }
            }
        }
        BlockState portal = Blocks.NETHER_PORTAL.defaultBlockState()
                .setValue(net.minecraft.world.level.block.NetherPortalBlock.AXIS,
                        alongX ? net.minecraft.core.Direction.Axis.X : net.minecraft.core.Direction.Axis.Z);
        for (int i = 0; i <= 1; i++) {
            for (int y = 1; y <= 3; y++) {
                BlockPos p = alongX ? base.offset(i, y, 0) : base.offset(0, y, i);
                level.setBlock(p, portal, 18);
            }
        }
        // Forerunner pillars flanking the breached portal.
        for (int side : new int[] {-3, 3}) {
            for (int y = 0; y <= 5; y++) {
                level.setBlockAndUpdate(offset(base, right, fwd, side, y, 0),
                        (y == 5 ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ).defaultBlockState());
            }
        }
    }

    /** Monumental Forerunner Citadel Gate arch on the Two Scarabs approach. */
    private static void buildCitadelArch(ServerLevel level, BlockPos base, Vec3 right) {
        for (int side : new int[] {-8, 8}) {
            for (int y = 0; y <= 14; y++) {
                BlockPos p = offset(base, right, Vec3.ZERO, side, y, 0);
                level.setBlockAndUpdate(p, (y % 4 == 0 ? Blocks.SEA_LANTERN : Blocks.POLISHED_DEEPSLATE).defaultBlockState());
            }
        }
        for (int s = -8; s <= 8; s++) {
            level.setBlockAndUpdate(offset(base, right, Vec3.ZERO, s, 14, 0), Blocks.SMOOTH_QUARTZ.defaultBlockState());
            level.setBlockAndUpdate(offset(base, right, Vec3.ZERO, s, 15, 0), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        }
    }

    /** Pre-built, pre-lit End Slipspace Gate (zero Ender Pearl / Blaze Rod grind!). */
    private static void buildEndSlipspaceGate(ServerLevel level, BlockPos base) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                level.setBlockAndUpdate(base.offset(dx, -1, dz), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                for (int y = 0; y <= 4; y++) {
                    level.setBlockAndUpdate(base.offset(dx, y, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
        BlockState filled = Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE, true);
        for (int i = -1; i <= 1; i++) {
            level.setBlockAndUpdate(base.offset(i, 0, -2), filled.setValue(EndPortalFrameBlock.FACING, net.minecraft.core.Direction.SOUTH));
            level.setBlockAndUpdate(base.offset(i, 0, 2), filled.setValue(EndPortalFrameBlock.FACING, net.minecraft.core.Direction.NORTH));
            level.setBlockAndUpdate(base.offset(-2, 0, i), filled.setValue(EndPortalFrameBlock.FACING, net.minecraft.core.Direction.EAST));
            level.setBlockAndUpdate(base.offset(2, 0, i), filled.setValue(EndPortalFrameBlock.FACING, net.minecraft.core.Direction.WEST));
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), Blocks.END_PORTAL.defaultBlockState());
            }
        }
        for (int[] corner : new int[][] {{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) {
            for (int y = 0; y <= 5; y++) {
                level.setBlockAndUpdate(base.offset(corner[0], y, corner[1]),
                        (y == 5 ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ).defaultBlockState());
            }
        }
    }

    private static BlockPos offset(BlockPos base, Vec3 right, Vec3 fwd, int r, int y, int f) {
        int x = base.getX() + (int) Math.round(right.x * r + fwd.x * f);
        int z = base.getZ() + (int) Math.round(right.z * r + fwd.z * f);
        return new BlockPos(x, base.getY() + y, z);
    }
}
