package dev.halo3mc.story;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Bases;
import dev.halo3mc.mission.MissionNet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** What comes after: names on a wall, a ship that takes off, and a sun that goes down. All of it at his base. */
final class Home extends Chapter {
    static final String ID = "homecoming";
    private static final int NAMES = 0, ROOM = 1, SUNSET = 2;
    private static final int SECOND = 20;

    Home(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "Unfinished Ring";
    }

    @Override
    Vec3 wakes() {
        return base();
    }

    @Override
    boolean chats() {
        return false;
    }

    private Vec3 base() {
        Vec3 base = place(Foothold.ID, "base");
        return base == null ? Vec3.atBottomCenterOf(level.getRespawnData().pos()) : base;
    }

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        Vec3 base = base();
        if (!keeps(base, 4)) {
            return true;
        }
        if (!flag("home")) {
            flag("home", true);
            for (ServerPlayer p : all) {
                Vec3 at = ground(base.x + level.getRandom().nextInt(7) - 3.0, base.z + level.getRandom().nextInt(7) + 4.0);
                p.stopRiding();
                p.teleportTo(level, at.x, at.y + 0.1, at.z, java.util.Set.of(), p.getYRot(), 0.0f, true);
            }
            since = 1;
        }
        goal("At the base");
        switch (step()) {
            case NAMES -> {
                Scout.Stand s = stage("names", base, 7.0);
                if (s == null) {
                    return true;
                }
                if (!flag("made_wall")) {
                    flag("made_wall", true);
                    wall(s);
                }
                hour(300L, 5000L, 1500L);
                if (since > 2 * SECOND && plays("names", s, "m10_names")) {
                    step(ROOM);
                }
            }
            case ROOM -> {
                Scout.Stand s = stage("field", base, 8.0);
                if (s == null) {
                    return true;
                }
                hour(4000L, 9500L, 7000L);
                if (plays("room", s, "m10_room")) {
                    step(SUNSET);
                }
            }
            default -> {
                Scout.Stand s = sunset(base);
                if (s == null) {
                    return true;
                }
                hour(11900L, 12300L, 12050L);
                if (!plays("sunset", s, "m10_sunset")) {
                    return true;
                }
                ends(base);
                return false;
            }
        }
        return true;
    }

    /** Somewhere open by the base, evened out. */
    private Scout.Stand stage(String name, Vec3 base, double flat) {
        if (place(name) == null) {
            Scout.Stand s = Scout.stands(level, base, 46.0, new Vec3(-7.0, 0.0, -8.0), new Vec3(7.0, 0.0, 9.0));
            if (s == null) {
                return null;
            }
            place(name, Vec3.atBottomCenterOf(BlockPos.containing(s.at())));
            kept.putFloat("turn_" + name, Math.round(s.yaw() / 90.0f) * 90.0f);
        }
        if (!evens(name, flat, 5.0)) {
            return null;
        }
        Vec3 at = place(name), floor = ground(at.x, at.z);
        return floor == null ? null : new Scout.Stand(floor, kept.getFloatOr("turn_" + name, 0.0f));
    }

    /** The same with a low wall, and turned to where the sun goes down. */
    private Scout.Stand sunset(Vec3 base) {
        Scout.Stand s = stage("evening", base, 6.0);
        if (s == null) {
            return null;
        }
        Scout.Stand west = new Scout.Stand(s.at(), 90.0f);
        if (!flag("made_seat")) {
            flag("made_seat", true);
            for (int x = -4; x <= 4; x++) {
                BlockPos p = BlockPos.containing(west.in(x, 0.0));
                level.setBlock(p, (Math.floorMod(x * 7, 3) == 0 ? Blocks.MOSSY_COBBLESTONE : Blocks.COBBLESTONE).defaultBlockState(), 2);
            }
        }
        return west;
    }

    /** Stones one above the other, with a light at either end; it stands there for good. */
    private void wall(Scout.Stand s) {
        for (int x = -5; x <= 5; x++) {
            for (int y = 0; y < 4; y++) {
                boolean end = Math.abs(x) == 5;
                if (!end && y == 3) {
                    continue;
                }
                BlockState b = end ? y == 3 ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false) : Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                        : y == 2 ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.CHISELED_DEEPSLATE.defaultBlockState();
                level.setBlock(BlockPos.containing(s.in(x, -4.5)).above(y), b, 2);
            }
            if (Math.abs(x) < 5 && Math.floorMod(x, 2) == 0) {
                level.setBlock(BlockPos.containing(s.in(x, -3.5)), (x % 4 == 0 ? Blocks.POPPY : Blocks.OXEYE_DAISY).defaultBlockState(), 2);
            }
        }
    }

    private void ends(Vec3 base) {
        Commander.stands(this, base);
        HaloMobEntity dunn = person("dunn", "marine", "assault_rifle", "Cpl. Dunn", () -> ground(base.x + 5.0, base.z + 3.0));
        if (dunn != null) {
            dunn.setPermanentlyInvulnerable(true);
            dunn.hold(dunn.position());
        }
        Saga.notes(level.getServer(), "ended");
        MissionNet.send(all, new MissionNet.Cue("title", "Halo 3.5\nUnfinished Ring", -1, 1.0f));
        for (ServerPlayer p : List.copyOf(all)) {
            Bases.give(p, HaloGroundWeaponEntity.freshStack("sentinel_beam"));
            var feat = level.getServer().getAdvancements().get(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "war/round"));
            if (feat != null) {
                p.getAdvancements().award(feat, "done");
            }
        }
    }
}
