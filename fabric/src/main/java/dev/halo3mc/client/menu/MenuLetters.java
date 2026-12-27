package dev.halo3mc.client.menu;

import com.mojang.blaze3d.font.GlyphBitmap;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.hud.HudFont;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.GlyphStitcher;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import org.lwjgl.system.MemoryUtil;

/**
 * Halo's letters for Minecraft's own menus. They stand where Minecraft's would and as tall; whatever Halo has no
 * letter for keeps Minecraft's. Signs, books, chat and inventories are part of the world and stay as they are.
 */
public final class MenuLetters {
    /** How tall a capital is, in the game's pixels. */
    private static final float CAPITAL = 7.0f;

    private static Font font;
    private static FontSet set;
    private static Letters letters;
    private static double made = -1.0;

    private MenuLetters() {
    }

    /** Whether a screen is a menu rather than part of the world. */
    public static boolean on(Screen screen) {
        return HudFont.of("body_text") != null && !screen.isInGameUi() && !(screen instanceof ChatScreen);
    }

    /** The letters to write such a screen with, drawn for the size the window shows them at. */
    public static Font font() {
        Minecraft mc = Minecraft.getInstance();
        double scale = mc.getWindow().getGuiScale();
        if (scale != made) {
            made = scale;
            if (set == null) {
                set = new FontSet(new GlyphStitcher(mc.getTextureManager(), Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "menu_letters")));
            }
            letters = new Letters(HudFont.of(scale >= 5.0 ? "large_body_text" : "body_text"), (float) scale);
            set.reload(List.of(new GlyphProvider.Conditional(letters, FontOption.Filter.ALWAYS_PASS)), Set.of());
        }
        if (font == null) {
            font = new Font(new Both(mc.font));
        }
        return font;
    }

    /** The files changed. */
    public static void forget() {
        made = -1.0;
    }

    /** Halo's letters, and Minecraft's for whatever they lack. */
    private record Both(Font own) implements Font.Provider {
        @Override
        public GlyphSource glyphs(FontDescription which) {
            GlyphSource theirs = ((dev.halo3mc.mixin.FontAccessor) own).halo3mc$provider().glyphs(which);
            if (!FontDescription.DEFAULT.equals(which) || set == null) {
                return theirs;
            }
            GlyphSource ours = set.source(false);
            return new GlyphSource() {
                @Override
                public BakedGlyph getGlyph(int letter) {
                    return letters.has(letter) ? ours.getGlyph(letter) : theirs.getGlyph(letter);
                }

                @Override
                public BakedGlyph getRandomGlyph(RandomSource dice, int width) {
                    return theirs.getRandomGlyph(dice, width);
                }
            };
        }

        @Override
        public EffectGlyph effect() {
            return ((dev.halo3mc.mixin.FontAccessor) own).halo3mc$provider().effect();
        }
    }

    private static final class Letters implements GlyphProvider {
        private final HudFont from;
        /** Game pixels a line of the letters' own measure takes, and window pixels a game pixel does. */
        private final float size;
        private final float fine;
        private final IntSet all = new IntOpenHashSet();

        Letters(HudFont from, float fine) {
            this.from = from;
            this.fine = fine;
            HudFont.Glyph capital = from.glyph('H');
            size = CAPITAL / capital.high();
            for (int c = 32; c < 0x2100; c++) {
                if (from.has((char) c)) {
                    all.add(c);
                }
            }
        }

        boolean has(int letter) {
            return all.contains(letter);
        }

        @Override
        public IntSet getSupportedGlyphs() {
            return all;
        }

        @Override
        public UnbakedGlyph getGlyph(int letter) {
            if (!has(letter)) {
                return null;
            }
            HudFont.Glyph g = from.glyph((char) letter);
            GlyphInfo info = new GlyphInfo() {
                @Override
                public float getAdvance() {
                    return g.step() * size;
                }

                @Override
                public float getShadowOffset() {
                    return 0.6f;
                }

                @Override
                public float getBoldOffset() {
                    return 0.5f;
                }
            };
            return new UnbakedGlyph() {
                @Override
                public GlyphInfo info() {
                    return info;
                }

                @Override
                public BakedGlyph bake(Stitcher onto) {
                    return onto.stitch(info, cut(g));
                }
            };
        }

        /** One letter as fine as the window shows it. */
        private GlyphBitmap cut(HudFont.Glyph g) {
            float scale = size * fine;
            int wide = Math.max(1, (int) Math.ceil(g.wide() * scale) + 1);
            int high = Math.max(1, (int) Math.ceil(g.high() * scale) + 1);
            byte[] out = new byte[wide * high];
            if (g.wide() > 0.0f) {
                from.cut(g, out, wide, high, 1.0f / scale);
            }
            return new GlyphBitmap() {
                @Override
                public int getPixelWidth() {
                    return wide;
                }

                @Override
                public int getPixelHeight() {
                    return high;
                }

                @Override
                public boolean isColored() {
                    return false;
                }

                @Override
                public float getOversample() {
                    return fine;
                }

                @Override
                public float getBearingLeft() {
                    return g.x() * size;
                }

                @Override
                public float getBearingTop() {
                    return -g.y() * size;
                }

                @Override
                public void upload(int x, int y, GpuTexture onto) {
                    ByteBuffer direct = MemoryUtil.memAlloc(out.length);
                    try {
                        direct.put(out).flip();
                        RenderSystem.getDevice().createCommandEncoder().writeToTexture(onto, direct, 0, 0, x, y, wide, high);
                    } finally {
                        MemoryUtil.memFree(direct);
                    }
                }
            };
        }
    }
}
