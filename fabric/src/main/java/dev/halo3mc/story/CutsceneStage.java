package dev.halo3mc.story;

import dev.halo3mc.arena.HaloProp;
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
import org.joml.Quaternionf;

/**
 * Stages real Halo 3 ships, Covenant/UNSC props, Forerunner architecture, dropships, Scarabs,
 * and named NPC actors directly inside the player's generated Minecraft world for each live
 * campaign cutscene.
 *
 * <p>UNSC &amp; Covenant hardware (Forward Unto Dawn frigate, downed Phantom,
 * Covenant jamming relay &amp; watchtower, drop pods, Scarabs) use authentic converted Halo 3
 * {@code .hkm} models via {@link HaloProp}. Humble Corner's unfinished ring landmarks blend
 * blocky Minecraft stonework with real Forerunner doors, terminals, and holograms.</p>
 */
public final class CutsceneStage {
    private static final String LIFT = "map:objects/cinematics/human/frigate/frigate_shaftback/frigate_shaftback";
    private static final String PROP_FRIGATE = "map:objects/cinematics/human/frigate/frigate/frigate";
    private static final String PROP_CRASHED_PHANTOM = "objects/vehicles/phantom/phantom_damaged/phantom_damaged.scenery";
    private static final String PROP_DROP_POD = "objects/gear/human/military/resupply_capsule_fired/resupply_capsule_fired.crate";
    private static final String PROP_UNSC_MAST = "objects/gear/human/military/antennae_mast/antennae_mast.crate";
    private static final String PROP_COV_RELAY = "objects/gear/covenant/military/antennae_comm/antennae_comm.crate";
    private static final String PROP_COV_TOWER = "objects/gear/covenant/military/cov_watchtower/cov_watchtower_base/cov_watchtower_base.device_machine";
    private static final String PROP_COV_BARRIER = "objects/gear/covenant/military/cov_barrier/cov_barrier.crate";
    private static final String PROP_COV_HOLO = "objects/gear/covenant/military/holo_generator/holo_generator.scenery";
    private static final String PROP_FORERUNNER_DOOR = "objects/gear/forerunner/forerunner_door_grand/forerunner_door_grand.device_machine";
    private static final String PROP_FORERUNNER_TERMINAL = "objects/gear/forerunner/forerunner_terminal_base/forerunner_terminal_base.device_machine";
    private static final String PROP_FORERUNNER_SWITCH = "objects/gear/forerunner/forerunner_holo_switch_floor/holo_switch_floor.device_machine";
    private static final String PROP_CONTROL_HOLO = "objects/cinematics/forerunner/halo_control_room_holo/halo_control_room_holo.scenery";

    /** Result of staging a live cutscene: optional camera focus entity, which way it all looks, and temporary actors to clean up on finish. */
    public record Staged(int focusEntityId, float yaw, List<Entity> temporaryActors) {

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

    /** Stages ships, props, and live actors ahead of {@code anchor}, facing {@code toward} or wherever else nobody has built. */
    public static Staged stage(ServerLevel level, ServerPlayer player, String cutsceneId, Vec3 anchor, float toward) {
        Site site = Site.find(level, cutsceneId, anchor, toward);
        float yaw = site.yaw();
        Vec3 fwd = Vec3.directionFromRotation(0.0f, yaw);
        Vec3 right = new Vec3(-fwd.z, 0.0, fwd.x);
        List<Entity> temp = new ArrayList<>();
        int focusId = -1;

        switch (cutsceneId) {
            case "dawn_orbit" -> {
                List<Entity> ship = frigate(level, anchor, yaw);
                focusId = ship.getFirst().getId();
                temp.addAll(ship);
            }
            case "dawn_hatch" -> {
                Vec3 patrol = groundAt(level, anchor.add(fwd.scale(34.0)));
                spawnMob(level, "brute", patrol, false, null);
                spawnMob(level, "grunt", patrol.add(right.scale(4.0)), false, null);
                spawnMob(level, "grunt", patrol.subtract(right.scale(4.0)), false, null);
            }
            case "fob_drop" -> {
                Vec3 lz = groundAt(level, anchor.add(fwd.scale(24.0)));
                if (site.free()) clearPad(level, BlockPos.containing(lz), 7);
                placeProp(level, PROP_DROP_POD, lz.add(right.scale(6.5)).subtract(fwd.scale(3.0)), yaw + 25.0f, 0.0f, 0.0f);
                placeProp(level, PROP_UNSC_MAST, lz.subtract(right.scale(6.5)).subtract(fwd.scale(2.0)), yaw - 20.0f, 0.0f, 0.0f);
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
                Vec3 spireAt = groundAt(level, anchor.add(fwd.scale(15.0)));
                if (site.free()) buildSurveySpire(level, BlockPos.containing(spireAt));
                placeProp(level, PROP_FORERUNNER_TERMINAL, spireAt.subtract(fwd.scale(2.5)).add(right.scale(3.0)), yaw + 180.0f, 0.0f, 0.0f);
                placeProp(level, PROP_FORERUNNER_SWITCH, spireAt.subtract(fwd.scale(4.0)), yaw, 0.0f, 0.0f);
                Entity corner = spawnMonitor(level, spireAt.add(0.0, 3.2, 0.0).subtract(fwd.scale(3.5)), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            case "gorvane_relay" -> {
                Vec3 relayAt = groundAt(level, anchor.add(fwd.scale(20.0)));
                placeProp(level, PROP_COV_TOWER, relayAt, yaw + 180.0f, 0.0f, 0.0f);
                placeProp(level, PROP_COV_RELAY, relayAt.add(0.0, 3.4, 0.0), yaw + 180.0f, 0.0f, 0.0f);
                placeProp(level, PROP_COV_HOLO, relayAt.subtract(fwd.scale(4.0)).add(right.scale(2.5)), yaw + 155.0f, 0.0f, 0.0f);
                placeProp(level, PROP_COV_BARRIER, relayAt.subtract(fwd.scale(6.0)).add(right.scale(4.0)), yaw + 170.0f, 0.0f, 0.0f);
                placeProp(level, PROP_COV_BARRIER, relayAt.subtract(fwd.scale(6.0)).subtract(right.scale(4.0)), yaw + 190.0f, 0.0f, 0.0f);
                Entity brute = spawnMob(level, "brute_captain", relayAt.add(0.0, 1.0, 0.0).subtract(fwd.scale(4.5)), false, null);
                spawnMob(level, "grunt_major", relayAt.add(right.scale(4.5)), false, null);
                spawnMob(level, "jackal", relayAt.subtract(right.scale(4.5)), false, null);
                if (brute != null) focusId = brute.getId();
            }
            case "arbiter_rally" -> {
                Vec3 rally = groundAt(level, anchor.add(fwd.scale(14.0)));
                Vec3 crashAt = groundAt(level, anchor.add(fwd.scale(28.0)).add(right.scale(4.0)));
                // Authentic damaged Halo 3 Phantom pitched into the dirt behind Arbiter's squad.
                placeProp(level, PROP_CRASHED_PHANTOM, crashAt.add(0.0, 0.8, 0.0), yaw + 125.0f, 0.14f, -0.18f);
                Entity arbiter = spawnMob(level, "arbiter", rally, true, Script.name("arbiter"));
                spawnMob(level, "elite", rally.add(right.scale(3.5)), true, Script.name("orna"));
                spawnMob(level, "elite", rally.subtract(right.scale(3.5)), true, Script.name("kesh"));
                if (arbiter != null) focusId = arbiter.getId();
            }
            case "scarab_yard" -> {
                Vec3 yard = groundAt(level, anchor.add(fwd.scale(34.0)));
                Scarabs.drop(level, yard, yaw + 180.0f, false);
                placeProp(level, PROP_COV_BARRIER, yard.subtract(fwd.scale(12.0)).add(right.scale(7.0)), yaw + 180.0f, 0.0f, 0.0f);
                placeProp(level, PROP_COV_BARRIER, yard.subtract(fwd.scale(12.0)).subtract(right.scale(7.0)), yaw + 180.0f, 0.0f, 0.0f);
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
                Vec3 spireAt = groundAt(level, anchor.add(fwd.scale(15.0)));
                if (site.free()) buildSurveySpire(level, BlockPos.containing(spireAt));
                placeProp(level, PROP_FORERUNNER_TERMINAL, spireAt.subtract(fwd.scale(2.5)).add(right.scale(3.0)), yaw + 180.0f, 0.0f, 0.0f);
                placeProp(level, PROP_CONTROL_HOLO, spireAt.add(0.0, 3.0, 0.0).subtract(fwd.scale(5.0)), yaw + 180.0f, 0.0f, 0.0f);
                Entity corner = spawnMonitor(level, spireAt.add(0.0, 3.2, 0.0).subtract(fwd.scale(3.5)), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            case "vault_breach" -> {
                Vec3 vaultAt = groundAt(level, anchor.add(fwd.scale(15.0)));
                if (site.free()) buildBreachedVault(level, BlockPos.containing(vaultAt), fwd, right);
                placeProp(level, PROP_FORERUNNER_TERMINAL, vaultAt.add(right.scale(4.5)).subtract(fwd.scale(1.5)), yaw + 150.0f, 0.0f, 0.0f);
                placeProp(level, PROP_FORERUNNER_TERMINAL, vaultAt.subtract(right.scale(4.5)).subtract(fwd.scale(1.5)), yaw + 210.0f, 0.0f, 0.0f);
                placeProp(level, PROP_FORERUNNER_SWITCH, vaultAt.subtract(fwd.scale(3.5)), yaw, 0.0f, 0.0f);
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
                if (site.free()) buildCitadelArch(level, BlockPos.containing(gate), right);
                // Real 49-block-wide Forerunner Grand Door mounted into Humble Corner's blocky Citadel approach!
                placeProp(level, PROP_FORERUNNER_DOOR, gate.add(0.0, 3.0, 0.0), yaw, 0.0f, 0.0f);
                for (double side : new double[] {-26.0, 26.0}) {
                    Vec3 drop = groundAt(level, anchor.add(fwd.scale(68.0)).add(right.scale(side)));
                    Scarabs.drop(level, drop, yaw + 180.0f, false);
                }
                HaloMobEntity gorvane = spawnMob(level, "brute_chieftain", gate.subtract(fwd.scale(6.0)), false, Script.name("gorvane"));
                spawnMob(level, "arbiter", anchor.add(right.scale(4.0)), true, Script.name("arbiter"));
                spawnMob(level, "marine_sgt", anchor.subtract(right.scale(4.0)), true, Script.name("vance"));
                if (gorvane != null) gorvane.setPersistenceRequired();
            }
            case "citadel_gorvane_down" -> {
                // Replay can run far from the original battlefield. Frame the lock from the dialogue.
                Vec3 lock = groundAt(level, anchor.add(fwd.scale(9)));
                HaloProp terminal = placeProp(level, PROP_FORERUNNER_TERMINAL, lock, yaw, 0, 0);
                if (terminal != null) {
                    focusId = terminal.getId();
                    temp.add(terminal);
                }
            }
            case "control_room_end" -> {
                Vec3 holoAt = anchor.add(fwd.scale(8.5)).add(0.0, 2.0, 0.0);
                placeProp(level, PROP_CONTROL_HOLO, holoAt, yaw + 180.0f, 0.0f, 0.0f);
                Entity corner = spawnMonitor(level, anchor.add(fwd.scale(6.5)).add(0.0, 2.8, 0.0), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            case "draft_void_gate" -> {
                Vec3 gateAt = groundAt(level, anchor.add(fwd.scale(14.0)));
                if (site.free()) buildEndSlipspaceGate(level, BlockPos.containing(gateAt));
                placeProp(level, PROP_FORERUNNER_TERMINAL, gateAt.add(right.scale(4.5)), yaw + 150.0f, 0.0f, 0.0f);
                placeProp(level, PROP_FORERUNNER_TERMINAL, gateAt.subtract(right.scale(4.5)), yaw + 210.0f, 0.0f, 0.0f);
                Entity corner = spawnMonitor(level, gateAt.add(0.0, 3.8, 0.0).subtract(fwd.scale(3.5)), player);
                if (corner != null) {
                    focusId = corner.getId();
                    temp.add(corner);
                }
            }
            default -> { }
        }
        return new Staged(focusId, yaw, temp);
    }

    private static List<Entity> frigate(ServerLevel level, Vec3 anchor, float yaw) {
        // The final level's trench_frigate opens toward model +X. Keep its platform animation at rest.
        Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(-90 - yaw));
        Vec3 offset = new Vec3(turn.transform(LandingBay.PIVOT.toVector3f()));
        List<Entity> parts = new ArrayList<>();
        parts.add(HaloProp.set(level, PROP_FRIGATE, anchor, turn, -1, offset));
        // marker_backelevator, 01 and 02, including the root node translation.
        for (double x : new double[] {40.8432, 64.008, 87.1728}) {
            Vec3 pivot = LandingBay.PIVOT.add(x, -60.9819, 3.0487);
            parts.add(HaloProp.set(level, LIFT, anchor, turn, -1, new Vec3(turn.transform(pivot.toVector3f()))));
        }
        return parts;
    }

    /** Only a new campaign places a permanent hull. Replays use temporary scenery. */
    public static Staged land(ServerPlayer player) {
        ServerLevel level = player.level();
        LandingBay bay = LandingBay.find(level, player.blockPosition());
        if (bay == null || !dev.halo3mc.physics.hull.Hulls.hasHull(PROP_FRIGATE)) {
            dev.halo3mc.Halo3Mod.LOGGER.warn("No frigate {}, keeping terrain spawn", bay == null ? "landing site" : "collision");
            return stage(level, player, "dawn_orbit", player.position(), player.getYRot());
        }
        Vec3 at = bay.feet();
        List<Entity> ship = frigate(level, at, bay.yaw());
        bay.board(player);
        return new Staged(ship.getFirst().getId(), bay.yaw(), List.of());
    }

    private static HaloProp placeProp(ServerLevel level, String objectPath, Vec3 at, float yawDeg, float pitchRad, float rollRad) {
        try {
            Quaternionf rot = new Quaternionf()
                    .rotationY((float) Math.toRadians(180.0f - yawDeg))
                    .rotateX(pitchRad)
                    .rotateZ(rollRad);
            return HaloProp.set(level, objectPath, at, rot, -1);
        } catch (Exception e) {
            dev.halo3mc.Halo3Mod.LOGGER.warn("Unable to stage {}", objectPath, e);
            return null;
        }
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

    // ------------------------------------------------------------------ Humble Corner's blocky ring architecture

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

    /** Humble Corner's blocky Minecraft-Forerunner Survey Spire monument. */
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

    /** Humble Corner's blocky Index Vault chamber breached from behind by a lit Nether Portal. */
    private static void buildBreachedVault(ServerLevel level, BlockPos base, Vec3 fwd, Vec3 right) {
        for (int s = -4; s <= 4; s++) {
            for (int f = -2; f <= 3; f++) {
                level.setBlockAndUpdate(offset(base, right, fwd, s, -1, f), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                for (int y = 0; y <= 5; y++) {
                    level.setBlockAndUpdate(offset(base, right, fwd, s, y, f), Blocks.AIR.defaultBlockState());
                }
            }
        }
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
        for (int side : new int[] {-3, 3}) {
            for (int y = 0; y <= 5; y++) {
                level.setBlockAndUpdate(offset(base, right, fwd, side, y, 0),
                        (y == 5 ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ).defaultBlockState());
            }
        }
    }

    /** Humble Corner's blocky Citadel Gate foundation piers (framed with the real Forerunner Grand Door). */
    private static void buildCitadelArch(ServerLevel level, BlockPos base, Vec3 right) {
        for (int side : new int[] {-12, 12}) {
            for (int y = 0; y <= 14; y++) {
                BlockPos p = offset(base, right, Vec3.ZERO, side, y, 0);
                level.setBlockAndUpdate(p, (y % 4 == 0 ? Blocks.SEA_LANTERN : Blocks.POLISHED_DEEPSLATE).defaultBlockState());
            }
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
