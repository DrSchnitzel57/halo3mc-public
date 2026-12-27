package dev.halo3mc.client.hud;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.model.HaloModels;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.system.MemoryUtil;

/** Halo's own letters ({@code fonts.hkf}). Sizes are in the 720 lines the HUD is laid out on. */
public final class HudFont {
    /** One letter: its place on the sheet, where it starts from the pen and the line, and how far the pen moves. */
    public record Glyph(float u0, float v0, float u1, float v1, float x, float y, float wide, float high, float step) {
    }

    public final String name;
    public final float up;
    public final float down;
    private final Map<Character, Glyph> glyphs = new HashMap<>();
    private final Map<Integer, Float> pairs = new HashMap<>();

    private static final Map<String, HudFont> BY_USE = new HashMap<>();
    private static byte[] pixels;
    private static int wide;
    private static int high;
    private static GpuTexture texture;
    private static GpuTextureView view;
    private static boolean tried;

    private HudFont(JsonObject o) {
        float scale = o.get("scale").getAsFloat();
        name = o.get("name").getAsString();
        up = o.get("up").getAsFloat() / scale;
        down = o.get("down").getAsFloat() / scale;
        for (var e : o.getAsJsonObject("glyphs").entrySet()) {
            JsonArray g = e.getValue().getAsJsonArray();
            float left = g.get(0).getAsFloat();
            float top = g.get(1).getAsFloat();
            float w = g.get(2).getAsFloat();
            float h = g.get(3).getAsFloat();
            glyphs.put(e.getKey().charAt(0), new Glyph(left / wide, top / high, (left + w) / wide, (top + h) / high,
                    g.get(4).getAsFloat() / scale, g.get(5).getAsFloat() / scale, w / scale, h / scale, g.get(6).getAsFloat() / scale));
        }
        for (var e : o.getAsJsonObject("pairs").entrySet()) {
            pairs.put(e.getKey().charAt(0) << 16 | e.getKey().charAt(1), e.getValue().getAsFloat() / scale);
        }
    }

    /** The letters Halo uses for something, such as {@code hud_number}; null when there are none. */
    public static HudFont of(String use) {
        if (!tried) {
            tried = true;
            try {
                byte[] file = HaloModels.read("fonts.hkf");
                if (file != null) {
                    read(file);
                }
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read Halo's letters", e);
            }
        }
        return BY_USE.get(use);
    }

    static void read(byte[] file) {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (in.getInt() != 0x54464B48) {
            throw new IllegalArgumentException("not a sheet of letters");
        }
        byte[] head = new byte[in.getInt()];
        in.get(head);
        JsonObject o = JsonParser.parseString(new String(head, StandardCharsets.UTF_8)).getAsJsonObject();
        wide = o.getAsJsonArray("size").get(0).getAsInt();
        high = o.getAsJsonArray("size").get(1).getAsInt();
        pixels = new byte[in.remaining()];
        in.get(pixels);
        List<HudFont> all = new ArrayList<>();
        o.getAsJsonArray("fonts").forEach(f -> all.add(new HudFont(f.getAsJsonObject())));
        o.getAsJsonObject("uses").entrySet().forEach(e -> {
            int i = e.getValue().getAsInt();
            if (i >= 0 && i < all.size()) {
                BY_USE.put(e.getKey(), all.get(i));
            }
        });
    }

    /** The sheet all letters are on, with smaller copies of itself for smaller windows. */
    static GpuTextureView sheet() {
        if (view == null && pixels != null) {
            int levels = 3;
            texture = RenderSystem.getDevice().createTexture(() -> "halo letters",
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.R8_UNORM, wide, high, 1, levels);
            byte[] level = pixels;
            int w = wide;
            int h = high;
            for (int mip = 0; mip < levels; mip++) {
                ByteBuffer direct = MemoryUtil.memAlloc(level.length);
                try {
                    direct.put(level).flip();
                    RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, direct, mip, 0, 0, 0, w, h);
                } finally {
                    MemoryUtil.memFree(direct);
                }
                byte[] half = new byte[w / 2 * (h / 2)];
                for (int y = 0; y < h / 2; y++) {
                    for (int x = 0; x < w / 2; x++) {
                        int at = y * 2 * w + x * 2;
                        half[y * (w / 2) + x] = (byte) ((level[at] & 255) + (level[at + 1] & 255) + (level[at + w] & 255)
                                + (level[at + w + 1] & 255) + 2 >> 2);
                    }
                }
                level = half;
                w /= 2;
                h /= 2;
            }
            view = RenderSystem.getDevice().createTextureView(texture);
        }
        return view;
    }

    static void clear() {
        BY_USE.clear();
        dev.halo3mc.client.menu.MenuLetters.forget();
        tried = false;
        pixels = null;
        if (view != null) {
            view.close();
            texture.close();
            view = null;
        }
    }

    public Glyph glyph(char c) {
        Glyph g = glyphs.get(c);
        return g != null || c < 32 ? g : glyphs.get(c == '\u00a0' ? ' ' : '?');
    }

    public boolean has(char c) {
        return glyphs.containsKey(c);
    }

    /**
     * One letter as a small picture of its own.
     *
     * @param step how much of the letter's own measure one pixel of it takes
     */
    public void cut(Glyph g, byte[] out, int across, int down, float step) {
        float own = g.wide / Math.max(1.0f, (g.u1 - g.u0) * wide); // measure of a pixel on the sheet
        float x0 = g.u0 * wide;
        float y0 = g.v0 * high;
        int x1 = Math.round(g.u1 * wide) - 1;
        int y1 = Math.round(g.v1 * high) - 1;
        float reach = step / own;
        int looks = Math.clamp((int) Math.ceil(reach) * 2, 2, 12);
        for (int y = 0; y < down; y++) {
            for (int x = 0; x < across; x++) {
                float sum = 0.0f;
                for (int j = 0; j < looks; j++) {
                    for (int i = 0; i < looks; i++) {
                        int px = (int) Math.floor(x0 + (x + (i + 0.5f) / looks) * reach);
                        int py = (int) Math.floor(y0 + (y + (j + 0.5f) / looks) * reach);
                        if (px <= x1 && py <= y1) {
                            sum += pixels[py * wide + px] & 255;
                        }
                    }
                }
                out[y * across + x] = (byte) Math.round(sum / (looks * looks));
            }
        }
    }

    float pair(char first, char second) {
        return pairs.getOrDefault(first << 16 | second, 0.0f);
    }

    public float width(String line) {
        float x = 0.0f;
        char before = 0;
        for (int i = 0; i < line.length(); i++) {
            Glyph g = glyph(line.charAt(i));
            if (g != null) {
                x += g.step + pair(before, line.charAt(i));
                before = line.charAt(i);
            }
        }
        return x;
    }

    public float height() {
        return up + down;
    }
}
