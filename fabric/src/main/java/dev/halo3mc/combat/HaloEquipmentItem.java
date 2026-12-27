package dev.halo3mc.combat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/** A Halo 3 equipment pickup. Right-click uses it; Survival consumes it, Creative does not. */
public class HaloEquipmentItem extends Item {
    private final String equipmentId;

    public HaloEquipmentItem(String equipmentId, Properties properties) {
        super(properties);
        this.equipmentId = equipmentId;
    }

    public String equipmentId() {
        return equipmentId;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (level instanceof ServerLevel serverLevel) {
            useRegistered(player, hand, () -> HaloEquipment.use(serverLevel, player, equipmentId));
        }
        return InteractionResult.SUCCESS;
    }

    static boolean useRegistered(Player player, InteractionHand hand, java.util.function.BooleanSupplier registration) {
        ItemStack stack = player.getItemInHand(hand);
        if (!registration.getAsBoolean()) return false;
        // Cooldown belongs to the item even when consuming the last stack.
        player.getCooldowns().addCooldown(stack, 20);
        if (!player.hasInfiniteMaterials()) stack.shrink(1);
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flag) {
        float seconds = HaloEquipment.lasts(equipmentId);
        if (seconds > 0.0f) {
            tooltip.accept(Component.literal(Math.round(seconds) + " s").withStyle(ChatFormatting.GRAY));
        }
    }
}
