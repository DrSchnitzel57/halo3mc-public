package dev.halo3mc.combat;

import dev.halo3mc.HaloShields;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Halo 3's equipment: what happens when somebody uses a piece of it. Most of it is let go of and works where it lands
 * ({@link HaloGear}); active camouflage and invincibility work on whoever carries them.
 */
public final class HaloEquipment {
    /** All of it, in the order of the creative tab. */
    public static final List<String> IDS = List.of(
            "bubble_shield", "regenerator", "power_drainer", "trip_mine", "flare", "radar_jammer",
            "grav_lift", "deployable_cover", "auto_turret", "active_camo", "invincibility");

    private HaloEquipment() {
    }

    /** Whether it does its work on whoever uses it rather than where it lands. */
    public static boolean worn(String id) {
        return id.equals("active_camo") || id.equals("invincibility");
    }

    /** How long it lasts by its own files, seconds; 0 when they do not say. */
    public static float lasts(String id) {
        Arms.Body body = Arms.get().body((worn(id) ? "equipment_" : "gear_") + id);
        if (body == null) {
            return 0.0f;
        }
        var mine = body.gear.rows("proximity_mine");
        return worn(id) ? body.gear.number("duration") : mine.isEmpty() ? 0.0f : mine.getFirst().number("self_destruct_time");
    }

    /** Never let a cloak go on in the next world. */
    public static void onServerStopping() {
        CLOAKED.clear();
    }

    /** Uses one piece. Returns false when that could not be done, and then it is not used up. */
    public static boolean use(ServerLevel level, Player player, String id) {
        if (!IDS.contains(id)) {
            return false;
        }
        if (!worn(id)) {
            return HaloGear.toss(level, player, id) != null;
        }
        int ticks = Math.round(Math.max(1.0f, lasts(id)) * 20.0f);
        Arms.Body body = Arms.get().body("equipment_" + id);
        Vec3 at = player.position().add(0.0, player.getBbHeight() * 0.6, 0.0);
        if (id.equals("active_camo")) {
            player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, ticks, 0, false, false));
            CLOAKED.put(player.getUUID(), new Cover(level.getGameTime() + ticks, 0.0f, level.getGameTime()));
            Shots.of(level).heard(body == null ? "" : body.gear.path("activate_sound"), at);
            return true;
        }
        player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, ticks, 4, false, false));
        HaloShields.setShield(player.getUUID(), HaloShields.full(player.getUUID()));
        var mode = body == null ? List.<dev.halo3mc.arms.Row>of() : body.gear.rows("invincibility_mode");
        if (!mode.isEmpty()) {
            Shots.of(level).wear(mode.getFirst().path("activation_effect"), player, "", player);
            Shots.of(level).wear(mode.getFirst().path("attached_effect"), player, "", player);
        }
        return true;
    }

    public static void tick(MinecraftServer server) {
        expireCloaks(server);
    }

    /** A cloak that has run out makes its sound. */
    private static void expireCloaks(MinecraftServer server) {
        if (CLOAKED.isEmpty()) {
            return;
        }
        long now = server.overworld().getGameTime();
        for (Iterator<Map.Entry<UUID, Cover>> it = CLOAKED.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Cover> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            boolean stillHidden = player != null && player.hasEffect(MobEffects.INVISIBILITY);
            if (!cloakExpiryDue(now, entry.getValue().until, stillHidden)) {
                continue;
            }
            it.remove();
            if (!stillHidden && player != null) {
                uncovered(player);
            }
        }
    }

    /** Whether to forget a cloak: when its time is up and it is gone, or a moment later when something else still hides him. */
    public static boolean cloakExpiryDue(long now, long endsAt, boolean stillHidden) {
        if (now < endsAt) {
            return false;
        }
        return !stillHidden || now >= endsAt + CLOAK_SETTLE_TICKS;
    }

    /** For how many ticks more he may still be hidden. */
    public static final int CLOAK_SETTLE_TICKS = 4;

    static boolean turretHostile(LivingEntity entity, Player owner) {
        // Halo combatants are also Minecraft Monsters. Their faction must take precedence.
        if (entity instanceof HaloMobEntity mob) {
            return mob.mayTarget(owner);
        }
        return entity instanceof net.minecraft.world.entity.monster.Enemy;
    }

    /** Whom a gun that works by itself fires at, whether or not whoever put it there is about. */
    public static boolean turretHostileAuto(LivingEntity entity) {
        if (entity instanceof HaloMobEntity mob) {
            return mob.engagesPlayer();
        }
        return entity instanceof net.minecraft.world.entity.monster.Enemy;
    }

    // ------------------------------------------------------------------ cloak

    /** How much of a cloak comes back in a second. The files leave it to the game. */
    public static final float CLOAKS_IN = 0.5f;
    /** How much throwing something shows of somebody. */
    public static final float THROW_SHOWS = 0.5f;

    /** @param until when it runs out @param shown how much of him was seen @param at when that was so */
    private record Cover(long until, float shown, long at) {
        float shown(long now) {
            return Math.max(0.0f, shown - (now - at) / 20.0f * CLOAKS_IN);
        }
    }

    private static final Map<UUID, Cover> CLOAKED = new java.util.concurrent.ConcurrentHashMap<>();

    public static boolean isCloaked(Player player, long now) {
        Cover c = CLOAKED.get(player.getUUID());
        return c != null && c.until > now && player.hasEffect(MobEffects.INVISIBILITY);
    }

    /** How much of somebody under active camouflage is seen because he has fired: 0 nothing, 1 all of him. */
    public static float shown(Player player, long now) {
        Cover c = CLOAKED.get(player.getUUID());
        return c == null ? 0.0f : c.shown(now);
    }

    /** Every shot shows some of whoever fires it, as much as the gun's file says; that heals by itself. */
    public static void show(Player shooter, float much) {
        long now = shooter.level().getGameTime();
        CLOAKED.computeIfPresent(shooter.getUUID(), (id, c) -> new Cover(c.until, Math.min(1.0f, c.shown(now) + much), now));
    }

    private static void uncovered(Player player) {
        Arms.Body body = Arms.get().body("equipment_active_camo");
        if (player.level() instanceof ServerLevel level && body != null) {
            Shots.of(level).heard(body.gear.path("deactivate_sound"), player.position().add(0.0, 1.0, 0.0));
        }
    }
}
