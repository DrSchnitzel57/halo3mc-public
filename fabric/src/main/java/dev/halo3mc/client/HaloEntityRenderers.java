package dev.halo3mc.client;

import dev.halo3mc.entity.HaloEntities;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

/**
 * Registers the client renderers for the full Halo 3 roster, the 5 vehicles and the Halo
 * projectiles. Both maps come from {@code HaloEntities}, so a combatant added to the roster is
 * drawn by {@link HaloMobRenderer} without touching this file.
 */
public final class HaloEntityRenderers {
    private HaloEntityRenderers() {}

    public static void register() {
        for (var type : HaloEntities.mobs().values()) {
            EntityRendererRegistry.register(type, HaloMobRenderer::new);
        }
        EntityRendererRegistry.register(HaloEntities.SCARAB_HELM, net.minecraft.client.renderer.entity.NoopRenderer::new);
        for (var type : HaloEntities.vehicles().values()) {
            EntityRendererRegistry.register(type, HaloVehicleRenderer::new);
        }

        EntityRendererRegistry.register(HaloEntities.GROUND_WEAPON, HaloGroundWeaponRenderer::new);
        EntityRendererRegistry.register(HaloEntities.GEAR, HaloGearRenderer::new);
        EntityRendererRegistry.register(HaloEntities.PROP, dev.halo3mc.client.map.HaloPropRenderer::new);
        EntityRendererRegistry.register(HaloEntities.POD, dev.halo3mc.client.map.HaloPropRenderer::new);
        for (var type : HaloEntities.dropships().values()) {
            EntityRendererRegistry.register(type, HaloVehicleRenderer::new);
        }
        EntityRendererRegistry.register(HaloEntities.SCARAB, HaloScarabRenderer::new);
        EntityRendererRegistry.register(HaloEntities.CORPSE, HaloCorpseRenderer::new);
        EntityRendererRegistry.register(HaloEntities.RIVAL, HaloMobRenderer::new);
    }
}
