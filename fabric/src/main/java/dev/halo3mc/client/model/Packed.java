package dev.halo3mc.client.model;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.lwjgl.system.MemoryUtil;

/** Reads what the converter's {@code packed.py} made small. */
public final class Packed {
    /** Steps in a block, and in a texture's width. */
    static final float PLACE = 1.0f / 1024, PICTURE = 1.0f / 8192;

    private Packed() {
    }

    /** Rows of so many bytes, for the graphics card; whoever gets them frees them. */
    static ByteBuffer rows(InputStream in, int count, int wide) throws IOException {
        ByteBuffer out = MemoryUtil.memCalloc(Math.max(32, count * wide)).order(ByteOrder.LITTLE_ENDIAN);
        try {
            byte[] some = new byte[Math.min(count, 1 << 16)];
            unpack(in, wide, count, some, (column, first, length) -> {
                for (int i = 0, at = first * wide + column; i < length; i++, at += wide) {
                    out.put(at, some[i]);
                }
            });
            return out;
        } catch (IOException | RuntimeException e) {
            MemoryUtil.memFree(out);
            throw e;
        }
    }

    /** The same as bytes of the game's own. */
    public static byte[] bytes(InputStream in, int count, int wide) throws IOException {
        byte[] out = new byte[count * wide];
        byte[] some = new byte[Math.min(count, 1 << 16)];
        unpack(in, wide, count, some, (column, first, length) -> {
            for (int i = 0, at = first * wide + column; i < length; i++, at += wide) {
                out[at] = some[i];
            }
        });
        return out;
    }

    /** Numbers of corners. */
    static ByteBuffer corners(InputStream in, int count) throws IOException {
        ByteBuffer out = rows(in, count, 4);
        int at = 0;
        for (int i = 0; i < count; i++) {
            at += out.getInt(i * 4);
            out.putInt(i * 4, at);
        }
        return out;
    }

    /** Turns some numbers of every row from steps into what they stand for. */
    static void floats(ByteBuffer rows, int count, int wide, int from, int many, float step) {
        for (int i = 0, at = from; i < count; i++, at += wide) {
            for (int k = 0; k < many; k++) {
                rows.putFloat(at + k * 4, rows.getInt(at + k * 4) * step);
            }
        }
    }

    private interface Taker {
        void take(int column, int first, int length);
    }

    private static void unpack(InputStream in, int columns, int count, byte[] some, Taker to) throws IOException {
        byte[] head = in.readNBytes(4);
        if (head.length < 4) {
            throw new EOFException("it is cut short");
        }
        int left = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt();
        if (count == 0) {
            in.skipNBytes(left);
            return;
        }
        byte[] raw = new byte[1 << 16];
        Inflater inflater = new Inflater();
        try {
            for (int column = 0; column < columns; column++) {
                for (int first = 0; first < count; ) {
                    int want = Math.min(some.length, count - first);
                    int got = 0;
                    while (got < want) {
                        int n = inflater.inflate(some, got, want - got);
                        got += n;
                        if (n == 0) {
                            int more = inflater.needsInput() && left > 0 ? in.read(raw, 0, Math.min(left, raw.length)) : -1;
                            if (more < 0) {
                                throw new EOFException("it is cut short");
                            }
                            left -= more;
                            inflater.setInput(raw, 0, more);
                        }
                    }
                    to.take(column, first, got);
                    first += got;
                }
            }
            in.skipNBytes(left);
        } catch (DataFormatException e) {
            throw new IOException("it is broken", e);
        } finally {
            inflater.end();
        }
    }
}
