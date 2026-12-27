package dev.halo3mc.combat;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.arms.Trophies;
import dev.halo3mc.HaloComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * One of Halo's guns. What it does stands in Halo's own files ({@link #gun}); what is left in it and how hot it is goes
 * with the stack, in {@link HaloComponents#WEAPON_STATE}.
 */
public class HaloWeaponItem extends Item {
    private final String weaponId;

    public HaloWeaponItem(String weaponId, Properties properties) {
        super(properties);
        this.weaponId = weaponId;
    }

    public String weaponId() {
        return weaponId;
    }

    /** Halo's own gun behind this item, or null while that has not been converted. */
    public Weapon gun() {
        return Arms.get().weapon(kitId(weaponId));
    }

    /** What the converted files call one of the game's weapon ids. */
    public static String kitId(String id) {
        return switch (id) {
            case "sentinel_beam" -> "sentinel_gun";
            case "detached_turret" -> "machinegun_turret";
            default -> id;
        };
    }

    @Override
    public DataComponentMap components() {
        DataComponentMap base = super.components();
        return DataComponentMap.builder()
                .addAll(base)
                .set(HaloComponents.WEAPON_STATE, defaultState())
                .build();
    }

    /** Fresh from the forge: a full magazine and as many rounds as anyone may carry. */
    public HaloComponents.WeaponState defaultState() {
        Weapon w = gun();
        var m = w == null ? null : w.magazine();
        return new HaloComponents.WeaponState(m == null ? 0 : m.loaded, m == null ? 0 : m.spare, 0f, 0);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        return InteractionResult.PASS; // triggers are pulled elsewhere
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.NONE;
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity holder, EquipmentSlot slot) {
        if (slot != EquipmentSlot.MAINHAND && slot != EquipmentSlot.OFFHAND && level.getGameTime() % 10 == 0) {
            Guns.cool(stack, 0.5f);
        }
    }

    @Override
    public Component getName(ItemStack stack) {
        Trophies.Trophy t = Trophies.of(stack);
        return t == null ? super.getName(stack) : Component.literal(t.title()).withStyle(ChatFormatting.GOLD);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        Weapon w = Guns.of(stack);
        return getBarWidth(stack) < 13 && w != null && !w.blade();
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        HaloComponents.WeaponState st = Guns.state(stack);
        Weapon w = Guns.of(stack);
        if (w == null) return 13;
        return Math.round(13f * (w.magazine() == null ? st.battery() : st.ammo() / (float) Math.max(1, w.magazine().loaded)));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flag) {
        HaloComponents.WeaponState st = Guns.state(stack);
        Weapon w = Guns.of(stack);
        if (w == null) {
            return;
        }
        Trophies.Trophy t = Trophies.of(stack);
        if (t != null) {
            tooltip.accept(super.getName(stack).copy().withStyle(ChatFormatting.DARK_GRAY));
            tooltip.accept(Component.literal(t.about()).withStyle(ChatFormatting.YELLOW));
        }
        if (w.magazine() != null) {
            tooltip.accept(Component.literal("Ammo " + st.ammo() + " / " + st.reserve()).withStyle(ChatFormatting.GRAY));
        } else if (!w.held.equals("hammer") || w.batteryPerSwing > 0f) {
            tooltip.accept(Component.literal("Battery " + Math.round(st.battery() * 100f) + "%").withStyle(ChatFormatting.AQUA));
        }
    }
}
