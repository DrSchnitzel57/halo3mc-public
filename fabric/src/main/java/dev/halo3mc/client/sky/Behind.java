package dev.halo3mc.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.halo3mc.client.FrameLog;
import dev.halo3mc.client.map.Maps;
import java.util.function.Consumer;

/**
 * The sky comes after everything solid, and is only drawn where one sees it: there is a lot to it, and most of a picture is
 * land. It has to be ready before, since nothing can be handed to the graphics card in the middle of drawing.
 */
public final class Behind {
    private static Consumer<RenderPass> sky;
    /** True when {@link #sky} is the procedural Overworld {@link HaloSky} (draws in {@code SkyRenderer.render} so 26.4 Improved Fog samples it). */
    private static boolean inSkyPass;

    private Behind() {
    }

    /**
     * @param open whether Minecraft has a sky here that ours can take the place of
     * @return false when Minecraft's own is wanted
     */
    public static boolean ready(boolean open) {
        FrameLog.begin(FrameLog.Part.SKY);
        if (dev.halo3mc.client.story.FallView.outlook() && HaloSky.outside(dev.halo3mc.client.story.FallView.round())) {
            sky = HaloSky::draw;
            inSkyPass = open; // where there is no sky, nothing is drawn in its place either
        } else if (Maps.entering()) {
            sky = dev.halo3mc.client.story.FallView.buried() ? pass -> { } : Maps.sky() ? Maps::sky : null;
            HaloSky.Space space = dev.halo3mc.client.film.Film.space();
            if (space != null && HaloSky.ready(space)) {
                sky = sky == null ? HaloSky::space : sky.andThen(HaloSky::space);
            }
            inSkyPass = false;
        } else if (open && HaloSky.ready()) {
            sky = HaloSky::draw;
            inSkyPass = true;
        } else {
            sky = null;
            inSkyPass = false;
        }
        FrameLog.end(FrameLog.Part.SKY);
        return sky != null;
    }

    /** Whether Halo's sky was prepared for this frame and will replace vanilla's sky draw. */
    public static boolean has() {
        return sky != null;
    }

    /** Draws Overworld {@link HaloSky} inside {@code SkyRenderer.render} (color-only sky pass or classic main pass). */
    public static void drawInSkyPass(RenderPass pass) {
        if (sky == null || !inSkyPass) {
            return;
        }
        draw(pass);
    }

    /** Draws Halo map 3D skyboxes after solid geometry inside {@code executeSolid} where depth is available. */
    public static void drawAfterSolid(RenderPass pass) {
        if (sky == null || inSkyPass) {
            return;
        }
        draw(pass);
    }

    public static void draw(RenderPass pass) {
        if (sky == null) {
            return;
        }
        FrameLog.begin(FrameLog.Part.SKY);
        sky.accept(pass);
        RenderSystem.bindDefaultUniforms(pass);
        FrameLog.end(FrameLog.Part.SKY);
        sky = null;
        inSkyPass = false;
    }
}
