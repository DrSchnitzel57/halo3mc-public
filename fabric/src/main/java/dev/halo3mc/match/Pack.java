package dev.halo3mc.match;

import dev.halo3mc.HaloComponents.WeaponState;
import dev.halo3mc.HaloComponents;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.combat.HaloDual;
import dev.halo3mc.combat.HaloEquipmentItem;
import dev.halo3mc.combat.HaloGrenadeItem;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import java.util.Comparator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * What a player carries in a match, the way Halo has it: two guns, perhaps a third in the left hand, a few grenades
 * of each kind and one piece of equipment. The first two places of the bar are the guns, the third is for flags and
 * skulls, and everything else is out of sight.
 */
public final class Pack {
    static final int BURDEN = 2;
    private static final int FIRST_LOOSE = 9;
    private static final int GRENADES = 2;

    private Pack() {
    }

    /** What there is to get where the rules leave it to chance. */
    private static final java.util.List<String> RANDOM = java.util.List.of("assault_rifle", "battle_rifle", "carbine", "smg", "spiker", "needler", "plasma_rifle", "plasma_pistol", "magnum",
            "mauler", "shotgun", "brute_shot", "sniper_rifle", "beam_rifle", "rocket_launcher", "spartan_laser", "fuel_rod_gun", "energy_sword", "gravity_hammer", "sentinel_beam");

    /** The game's id for a weapon by its name in the files; empty for none. */
    static String id(String name) {
        if (name.isEmpty() || name.equals("none") || name.equals("unchanged")) {
            return "";
        }

        String id = switch (name) {
            case "random" -> RANDOM.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(RANDOM.size()));
            case "spike_rifle" -> "spiker";
            case "excavator" -> "mauler";
            case "flak_cannon" -> "fuel_rod_gun";
            case "sentinel_gun" -> "sentinel_beam";
            case "smg_silenced" -> "smg";
            case "automag" -> "magnum";
            case "plasma_rifle_red" -> "plasma_rifle";
            default -> name;
        };
        return HaloWeapons.weaponItem(id) instanceof HaloWeaponItem ? id : "assault_rifle";
    }

    static boolean burden(String id) {
        return HaloWeapons.BURDEN_IDS.contains(id);
    }

    static boolean burden(ItemStack s) {
        return s.getItem() instanceof HaloWeaponItem w && burden(w.weaponId());
    }

    /** What somebody begins his life with. */
    static void fill(ServerPlayer p, Traits t) {
        Inventory bag = p.getInventory();
        bag.clearContent();
        String first = id(t.first.isEmpty() ? "assault_rifle" : t.first), second = id(t.second);
        if (!first.isEmpty()) {
            bag.setItem(0, HaloGroundWeaponEntity.freshStack(first));
        }
        if (!second.isEmpty()) {
            bag.setItem(1, HaloGroundWeaponEntity.freshStack(second));
        }
        int n = t.grenades < 0 ? GRENADES : t.grenades;
        if (n > 0) {
            bag.setItem(FIRST_LOOSE, new ItemStack(HaloWeapons.get("frag_grenade"), n));
        }
        hold(p, 0);
        p.inventoryMenu.broadcastChanges();
    }

    static void hold(ServerPlayer p, int slot) {
        p.getInventory().setSelectedSlot(slot);
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(slot));
    }

    /** Somebody walks over something. @return whether it is dealt with */
    static void touch(ServerPlayer p, HaloGroundWeaponEntity e) {
        ItemStack s = e.getItem();
        Inventory bag = p.getInventory();
        if (e.hasPickUpDelay() || s.isEmpty()) {
            return;
        }
        if (s.getItem() instanceof HaloGrenadeItem || s.getItem() instanceof HaloEquipmentItem) {
            int have = 0;
            int gear = 0;
            int free = -1;
            for (int i = FIRST_LOOSE; i < 36; i++) {
                ItemStack in = bag.getItem(i);
                have += in.is(s.getItem()) ? in.getCount() : 0;
                gear += in.getItem() instanceof HaloEquipmentItem ? 1 : 0;
                free = in.isEmpty() && free < 0 ? i : free;
            }
            boolean grenade = s.getItem() instanceof HaloGrenadeItem;
            if (grenade ? have >= GRENADES : gear > 0) {
                return;
            }
            took(p, e, s.getItem(), 1);
            for (int i = FIRST_LOOSE; i < 36; i++) {
                if (bag.getItem(i).is(s.getItem())) {
                    bag.getItem(i).grow(1);
                    less(e);
                    return;
                }
            }
            bag.setItem(free, s.copyWithCount(1));
            less(e);
            return;
        }
        if (!(s.getItem() instanceof HaloWeaponItem w) || burden(w.weaponId())) {
            return;
        }
        // Rounds for what he has already.
        for (int i = 0; i < 3; i++) {
            ItemStack in = i == 2 ? p.getOffhandItem() : bag.getItem(i);
            if (in.is(s.getItem())) {
                if (rounds(in, s)) {
                    took(p, e, s.getItem(), 0);
                    e.discard();
                }
                return;
            }
        }
        for (int i = 0; i < 2; i++) {
            if (bag.getItem(i).isEmpty()) {
                bag.setItem(i, s.copy());
                took(p, e, s.getItem(), 1);
                e.discard();
                return;
            }
        }
    }

    /** Full Survival-style pickup for matches with Survival hotbar &amp; inventory enabled (no 2-gun cap). */
    static void touchSurvival(ServerPlayer p, HaloGroundWeaponEntity e) {
        ItemStack s = e.getItem();
        if (e.hasPickUpDelay() || s.isEmpty()) {
            return;
        }
        if (s.getItem() instanceof HaloWeaponItem w && burden(w.weaponId())) {
            return;
        }
        Inventory bag = p.getInventory();
        if (s.getItem() instanceof HaloWeaponItem) {
            // Top up matching weapon first, just like Survival.
            for (int i = 0; i < bag.getContainerSize(); i++) {
                ItemStack in = bag.getItem(i);
                if (in.is(s.getItem())) {
                    if (rounds(in, s)) {
                        took(p, e, s.getItem(), 0);
                        e.discard();
                    }
                    return;
                }
            }
            for (int i = 0; i < 36; i++) {
                if (bag.getItem(i).isEmpty()) {
                    bag.setItem(i, s.copy());
                    took(p, e, s.getItem(), 1);
                    e.discard();
                    return;
                }
            }
            return;
        }
        // Grenades, equipment, or any other lootable item: stack or fill any open slot in the full 36-slot bag.
        if (bag.add(s.copy())) {
            took(p, e, s.getItem(), s.getCount());
            e.discard();
        }
    }

    private static void less(HaloGroundWeaponEntity e) {
        e.getItem().shrink(1);
        if (e.getItem().isEmpty()) {
            e.discard();
        }
    }

    private static void took(ServerPlayer p, HaloGroundWeaponEntity e, Item item, int n) {
        p.take(e, Math.max(1, n));
        MatchNet.took(p, item);
    }

    /**
     * Somebody walks over a gun in a world he lives in: when he has one like it, its rounds are all he takes. Another one is
     * had by crouching.
     *
     * @return whether he keeps his hands off the gun itself
     */
    public static boolean fills(ServerPlayer p, HaloGroundWeaponEntity e) {
        ItemStack s = e.getItem();
        if (p.isCreative() || p.isCrouching() || e.hasPickUpDelay() || !(s.getItem() instanceof HaloWeaponItem w) || burden(w.weaponId())) {
            return false;
        }
        Inventory bag = p.getInventory();
        boolean has = false;
        for (int i = 0; i < bag.getContainerSize(); i++) {
            ItemStack in = bag.getItem(i);
            if (!in.is(s.getItem())) {
                continue;
            }
            has = true;
            WeaponState before = Guns.state(in);
            if (rounds(in, s)) {
                e.setItem(without(s, Guns.state(in).reserve() - before.reserve(), before.battery()));
                p.playSound(net.minecraft.sounds.SoundEvents.ITEM_PICKUP, 0.2f, 1.4f);
                return true;
            }
        }
        return has;
    }

    /** What is left of a gun that somebody took rounds out of, or changed its battery for his own. */
    private static ItemStack without(ItemStack gun, int rounds, float battery) {
        ItemStack out = gun.copy();
        WeaponState b = Guns.state(gun);
        boolean loads = Guns.of(gun) != null && Guns.of(gun).magazine() != null;
        int spare = Math.max(0, b.reserve() - rounds), in = Math.max(0, b.ammo() - Math.max(0, rounds - b.reserve()));
        out.set(HaloComponents.WEAPON_STATE, new WeaponState(loads ? in : b.ammo(), loads ? spare : b.reserve(), b.heat(), b.reloadTicks(), loads ? b.battery() : battery, b.hot(), b.shots()));
        return out;
    }

    /** Fills up one gun from another of its kind; whether there was room for anything. */
    private static boolean rounds(ItemStack into, ItemStack from) {
        Arms.Weapon w = Guns.of(into);
        if (w == null || w.magazine() == null) {
            WeaponState a = Guns.state(into), b = Guns.state(from);
            if (w == null || b.battery() <= a.battery() + 0.01f) {
                return false;
            }
            into.set(HaloComponents.WEAPON_STATE, new WeaponState(a.ammo(), a.reserve(), a.heat(), a.reloadTicks(), b.battery(), a.hot(), a.shots()));
            return true;
        }
        WeaponState a = Guns.state(into), b = Guns.state(from);
        int all = Math.min(w.magazine().spare, a.reserve() + b.ammo() + b.reserve());
        if (all <= a.reserve()) {
            return false;
        }
        into.set(HaloComponents.WEAPON_STATE, new WeaponState(a.ammo(), all, a.heat(), a.reloadTicks(), a.battery(), a.hot(), a.shots()));
        return true;
    }

    /** What lies right before somebody's feet and is worth reaching down for. */
    static HaloGroundWeaponEntity near(ServerPlayer p) {
        return p.level().getEntitiesOfClass(HaloGroundWeaponEntity.class, p.getBoundingBox().inflate(1.2, 0.8, 1.2),
                e -> e.isAlive() && !e.hasPickUpDelay() && e.getItem().getItem() instanceof HaloWeaponItem).stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(p))).orElse(null);
    }

    /** Puts down the gun he holds and takes the one at his feet. */
    static void swap(Match match, ServerPlayer p) {
        HaloGroundWeaponEntity e = near(p);
        Seat seat = match.seat(p);
        if (e == null || seat == null || !seat.traits.mayTake || match.mode.carries(seat)) {
            return;
        }
        ItemStack s = e.getItem();
        String id = ((HaloWeaponItem) s.getItem()).weaponId();
        boolean survival = match.setup.survival();
        if (burden(id)) {
            return;
        }
        if (!survival && (p.getInventory().getItem(0).is(s.getItem()) || p.getInventory().getItem(1).is(s.getItem()))) {
            return;
        }
        letGoLeft(match, p);
        int slot;
        if (survival) {
            int free = -1;
            for (int i = 0; i < 9; i++) {
                if (p.getInventory().getItem(i).isEmpty()) {
                    free = i;
                    break;
                }
            }
            slot = free >= 0 ? free : Math.clamp(p.getInventory().getSelectedSlot(), 0, 8);
        } else {
            slot = Math.min(1, p.getInventory().getSelectedSlot());
            for (int i = 0; i < 2; i++) {
                slot = p.getInventory().getItem(i).isEmpty() ? i : slot;
            }
        }
        ItemStack old = p.getInventory().getItem(slot);
        p.getInventory().setItem(slot, s.copy());
        took(p, e, s.getItem(), 1);
        e.discard();
        if (!old.isEmpty()) {
            lay(match, p.position().add(0.0, 0.9, 0.0), p.getLookAngle().multiply(0.18, 0.0, 0.18), old);
        }
        hold(p, slot);
    }

    /** Takes a second small gun into the left hand, or lets go of the one there. */
    static void left(Match match, ServerPlayer p) {
        if (!p.getOffhandItem().isEmpty()) {
            letGoLeft(match, p);
            return;
        }
        HaloGroundWeaponEntity e = near(p);
        Seat seat = match.seat(p);
        if (e == null || seat == null || !seat.traits.mayTake || !HaloDual.isDualWieldable(p.getMainHandItem()) || !HaloDual.isDualWieldable(e.getItem())) {
            return;
        }
        p.setItemInHand(InteractionHand.OFF_HAND, e.getItem().copy());
        took(p, e, e.getItem().getItem(), 1);
        e.discard();
    }

    static void letGoLeft(Match match, ServerPlayer p) {
        ItemStack left = p.getOffhandItem();
        if (!left.isEmpty()) {
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            lay(match, p.position().add(0.0, 0.9, 0.0), p.getLookAngle().multiply(0.12, 0.0, 0.12), left);
        }
    }

    /** Lets something fall that will be cleared away after a while. */
    static HaloGroundWeaponEntity lay(Match match, Vec3 at, Vec3 speed, ItemStack s) {
        if (s.isEmpty()) {
            return null;
        }
        HaloGroundWeaponEntity e = HaloGroundWeaponEntity.create(match.level, at.x, at.y, at.z, s.copy(), HaloGroundWeaponEntity.MODE_LOOT, null,
                match.random.nextFloat() * 360.0f);
        e.setDeltaMovement(speed);
        e.setPickUpDelay(16);
        Match.dropped(e);
        return match.level.addFreshEntity(e) ? e : null;
    }

    /** Everything he has falls down around him. */
    static void spill(Match match, ServerPlayer p) {
        Inventory bag = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = bag.getItem(i);
            boolean gun = s.getItem() instanceof HaloWeaponItem w && !burden(w.weaponId());
            if (gun && empty(s)) {
                continue;
            }
            if (gun || s.getItem() instanceof HaloGrenadeItem || s.getItem() instanceof HaloEquipmentItem) {
                for (int n = 0; n < (gun ? 1 : s.getCount()); n++) {
                    lay(match, p.position().add(0.0, 1.0, 0.0), scatter(match), s.copyWithCount(1));
                }
            }
        }
        if (!p.getOffhandItem().isEmpty() && !empty(p.getOffhandItem())) {
            lay(match, p.position().add(0.0, 1.0, 0.0), scatter(match), p.getOffhandItem());
        }
        bag.clearContent();
    }

    private static Vec3 scatter(Match match) {
        return new Vec3((match.random.nextDouble() - 0.5) * 0.24, 0.12 + match.random.nextDouble() * 0.08, (match.random.nextDouble() - 0.5) * 0.24);
    }

    private static boolean empty(ItemStack s) {
        Arms.Weapon w = Guns.of(s);
        WeaponState st = Guns.state(s);
        return w != null && (w.magazine() != null ? st.ammo() + st.reserve() <= 0 : w.blade() ? false : st.battery() <= 0.0f);
    }
}
