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

    private Behind() {
    }

    /**
     * @param open whether Minecraft has a sky here that ours can take the place of
     * @return false when Minecraft's own is wanted
     */
    public static boolean ready(boolean open) {
        FrameLog.begin(FrameLog.Part.SKY);
        sky = Maps.entering() ? Maps.sky() ? Maps::sky : null : open && HaloSky.ready() ? HaloSky::draw : null;
        FrameLog.end(FrameLog.Part.SKY);
        return sky != null;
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
    }
}
