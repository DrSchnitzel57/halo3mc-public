package dev.halo3mc.mixin;

import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.client.forge.ForgeHand;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Halo 3 mouse buttons: LMB fires and NEVER mines, RMB scopes instead of using the item.
 *
 * <p>{@code startAttack} returns {@code true} so vanilla skips its block-breaking branch
 * entirely (and {@code continueAttack} is additionally cancelled in case the caller reaches it
 * directly), and {@code startUseItem} is cancelled so RMB cannot eat, place or block.</p>
 *
 * <p>{@code handleKeybinds} is entered before vanilla consumes {@code keyInventory}, so Halo can
 * take the board/dismount key (E) whenever it owns the controls; with a vanilla item in hand the
 * click is left for vanilla and the inventory still opens. The same head-of-method position is
 * where a Halo action key hands off a vanilla action bound to the same key: Halo's melee defaults
 * to {@code F}, which vanilla binds to the offhand swap, and one press used to do both. See
 * {@link HaloInputHandler#drainReplacedVanillaKeys}.</p>
 */
@Mixin(Minecraft.class)
public abstract class MinecraftGunplayMixin {

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void halo3mc$lmbFires(CallbackInfoReturnable<Boolean> cir) {
        if (ForgeHand.clicked()) {
            cir.setReturnValue(true);
            return;
        }
        if (halo3mc$haloMouse()) {
            Hands.INSTANCE.clicked();
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void halo3mc$lmbNeverMines(boolean swingingArm, CallbackInfo ci) {
        if (ForgeHand.holds()) {
            ci.cancel();
            return;
        }
        if (halo3mc$haloMouse()) {
            // Cancelling continueAttack also skips vanilla's stop path. End
            // any partial break when V is released or Halo takes over a tool.
            // stopDestroyBlock sends ABORT only while a break is in progress.
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.gameMode != null) mc.gameMode.stopDestroyBlock();
            ci.cancel();
        }
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void halo3mc$rmbNeverUses(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (ForgeHand.drop()) {
            ci.cancel();
            return;
        }
        if (mc.player.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity) {
            // in a vehicle RMB is the horn, never an item use
            ci.cancel();
            return;
        }
        ItemStack stack = mc.player.getMainHandItem();
        if (HaloInputHandler.isHaloHand(stack)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void halo3mc$ownsActionKeys(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() != null || mc.level == null) return;
        // Any vanilla action that shares its bound key with a Halo action key Halo is about to
        // use has to lose its click here: KeyMapping.click bumps every mapping bound to the key
        // that went down, so one press of F used to whack the rifle AND swap the offhand.
        HaloInputHandler.drainReplacedVanillaKeys(mc);
        if (!HaloInputHandler.haloControlsActive(mc)) {
            while (HaloInputHandler.offered(mc) && mc.options.keyInventory.consumeClick()) {
                HaloInputHandler.onVehicleKey(mc);
            }
            return;
        }
        // Consume the click before vanilla sees it: the inventory must not open behind the wheel.
        while (mc.options.keyInventory.consumeClick()) {
            HaloInputHandler.onVehicleKey(mc);
        }
        if (dev.halo3mc.client.match.MatchClient.view() != null) {
            // Nothing is thrown away in a match: the key is the left hand's, as Halo's other button is.
            while (mc.options.keyDrop.consumeClick()) {
                dev.halo3mc.client.match.MatchClient.ask("left");
            }
        }
    }

    private static boolean halo3mc$haloMouse() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        if (mc.player.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity) return true;
        return HaloInputHandler.isHaloHand(mc.player.getMainHandItem()) && !HaloInputHandler.mining(mc);
    }
}
