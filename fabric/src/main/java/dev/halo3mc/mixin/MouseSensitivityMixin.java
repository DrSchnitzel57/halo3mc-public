package dev.halo3mc.mixin;

import dev.halo3mc.HaloZoom;
import dev.halo3mc.client.HaloInputHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Scoped mouse aim. Halo keeps the crosshair moving at a constant <em>screen</em> speed while
 * zoomed, which means the degrees-per-pixel have to shrink with the magnification; without this
 * a 9x sniper is unaimable.
 *
 * <p>{@code turnPlayer} reads {@code accumulatedDX}/{@code accumulatedDY}, so scaling those two
 * fields at HEAD applies the reduction to exactly one frame's motion and leaves the smoothing
 * state and the vanilla sensitivity slider untouched.</p>
 */
@Mixin(net.minecraft.client.MouseHandler.class)
public abstract class MouseSensitivityMixin {

    @Shadow
    private double accumulatedDX;

    @Shadow
    private double accumulatedDY;

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void halo3mc$swapWeapon(long window, double x, double y, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (y != 0 && HaloInputHandler.pilotingScarab(mc)) {
            HaloInputHandler.swapScarabWeapon(mc);
            ci.cancel();
        }
    }

    @Inject(method = "turnPlayer", at = @At("HEAD"))
    private void halo3mc$scopeSensitivity(double time, CallbackInfo ci) {
        float factor = HaloInputHandler.activeZoom(Minecraft.getInstance());
        if (factor <= 1.001f) {
            return;
        }
        double scale = HaloZoom.sensitivityScale(factor);
        this.accumulatedDX *= scale;
        this.accumulatedDY *= scale;
    }

    /** A driver cannot look further round or up than his seat lets him. */
    @Inject(method = "turnPlayer", at = @At("RETURN"))
    private void halo3mc$seatLimits(double time, CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            dev.halo3mc.client.HaloVehicleCameraController.hold(player);
        }
    }
}
