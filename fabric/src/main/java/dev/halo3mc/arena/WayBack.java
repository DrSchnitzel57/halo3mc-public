package dev.halo3mc.arena;

import com.mojang.serialization.Codec;
import dev.halo3mc.Halo3Mod;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Where everybody was before he went to one of Halo's maps. Kept with the world, so nobody is stranded there. */
final class WayBack extends SavedData {
    private static final Codec<WayBack> CODEC = Codec.unboundedMap(UUIDUtil.STRING_CODEC, GlobalPos.CODEC)
            .xmap(m -> new WayBack(new HashMap<>(m)), w -> w.from).fieldOf("from").codec();
    static final SavedDataType<WayBack> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "way_back"),
            () -> new WayBack(new HashMap<>()), CODEC, null);

    final Map<UUID, GlobalPos> from;

    private WayBack(Map<UUID, GlobalPos> from) {
        this.from = from;
    }
}
