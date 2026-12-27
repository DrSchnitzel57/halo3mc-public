package dev.halo3mc.mixin;

import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vehicle movement is server-authoritative: the server simulates a Halo hull from the driver's
 * streamed inputs and reconciles the driver's predicted pose against its own
 * ({@code HaloVehicleEntity.acceptDriverReport}). Vanilla's {@code handleMoveVehicle} does the
 * opposite — it moves the server hull by the reported delta and then {@code absSnapTo}s it to the
 * reported position, which would silently undo the authority every tick it ran. This cancels that
 * acceptance for drivable Halo hulls; the mod's own {@code vehicle_move} payload carries both the
 * inputs and the report. Detached turrets are not drivable and keep vanilla's path untouched.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class HaloVehicleMovePacketMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleMoveVehicle", at = @At("HEAD"), cancellable = true)
    private void halo3mc$authorityOwnsHaloHulls(CallbackInfo ci) {
        if (this.player != null && this.player.getRootVehicle() instanceof HaloVehicleEntity) {
            ci.cancel();
        }
    }
}
