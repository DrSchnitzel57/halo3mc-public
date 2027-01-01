package dev.halo3mc.client;

import dev.halo3mc.HaloNetworking;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.combat.HaloGrenadeItem;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Halo 3 gunplay controls on the client.
 *
 * <p>While a Halo weapon or grenade is held, Halo owns the mouse and the action keys: LMB fires
 * (never mines), RMB walks the weapon's own scope cycle, {@code G} throws a grenade, {@code F}
 * melees and {@code E} boards or leaves a vehicle. Any vanilla item in the hand restores the
 * vanilla controls completely, because every path below bails out first.</p>
 *
 * <p>What the hands themselves do is up to {@link Hands}; this decides whose keys they are.</p>
 */
public final class HaloInputHandler {
    /** Blocks a vehicle may be boarded from (Halo boards at the door, roughly 1.6 wu). */
    public static final double MOUNT_RANGE = 5.0;

    private HaloInputHandler() {
    }

    private static ItemStack miningStack;
    private static net.minecraft.client.multiplayer.ClientLevel miningLevel;
    private static net.minecraft.client.player.LocalPlayer miningPlayer;
    private static boolean waitForAttackRelease;

    /** A fresh press owns only this body and stack. Vanilla sends the actual
     * block actions; the server retains reach, tool, drops and protection checks. */
    public static boolean mining(Minecraft mc) {
        return miningStack != null && mc.player != null && mc.player == miningPlayer
                && mc.level == miningLevel && mc.gui.screen() == null
                && mc.player.isAlive() && !mc.player.isPassenger()
                && mc.player.getMainHandItem() == miningStack && isHaloHand(miningStack)
                && Halo3Client.MINING_KEY.isDown();
    }

    private static void updateMining(Minecraft mc) {
        boolean attacking = mc.options.keyAttack.isDown();
        if (!attacking) waitForAttackRelease = false;
        if (miningStack != null && !mining(mc)) {
            miningStack = null;
            miningPlayer = null;
            waitForAttackRelease = attacking;
        }
        while (Halo3Client.MINING_KEY.consumeClick()) {
            if (attacking || mc.options.keyUse.isDown()
                    || mc.player == null || mc.level == null || !mc.player.isAlive()
                    || mc.player.isPassenger() || mc.gui.screen() != null
                    || !Halo3Client.MINING_KEY.isDown() || !isHaloHand(mc.player.getMainHandItem())) continue;
            miningPlayer = mc.player;
            miningLevel = mc.level;
            miningStack = mc.player.getMainHandItem();
        }
    }
    public static boolean isHaloHand(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return stack.getItem() instanceof HaloWeaponItem || stack.getItem() instanceof HaloGrenadeItem;
    }

    /** True when Halo should read the action keys instead of vanilla (weapon held or riding). */
    public static boolean haloControlsActive(Minecraft mc) {
        if (mc.player == null) return false;
        if (mc.player.getVehicle() instanceof HaloVehicleEntity) return true;
        return isHaloHand(mc.player.getMainHandItem());
    }

    // ------------------------------------------------------------------ tick

    public static void onClientTick(Minecraft mc) {
        updateMining(mc);
        if (mc.level != miningLevel && miningStack == null) {
            miningLevel = mc.level;
        }
    }

    // ------------------------------------------------------- who owns an action key

    /**
     * True when Halo will actually melee on this click: a Halo weapon is in the main hand, the
     * client is in a level and no screen is open.
     */
    public static boolean wantsMelee(Minecraft mc) {
        // Shift+F with a dual-wieldable gun in hand stays vanilla's hand swap, which is how the
        // second gun reaches the off hand.
        if (mc.player != null && mc.player.isShiftKeyDown()
                && dev.halo3mc.combat.HaloDual.isDualWieldable(mc.player.getMainHandItem())) {
            return false;
        }
        return haloActionKeyContext(mc) && (mc.player.getMainHandItem().getItem() instanceof HaloWeaponItem || tears(mc));
    }

    /** True when Halo will reload on this click (Halo weapon held, or piloting a Scarab to switch weapons). */
    public static boolean wantsReload(Minecraft mc) {
        return haloActionKeyContext(mc)
                && (mc.player.getMainHandItem().getItem() instanceof HaloWeaponItem || pilotingScarab(mc));
    }

    public static void swapScarabWeapon(Minecraft mc) {
        if (pilotingScarab(mc)) send(new HaloNetworking.VehicleActionPayload("scarab_swap", riddenVehicle(mc).getId()));
    }

    /** True while the local player is sitting at a Scarab's helm with no screen open. */
    public static boolean pilotingScarab(Minecraft mc) {
        HaloVehicleEntity v = riddenVehicle(mc);
        return v != null && mc.gui.screen() == null && dev.halo3mc.vehicle.Machines.isHelm(v.vehicleId());
    }

    /**
     * True when Halo will throw a grenade on this click. Halo's grenade key is live with a Halo
     * weapon or a Halo grenade in hand, or while riding -- with ordinary Minecraft gear in the
     * hand the key is left completely alone.
     */
    public static boolean wantsGrenade(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.gui.screen() == null && haloControlsActive(mc)
                && !dev.halo3mc.combat.HaloDual.isDualWielding(mc.player);
    }

    private static boolean haloActionKeyContext(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.gui.screen() == null && haloControlsActive(mc);
    }

    /**
     * The vanilla keybindings whose action Halo takes over while it owns the controls: the offhand
     * swap (Halo's melee sits on {@code F}, which vanilla binds to the swap by default), the item
     * drop and pick-block.
     *
     * <p>Movement, chat, the player list, the command console, the hotbar, the perspective toggle
     * and the escape menu are deliberately not in this list -- Halo never replaces them. The
     * offhand is not disabled either: the swap is only taken on a tick where Halo will really
     * melee, so {@code F} still swaps with a sword, a block or an empty hand in hand.</p>
     */
    private static java.util.List<KeyMapping> replaceableVanillaKeys(Minecraft mc) {
        return java.util.List.of(mc.options.keySwapOffhand, mc.options.keyDrop, mc.options.keyPickItem);
    }

    /**
     * Drain the click of any vanilla keybinding that shares its bound key with a Halo action key
     * Halo is about to use, so one press does not do two things.
     *
     * <p>{@code KeyMapping.click} bumps the click count of <em>every</em> mapping bound to the key
     * that went down, so a single {@code F} lands on both Halo's melee and vanilla's offhand swap,
     * and the player watching their rifle whack also saw the shield they were holding jump to the
     * other hand. This runs at the head of {@code Minecraft#handleKeybinds}, before vanilla reads
     * its own clicks, and leaves Halo's click for the Halo handler to consume later in the tick.</p>
     *
     * <p>The comparison is {@link KeyMapping#same(KeyMapping)} -- the key the player actually
     * bound, not a hardcoded {@code F}. Rebind Halo's melee to {@code V} and {@code F} keeps
     * swapping normally; rebind the swap to {@code V} and Halo's melee no longer touches it.</p>
     */
    public static void drainReplacedVanillaKeys(Minecraft mc) {
        drainFor(mc, Halo3Client.MELEE_KEY, wantsMelee(mc));
        drainFor(mc, Halo3Client.GRENADE_KEY, wantsGrenade(mc));
        drainFor(mc, Halo3Client.RELOAD_KEY, wantsReload(mc));
        if (pilotingScarab(mc)) {
            while (mc.options.keyUse.consumeClick()) HaloVehicleCameraController.toggleScope();
        }
    }

    private static void drainFor(Minecraft mc, KeyMapping haloKey, boolean haloActs) {
        if (!haloActs || haloKey.isUnbound()) {
            return;
        }
        for (KeyMapping vanilla : replaceableVanillaKeys(mc)) {
            if (vanilla.isUnbound() || !vanilla.same(haloKey)) {
                continue;
            }
            while (vanilla.consumeClick()) {
                // Swallowed on purpose: Halo's action owns this key on this tick.
            }
        }
    }

    /** Whether the player hangs on to somebody else's machine. */
    public static boolean hanging(Minecraft mc) {
        HaloVehicleEntity vehicle = riddenVehicle(mc);
        return vehicle != null && vehicle.seatIndexOf(mc.player) >= dev.halo3mc.vehicle.HaloCrew.GRAB;
    }

    private static boolean struck;

    /** Whether the player works a gun he can tear off its stand. */
    private static boolean tears(Minecraft mc) {
        HaloVehicleEntity vehicle = riddenVehicle(mc);
        return vehicle != null && vehicle.tearable() && mc.gui.screen() == null;
    }

    /**
     * Hanging on, he beats at it or pushes a grenade in; at a gun on a stand he tears it off. Runs before those keys
     * mean anything else.
     */
    static void hang(Minecraft mc) {
        boolean fire = mc.options.keyAttack.isDown();
        if (tears(mc)) {
            boolean tear = false;
            while (Halo3Client.MELEE_KEY.consumeClick()) {
                tear = true;
            }
            if (tear) {
                send(new HaloNetworking.VehicleActionPayload("tear", -1));
            }
        }
        if (hanging(mc) && mc.gui.screen() == null) {
            boolean strike = fire && !struck;
            while (Halo3Client.MELEE_KEY.consumeClick()) {
                strike = true;
            }
            boolean plant = false;
            while (Halo3Client.GRENADE_KEY.consumeClick()) {
                plant = true;
            }
            if (plant) {
                String kind = dev.halo3mc.client.arms.Hands.INSTANCE.grenade(mc.player);
                send(new HaloNetworking.VehicleActionPayload("plant:" + (kind == null || kind.isEmpty() ? "frag_grenade" : kind), -1));
            } else if (strike) {
                send(new HaloNetworking.VehicleActionPayload("strike", -1));
            }
        }
        struck = fire;
    }

    /** Called from the {@code handleKeybinds} mixin when the player pressed the board key (E). */
    public static void onVehicleKey(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (mc.player.getVehicle() instanceof HaloVehicleEntity) {
            send(new HaloNetworking.VehicleActionPayload("dismount", -1));
            return;
        }
        dev.halo3mc.arena.HaloProp pull = nearestSwitch(mc);
        if (pull != null) {
            mc.gameMode.interact(mc.player, pull, new EntityHitResult(pull), net.minecraft.world.InteractionHand.MAIN_HAND);
            return;
        }
        HaloVehicleEntity vehicle = nearestVehicle(mc);
        if (vehicle != null) {
            send(new HaloNetworking.VehicleActionPayload("mount", vehicle.getId()));
        } else if (dev.halo3mc.client.match.MatchClient.view() != null
                && (!dev.halo3mc.client.match.MatchClient.survivalInventory() || dev.halo3mc.client.hud.HudMatch.offers(mc.player))) {
            dev.halo3mc.client.match.MatchClient.ask("swap");
        } else if (trading == null && dev.halo3mc.client.match.MatchClient.view() == null && dev.halo3mc.combat.Trade.near(mc.player) != null) {
            trading = dev.halo3mc.combat.Trade.near(mc.player);
            pressed = 0;
        } else {
            bag(mc);
        }
    }

    /** Whose gun he wants while he holds the key down, and for how many ticks he has; let go at once it opens his bag. */
    private static dev.halo3mc.entity.HaloMobEntity trading;
    private static int pressed;

    /** Once a tick. */
    static void trade(Minecraft mc) {
        if (trading == null) {
            return;
        }
        if (mc.player == null || mc.gui.screen() != null) {
            trading = null;
        } else if (!mc.options.keyInventory.isDown()) {
            trading = null;
            bag(mc);
        } else if (++pressed >= 7) {
            send(new HaloNetworking.VehicleActionPayload("trade", trading.getId()));
            trading = null;
        }
    }

    private static void bag(Minecraft mc) {
        if (mc.gameMode.isServerControlledInventory()) {
            mc.player.sendOpenInventory();
        } else {
            mc.getTutorial().onOpenInventory();
            mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
        }
    }

    /** Whether there is something next to a Spartan that he could use, whatever he has in his hands. */
    public static boolean offered(Minecraft mc) {
        if (!dev.halo3mc.HaloSpartanMode.isOn(mc.player) || mc.player.isSpectator() || mc.player.isPassenger()) {
            return false;
        }
        HaloVehicleEntity near = nearestSwitch(mc) != null ? null : nearestVehicle(mc);
        return nearestSwitch(mc) != null || near != null && near.crew().offer(mc.player) != null;
    }

    /** A switch in reach that still has a gate to open, or something else one can do something with. */
    public static dev.halo3mc.arena.HaloProp nearestSwitch(Minecraft mc) {
        dev.halo3mc.arena.HaloProp best = null;
        double near = Double.MAX_VALUE;
        for (dev.halo3mc.arena.HaloProp p : mc.level.getEntitiesOfClass(dev.halo3mc.arena.HaloProp.class, mc.player.getBoundingBox().inflate(1.6),
                p -> p.offers() || !p.use().isEmpty() && (!p.use().startsWith(dev.halo3mc.arena.Stake.USE) || dev.halo3mc.client.forge.ForgeList.may()))) {
            net.minecraft.world.phys.Vec3 to = p.getBoundingBox().getCenter().subtract(mc.player.getEyePosition());
            double far = to.length() * (p.offers() ? 0.5 : 1.0 + Math.max(0.0, 0.8 - to.normalize().dot(mc.player.getLookAngle())));
            if (far < near) {
                near = far;
                best = p;
            }
        }
        return best;
    }

    /** The vehicle under the crosshair, else the closest one within boarding range. */
    public static HaloVehicleEntity nearestVehicle(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return null;
        }
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.ENTITY
                && mc.hitResult instanceof EntityHitResult entityHit
                && entityHit.getEntity() instanceof HaloVehicleEntity looked
                && canBoard(looked, player)) {
            return looked;
        }
        AABB area = player.getBoundingBox().inflate(MOUNT_RANGE * 2.0);
        HaloVehicleEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (HaloVehicleEntity vehicle : mc.level.getEntities(EntityTypeTest.forClass(HaloVehicleEntity.class),
                area, v -> canBoard(v, player))) {
            double distance = vehicle.distanceToSqr(player);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = vehicle;
            }
        }
        return best;
    }

    private static boolean canBoard(HaloVehicleEntity vehicle, Player player) {
        return vehicle.crew().offer(player) != null;
    }

    // ------------------------------------------------------------------ zoom

    /** Zoom magnification the FOV and mouse mixins should apply right now. */
    public static float activeZoom(Minecraft mc) {
        HaloClientState.updateZoomEase();
        if (mc.player == null) {
            return 1.0f;
        }
        float cannon = HaloVehicleCameraController.cannonZoom();
        if (cannon > 0.01f && pilotingScarab(mc)) {
            return net.minecraft.util.Mth.lerp(cannon, 1.0f, 2.2f);
        }
        if (!HaloClientState.isZoomed()) {
            return 1.0f;
        }
        return isHaloHand(mc.player.getMainHandItem()) ? HaloClientState.zoomFactor : 1.0f;
    }

    /** True when the local player's camera must stay steady like Halo 3 (no Minecraft head bob). */
    public static boolean suppressViewBob(Minecraft mc) {
        return mc.player != null && haloControlsActive(mc);
    }

    /** The vehicle the local player is riding, or null. */
    public static HaloVehicleEntity riddenVehicle(Minecraft mc) {
        if (mc.player != null && mc.player.getVehicle() instanceof HaloVehicleEntity vehicle) {
            return vehicle;
        }
        return null;
    }

    /** Seat index of the local player inside a vehicle (-1 when not riding). */
    public static int seatIndex(Minecraft mc) {
        HaloVehicleEntity vehicle = riddenVehicle(mc);
        if (vehicle == null || mc.player == null) return -1;
        return vehicle.seatIndexOf(mc.player);
    }

    /**
     * Camera forcing lives in {@link HaloCameraOwner} now — the one camera owner that tracks the
     * user's perspective intent instead of repeatedly locking to first person.
     */

    static void send(CustomPacketPayload payload) {
        if (ClientPlayNetworking.canSend(payload.type())) {
            ClientPlayNetworking.send(payload);
        }
    }
}
