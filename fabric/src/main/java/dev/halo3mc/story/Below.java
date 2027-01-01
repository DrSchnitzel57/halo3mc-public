package dev.halo3mc.story;

import dev.halo3mc.arms.Shots;
import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** The end of mission 6: the lowest room, which Humble Corner has not built, and what he has to say about the door in it. */
final class Below extends Chapter {
    static final String ID = "vault_breach";
    private static final int STAIRS = 0, DOOR = 1, STEP = 2;
    private static final int SECOND = 20;
    private int seen;

    Below(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can() {
        return Workshop.can();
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
        Vec3 at = world(Workshop.MIDDLE, Workshop.ROUND + 1.0, 0.0);
        return at == null ? place(Foothold.ID, "base") : at;
    }

    @Override
    boolean chats() {
        return false;
    }

    private Vec3 world(double x, double y, double z) {
        return Workshop.world(level, this, new Vec3(x, y, z));
    }

    @Override
    boolean goesOn() {
        if (step() == STEP && Cutscene.any()) {
            opens();
        }
        if (step() == DOOR && Cutscene.any()) {
            alarms();
        }
        if (all.isEmpty()) {
            return true;
        }
        if (place(Workshop.ID, "door") == null) {
            return false; // nobody has ever been there
        }
        Scout.Stand stand = new Scout.Stand(world(Workshop.FRAME + 11.0, Workshop.LOWEST, 0.0), Workshop.inward(this));
        switch (step()) {
            case STAIRS -> {
                goal("Follow Humble Corner to the lowest room");
                int at = count("way");
                double[][] spots = {{Workshop.MIDDLE - 11.0, Workshop.ROUND + 2.0, 0.0}, {-158.0, Workshop.ROUND - 7.0, 0.0}, {-172.0, Workshop.LOWEST + 2.2, 0.0}, {Workshop.FRAME + 9.0, Workshop.LOWEST + 2.0, 0.0}};
                Vec3 to = world(spots[at][0], spots[at][1], spots[at][2]);
                HaloMobEntity c = corner(to);
                if (c == null) {
                    return true;
                }
                glides(c, to);
                mark(c, 0.5f, "Humble Corner");
                ServerPlayer with = near(c.position(), 10.0);
                if (with != null && Math.abs(with.getY() - c.getY()) < 7.0 && c.position().distanceTo(to) < 2.5) {
                    if (at < spots.length - 1) {
                        count("way", at + 1);
                    } else {
                        step(DOOR);
                    }
                }
            }
            case DOOR -> {
                goal("Ask him what is behind it");
                boolean was = Saga.noted(level.getServer(), "nether");
                if (plays(was ? "door_seen" : "door", stand, "m06_door", was ? "m06_below_seen" : "m06_below", "m06_samples")) {
                    lamps(true);
                    step(STEP);
                }
            }
            default -> {
                goal("Get ready");
                if (since < 2 * SECOND || !plays("step", stand, "m07_step")) {
                    return true;
                }
                lights(level, this, true);
                HaloMobEntity c = person("corner");
                if (c != null) {
                    c.discard();
                }
                return false;
            }
        }
        return true;
    }

    /** The strips of light along the walls go off and on again from the moment the ground has shaken. */
    private void alarms() {
        seen++;
        // The first two parts of that scene take about so long.
        if (seen > 33 * SECOND && seen % 24 == 0) {
            lamps(seen % 48 == 0);
            if (seen % 96 == 0) {
                Shots.of(level).heard("sound/device_machines/hc_reactor_pylons/hc_alarm", world(Workshop.FRAME + 6.0, Workshop.LOWEST + 10.0, 0.0));
            }
        }
    }

    private void lamps(boolean on) {
        BlockState lit = Blocks.SEA_LANTERN.defaultBlockState(), dark = Citadel.of("forerunner_dark_plate");
        for (int x = -193; x <= -166; x++) {
            if (Math.floorMod(x, 8) != 3) {
                continue;
            }
            for (int z : new int[] {-13, 13}) {
                for (int y = Workshop.LOWEST + 2; y < Workshop.LOWEST + 13; y++) {
                    level.setBlock(BlockPos.containing(world(x, y, z)), on ? lit : dark, 2);
                }
            }
        }
    }

    private void opens() {
        if (++seen == 9 * SECOND) {
            lights(level, this, true);
        }
    }

    /** Fills the frame, or empties it. */
    static void lights(ServerLevel level, Chapter of, boolean on) {
        // It stands across the hall, so that the plane of it goes the way the hall does not.
        boolean alongZ = of.saga.kept(Workshop.ID).getIntOr("turned", 0) % 2 == 0;
        BlockState s = on ? Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, alongZ ? Direction.Axis.Z : Direction.Axis.X) : Blocks.AIR.defaultBlockState();
        for (int z = -2; z <= 2; z++) {
            for (int up = 3; up <= 10; up++) {
                Vec3 at = Workshop.world(level, of, new Vec3(Workshop.FRAME, Workshop.LOWEST + up, z));
                if (at != null && level.getBlockState(BlockPos.containing(at)) != s) {
                    level.setBlock(BlockPos.containing(at), s, 2 | 16 | 32);
                }
            }
        }
        if (on) {
            Vec3 at = Workshop.world(level, of, new Vec3(Workshop.FRAME, Workshop.LOWEST + 6.0, 0.0));
            level.playSound(null, BlockPos.containing(at), net.minecraft.sounds.SoundEvents.PORTAL_TRIGGER, net.minecraft.sounds.SoundSource.BLOCKS, 0.7f, 0.6f);
        }
    }
}
