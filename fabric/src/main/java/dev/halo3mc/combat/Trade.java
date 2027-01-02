package dev.halo3mc.combat;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.Comparator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** A Spartan may have the gun of anybody on his side, for the one he holds: as in Halo 3, they never say no. */
public final class Trade {
    private static final double REACH = 2.6;

    private Trade() {
    }

    /** Whether the two of them could, here and now. */
    public static boolean can(Player who, HaloMobEntity with) {
        if (!with.isAlive() || with.isPassenger() || who.isPassenger() || who.isSpectator() || with.hostileToPlayer() || with.distanceToSqr(who) > REACH * REACH
                || !(who.getMainHandItem().getItem() instanceof HaloWeaponItem mine) || HaloWeapons.BURDEN_IDS.contains(mine.weaponId())) {
            return false;
        }
        String id = with.weaponId();
        return !id.isEmpty() && !id.equals(mine.weaponId()) && HaloWeapons.weaponItem(id) != null && with.entityTags().stream().noneMatch(t -> t.equals(KEEPS) || t.startsWith("halo3mc.saga."));
    }

    /** Somebody with this mark keeps what he has. */
    public static final String KEEPS = "halo3mc.keeps_gun";

    /** Whoever he looks at of those who stand close enough, or null. */
    public static HaloMobEntity near(Player who) {
        Vec3 eye = who.getEyePosition(), look = who.getLookAngle();
        return who.level().getEntitiesOfClass(HaloMobEntity.class, who.getBoundingBox().inflate(REACH), m -> can(who, m)
                        && m.getBoundingBox().getCenter().subtract(eye).normalize().dot(look) > 0.75).stream()
                .min(Comparator.comparingDouble(m -> m.distanceToSqr(who))).orElse(null);
    }

    /** What a soldier thinks of a gun. */
    private static int worth(String gun) {
        return switch (gun) {
            case "rocket_launcher", "spartan_laser", "sniper_rifle", "beam_rifle", "fuel_rod_gun", "fuel_rod_cannon", "brute_shot", "gravity_hammer", "energy_sword", "energy_blade", "shotgun" -> 3;
            case "battle_rifle", "covenant_carbine", "carbine", "machinegun_turret", "missile_pod", "flamethrower" -> 2;
            case "magnum", "plasma_pistol", "mauler", "needler", "smg" -> 0;
            default -> 1;
        };
    }

    public static void trade(ServerPlayer who, HaloMobEntity with) {
        if (!can(who, with)) {
            return;
        }
        ItemStack mine = who.getMainHandItem(), theirs = new ItemStack(HaloWeapons.weaponItem(with.weaponId()));
        theirs.set(HaloComponents.WEAPON_STATE, HaloGroundWeaponEntity.dropState(with.weaponId(), with.roundsLeft()));
        with.wield(((HaloWeaponItem) mine.getItem()).weaponId());
        who.setItemInHand(InteractionHand.MAIN_HAND, theirs);
        int given = worth(((HaloWeaponItem) mine.getItem()).weaponId()), got = worth(((HaloWeaponItem) theirs.getItem()).weaponId());
        with.brain().speech.say(given > got ? "weapon_trade_better" : given < got ? "weapon_trade_worse" : "weapon_trade_equal", who);
        with.getLookControl().setLookAt(who);
        who.playSound(net.minecraft.sounds.SoundEvents.ITEM_PICKUP, 0.3f, 1.2f);
    }
}
