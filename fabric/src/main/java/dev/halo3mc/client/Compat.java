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

    // ------------------------------------------------------------------ Distant Horizons

    private static Object farClouds;
    private static Method farSet, farClear;
    private static boolean farResolved, farCleared = true;

    /** Distant Horizons hangs clouds of its own into the sky, in boxes as Minecraft's are; under Halo's sky there are none. Whatever its player has set for elsewhere stays. */
    public static void far(boolean haloSky) {
        if (!DH_LOADED || haloSky != farCleared) {
            return;
        }
        try {
            if (!farResolved) {
                Object configs = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed").getField("configs").get(null);
                if (configs == null) {
                    return; // it is not ready yet
                }
                farResolved = true;
                String api = "com.seibel.distanthorizons.api.interfaces.config.";
                Object graphics = Class.forName(api + "IDhApiConfig").getMethod("graphics").invoke(configs);
                Object generic = Class.forName(api + "client.IDhApiGraphicsConfig").getMethod("genericRendering").invoke(graphics);
                farClouds = Class.forName(api + "client.IDhApiGenericRenderingConfig").getMethod("cloudRenderingEnabled").invoke(generic);
                farSet = Class.forName(api + "IDhApiConfigValue").getMethod("setValue", Object.class);
                farClear = Class.forName(api + "IDhApiConfigValue").getMethod("clearValue");
            }
            if (farClouds == null) {
                return;
            }
            farCleared = !haloSky;
            if (haloSky) {
                farSet.invoke(farClouds, false);
            } else {
                farClear.invoke(farClouds);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            farResolved = true;
            farClouds = null;
            Halo3Mod.LOGGER.warn("Distant Horizons keeps its clouds", e);
        }
    }

    /** The far land as it was drawn just now. @param near what its depth of 1 is, in blocks; @param from, @param to where its haze begins and where it is all there is */
    public record FarLand(com.mojang.renderpearl.api.textures.GpuTextureView depth, float near, float from, float to) {
    }

    private static Object farView;
    private static boolean farDepthFails;

    /** @return null when there is none, or it does not say how deep it lies */
    public static FarLand farLand(net.minecraft.world.level.Level level, float partial) {
        if (farDepthFails || !distantHorizonsIn(level)) {
            return null;
        }
        try {
            Class<?> late = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed"), proxy = Class.forName("com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy");
            Object render = late.getField("renderProxy").get(null), configs = late.getField("configs").get(null);
            if (render == null || configs == null) {
                return null;
            }
            Object found = proxy.getMethod("getDhDepthTextureBlazeWrapper").invoke(render), wrapper = found == null ? null : found.getClass().getField("payload").get(found);
            if (wrapper == null) {
                return null;
            }
            if (!proxy.getMethod("getDepthDirection").invoke(render).toString().equals("REVERSE_Z")) {
                farDepthFails = true;
                return null;
            }
            Object inside = Class.forName("com.seibel.distanthorizons.api.interfaces.IDhApiUnsafeWrapper").getMethod("getWrappedMcObject").invoke(wrapper);
            var view = inside instanceof com.mojang.renderpearl.api.textures.GpuTextureView v ? v : farView instanceof com.mojang.renderpearl.api.textures.GpuTextureView v && v.texture() == inside && !v.isClosed() ? v
                    : inside instanceof com.mojang.renderpearl.api.textures.GpuTexture t && !t.isClosed() ? com.mojang.blaze3d.systems.RenderSystem.getDevice().createTextureView(t) : null;
            farView = view;
            if (view == null || view.isClosed()) {
                return null;
            }
            Object graphics = Class.forName("com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig").getMethod("graphics").invoke(configs);
            Class<?> looks = Class.forName("com.seibel.distanthorizons.api.interfaces.config.client.IDhApiGraphicsConfig"), fogs = Class.forName("com.seibel.distanthorizons.api.interfaces.config.client.IDhApiFarFogConfig");
            Object haze = Class.forName("com.seibel.distanthorizons.api.interfaces.config.client.IDhApiFogConfig").getMethod("farFog").invoke(looks.getMethod("fog").invoke(graphics));
            float all = 16.0f * ((Number) value(looks.getMethod("chunkRenderDistance").invoke(graphics))).floatValue();
            return new FarLand(view, (Float) proxy.getMethod("getNearClipPlaneDistanceInBlocks", float.class).invoke(render, partial),
                    all * ((Number) value(fogs.getMethod("farFogStartDistance").invoke(haze))).floatValue(), all * ((Number) value(fogs.getMethod("farFogEndDistance").invoke(haze))).floatValue());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            farDepthFails = true;
            Halo3Mod.LOGGER.warn("Halo's sun does not shine on the far land", e);
            return null;
        }
    }

    private static Object value(Object config) throws ReflectiveOperationException {
        return Class.forName("com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue").getMethod("getValue").invoke(config);
    }
}
