package dev.halo3mc.client;

import dev.halo3mc.entity.HaloEntities;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * Registers the client renderers for the full Halo 3 roster, the 5 vehicles and the Halo
 * projectiles. Both maps come from {@code HaloEntities}, so a combatant added to the roster is
 * drawn by {@link HaloMobRenderer} without touching this file.
 */
public final class HaloEntityRenderers {
    private HaloEntityRenderers() {}

    private static <T extends Entity> void bind(EntityType<? extends T> type, EntityRendererProvider<T> provider) {
        // BuiltInClientRegistries.ENTITY_RENDERER rejects duplicate provider instances (e.g. non-capturing lambdas reused across a loop).
        EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, type, new EntityRendererProvider<T>() {
            @Override
            public net.minecraft.client.renderer.entity.EntityRenderer<T, ?> create(Context context) {
                return provider.create(context);
            }
        });
    }

    public static void register() {
        for (var type : HaloEntities.mobs().values()) {
            bind(type, HaloMobRenderer::new);
        }
        bind(HaloEntities.SCARAB_HELM, net.minecraft.client.renderer.entity.NoopRenderer::new);
        for (var type : HaloEntities.vehicles().values()) {
            bind(type, HaloVehicleRenderer::new);
        }

        bind(HaloEntities.GROUND_WEAPON, HaloGroundWeaponRenderer::new);
        bind(HaloEntities.GEAR, HaloGearRenderer::new);
        bind(HaloEntities.PROP, dev.halo3mc.client.map.HaloPropRenderer::new);
        bind(HaloEntities.POD, dev.halo3mc.client.map.HaloPropRenderer::new);
        for (var type : HaloEntities.dropships().values()) {
            bind(type, HaloVehicleRenderer::new);
        }
        bind(HaloEntities.SCARAB, HaloScarabRenderer::new);
        bind(HaloEntities.CORPSE, HaloCorpseRenderer::new);
        bind(HaloEntities.RIVAL, HaloMobRenderer::new);
    }
}
