package dev.halo3mc.client.model;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Reads an {@code .h3tx} file: Bungie's own texture blocks, unpacked here because Minecraft's graphics
 * layer has no compressed formats. Pure maths, safe on any thread.
 */
final class HaloTextureFile {
    static final int CUBE = 2;
    private static final int LINEAR_CURVE = 3;

    /** One level of one layer. */
    record Level(int width, int height, byte[] pixels) { }

    /** @param layers levels of each layer; six for a cube */
    record Image(Level[][] layers) { }

    final Image[] images;
    /** Two signed bytes a pixel (a normal map) instead of four plain ones. */
    final boolean normal;
    /** Bungie's numbers go from -1 to 1; where they are not a normal map here, a half stands for nothing. */
    final boolean signed;
    /** Colours are stored for the eye rather than as light. */
    final boolean gamma;
    final boolean cube;

    private HaloTextureFile(Image[] images, boolean normal, boolean signed, boolean gamma, boolean cube) {
        this.images = images;
        this.normal = normal;
        this.signed = signed;
        this.gamma = gamma;
        this.cube = cube;
    }

    static HaloTextureFile parse(byte[] file, boolean normal) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 12 || in.getInt() != 0x58543348) {
            throw new IOException("not a Halo texture");
        }
        in.get();
        int kind = in.get();
        int curve = in.get();
        in.get();
        int count = in.getInt();
        int base = 12 + 16 * count;
        Image[] images = new Image[count];
        boolean signed = false;
        for (int i = 0; i < count; i++) {
            in.position(12 + 16 * i);
            int width = in.getShort() & 0xFFFF;
            int height = in.getShort() & 0xFFFF;
            int layers = in.getShort() & 0xFFFF;
            int mips = in.get();
            int format = in.get();
            int at = base + in.getInt();
            signed |= format == 22 || format == 33;
            Level[][] all = new Level[layers][];
            for (int layer = 0; layer < layers; layer++) {
                int full = 32 - Integer.numberOfLeadingZeros(Math.min(width, height));
                Level[] levels = new Level[full];
                for (int mip = 0; mip < mips; mip++) {
                    int w = Math.max(1, width >> mip);
                    int h = Math.max(1, height >> mip);
                    if (mip < full) {
                        levels[mip] = new Level(w, h, normal ? normals(file, at, format, w, h) : colours(file, at, format, w, h));
                    }
                    at += size(format, w, h);
                }
                // Bungie stops some chains early; carry on halving so distant surfaces do not shimmer.
                for (int mip = Math.min(mips, full); mip < full; mip++) {
                    levels[mip] = halve(levels[mip - 1], normal ? 2 : 4, normal);
                }
                all[layer] = levels;
            }
            images[i] = new Image(all);
        }
        return new HaloTextureFile(images, normal, signed, curve != LINEAR_CURVE, kind == CUBE);
    }

    private static int size(int format, int w, int h) {
        return switch (format) {
            case 0, 1, 2 -> w * h;
            case 3, 9, 22 -> w * h * 2;
            case 10, 11 -> w * h * 4;
            case 25 -> w * h * 8;
            case 14 -> Math.max(1, (w + 3) / 4) * Math.max(1, (h + 3) / 4) * 8;
            case 15, 16, 33 -> Math.max(1, (w + 3) / 4) * Math.max(1, (h + 3) / 4) * 16;
            default -> throw new IllegalArgumentException("pixel format " + format);
        };
    }

    private static Level halve(Level from, int channels, boolean signed) {
        int w = Math.max(1, from.width() / 2);
        int h = Math.max(1, from.height() / 2);
        byte[] out = new byte[w * h * channels];
        byte[] in = from.pixels();
        for (int y = 0; y < h; y++) {
            int y0 = Math.min(y * 2, from.height() - 1);
            int y1 = Math.min(y * 2 + 1, from.height() - 1);
            for (int x = 0; x < w; x++) {
                int x0 = Math.min(x * 2, from.width() - 1);
                int x1 = Math.min(x * 2 + 1, from.width() - 1);
                for (int c = 0; c < channels; c++) {
                    int a = in[(y0 * from.width() + x0) * channels + c];
                    int b = in[(y0 * from.width() + x1) * channels + c];
                    int d = in[(y1 * from.width() + x0) * channels + c];
                    int e = in[(y1 * from.width() + x1) * channels + c];
                    if (signed) {
                        out[(y * w + x) * channels + c] = (byte) Math.round((a + b + d + e) / 4.0f);
                    } else {
                        out[(y * w + x) * channels + c] =
                                (byte) (((a & 255) + (b & 255) + (d & 255) + (e & 255) + 2) >> 2);
                    }
                }
            }
        }
        return new Level(w, h, out);
    }

    // ------------------------------------------------------------------ colours

    private static byte[] colours(byte[] in, int at, int format, int w, int h) {
        byte[] out = new byte[w * h * 4];
        switch (format) {
            case 14, 15, 16 -> blocks(in, at, format, w, h, out);
            case 33 -> {
                byte[] xy = normals(in, at, format, w, h);
                for (int i = 0; i < w * h; i++) {
                    put(out, i, xy[i * 2] + 128, xy[i * 2 + 1] + 128, 255, 255);
                }
            }
            case 0 -> {
                for (int i = 0; i < w * h; i++) {
                    put(out, i, 255, 255, 255, in[at + i]);
                }
            }
            case 1 -> {
                for (int i = 0; i < w * h; i++) {
                    put(out, i, in[at + i], in[at + i], in[at + i], 255);
                }
            }
            case 2 -> {
                for (int i = 0; i < w * h; i++) {
                    put(out, i, in[at + i], in[at + i], in[at + i], in[at + i]);
                }
            }
            case 3 -> {
                for (int i = 0; i < w * h; i++) {
                    put(out, i, in[at + i * 2], in[at + i * 2], in[at + i * 2], in[at + i * 2 + 1]);
                }
            }
            case 9 -> {
                for (int i = 0; i < w * h; i++) {
                    int v = in[at + i * 2] & 255 | (in[at + i * 2 + 1] & 255) << 8;
                    put(out, i, (v >> 8 & 15) * 17, (v >> 4 & 15) * 17, (v & 15) * 17, (v >> 12) * 17);
                }
            }
            case 10, 11 -> {
                for (int i = 0; i < w * h; i++) {
                    put(out, i, in[at + i * 4 + 2], in[at + i * 4 + 1], in[at + i * 4],
                            format == 10 ? 255 : in[at + i * 4 + 3]);
                }
            }
            case 22 -> {
                for (int i = 0; i < w * h; i++) {
                    put(out, i, in[at + i * 2] + 128, in[at + i * 2 + 1] + 128, 255, 255);
                }
            }
            case 25 -> {
                ByteBuffer half = ByteBuffer.wrap(in).order(ByteOrder.LITTLE_ENDIAN);
                for (int i = 0; i < w * h; i++) {
                    put(out, i, unit(half, at + i * 8), unit(half, at + i * 8 + 2), unit(half, at + i * 8 + 4),
                            unit(half, at + i * 8 + 6));
                }
            }
            default -> throw new IllegalArgumentException("pixel format " + format);
        }
        return out;
    }

    private static int unit(ByteBuffer half, int at) {
        return Math.round(Math.clamp(Float.float16ToFloat(half.getShort(at)), 0.0f, 1.0f) * 255.0f);
    }

    private static void put(byte[] out, int pixel, int r, int g, int b, int a) {
        out[pixel * 4] = (byte) r;
        out[pixel * 4 + 1] = (byte) g;
        out[pixel * 4 + 2] = (byte) b;
        out[pixel * 4 + 3] = (byte) a;
    }

    /** One picture packed as bc3, as red, green, blue and alpha. */
    static byte[] unpack(byte[] in, int at, int w, int h) {
        byte[] out = new byte[w * h * 4];
        blocks(in, at, 16, w, h, out);
        return out;
    }

    private static void blocks(byte[] in, int at, int format, int w, int h, byte[] out) {
        int[] r = new int[4];
        int[] g = new int[4];
        int[] b = new int[4];
        int[] a = new int[8];
        for (int by = 0; by < h; by += 4) {
            for (int bx = 0; bx < w; bx += 4) {
                int colour = format == 14 ? at : at + 8;
                int c0 = in[colour] & 255 | (in[colour + 1] & 255) << 8;
                int c1 = in[colour + 2] & 255 | (in[colour + 3] & 255) << 8;
                r[0] = (c0 >> 11) * 255 / 31;
                g[0] = (c0 >> 5 & 63) * 255 / 63;
                b[0] = (c0 & 31) * 255 / 31;
                r[1] = (c1 >> 11) * 255 / 31;
                g[1] = (c1 >> 5 & 63) * 255 / 63;
                b[1] = (c1 & 31) * 255 / 31;
                boolean four = format != 14 || c0 > c1;
                for (int i = 0; i < 3; i++) {
                    int[] c = i == 0 ? r : i == 1 ? g : b;
                    c[2] = four ? (2 * c[0] + c[1]) / 3 : (c[0] + c[1]) / 2;
                    c[3] = four ? (c[0] + 2 * c[1]) / 3 : 0;
                }
                int bits = in[colour + 4] & 255 | (in[colour + 5] & 255) << 8 | (in[colour + 6] & 255) << 16
                        | in[colour + 7] << 24;
                long alpha = 0;
                if (format == 16) {
                    ramp(a, in[at] & 255, in[at + 1] & 255, 0, 255);
                    for (int i = 0; i < 6; i++) {
                        alpha |= (long) (in[at + 2 + i] & 255) << 8 * i;
                    }
                } else if (format == 15) {
                    for (int i = 0; i < 8; i++) {
                        alpha |= (long) (in[at + i] & 255) << 8 * i;
                    }
                }
                for (int p = 0; p < 16; p++) {
                    int x = bx + (p & 3);
                    int y = by + (p >> 2);
                    if (x >= w || y >= h) {
                        continue;
                    }
                    int k = bits >> 2 * p & 3;
                    int opacity = switch (format) {
                        case 14 -> four || k != 3 ? 255 : 0;
                        case 15 -> (int) (alpha >> 4 * p & 15) * 17;
                        default -> a[(int) (alpha >> 3 * p & 7)];
                    };
                    put(out, y * w + x, r[k], g[k], b[k], opacity);
                }
                at += format == 14 ? 8 : 16;
            }
        }
    }

    private static void ramp(int[] out, int a, int b, int low, int high) {
        out[0] = a;
        out[1] = b;
        if (a > b) {
            for (int i = 1; i < 7; i++) {
                out[i + 1] = Math.round(((7 - i) * a + i * b) / 7.0f);
            }
        } else {
            for (int i = 1; i < 5; i++) {
                out[i + 1] = Math.round(((5 - i) * a + i * b) / 5.0f);
            }
            out[6] = low;
            out[7] = high;
        }
    }

    // ------------------------------------------------------------------ normal maps

    /** Tangent-space x and y as signed bytes. Flat is zero. */
    private static byte[] normals(byte[] in, int at, int format, int w, int h) {
        byte[] out = new byte[w * h * 2];
        if (format == 22) {
            System.arraycopy(in, at, out, 0, out.length);
            return out;
        }
        if (format == 33) {
            int[] ramp = new int[8];
            for (int by = 0; by < h; by += 4) {
                for (int bx = 0; bx < w; bx += 4) {
                    for (int channel = 0; channel < 2; channel++) {
                        ramp(ramp, in[at], in[at + 1], -127, 127);
                        long bits = 0;
                        for (int i = 0; i < 6; i++) {
                            bits |= (long) (in[at + 2 + i] & 255) << 8 * i;
                        }
                        for (int p = 0; p < 16; p++) {
                            int x = bx + (p & 3);
                            int y = by + (p >> 2);
                            if (x < w && y < h) {
                                out[(y * w + x) * 2 + channel] = (byte) ramp[(int) (bits >> 3 * p & 7)];
                            }
                        }
                        at += 8;
                    }
                }
            }
            return out;
        }
        // The few normal maps saved as pictures are read the way Halo reads them: straight, never negative.
        byte[] picture = colours(in, at, format, w, h);
        for (int i = 0; i < w * h; i++) {
            out[i * 2] = (byte) ((picture[i * 4] & 255) >> 1);
            out[i * 2 + 1] = (byte) ((picture[i * 4 + 1] & 255) >> 1);
        }
        return out;
    }
}
