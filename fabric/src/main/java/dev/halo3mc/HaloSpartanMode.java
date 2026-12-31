package dev.halo3mc;

import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Spartan mode: everybody is Master Chief until he chooses otherwise (3D first/third-person body), also in the world of a
 * friend. He jumps like a Spartan and is immune to fall damage in Mjolnir armour.
 *
 * <p>Server-authoritative with one boolean per player (default ON), synced to the client through
 * {@link HaloNetworking.SpartanModePayload}. Physics is two things only: the jump-strength
 * attribute (vanilla {@code 0.42} -> ~1.25 blocks, {@code 0.56} -> ~2 blocks) and cancelling raw
 * fall damage. Shielding stays untouched, so a fall still drains the shield when the player turns
 * Spartan mode off.
 *
 * <p>An explicit choice belongs to the player save. Absent choices follow the local server's
 * setting. Even in singleplayer, rendering uses only the active connection's mirror.
 */
public final class HaloSpartanMode {
    /** Whose body a player has, and whose arms he sees before him. */
    public enum Appearance {
        SPARTAN("masterchief", "masterchief_fp"), ELITE("player_elite", "player_elite_fp"), ARBITER("arbiter", "dervish_fp");

        static final com.mojang.serialization.Codec<Appearance> CODEC = com.mojang.serialization.Codec.withAlternative(
                com.mojang.serialization.Codec.STRING.xmap(Appearance::valueOf, Appearance::name),
                // How it was kept while there were only two.
                com.mojang.serialization.Codec.BOOL.xmap(elite -> elite ? ELITE : SPARTAN, Appearance::elite));

        private final String model, arms;

        Appearance(String model, String arms) {
            this.model = model;
            this.arms = arms;
        }

        public String model() {
            return model;
        }

        public String arms() {
            return arms;
        }

        /** For commands. */
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        public String title() {
            return this == SPARTAN ? "Spartan" : this == ELITE ? "Elite" : "The Arbiter";
        }

        /** Of the Elites' kind, with their hands, their visor and their voice. */
        public boolean elite() {
            return this != SPARTAN;
        }
    }

    private static Map<UUID, Boolean> CLIENT = new ConcurrentHashMap<>();
    private static Map<UUID, Appearance> APPEARANCE = new ConcurrentHashMap<>();
    /** What was last told about everybody. */
    private static final Map<UUID, Appearance> TOLD = new java.util.HashMap<>();
    private static final Identifier STRIDE = Identifier.fromNamespaceAndPath("halo3mc", "spartan_stride");
    /** What earlier versions left on saved players. */
    private static final Identifier[] OLD = {Identifier.fromNamespaceAndPath("halo3mc", "spartan_jump"),
        Identifier.fromNamespaceAndPath("halo3mc", "spartan_speed"), Identifier.fromNamespaceAndPath("halo3mc", "spartan_gravity")};
    /** A Spartan runs up single blocks: vanilla's 0.6 and this. */
    private static final double TALLER = 0.45;

    // Initialize with the mod, not during an engine-less attribute test.
    private static final class Preference {
        static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Boolean> TYPE =
                net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry.<Boolean>builder()
                        .persistent(com.mojang.serialization.Codec.BOOL).copyOnDeath()
                        .buildAndRegister(Identifier.fromNamespaceAndPath("halo3mc", "spartan_preference"));
        static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Appearance> WHO =
                net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry.<Appearance>builder()
                        .persistent(Appearance.CODEC).copyOnDeath()
                        .buildAndRegister(Identifier.fromNamespaceAndPath("halo3mc", "elite_appearance"));
    }

    private HaloSpartanMode() {
    }

    /** Client render state only. Server code must pass the actual player. */
    public static boolean isOn(UUID id) {
        return CLIENT.getOrDefault(id, Boolean.TRUE);
    }

    public static boolean isOn(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            if (dev.halo3mc.match.Matches.plays(serverPlayer)) return true;
            return effective(serverPlayer.getAttached(Preference.TYPE), HaloSettings.spartan());
        }
        return player != null && isOn(player.getUUID());
    }

    static boolean effective(Boolean preference, boolean serverDefault) {
        return preference != null ? preference : serverDefault;
    }

    /** Client-side copy of the authoritative flag (called from the payload receiver). */
    public static void setOnClient(UUID id, boolean on) {
        CLIENT.put(id, on);
    }

    public static void setAppearanceClient(UUID id, Appearance who) {
        APPEARANCE.put(id, who);
    }

    public static Appearance appearanceClient(UUID id) {
        return APPEARANCE.getOrDefault(id, Appearance.SPARTAN);
    }

    /**
     * Who somebody is: what he chose, or else the Chief, however many of him there are. In the campaign the Arbiter is somebody the
     * story needs, so nobody plays him there. In a match everybody is one of many.
     */
    public static Appearance who(Player player) {
        if (!(player instanceof ServerPlayer p)) {
            return player == null ? Appearance.SPARTAN : appearanceClient(player.getUUID());
        }
        Appearance chosen = p.getAttached(Preference.WHO);
        if (dev.halo3mc.match.Matches.plays(p)) {
            return chosen != null && chosen.elite() ? Appearance.ELITE : Appearance.SPARTAN;
        }
        return chosen == null || chosen == Appearance.ARBITER && dev.halo3mc.story.Campaign.active(p.level().getServer()) ? Appearance.SPARTAN : chosen;
    }

    public static boolean isElite(Player player) {
        return who(player).elite();
    }

    public static void choose(ServerPlayer player, Appearance who) {
        player.setAttached(Preference.WHO, who);
        syncAppearance(player);
    }

    private static void sendAppearance(ServerPlayer viewer, ServerPlayer owner) {
        if (ServerPlayNetworking.canSend(viewer, HaloNetworking.AppearancePayload.TYPE)) {
            ServerPlayNetworking.send(viewer, new HaloNetworking.AppearancePayload(owner.getUUID(), who(owner)));
        }
    }

    private static void syncAppearance(ServerPlayer player) {
        TOLD.put(player.getUUID(), who(player));
        for (var viewer : player.level().getServer().getPlayerList().getPlayers()) sendAppearance(viewer, player);
    }

    /** Server-side toggle: stores, applies the attributes and syncs to the owning client. */
    public static void setOnServer(ServerPlayer player, boolean on) {
        player.setAttached(Preference.TYPE, on);
        apply(player);
        sync(player);
    }

    /** Tells a (re)spawned player's body which way it moves; the running itself is {@code HaloChiefMovement}. */
    public static void apply(ServerPlayer player) {
        for (var attribute : java.util.List.of(Attributes.JUMP_STRENGTH, Attributes.MOVEMENT_SPEED, Attributes.GRAVITY)) {
            AttributeInstance a = player.getAttribute(attribute);
            for (Identifier old : OLD) {
                if (a != null) {
                    a.removeModifier(old);
                }
            }
        }
        // Saves from before those were modifiers have the old numbers as their own.
        restore(player.getAttribute(Attributes.JUMP_STRENGTH), 0.56f, 0.42f);
        restore(player.getAttribute(Attributes.MOVEMENT_SPEED), 0.115f, 0.1f);
        restore(player.getAttribute(Attributes.GRAVITY), 0.062f, 0.08f);
        stride(player.getAttribute(Attributes.STEP_HEIGHT), isOn(player));
    }

    static void restore(AttributeInstance attribute, float old, float vanilla) {
        if (attribute != null && attribute.getBaseValue() == (double) old) {
            attribute.setBaseValue(vanilla);
        }
    }

    static void stride(AttributeInstance step, boolean on) {
        if (step == null) {
            return;
        }
        if (on) {
            step.addOrUpdateTransientModifier(new AttributeModifier(STRIDE, TALLER, AttributeModifier.Operation.ADD_VALUE));
        } else {
            step.removeModifier(STRIDE);
        }
    }

    public static void sync(ServerPlayer player) {
        var payload = new HaloNetworking.SpartanModePayload(player.getUUID(), isOn(player));
        for (var viewer : player.level().getServer().getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(viewer, payload);
            sendAppearance(viewer, player);
        }
    }

    /**
     * Server start hook: join/respawn sync. Fall-damage immunity itself lives in
     * {@code PlayerShieldOverflowMixin} (checked before shield absorption, so the shield is
     * never drained by a Spartan fall either).
     */
    public static void registerServerEvents() {
        var preference = Preference.TYPE;
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            apply(handler.player);
            sync(handler.player);
            for (var other : server.getPlayerList().getPlayers()) {
                if (other != handler.player) {
                    ServerPlayNetworking.send(handler.player,
                            new HaloNetworking.SpartanModePayload(other.getUUID(), isOn(other)));
                    sendAppearance(handler.player, other);
                }
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            apply(newPlayer);
            sync(newPlayer);
        });
        // The integrated setup screen can change the default on the render thread.
        // Apply it on the server thread, and only to players who inherit it.
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            // A match, a new Chief.
            for (var player : server.getPlayerList().getPlayers()) {
                if (who(player) != TOLD.get(player.getUUID())) syncAppearance(player);
            }
            boolean current = HaloSettings.spartan();
            if (current == LAST_DEFAULT.get()) return;
            LAST_DEFAULT.set(current);
            for (var player : server.getPlayerList().getPlayers()) {
                if (!player.hasAttached(preference)) {
                    apply(player);
                    sync(player);
                }
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED
                .register(server -> {
                    LAST_DEFAULT.remove();
                    TOLD.clear();
                });
    }

    private static final ThreadLocal<Boolean> LAST_DEFAULT = ThreadLocal.withInitial(() -> true);

    public static void clearClient() {
        CLIENT.clear();
        APPEARANCE.clear();
    }

    /** Human-readable status for the command. */
    public static String describe(ServerPlayer player) {
        boolean on = isOn(player);
        return "spartan=" + (on ? "on" : "off")
                + (on ? " (Master Chief body, jump ~2 blocks, fall damage immune)"
                       : " (vanilla Steve, vanilla jump, fall damage applies)");
    }
}
