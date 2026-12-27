package dev.halo3mc.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What a battle leaves lying about. Broken blocks gather in a few piles instead of a thousand loose items, and like in Halo
 * the oldest weapons of the fallen go when there are many and nobody looks.
 */
public final class Litter {
    private static final int GUNS = 48, PILES = 96;
    /** Where broken blocks of a kind already lie this close, more of them join. */
    private static final double GATHER = 5.0;
    private static final Map<ServerLevel, Litter> ALL = new WeakHashMap<>();

    private final List<ItemEntity> guns = new ArrayList<>();
    private final List<ItemEntity> piles = new ArrayList<>();

    private Litter() {
    }

    public static Litter of(ServerLevel level) {
        return ALL.computeIfAbsent(level, l -> new Litter());
    }

    /** A gun somebody dropped as he died. */
    public void gun(HaloGroundWeaponEntity gun) {
        tidy(guns, GUNS);
        guns.add(gun);
    }

    /** What a broken block leaves, thrown up from where it was. */
    public void rubble(ServerLevel level, Vec3 at, ItemStack stack) {
        for (int i = piles.size() - 1; i >= 0 && !stack.isEmpty(); i--) {
            ItemEntity pile = piles.get(i);
            if (pile.isRemoved() || pile.level() != level) {
                piles.remove(i);
                continue;
            }
            ItemStack there = pile.getItem();
            int room = there.getMaxStackSize() - there.getCount();
            if (room <= 0 || pile.distanceToSqr(at) > GATHER * GATHER || !ItemStack.isSameItemSameComponents(there, stack)) {
                continue;
            }
            int moved = Math.min(room, stack.getCount());
            pile.setItem(there.copyWithCount(there.getCount() + moved));
            stack.shrink(moved);
        }
        if (stack.isEmpty()) {
            return;
        }
        tidy(piles, PILES);
        var random = level.getRandom();
        ItemEntity pile = new ItemEntity(level, at.x, at.y, at.z, stack,
                random.nextGaussian() * 0.12, 0.25 + random.nextDouble() * 0.15, random.nextGaussian() * 0.12);
        pile.setDefaultPickUpDelay();
        if (level.addFreshEntity(pile)) {
            piles.add(pile);
        }
    }

    /** Breaks a block as something other than a hand does, and leaves what it is made of. */
    public static boolean smash(ServerLevel level, BlockPos pos, BlockState state, Entity by) {
        List<ItemStack> drops = Block.getDrops(state, level, pos, state.hasBlockEntity() ? level.getBlockEntity(pos) : null, by, ItemStack.EMPTY);
        Vec3 at = Vec3.atCenterOf(pos);
        if (!level.destroyBlock(pos, false, by)) {
            return false;
        }
        for (ItemStack drop : drops) {
            of(level).rubble(level, at, drop.copy());
        }
        return true;
    }

    /** Makes room for one more: what is gone first, then the oldest that nobody sees, then the oldest. */
    private static void tidy(List<ItemEntity> all, int most) {
        all.removeIf(Entity::isRemoved);
        for (int round = 0; round < 2 && all.size() >= most; round++) {
            for (int i = 0; i < all.size() && all.size() >= most; i++) {
                ItemEntity one = all.get(i);
                if (round == 0 && seen(one)) {
                    continue;
                }
                one.discard();
                all.remove(i--);
            }
        }
    }

    private static boolean seen(ItemEntity one) {
        for (Player player : one.level().players()) {
            Vec3 way = one.position().subtract(player.getEyePosition());
            double far = way.length();
            if (far < 8.0 || far < 64.0 && way.dot(player.getViewVector(1.0f)) > far * 0.4) {
                return true;
            }
        }
        return false;
    }
}
