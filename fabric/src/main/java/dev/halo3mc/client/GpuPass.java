package dev.halo3mc.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.RenderPassLayouts;

/**
 * Shared RenderPearl pass layout and pipeline-binding helpers for Minecraft 26.4+.
 * Derives and caches {@link RenderPassLayout} instances directly from the actual attachment
 * {@link GpuFormat}s so off-screen passes and main-target hooks stay format-matched on both
 * Vulkan and OpenGL (and under shader pipelines).
 */
public final class GpuPass {
    private static final Map<List<GpuFormat>, RenderPassLayout> LAYOUTS = new HashMap<>();

    private GpuPass() {
    }

    /** Returns a cached pass layout matching the exact attachment formats in order. */
    public static RenderPassLayout layout(GpuTextureView... attachments) {
        List<GpuFormat> formats = new ArrayList<>(attachments.length);
        for (GpuTextureView view : attachments) {
            formats.add(view.texture().getFormat());
        }
        return layout(formats);
    }

    private static RenderPassLayout layout(List<GpuFormat> formats) {
        return LAYOUTS.computeIfAbsent(List.copyOf(formats), f -> {
            RenderPassLayout made = make(f);
            for (Subpass one : parts(made)) {
                ONTO.putIfAbsent(one, String.join(",", f.stream().map(GpuFormat::name).toList()));
            }
            return made;
        });
    }

    private static RenderPassLayout make(List<GpuFormat> formats) {
        if (formats.size() == 1) {
            GpuFormat only = formats.getFirst();
            if (only == GpuFormat.RGBA8_UNORM) {
                return RenderPassLayouts.COLOR_ONLY;
            }
            if (only == GpuFormat.D32_FLOAT) {
                return RenderPassLayouts.DEPTH_ONLY;
            }
            return RenderPassLayout.simple("halo3mc:" + only, only);
        }
        if (formats.size() == 2 && formats.get(0) == GpuFormat.RGBA8_UNORM && formats.get(1) == GpuFormat.D32_FLOAT) {
            return RenderPassLayouts.COLOR_DEPTH;
        }
        GpuFormat[] rest = formats.subList(1, formats.size()).toArray(GpuFormat[]::new);
        return RenderPassLayout.simple("halo3mc:" + formats, formats.getFirst(), rest);
    }

    // ------------------------------------------------------------------ built before they are needed

    // Building a shader takes some 20 ms, and Minecraft builds one of ours when it is first drawn with: the first explosion of a kind stopped
    // the picture. So whatever was ever drawn with, and what was drawn onto, is kept, and all of it is built while the game loads.
    private static final Map<String, RenderPipeline> OURS = new LinkedHashMap<>();
    private static final Map<RenderPipeline, String> NAMES = new IdentityHashMap<>();
    /** What a pass draws onto, in words. */
    private static final Map<Subpass, String> ONTO = new HashMap<>();
    private static final Map<Subpass, Set<RenderPipeline>> READY = new HashMap<>();
    /** Lines of a shader's name, a bar, and what it draws onto: a list of formats, or a pass of Minecraft's own behind a "=". */
    private static final Set<String> LINES = new LinkedHashSet<>();
    private static Subpass lately;
    private static Set<RenderPipeline> latelyReady;

    /** Builds one of ours, which is known by its name from then on. */
    public static RenderPipeline build(RenderPipeline.Builder builder) {
        RenderPipeline made = builder.build();
        String name = made.getLocation().getPath().replace("pipeline/", "");
        String own = name;
        for (int i = 2; OURS.putIfAbsent(own, made) != null; i++) {
            own = name + "#" + i;
        }
        NAMES.put(made, own);
        return made;
    }

    /** One of ours will be needed sooner or later, for drawing onto pictures of these kinds. */
    public static void expect(RenderPipeline pipeline, GpuFormat... onto) {
        LINES.add(NAMES.get(pipeline) + "|" + String.join(",", Arrays.stream(onto).map(GpuFormat::name).toList()));
    }

    /** Binds a {@link RenderPipeline} compiled for the active subpass of {@code pass}. */
    public static void use(RenderPass pass, RenderPipeline pipeline) {
        Subpass into = pass.activeSubpass();
        if (into != lately) {
            lately = into;
            latelyReady = READY.computeIfAbsent(into, s -> Collections.newSetFromMap(new IdentityHashMap<>()));
        }
        if (!latelyReady.add(pipeline)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, into));
            return;
        }
        long from = System.nanoTime();
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, into));
        String name = NAMES.get(pipeline), onto = onto(into);
        FrameLog.note("shader " + name, System.nanoTime() - from);
        if (name != null && onto != null && LINES.add(name + "|" + onto)) {
            keep();
        }
    }

    /** Has every shader built that was ever needed; one that cannot be built now is built when it is drawn with. Minecraft forgets them whenever its resources are loaded. */
    static void prepare() {
        READY.clear();
        lately = null;
        if (Files.isRegularFile(file())) {
            try {
                LINES.addAll(Files.readAllLines(file()).stream().filter(l -> l.indexOf('|') > 0).toList());
            } catch (IOException e) {
                Halo3Mod.LOGGER.warn("Could not read {}: {}", file(), e.toString());
            }
        }
        long from = System.nanoTime();
        int built = 0;
        for (String line : List.copyOf(LINES)) {
            int bar = line.indexOf('|');
            RenderPipeline pipeline = OURS.get(line.substring(0, bar));
            try {
                Subpass into = pipeline == null ? null : onto(line.substring(bar + 1));
                if (into != null && RenderSystem.getCompiledPipeline(pipeline, into) != null) {
                    READY.computeIfAbsent(into, s -> Collections.newSetFromMap(new IdentityHashMap<>())).add(pipeline);
                    built++;
                }
            } catch (RuntimeException e) {
                Halo3Mod.LOGGER.warn("Halo 3: shader {} cannot be built ahead: {}", line, e.toString());
            }
        }
        if (built > 0) {
            Halo3Mod.LOGGER.info("Halo 3: {} shaders built ahead in {} ms", built, (System.nanoTime() - from) / 1_000_000L);
        }
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("halo3mc").resolve("shaders.txt");
    }

    private static void keep() {
        List<String> lines = List.copyOf(LINES);
        Thread.startVirtualThread(() -> {
            synchronized (OURS) {
                try {
                    Files.createDirectories(file().getParent());
                    Files.write(file(), lines);
                } catch (IOException e) {
                    Halo3Mod.LOGGER.warn("Could not write {}: {}", file(), e.toString());
                }
            }
        });
    }

    private static String onto(Subpass into) {
        String known = ONTO.get(into);
        if (known == null) {
            for (Field f : RenderPassLayouts.class.getFields()) {
                List<Subpass> parts = parts(of(f));
                for (int i = 0; i < parts.size(); i++) {
                    ONTO.putIfAbsent(parts.get(i), "=" + f.getName() + ":" + i);
                }
            }
            known = ONTO.get(into);
        }
        return known;
    }

    private static Subpass onto(String words) {
        if (!words.startsWith("=")) {
            return parts(layout(Arrays.stream(words.split(",")).map(GpuFormat::valueOf).toList())).getFirst();
        }
        int colon = words.indexOf(':');
        try {
            return parts(of(RenderPassLayouts.class.getField(words.substring(1, colon)))).get(Integer.parseInt(words.substring(colon + 1)));
        } catch (NoSuchFieldException e) {
            return null; // another Minecraft
        }
    }

    private static Object of(Field f) {
        try {
            return Modifier.isStatic(f.getModifiers()) ? f.get(null) : null;
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    /** What a layout is made of. */
    private static List<Subpass> parts(Object layout) {
        List<Subpass> out = new ArrayList<>();
        for (Method m : layout instanceof RenderPassLayout ? RenderPassLayout.class.getMethods() : new Method[0]) {
            if (m.getParameterCount() > 0 || Modifier.isStatic(m.getModifiers()) || !List.class.isAssignableFrom(m.getReturnType()) && m.getReturnType() != Subpass[].class) {
                continue;
            }
            try {
                Object has = m.invoke(layout);
                for (Object one : has instanceof Subpass[] all ? List.of(all) : (List<?>) has) {
                    if (one instanceof Subpass s) {
                        out.add(s);
                    }
                }
            } catch (ReflectiveOperationException e) {
                Halo3Mod.LOGGER.warn("Halo 3: what a pass is made of cannot be read: {}", e.toString());
            }
            if (!out.isEmpty()) {
                return out;
            }
        }
        return out;
    }
}
