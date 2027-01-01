package dev.halo3mc.story;

import dev.halo3mc.entity.HaloMobEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The extra mission, The First Draft: what is behind the door in the workshop that he has never opened. It is Minecraft's End, and was the first try at a ring. */
final class Draft extends Chapter {
    static final String ID = "draft_void";
    private static final int DOOR = 0, MIDDLE = 1, STOP = 2;
    private static final int SECOND = 20, OLD = 4;
    private static final net.minecraft.sounds.SoundEvent STONE = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(net.minecraft.resources.Identifier.withDefaultNamespace("block.stone.place"));

    Draft(ServerLevel end, Saga saga, CompoundTag kept) {
        super(end, saga, kept);
    }

    static Draft of(ServerLevel over, Saga saga, CompoundTag kept) {
        ServerLevel end = over.getServer().getLevel(Level.END);
        return end == null || !Workshop.can() ? null : new Draft(end, saga, kept);
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "The First Draft";
    }

    @Override
    Vec3 wakes() {
        return null; // as Minecraft has it
    }

    /** Before the door, in his round room. */
    private Vec3 door(double x, double y, double z) {
        return Workshop.world(level.getServer().overworld(), this, new Vec3(Workshop.MIDDLE + x, Workshop.ROUND + y, z));
    }

    @Override
    void elsewhere(List<ServerPlayer> others) {
        ServerLevel over = level.getServer().overworld();
        Vec3 at = door(0.0, 1.0, 9.0);
        if (at == null) {
            return;
        }
        for (ServerPlayer p : others) {
            if (p.level() != over || step() > DOOR && p.position().distanceTo(at) > 60.0) {
                continue;
            }
            double far = p.position().distanceTo(at);
            if (far < 400.0) {
                guides(p, "Look behind the door in the workshop", at.add(0.0, 2.0, 0.0), "First draft");
            }
            if (far < 60.0 && !flag("made_door") && over.isPositionEntityTicking(BlockPos.containing(at))) {
                flag("made_door", true);
                builds(over);
            }
            if (far < 9.0 && !said("m11_door")) {
                all = List.of(p);
                shouts("m11_door");
            }
        }
        if (!others.isEmpty() && !said("m11_door")) {
            all = others;
        }
    }

    /** A little room off the round one: black, with a step down into the stars. */
    private void builds(ServerLevel over) {
        for (int x = -3; x <= 3; x++) {
            for (int z = 8; z <= 15; z++) {
                for (int y = -2; y <= 5; y++) {
                    Vec3 v = door(x, y, z);
                    BlockPos p = BlockPos.containing(v);
                    boolean in = Math.abs(x) < 3 && z < 15 && y >= 0 && y < 5, hole = Math.abs(x) <= 1 && z >= 11 && z <= 13 && y == -1;
                    boolean way = Math.abs(x) <= 1 && z <= 9 && y >= 0 && y < 4;
                    over.setBlock(p, (hole ? Blocks.END_PORTAL : in || way ? Blocks.AIR : y < 0 ? Blocks.POLISHED_BLACKSTONE : (x + y + z) % 5 == 0 ? Blocks.GILDED_BLACKSTONE : Blocks.POLISHED_BLACKSTONE_BRICKS).defaultBlockState(), 2 | 16);
                }
            }
        }
        for (int x : new int[] {-2, 2}) {
            over.setBlock(BlockPos.containing(door(x, 0.0, 10.0)), Blocks.SOUL_LANTERN.defaultBlockState(), 2 | 16);
        }
    }

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        ServerPlayer first = all.getFirst();
        if (first.level() != level) {
            return true;
        }
        List<? extends EnderDragon> dragons = level.getDragons();
        switch (step()) {
            case DOOR -> step(MIDDLE);
            case MIDDLE -> {
                goal("Find out what this is");
                if (since > 4 * SECOND) {
                    says("m11_middle");
                }
                EnderDragon bird = dragons.isEmpty() ? null : dragons.getFirst();
                if (bird != null && bird.isAlive()) {
                    flag("bird", true);
                    if (said("m11_middle") && quiet() && bird.distanceTo(first) < 90.0) {
                        says("m11_bird");
                    }
                    if (said("m11_bird")) {
                        goal("Bring down the bird");
                    }
                } else if (since > 20 * SECOND && (flag("bird") || level.getDragonFight() == null || level.getDragonFight().hasPreviouslyKilledDragon())) {
                    step(STOP);
                }
            }
            default -> {
                return stops(first);
            }
        }
        return true;
    }

    /** He goes from one old builder to the next, and each of them may put down what he carries. */
    private boolean stops(ServerPlayer p) {
        goal("Go with Humble Corner");
        int at = count("old");
        Vec3 by = place("old_" + at);
        if (by == null) {
            double a = Math.toRadians(40.0 + at * 62.0);
            Vec3 want = ground(Math.cos(a) * (22.0 + at * 4.0), Math.sin(a) * (22.0 + at * 4.0));
            if (want == null || want.y < 40.0) {
                count("tries", count("tries") + 1);
                if (count("tries") > 200) {
                    return false;
                }
                return true;
            }
            place("old_" + at, want);
            by = want;
            Enderman old = net.minecraft.world.entity.EntityTypes.ENDERMAN.create(level, net.minecraft.world.entity.EntitySpawnReason.EVENT);
            if (old != null) {
                old.setPos(by);
                old.setCarriedBlock(Blocks.END_STONE_BRICKS.defaultBlockState());
                old.setNoAi(true);
                old.setPersistenceRequired();
                old.addTag("halo3mc.old" + at);
                level.addFreshEntity(old);
            }
        }
        Vec3 post = by.add(1.9, 1.7, 0.4);
        HaloMobEntity c = corner(post);
        if (c == null) {
            return true;
        }
        glides(c, post);
        mark(c, 0.5f, "Humble Corner");
        if (c.position().distanceTo(post) > 2.0 || near(post, 11.0) == null) {
            return true;
        }
        if (at == 0 && !says("m11_stop")) {
            return true;
        }
        count("rest", count("rest") + 1);
        if (count("rest") < 3 * SECOND) {
            return true;
        }
        count("rest", 0);
        for (Mob m : level.getEntitiesOfClass(Mob.class, AABB.ofSize(by, 8.0, 8.0, 8.0), e -> e.entityTags().contains("halo3mc.old" + at))) {
            if (m instanceof Enderman e) {
                e.setCarriedBlock(null); // and it stays here
                level.playSound(null, e.blockPosition(), STONE, net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 0.7f);
            }
        }
        count("old", at + 1);
        if (at + 1 < OLD) {
            return true;
        }
        c.discard();
        return false;
    }
}
