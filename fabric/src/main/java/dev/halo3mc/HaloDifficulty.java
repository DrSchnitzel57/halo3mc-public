package dev.halo3mc;

import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.match.Rival;
import dev.halo3mc.mind.Minds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;

/**
 * Halo 3's four levels of difficulty, laid over Minecraft's own. The numbers are Bungie's, out of the
 * {@code globals} of his files; how well anybody aims at each level stands in his own file
 * ({@link dev.halo3mc.mind.Trigger}).
 */
public enum HaloDifficulty {
    EASY(0.10f, 1.4f, 4.0f),
    NORMAL(0.775f, 1.0f, 2.0f),
    HEROIC(1.0f, 0.7f, 1.0f),
    LEGENDARY(1.6f, 0.3f, 0.25f);

    /** What enemies do to players against what their files say. */
    public final float damage;
    /** How long enemies' shields take to come back. */
    public final float rechargeTime;
    /** How long enemies wait between two blows. */
    public final float meleeDelay;

    HaloDifficulty(float damage, float rechargeTime, float meleeDelay) {
        this.damage = damage;
        this.rechargeTime = rechargeTime;
        this.meleeDelay = meleeDelay;
    }

    /** The command lifts this running server alone; the next one starts at Minecraft's own level again. */
    private static final ThreadLocal<Boolean> LEGENDARY_OVERRIDE = ThreadLocal.withInitial(() -> false);

    public static boolean legendaryEnabled() {
        return LEGENDARY_OVERRIDE.get();
    }

    public static void setLegendary(boolean value) {
        LEGENDARY_OVERRIDE.set(value);
    }

    static void resetSession() {
        LEGENDARY_OVERRIDE.remove();
    }

    /** The tier a world at this Minecraft difficulty plays at. Peaceful is never lifted. */
    public static HaloDifficulty of(Difficulty minecraft, boolean legendaryToggle) {
        if (minecraft == null) return NORMAL;
        return switch (minecraft) {
            case PEACEFUL, EASY -> EASY;
            case NORMAL -> legendaryToggle ? LEGENDARY : NORMAL;
            case HARD -> legendaryToggle ? LEGENDARY : HEROIC;
        };
    }

    public static HaloDifficulty current(Difficulty minecraft) {
        return of(minecraft, legendaryEnabled());
    }

    /**
     * What a blow of one of Halo's creatures comes to. Against players the level counts; among themselves
     * they do less than their files say, or a fight would be over before anybody could join it.
     */
    public static float scaled(ServerLevel level, Entity attacker, Entity victim, float mcDamage) {
        if (mcDamage <= 0f || !(attacker instanceof HaloMobEntity mob) || attacker instanceof Rival r && r.match() != null) {
            return mcDamage; // in a match everybody hits as hard as everybody else
        }
        if (victim instanceof ServerPlayer) {
            return mcDamage * current(level.getDifficulty()).damage;
        }
        if (victim instanceof HaloMobEntity) {
            var rules = Minds.get().rules;
            float share = mob.getVehicle() == null ? rules.aiInfantryOnAiWeaponDamageScale() : rules.aiVehicleOnAiWeaponDamageScale();
            return share > 0f ? mcDamage * share : mcDamage;
        }
        return mcDamage;
    }
}
