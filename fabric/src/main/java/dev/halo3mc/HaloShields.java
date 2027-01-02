package dev.halo3mc;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Vigour;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** The shield each player on this server has, in Halo's points, and how it comes back. */
public final class HaloShields {
    public static final class State {
        public float shield;
        /** Ticks until it starts to come back. */
        public int rest;
        /** Whether everybody has heard it come back since. */
        private boolean told;
        /** Ticks since something last hit him. */
        private int quiet;
        private Impact impact;
        /** How many times the usual shield he has just now, and how many times as fast it comes back. */
        private float times = 1.0f;
        private float quick = 1.0f;

        public State(float maxShield) {
            shield = maxShield;
        }
    }

    /** What everybody's game knows of a player's shield: how much of the usual it has, over 1 when it is stronger. */
    private static final class Seen {
        static final AttachmentType<Float> SHIELD = AttachmentRegistry.<Float>builder().syncWith(ByteBufCodecs.FLOAT, AttachmentSyncPredicate.all())
                .buildAndRegister(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "shield"));

        static void init() {
        }
    }

    /** How much shield a player is seen to have, 1 for all of it; for either side. */
    public static float seen(Player player) {
        Float f = player.getAttached(Seen.SHIELD);
        return f == null ? 1.0f : f;
    }

    // All pool access (damage, commands, equipment, server tick) is on the owning
    // server thread. A client never reads this map; it receives ShieldSyncPayload.
    // It stays through death, travel and reconnecting; a new server starts fresh.
    private static final ThreadLocal<Map<UUID, State>> STATES = ThreadLocal.withInitial(HashMap::new);

    private HaloShields() {}

    /**
     * One Halo shield absorb: what the pool still holds, and what reached health.
     *
     * @param shieldLeft   Halo points left in the pool after the hit
     * @param healthDamage damage that got through, in <b>Minecraft</b> HP
     */
    public record Absorb(float shieldLeft, float healthDamage) {
    }

    /** Takes damage out of a shield, point for point. Only what the shield could not pay goes on to the body. */
    public static Absorb absorbPool(float shieldLeft, float mcDamage) {
        float scaled = Math.max(0f, mcDamage);
        if (scaled <= 0f) {
            return new Absorb(Math.max(0f, shieldLeft), 0f);
        }
        float haloDamage = scaled / Arms.HEALTH;
        if (shieldLeft <= 0f) {
            return new Absorb(0f, scaled);
        }
        if (shieldLeft >= haloDamage) {
            return new Absorb(shieldLeft - haloDamage, 0f);
        }
        return new Absorb(0f, (haloDamage - shieldLeft) * Arms.HEALTH);
    }

    public static State getOrCreate(UUID id) {
        return STATES.get().computeIfAbsent(id, k -> new State(Vigour.player().shield()));
    }

    public static void clear(UUID id) {
        STATES.get().remove(id);
    }

    public static void clearAll() {
        STATES.remove();
    }

    static void clearImpact(UUID id) {
        State state = STATES.get().get(id);
        if (state != null) state.impact = null;
    }

    private static final java.util.Map<UUID, Long> LAST_ELITE_PAIN_TICK =
            new java.util.concurrent.ConcurrentHashMap<>();

    static void registerServerEvents() {
        Seen.init();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTING
                .register(server -> clearAll());
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED
                .register(server -> clearAll());
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.LEAVE.register(p -> clearImpact(p.getUUID()));
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN
                .register((handler, sender, server) -> syncBody(handler.player));
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE
                .register((entity, source, baseAmount, damageTaken, blocked) -> {
                    if (entity instanceof ServerPlayer player
                            && damageTaken > 0f && HaloSpartanMode.isElite(player)) {
                        long now = player.level().getGameTime();
                        long prev = LAST_ELITE_PAIN_TICK.getOrDefault(player.getUUID(), Long.MIN_VALUE);
                        if (prev == Long.MIN_VALUE || now - prev >= 20L || now < prev) {
                            LAST_ELITE_PAIN_TICK.put(player.getUUID(), now);
                            dev.halo3mc.mind.Speech.cry(player, voice(player), damageTaken > 5f ? "pain_mjr" : "pain_mdm");
                        }
                    }
                });
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH
                .register((entity, source) -> {
                    if (entity instanceof ServerPlayer player) {
                        clearImpact(player.getUUID());
                        LAST_ELITE_PAIN_TICK.remove(player.getUUID());
                        if (HaloSpartanMode.isElite(player)) {
                            dev.halo3mc.mind.Speech.cry(player, voice(player), "dth");
                        }
                    }
                });
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN
                .register((oldPlayer, player, alive) -> syncBody(player));
        net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL
                .register((player, origin, destination) -> syncBody(player));
    }

    private static String voice(ServerPlayer player) {
        return HaloSpartanMode.who(player) == HaloSpartanMode.Appearance.ARBITER ? "arbiter" : "elite1";
    }

    private static void syncBody(ServerPlayer player) {
        clearImpact(player.getUUID());
        ServerPlayNetworking.send(player,
                new HaloNetworking.ShieldSyncPayload(raw(player.getUUID()),
                        Vigour.player().shield(), -1, 0, 0, 0));
    }

    /** All the shield somebody can have by himself. */
    public static float full(UUID id) {
        return Vigour.player().shield() * getOrCreate(id).times;
    }

    /** A match has somebody be stronger or weaker than he is, or heal faster. */
    public static void tune(UUID id, float times, float quick) {
        State s = getOrCreate(id);
        s.quick = quick;
        s.times = times;
    }

    public static void fill(UUID id) {
        State s = getOrCreate(id);
        s.shield = full(id);
        s.rest = 0;
    }

    /** It has been hit: it waits a while before it comes back. */
    private static void rest(State s) {
        s.rest = Math.round(Vigour.player().shieldAfter() * 20.0f);
        s.told = false;
    }

    public static void setShield(UUID id, float value) {
        State s = getOrCreate(id);
        float max = full(id);
        // One that is over its full strength loses that first; nothing here brings it there.
        s.shield = Math.max(0f, Math.min(Math.max(max, s.shield), value));
        if (s.shield < max) {
            rest(s);
        }
    }

    /** Lifts a shield over its full strength. */
    public static void over(UUID id, float value) {
        getOrCreate(id).shield = value;
    }

    /** The impact that last drained a player's shield: direct attacker id (-1 = environmental) + point. */
    public record Impact(int attackerId, double x, double y, double z) {
    }

    /**
     * Records the damage source that hit a player, so the next shield sync carries it to the
     * client's hit reaction. {@code attackerId == -1} marks environmental damage (fall, fire, ...),
     * which the client must not read as a directional hit.
     */
    public static void recordImpact(UUID id, int attackerId, double x, double y, double z) {
        State s = getOrCreate(id);
        s.impact = new Impact(attackerId, x, y, z);
        s.quiet = 0;
    }

    /**
     * Absorb incoming Minecraft damage into the shield pool (converted at 45 Halo pts = 20 MC HP).
     * Returns leftover Minecraft damage that the mixin lets through to body health. When the
     * shield absorbs the whole hit the mixin cancels the damage entirely.
     */
    public static float absorbMinecraftDamage(UUID id, float mcDamage) {
        if (mcDamage <= 0f) return 0f;
        State s = getOrCreate(id);
        rest(s);
        Absorb absorbed = absorbPool(s.shield, mcDamage);
        s.shield = absorbed.shieldLeft();
        return absorbed.healthDamage();
    }

    /** One tick next to a regenerator: the shield comes back at once and at its own pace, whatever hits it. */
    public static void mend(UUID id) {
        State s = getOrCreate(id);
        s.rest = 0;
    }

    /** Takes points out of a shield that one of Halo's own blows asked for. */
    public static void pay(UUID id, float points) {
        if (points > 0f) {
            State s = getOrCreate(id);
            setShield(id, s.shield - points);
        }
    }

    /** One tick of a shield nobody hits. */
    public static void tick(UUID id) {
        State s = getOrCreate(id);
        s.quiet++;
        if (s.rest > 0) {
            s.rest--;
            return;
        }
        float full = full(id);
        if (s.shield < full) {
            s.shield = Math.min(full, s.shield + Vigour.player().shieldGain() * s.quick / 20.0f);
        }
    }

    /** One tick of everything that comes back to a player, and what everybody hears and sees of it. */
    static void tick(ServerPlayer player) {
        State s = getOrCreate(player.getUUID());
        float before = s.shield;
        if (!dev.halo3mc.combat.Skulls.on(player.level(), dev.halo3mc.combat.Skulls.Skull.BLACK_EYE)) {
            tick(player.getUUID());
        }
        if (s.shield > before && !s.told) {
            s.told = true;
            Arms.Body body = Bodies.of(player);
            if (body != null) {
                Shots.of(player.level()).wear(body.shieldBack, player, "", null);
            }
        }
        // The body of a Spartan mends as well, once he has been left alone for a good while.
        Vigour v = Vigour.player();
        if (v.bodySeconds() > 0.0f && s.quiet > v.bodyAfter() * 20.0f && player.isAlive() && player.getHealth() < player.getMaxHealth()
                && HaloSpartanMode.isOn(player)) {
            player.heal(player.getMaxHealth() / v.bodySeconds() / 20.0f);
        }
        float now = Math.round(s.shield / Math.max(v.shield(), 1.0f) * 200.0f) / 200.0f;
        if (now != seen(player)) {
            player.setAttached(Seen.SHIELD, now);
        }
        if (player.tickCount % 10 == 0) {
            Impact hit = s.impact;
            ServerPlayNetworking.send(player, new HaloNetworking.ShieldSyncPayload(s.shield, v.shield(),
                    hit == null ? -1 : hit.attackerId(), hit == null ? 0.0 : hit.x(), hit == null ? 0.0 : hit.y(), hit == null ? 0.0 : hit.z()));
        }
    }

    public static float raw(UUID id) {
        return getOrCreate(id).shield;
    }

    public static float fraction(UUID id) {
        float max = full(id);
        if (max <= 0f) return 0f;
        return Math.max(0f, Math.min(1f, getOrCreate(id).shield / max));
    }
}
