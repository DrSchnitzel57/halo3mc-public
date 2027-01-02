package dev.halo3mc.client.render3d;

import dev.halo3mc.Halo3Mod;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Drops the parsed 3D meshes whenever resources reload (pack enable/disable, F3+T,
 * joining a world), so a newly enabled ``Halo3-Converted`` pack is picked up.
 */
public final class Halo3MeshReloadListener implements SimpleSynchronousResourceReloadListener {
    private static final Identifier ID =
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "model3d");

    @Override
    public Identifier getFabricId() {
        return ID;
    }

    @Override
    public void onResourceManagerReload(ResourceManager resourceManager) {
        dev.halo3mc.arena.Arenas.clearMapCache();
        Halo3Mesh.clearCache();
        dev.halo3mc.client.model.HaloModels.clear();
        dev.halo3mc.client.film.Soon.forget();
        dev.halo3mc.client.item.HaloItemModel.forget();
        dev.halo3mc.client.loose.Dangles.INSTANCE.clear();
        dev.halo3mc.motion.HaloMotions.clear();
        dev.halo3mc.motion.HaloBones.clear();
        dev.halo3mc.client.HaloVehicleRenderer.clear();
        dev.halo3mc.client.HaloGearRenderer.clear();
        HaloFPRenderer.reset();
        dev.halo3mc.client.hud.HaloVisor.reload();
        dev.halo3mc.client.sound.HaloSound.clear();
        dev.halo3mc.client.sky.HaloSky.forget();
        dev.halo3mc.client.menu.Stage.forget();
        dev.halo3mc.client.film.Film.stop();
        dev.halo3mc.client.film.Reel.forget();
        dev.halo3mc.arms.Arms.clear();
        dev.halo3mc.arms.Bodies.clear();
        dev.halo3mc.arms.Solid.clear();
        dev.halo3mc.arms.Touches.clear();
    }
}
