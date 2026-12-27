package dev.halo3mc;

import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Worlds that were played with an older halo3mc open as they always did, though some of what it had is gone. */
public final class OldWorlds {
    /** Creatures and things of older versions; what is left of them is swept away when it loads. */
    static final List<String> ENTITIES = List.of("halo_grenade", "halo_projectile", "halo_tracer", "match_bot", "ragdoll", "scarab_host", "scarab_part");
    static final List<String> BLOCKS = List.of("relay", "map_piece");
    static final List<String> BLOCK_ENTITIES = List.of("relay_marker");

    private OldWorlds() {
    }

    static void register() {
        ENTITIES.forEach(id -> becomes(BuiltInRegistries.ENTITY_TYPE, id, ours("corpse")));
        BLOCKS.forEach(id -> becomes(BuiltInRegistries.BLOCK, id, Identifier.withDefaultNamespace("air")));
        BLOCK_ENTITIES.forEach(id -> becomes(BuiltInRegistries.BLOCK_ENTITY_TYPE, id, Identifier.withDefaultNamespace("sign")));
    }

    private static Identifier ours(String id) {
        return Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, id);
    }

    private static void becomes(Registry<?> registry, String id, Identifier now) {
        registry.addAlias(ours(id), now);
    }
}
