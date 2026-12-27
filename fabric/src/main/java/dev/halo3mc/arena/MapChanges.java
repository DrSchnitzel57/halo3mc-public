package dev.halo3mc.arena;

import com.mojang.serialization.Codec;
import dev.halo3mc.Halo3Mod;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.stream.LongStream;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Places of a map where something else is now than the map has there. */
final class MapChanges extends SavedData {
    private static final Codec<MapChanges> CODEC = Codec.LONG_STREAM.xmap(s -> new MapChanges(new LongOpenHashSet(s.toArray())), c -> {
        long[] all = c.touched.toLongArray();
        Arrays.sort(all);
        return LongStream.of(all);
    }).fieldOf("touched").codec();
    static final SavedDataType<MapChanges> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "map_changes"),
            () -> new MapChanges(new LongOpenHashSet()), CODEC, null);

    final LongOpenHashSet touched;

    private MapChanges(LongOpenHashSet touched) {
        this.touched = touched;
    }
}
