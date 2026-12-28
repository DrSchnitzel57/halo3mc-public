package dev.halo3mc.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Leave time for rendering and the integrated server when chunks are being built. */
public final class Threads implements PreLaunchEntrypoint {
    private static final String MOST = "max.bg.threads";

    @Override
    public void onPreLaunch() {
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT && System.getProperty(MOST) == null) {
            // Half of what there is are the same cores counted twice.
            System.setProperty(MOST, Integer.toString(Math.max(2, Runtime.getRuntime().availableProcessors() / 2 - 1)));
        }
    }
}
