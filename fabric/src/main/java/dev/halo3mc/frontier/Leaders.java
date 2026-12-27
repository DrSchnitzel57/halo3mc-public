package dev.halo3mc.frontier;

import dev.halo3mc.arms.Trophies;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

/** Those among the Covenant whose names are known. Each holds a camp of his own, takes a great deal of killing, and has something nobody else has. */
final class Leaders {
    /**
     * One of them.
     *
     * @param who    what he is
     * @param gun    what he fights with
     * @param trophy what he leaves behind
     * @param tough  how much more he takes than others of his kind
     */
    record Leader(String name, String epithet, String who, String gun, String trophy, float tough) {
    }

    static final List<Leader> ALL = List.of(
            new Leader("Torvatus", "Hammer of the Pack", "brute_chieftain", "gravity_hammer", "warlords_maul", 2.6f),
            new Leader("Brakkus", "Breaker of Walls", "brute_chieftain", "fuel_rod_gun", "twin_thunder", 2.4f),
            new Leader("Haldorus", "The Storm", "brute_captain_ultra", "brute_shot", "hailstorm", 3.0f),
            new Leader("Vexinus", "Red Hand", "brute_captain_major", "needler", "red_tide", 3.2f),
            new Leader("Kelvarus", "Far-Sight", "jackal_sniper", "beam_rifle", "far_herald", 4.0f),
            new Leader("Mordacus", "The Unseen", "brute_stalker", "mauler", "cutthroat", 3.6f),
            new Leader("Orrivar", "Ember of the Ninth", "brute_captain_ultra", "plasma_rifle", "stormcaller", 3.0f),
            new Leader("Grakkon", "Little King", "grunt_ultra", "fuel_rod_gun", "sunfall", 6.0f),
            new Leader("Karthar", "Collector of Helmets", "brute_captain_major", "spiker", "oathkeeper", 3.2f),
            new Leader("Dravokus", "The Gate", "brute_bodyguard", "mauler", "last_word", 3.6f),
            new Leader("Ishkar", "Long Shadow", "jackal_sniper", "beam_rifle", "long_dark", 4.0f),
            new Leader("Sorvagus", "Oathbreaker", "brute_captain_ultra", "carbine", "long_watch", 3.0f));

    private Leaders() {
    }

    /** Which of them holds a place, or -1. */
    static int at(Kind kind, RandomSource random) {
        float share = switch (kind) {
            case BATTERY -> 1.0f;
            case CAMP, LOOKOUT -> 0.24f;
            default -> 0.0f;
        };
        int who = random.nextInt(ALL.size());
        return random.nextFloat() < share ? who : -1;
    }

    static Leader of(Site s) {
        return s.boss < 0 || s.boss >= ALL.size() ? null : ALL.get(s.boss);
    }

    /** Has him stand in his camp. */
    static HaloMobEntity set(ServerLevel level, Site s) {
        Leader l = of(s);
        for (int i = 0; i < 6; i++) {
            double a = level.getRandom().nextDouble() * Math.PI * 2.0, far = 4.0 + i;
            HaloMobEntity mob = Squads.set(level, new Squads.Post(l.who, "", new Vec3(Math.cos(a) * far, 0.0, Math.sin(a) * far), (float) Math.toDegrees(a) - 90.0f), s.at(), 0);
            if (mob == null) {
                continue;
            }
            mob.wield(l.gun);
            mob.setCustomName(Component.literal(l.name));
            mob.setCustomNameVisible(false);
            var life = mob.getAttribute(Attributes.MAX_HEALTH);
            life.setBaseValue(life.getBaseValue() * l.tough);
            mob.setHealth(mob.getMaxHealth());
            return mob;
        }
        return null;
    }

    /** Tells whoever is near how he stands. */
    static void watch(ServerLevel level, Site s, List<ServerPlayer> all) {
        Leader l = of(s);
        if (l == null || s.bossId == null || !(level.getEntity(s.bossId) instanceof HaloMobEntity mob) || !mob.isAlive()) {
            return;
        }
        for (ServerPlayer p : all) {
            double far = p.distanceTo(mob);
            boolean fights = mob.getTarget() == p || p.getLastHurtMob() == mob;
            if (far < 40.0 || fights && far < 90.0) {
                FrontierNet.foe(p, l.name, l.epithet, mob.getHealth() / mob.getMaxHealth(), mob.hasShield() ? mob.shieldFraction() : -1.0f);
            }
        }
    }

    /** He is dead: what he had is anybody's, and those who were there have seen it. */
    static void falls(ServerLevel level, Site s, HaloMobEntity mob) {
        Leader l = of(s);
        s.bossId = null;
        s.boss = -1;
        var stack = l == null ? net.minecraft.world.item.ItemStack.EMPTY : Trophies.stack(l.trophy);
        if (!stack.isEmpty()) {
            HaloGroundWeaponEntity gun = HaloGroundWeaponEntity.create(level, mob.getX(), mob.getY() + 0.9, mob.getZ(), stack, HaloGroundWeaponEntity.MODE_LOOT, null, mob.getYRot());
            gun.setDeltaMovement((level.getRandom().nextDouble() - 0.5) * 0.12, 0.24, (level.getRandom().nextDouble() - 0.5) * 0.12);
            gun.setGlowingTag(true);
            level.addFreshEntity(gun);
        }
        for (ServerPlayer p : level.players()) {
            if (l != null && p.distanceTo(mob) < 120.0) {
                FrontierNet.leader(p, "leader_down", l, stack.isEmpty() ? "" : stack.getHoverName().getString());
            }
        }
    }
}
