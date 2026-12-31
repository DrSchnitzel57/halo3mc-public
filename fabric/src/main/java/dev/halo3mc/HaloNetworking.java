package dev.halo3mc;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionfc;
import org.joml.Vector3fc;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** What the server and its players tell each other about bodies, machines and settings. */
public final class HaloNetworking {
    public static final Identifier CHANNEL_SHIELD = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "shield_sync");
    public static final Identifier CHANNEL_SPARTAN = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "spartan_mode");
    private static final Identifier CHANNEL_APPEARANCE = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "appearance");
    public static final Identifier CHANNEL_VEHICLE_ACTION =
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "vehicle_action");
    public static final Identifier CHANNEL_SETTINGS = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "settings");

    /** Server -> client: where every part of a Scarab was at a tick. */
    public record ScarabStancePayload(int entityId, long tick, dev.halo3mc.scarab.ScarabStance stance)
            implements CustomPacketPayload {
        public static final Type<ScarabStancePayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "scarab_stance"));
        public static final StreamCodec<ByteBuf, ScarabStancePayload> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeInt(p.entityId);
            buf.writeLong(p.tick);
            p.stance.write(buf);
        }, buf -> new ScarabStancePayload(buf.readInt(), buf.readLong(), new dev.halo3mc.scarab.ScarabStance().read(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Server -> client: authoritative player shield points for the HUD, plus the impact that last
     * drained them (direct attacker entity id and impact position) so the Chief's hit reaction can
     * face the real source. {@code attackerId == -1} means no direct attacker (environmental: fall,
     * fire, drowning, ...), which must not drive a directional flinch.
     */
    public record ShieldSyncPayload(float shield, float maxShield,
                                    int attackerId, double impactX, double impactY, double impactZ)
            implements CustomPacketPayload {
        public static final Type<ShieldSyncPayload> TYPE = new Type<>(CHANNEL_SHIELD);
        public static final StreamCodec<ByteBuf, ShieldSyncPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, ShieldSyncPayload::shield,
                ByteBufCodecs.FLOAT, ShieldSyncPayload::maxShield,
                ByteBufCodecs.VAR_INT, ShieldSyncPayload::attackerId,
                ByteBufCodecs.DOUBLE, ShieldSyncPayload::impactX,
                ByteBufCodecs.DOUBLE, ShieldSyncPayload::impactY,
                ByteBufCodecs.DOUBLE, ShieldSyncPayload::impactZ,
                ShieldSyncPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: whose body a player has. */
    public record AppearancePayload(java.util.UUID player, HaloSpartanMode.Appearance who) implements CustomPacketPayload {
        public static final Type<AppearancePayload> TYPE = new Type<>(CHANNEL_APPEARANCE);
        public static final StreamCodec<ByteBuf, AppearancePayload> CODEC = StreamCodec.composite(
                net.minecraft.core.UUIDUtil.STREAM_CODEC, AppearancePayload::player,
                ByteBufCodecs.idMapper(i -> HaloSpartanMode.Appearance.values()[Math.floorMod(i, HaloSpartanMode.Appearance.values().length)], Enum::ordinal),
                AppearancePayload::who,
                AppearancePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Server -> client: the player's Spartan-mode flag (default ON). */
    public record SpartanModePayload(java.util.UUID player, boolean on) implements CustomPacketPayload {
        public static final Type<SpartanModePayload> TYPE = new Type<>(CHANNEL_SPARTAN);
        public static final StreamCodec<ByteBuf, SpartanModePayload> CODEC = StreamCodec.composite(
                net.minecraft.core.UUIDUtil.STREAM_CODEC, SpartanModePayload::player,
                ByteBufCodecs.BOOL, SpartanModePayload::on,
                SpartanModePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * To the server, once a tick: what somebody aboard a machine does with his hands.
     *
     * @param turn  -1 to 1, right is positive; 0 has the machine turn to where he looks
     * @param slide the same, for what goes sideways instead
     * @param second whether he holds the other trigger
     * @param yaw   where he looks, and {@code pitch} how far down: that is where most machines go
     * @param aim   what lies under his crosshair, which hangs above and behind the machine; zero while he aims at nothing
     */
    public record HelmPayload(int entityId, float gas, float turn, float slide, boolean brake, boolean boost, boolean firing, boolean second,
                              float yaw, float pitch, Vec3 aim) implements CustomPacketPayload {
        public static final Type<HelmPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "helm"));
        public static final StreamCodec<ByteBuf, HelmPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, HelmPayload::entityId,
                ByteBufCodecs.FLOAT, HelmPayload::gas,
                ByteBufCodecs.FLOAT, HelmPayload::turn,
                ByteBufCodecs.FLOAT, HelmPayload::slide,
                ByteBufCodecs.BOOL, HelmPayload::brake,
                ByteBufCodecs.BOOL, HelmPayload::boost,
                ByteBufCodecs.BOOL, HelmPayload::firing,
                ByteBufCodecs.BOOL, HelmPayload::second,
                ByteBufCodecs.FLOAT, HelmPayload::yaw,
                ByteBufCodecs.FLOAT, HelmPayload::pitch,
                Vec3.STREAM_CODEC, HelmPayload::aim,
                HelmPayload::new);

        public HelmPayload(int entityId, float gas, float turn, float slide, boolean brake, boolean boost, boolean firing, float yaw, float pitch, Vec3 aim) {
            this(entityId, gas, turn, slide, brake, boost, firing, false, yaw, pitch, aim);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** To everybody who has a machine in sight: where it was in a tick of the server's, how fast it goes (blocks a tick), how it leans and how far its wheels are turned. */
    public record VehiclePosePayload(int entityId, long tick, Vec3 at, Vector3fc speed, Quaternionfc turn, float wheels) implements CustomPacketPayload {
        public static final Type<VehiclePosePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "vehicle_pose"));
        public static final StreamCodec<ByteBuf, VehiclePosePayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, VehiclePosePayload::entityId,
                ByteBufCodecs.VAR_LONG, VehiclePosePayload::tick,
                Vec3.STREAM_CODEC, VehiclePosePayload::at,
                ByteBufCodecs.VECTOR3F, VehiclePosePayload::speed,
                ByteBufCodecs.QUATERNIONF, VehiclePosePayload::turn,
                ByteBufCodecs.FLOAT, VehiclePosePayload::wheels,
                VehiclePosePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** To the server: he pressed a key that means something to a machine, such as getting in. */
    public record VehicleActionPayload(String action, int entityId) implements CustomPacketPayload {
        public static final Type<VehicleActionPayload> TYPE = new Type<>(CHANNEL_VEHICLE_ACTION);
        public static final StreamCodec<ByteBuf, VehicleActionPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, VehicleActionPayload::action,
                ByteBufCodecs.VAR_INT, VehicleActionPayload::entityId,
                VehicleActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** To a player: how Halo and Minecraft mix on this server; {@code on} has a bit for each of the rules. */
    public record SettingsPayload(String destruction, int on) implements CustomPacketPayload {
        public static final Type<SettingsPayload> TYPE = new Type<>(CHANNEL_SETTINGS);
        public static final StreamCodec<ByteBuf, SettingsPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, SettingsPayload::destruction,
                ByteBufCodecs.VAR_INT, SettingsPayload::on,
                SettingsPayload::new);

        public boolean is(HaloSettings.Rule rule) {
            return (on >> rule.ordinal() & 1) != 0;
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registerCommon() {
        PayloadTypeRegistry.clientboundPlay().register(ShieldSyncPayload.TYPE, ShieldSyncPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(HelmPayload.TYPE, HelmPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(VehiclePosePayload.TYPE, VehiclePosePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SpartanModePayload.TYPE, SpartanModePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(AppearancePayload.TYPE, AppearancePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(VehicleActionPayload.TYPE, VehicleActionPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SettingsPayload.TYPE, SettingsPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ScarabStancePayload.TYPE, ScarabStancePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(HelmPayload.TYPE, (payload, context) ->
                dev.halo3mc.vehicle.HaloVehicleEntity.heed(context.player(), payload));

        ServerPlayNetworking.registerGlobalReceiver(VehicleActionPayload.TYPE, (payload, context) ->
                dev.halo3mc.vehicle.HaloVehicleEntity.handleVehicleAction(context.player(), payload));
    }

    /** Broadcast the current settings to everyone (single-player: back to the same client). */
    public static void syncSettings(ServerLevel level) {
        if (level == null) return;
        SettingsPayload payload = HaloSettings.payload();
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(player, payload);
        }
    }
}
