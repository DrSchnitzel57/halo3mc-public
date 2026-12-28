package dev.halo3mc.client;

import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Runtime compatibility hooks for Iris Shaders and Distant Horizons in ordinary Minecraft Overworld worlds.
 *
 * <p>Uses zero compile-time dependencies so halo3mc runs identically with or without those mods.</p>
 */
public final class Compat {
    private static final boolean IRIS_LOADED = FabricLoader.getInstance().isModLoaded("iris");
    private static final boolean DH_LOADED = FabricLoader.getInstance().isModLoaded("distanthorizons");
    private static Object irisApi;
    private static Method irisInUse;
    private static boolean irisResolved;

    private Compat() {
    }

    public static boolean irisLoaded() {
        return IRIS_LOADED;
    }

    public static boolean distantHorizonsLoaded() {
        return DH_LOADED;
    }

    /** True when Iris Shaders is installed and a shader pack is actively rendering the Overworld. */
    public static boolean irisShaderPackActive() {
        if (!IRIS_LOADED) {
            return false;
        }
        if (!irisResolved) {
            irisResolved = true;
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApi = api.getMethod("getInstance").invoke(null);
                irisInUse = api.getMethod("isShaderPackInUse");
            } catch (Throwable ignored) {
                irisApi = null;
                irisInUse = null;
            }
        }
        if (irisApi == null || irisInUse == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(irisInUse.invoke(irisApi));
        } catch (Throwable ignored) {
            return false;
        }
    }
}
