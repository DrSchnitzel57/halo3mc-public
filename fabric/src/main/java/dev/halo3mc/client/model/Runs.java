package dev.halo3mc.client.model;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import java.nio.IntBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.BufferUtils;

/**
 * Many stretches of one buffer that look alike, drawn with one call. Every call costs the drawing thread the same, whether it
 * is for one triangle or a hillside, and a level has a thousand pieces.
 */
final class Runs {
    private static final int MOST = 4096;
    private static final PointerBuffer FROM = BufferUtils.createPointerBuffer(MOST);
    private static final IntBuffer COUNT = BufferUtils.createIntBuffer(MOST), BASE = BufferUtils.createIntBuffer(MOST);
    private static int start = -1, end = -1;
    private static Boolean many;
    private static int calls;

    private Runs() {
    }

    /** Another stretch of whole numbers of the index buffer; what follows right on the last one becomes one with it. */
    static void add(RenderPass pass, int from, int count) {
        if (from == end) {
            end += count;
            return;
        }
        close(pass);
        start = from;
        end = from + count;
    }

    private static void close(RenderPass pass) {
        if (start < 0) {
            return;
        }
        if (many == null) {
            many = RenderSystem.getDevice().getDeviceInfo().features().multiDrawDirectSeparate();
        }
        if (!many) {
            calls++;
            pass.drawIndexed(end - start, 1, start, 0, 0);
        } else {
            FROM.put(start * 4L);
            COUNT.put(end - start);
            if (!COUNT.hasRemaining()) {
                send(pass);
            }
        }
        start = end = -1;
    }

    private static void send(RenderPass pass) {
        int n = COUNT.position();
        if (n > 0) {
            FROM.flip();
            COUNT.flip();
            calls++;
            pass.multiDrawIndexed(FROM, COUNT, BASE, n);
        }
        FROM.clear();
        COUNT.clear();
    }

    /** Draws all of them. @return how many calls it took */
    static int draw(RenderPass pass) {
        close(pass);
        send(pass);
        int draws = calls;
        calls = 0;
        return draws;
    }
}
