package dev.halo3mc.vehicle;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;

import java.util.function.Consumer;

/** Sets one of Halo's machines down where it is used. */
public class HaloVehicleItem extends Item {
    private final String vehicleId;

    public HaloVehicleItem(String vehicleId, Properties properties) {
        super(properties);
        this.vehicleId = vehicleId;
    }

    public String vehicleId() {
        return vehicleId;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        EntityType<HaloVehicleEntity> type = HaloEntities.vehicles().get(vehicleId);
        if (type == null) return InteractionResult.FAIL;
        BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
        var player = context.getPlayer();
        if (player == null || player.isSpectator() || !player.getAbilities().mayBuild
                || context.getItemInHand().isEmpty() || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, context.getClickedFace(), context.getItemInHand())) {
            return InteractionResult.FAIL;
        }
        HaloVehicleEntity vehicle = type.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (vehicle == null) return InteractionResult.FAIL;
        float yaw = context.getHorizontalDirection() == Direction.NORTH ? 180f
                : context.getHorizontalDirection() == Direction.SOUTH ? 0f
                : context.getHorizontalDirection() == Direction.WEST ? 90f : -90f;
        vehicle.setYRot(yaw);
        vehicle.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        if (!prepareDeployFootprint(level, vehicle)) return InteractionResult.FAIL;
        if (Machines.isPortableTurret(vehicleId)) {
            HaloComponents.WeaponState full = ((HaloWeaponItem) HaloWeapons.weaponItem(Machines.torn(vehicleId))).defaultState();
            vehicle.setCarriedAmmo(full.ammo(), full.reserve());
        }
        if (!level.addFreshEntity(vehicle)) return InteractionResult.FAIL;
        if (!player.getAbilities().instabuild) context.getItemInHand().shrink(1);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.literal("Use it on the ground to set it down").withStyle(ChatFormatting.GRAY));
    }

    /**
     * Makes room for it: whatever is in the way and can be broken goes. False only outside of the world.
     */
    private static boolean prepareDeployFootprint(ServerLevel level, HaloVehicleEntity hull) {
        var box = hull.getBoundingBox().inflate(0.1, 0.0, 0.1);
        if (box.minY < level.getMinY() || box.maxY > level.getMaxY()) return false;
        int minX = (int) Math.floor(box.minX);
        int maxX = (int) Math.floor(box.maxX);
        int minY = (int) Math.floor(box.minY);
        int maxY = (int) Math.floor(box.maxY);
        int minZ = (int) Math.floor(box.minZ);
        int maxZ = (int) Math.floor(box.maxZ);
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                level.getChunk(cx, cz);
            }
        }
        int flags = net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE
                | net.minecraft.world.level.block.Block.UPDATE_SKIP_ON_PLACE;
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!level.getWorldBorder().isWithinBounds(x, z)) return false;
                for (int y = minY; y <= maxY; y++) {
                    cell.set(x, y, z);
                    if (!level.isInWorldBounds(cell)) return false;
                    var state = level.getBlockState(cell);
                    if (!state.isAir() && state.getDestroySpeed(level, cell) >= 0f) {
                        level.setBlock(cell, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), flags);
                    }
                }
            }
        }
        return true;
    }
}
