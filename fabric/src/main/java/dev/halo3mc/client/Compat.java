package dev.halo3mc.client;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.Arenas;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Runtime compatibility hooks for Iris Shaders and Distant Horizons in ordinary Minecraft Overworld worlds.
 *
 * <p>Uses zero compile-time dependencies so halo3mc runs identically with or without those mods.</p>
 */
public final class Compat {
    private static final boolean IRIS_LOADED = FabricLoader.getInstance().isModLoaded("iris");
    private static final boolean DH_LOADED = FabricLoader.getInstance().isModLoaded("distanthorizons");

    private static boolean irisResolved;
    private static Object irisApi;
    private static Method irisInUse;
    private static Method irisShadowPass;
    private static Method irisGetPipelineManager;
    private static Method irisGetCurrentDimension;
    private static Method pmGetPipelineNullable;
    private static Method pmDestroyPipeline;
    private static Field pmPipelineField;
    private static Field pmPipelinesMapField;
    private static Class<?> irisRenderingPipelineClass;
    private static Class<?> vanillaRenderingPipelineClass;
    private static Method shouldOverrideShaders;
    private static boolean irisSuspendedForHaloMap;

    private Compat() {
    }

    public static boolean irisLoaded() {
        return IRIS_LOADED;
    }

    public static boolean distantHorizonsLoaded() {
        return DH_LOADED;
    }

    /** Whether the land beyond the chunks is there to be seen in this level: in Halo's own places Distant Horizons stays out. */
    public static boolean distantHorizonsIn(net.minecraft.world.level.Level level) {
        return DH_LOADED && dev.halo3mc.far.Far.sees(level);
    }

    private static void resolveIris() {
        if (irisResolved) {
            return;
        }
        irisResolved = true;
        if (!IRIS_LOADED) {
            return;
        }
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            irisApi = api.getMethod("getInstance").invoke(null);
            irisInUse = api.getMethod("isShaderPackInUse");
            irisShadowPass = api.getMethod("isRenderingShadowPass");
        } catch (Throwable ignored) {
            irisApi = null;
            irisInUse = null;
            irisShadowPass = null;
        }
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
            irisGetPipelineManager = iris.getMethod("getPipelineManager");
            irisGetCurrentDimension = iris.getMethod("getCurrentDimension");
            Class<?> pm = Class.forName("net.irisshaders.iris.pipeline.PipelineManager");
            pmGetPipelineNullable = pm.getMethod("getPipelineNullable");
            pmDestroyPipeline = pm.getMethod("destroyPipeline");
            pmPipelineField = pm.getDeclaredField("pipeline");
            pmPipelineField.setAccessible(true);
            pmPipelinesMapField = pm.getDeclaredField("pipelinesPerDimension");
            pmPipelinesMapField.setAccessible(true);
            irisRenderingPipelineClass = Class.forName("net.irisshaders.iris.pipeline.IrisRenderingPipeline");
            vanillaRenderingPipelineClass = Class.forName("net.irisshaders.iris.pipeline.VanillaRenderingPipeline");
            shouldOverrideShaders = irisRenderingPipelineClass.getMethod("shouldOverrideShaders");
        } catch (Throwable t) {
            Halo3Mod.LOGGER.warn("Iris internal pipeline hooks unavailable; falling back to IrisApi only", t);
            irisGetPipelineManager = null;
        }
    }

    /** True when Iris Shaders is installed and a shader pack is actively rendering the current dimension. */
    public static boolean irisShaderPackActive() {
        if (!IRIS_LOADED) {
            return false;
        }
        resolveIris();
        if (irisApi == null || irisInUse == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(irisInUse.invoke(irisApi));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * True while Iris is actively redirecting render passes into its G-buffer / shadow pass
     * ({@code IrisRenderingPipeline.shouldOverrideShaders()}). False after {@code finalizeLevelRendering()}.
     */
    public static boolean irisOverridingPass() {
        if (!IRIS_LOADED) {
            return false;
        }
        resolveIris();
        if (irisGetPipelineManager == null || pmGetPipelineNullable == null || shouldOverrideShaders == null) {
            return false;
        }
        try {
            Object pm = irisGetPipelineManager.invoke(null);
            if (pm == null) {
                return false;
            }
            Object pipeline = pmGetPipelineNullable.invoke(pm);
            if (pipeline == null || !irisRenderingPipelineClass.isInstance(pipeline)) {
                return false;
            }
            return Boolean.TRUE.equals(shouldOverrideShaders.invoke(pipeline));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** True while Iris is rendering its shadow map pass. */
    public static boolean irisRenderingShadowPass() {
        if (!IRIS_LOADED) {
            return false;
        }
        resolveIris();
        if (irisApi == null || irisShadowPass == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(irisShadowPass.invoke(irisApi));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Halo 3 maps (multiplayer & campaign levels) have their own full PBR lighting, lightmap probes,
     * atmospheric mist, and 3D skyboxes. Swap Iris's in-memory dimension pipeline to VanillaRenderingPipeline
     * inside Halo maps without touching the user's iris.properties, and restore Iris automatically on return
     * to Overworld / Nether / End (even when Iris maps custom dimensions to minecraft:overworld).
     */
    @SuppressWarnings("unchecked")
    public static void syncIrisForDimension(ClientLevel level) {
        if (!IRIS_LOADED || level == null) {
            return;
        }
        resolveIris();
        if (irisGetPipelineManager == null || pmDestroyPipeline == null || vanillaRenderingPipelineClass == null) {
            return;
        }
        boolean inHaloMap = Arenas.mapOf(level) != null;
        try {
            Object pm = irisGetPipelineManager.invoke(null);
            if (pm == null) {
                return;
            }
            Object current = pmGetPipelineNullable.invoke(pm);
            if (inHaloMap) {
                if (vanillaRenderingPipelineClass.isInstance(current)) {
                    return;
                }
                Object dim = irisGetCurrentDimension.invoke(null);
                pmDestroyPipeline.invoke(pm);
                Object vanilla = vanillaRenderingPipelineClass.getDeclaredConstructor().newInstance();
                pmPipelineField.set(pm, vanilla);
                Map<Object, Object> map = (Map<Object, Object>) pmPipelinesMapField.get(pm);
                if (map != null && dim != null) {
                    map.put(dim, vanilla);
                }
                irisSuspendedForHaloMap = true;
                Halo3Mod.LOGGER.info("Halo 3 map active ({}): suspended Iris shader pipeline in-memory for native Halo rendering",
                        level.dimension().identifier());
            } else if (irisSuspendedForHaloMap) {
                irisSuspendedForHaloMap = false;
                pmDestroyPipeline.invoke(pm);
                Halo3Mod.LOGGER.info("Returned to {} — restored Iris shader pipeline", level.dimension().identifier());
            }
        } catch (Throwable t) {
            Halo3Mod.LOGGER.warn("Could not sync Iris pipeline for dimension", t);
        }
    }
}
