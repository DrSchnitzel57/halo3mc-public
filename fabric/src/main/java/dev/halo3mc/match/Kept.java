package dev.halo3mc.match;

import com.mojang.serialization.Codec;
import dev.halo3mc.Halo3Mod;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;

/**
 * What people left behind to play a match: their things, their health and where they stood. Kept with the world and
 * only thrown away once it has been given back, so nothing is lost whatever ends a match.
 */
final class Kept extends SavedData {
    private static final Codec<Kept> CODEC = Codec.unboundedMap(UUIDUtil.STRING_CODEC, CompoundTag.CODEC)
            .xmap(m -> new Kept(new HashMap<>(m)), k -> k.all).fieldOf("players").codec();
    private static final SavedDataType<Kept> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "match_kept"),
            () -> new Kept(new HashMap<>()), CODEC, null);

    private final Map<UUID, CompoundTag> all;

    private Kept(Map<UUID, CompoundTag> all) {
        this.all = all;
    }

    private static Kept of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static boolean has(ServerPlayer player) {
        return of(player.level().getServer()).all.containsKey(player.getUUID());
    }

    /** Puts away all somebody has. What is there already is older and the real thing, so it stays. */
    static void take(ServerPlayer player) {
        Kept kept = of(player.level().getServer());
        if (kept.all.containsKey(player.getUUID())) {
            return;
        }
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, player.registryAccess());
        player.getInventory().save(out.list("Inventory", ItemStackWithSlot.CODEC));
        out.putInt("Slot", player.getInventory().getSelectedSlot());
        out.putFloat("Health", player.getHealth());
        out.putFloat("Extra", player.getAbsorptionAmount());
        player.getFoodData().addAdditionalSaveData(out);
        out.putInt("Level", player.experienceLevel);
        out.putInt("Total", player.totalExperience);
        out.putFloat("Progress", player.experienceProgress);
        out.putString("Mode", player.gameMode().getName());
        var effects = out.list("Effects", MobEffectInstance.CODEC);
        player.getActiveEffects().forEach(effects::add);
        ServerLevel level = player.level();
        out.putString("World", level.dimension().identifier().toString());
        out.putDouble("X", player.getX());
        out.putDouble("Y", player.getY());
        out.putDouble("Z", player.getZ());
        out.putFloat("Yaw", player.getYRot());
        out.putFloat("Pitch", player.getXRot());
        kept.all.put(player.getUUID(), out.buildResult());
        kept.setDirty();
    }

    /**
     * Gives everything back and takes him to where he was.
     *
     * @return false when nothing was kept
     */
    static boolean give(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        Kept kept = of(server);
        CompoundTag tag = kept.all.get(player.getUUID());
        if (tag == null) {
            return false;
        }
        ValueInput in = TagValueInput.create(ProblemReporter.DISCARDING, player.registryAccess(), tag);
        player.closeContainer();
        player.stopRiding();
        player.setGameMode(GameType.byName(in.getStringOr("Mode", "survival")));
        player.getInventory().clearContent();
        player.getInventory().load(in.listOrEmpty("Inventory", ItemStackWithSlot.CODEC));
        player.getInventory().setSelectedSlot(Math.clamp(in.getIntOr("Slot", 0), 0, 8));
        player.removeAllEffects();
        in.listOrEmpty("Effects", MobEffectInstance.CODEC).forEach(player::addEffect);
        player.clearFire();
        player.resetFallDistance();
        player.setHealth(Math.max(1.0f, in.getFloatOr("Health", 20.0f)));
        player.setAbsorptionAmount(in.getFloatOr("Extra", 0.0f));
        player.getFoodData().readAdditionalSaveData(in);
        player.experienceLevel = in.getIntOr("Level", 0);
        player.totalExperience = in.getIntOr("Total", 0);
        player.experienceProgress = in.getFloatOr("Progress", 0.0f);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(player.experienceProgress,
                player.totalExperience, player.experienceLevel));
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(in.getStringOr("World", "minecraft:overworld"))));
        if (level == null) {
            var at = server.overworld().getRespawnData().pos();
            player.teleportTo(server.overworld(), at.getX() + 0.5, at.getY() + 0.1, at.getZ() + 0.5, Set.of(), 0.0f, 0.0f, true);
        } else {
            player.teleportTo(level, in.getDoubleOr("X", 0.0), in.getDoubleOr("Y", 100.0), in.getDoubleOr("Z", 0.0), Set.of(),
                    in.getFloatOr("Yaw", 0.0f), in.getFloatOr("Pitch", 0.0f), true);
        }
        player.inventoryMenu.broadcastFullState();
        kept.all.remove(player.getUUID());
        kept.setDirty();
        return true;
    }
}
