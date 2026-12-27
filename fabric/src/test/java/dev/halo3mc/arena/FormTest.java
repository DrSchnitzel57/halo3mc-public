package dev.halo3mc.arena;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The shapes of Halo blocks, and that the converter counts them the way the game does. */
class FormTest {
    /** What {@code converter/h3ek/forms.py} makes of its own list; anything else and maps come out scrambled. */
    private static final long SAMPLES = Long.parseUnsignedLong("13605597364029241555");
    private static final long FACES = Long.parseUnsignedLong("10708761630940529538");

    @Test
    void countsLikeTheConverter() {
        assertEquals(1337, Form.ALL.length);
        assertEquals(623, Form.FULL.number);
        long samples = 0;
        long faces = 0;
        for (Form f : Form.ALL) {
            long bits = 0;
            for (int i = 0; i < 64; i++) {
                bits |= f.holds((i % 4 + 0.5f) / 4, (i / 4 % 4 + 0.5f) / 4, (i / 16 + 0.5f) / 4) ? 1L << i : 0;
            }
            samples = samples * 31 + bits;
            faces = faces * 31 + f.faces.length;
        }
        assertEquals(SAMPLES, samples);
        assertEquals(FACES, faces);
    }

    @Test
    void facesCloseAroundWhatIsFilled() {
        for (Form f : Form.ALL) {
            double volume = 0, x = 0, y = 0, z = 0;
            for (Form.Face face : f.faces) {
                float[] c = face.corners;
                for (int i = 3; i + 5 < c.length; i += 3) {
                    double cx = c[i + 1] * c[i + 5] - c[i + 2] * c[i + 4], cy = c[i + 2] * c[i + 3] - c[i] * c[i + 5], cz = c[i] * c[i + 4] - c[i + 1] * c[i + 3];
                    volume += (c[0] * cx + c[1] * cy + c[2] * cz) / 6;
                    double ax = c[i] - c[0], ay = c[i + 1] - c[1], az = c[i + 2] - c[2], bx = c[i + 3] - c[0], by = c[i + 4] - c[1], bz = c[i + 5] - c[2];
                    x += ay * bz - az * by;
                    y += az * bx - ax * bz;
                    z += ax * by - ay * bx;
                }
            }
            assertEquals(f.volume(), volume, 0.07, "shape " + f.number);
            assertEquals(0, Math.abs(x) + Math.abs(y) + Math.abs(z), 1.0e-5, "shape " + f.number + " is open");
        }
    }

    @Test
    void turnsAndMirrorsComeBack() {
        for (Form f : Form.ALL) {
            assertSame(f, f.turned(4), "shape " + f.number);
            assertSame(f, f.mirrored(true).mirrored(true), "shape " + f.number);
            assertSame(f, f.mirrored(false).mirrored(false), "shape " + f.number);
            Form right = f.turned(1);
            Form other = f.mirrored(true);
            for (int i = 0; i < 64; i++) {
                float x = (i % 4 + 0.4f) / 4, y = (i / 4 % 4 + 0.5f) / 4, z = (i / 16 + 0.6f) / 4;
                if (!f.slanted) {
                    assertEquals(f.holds(x, y, z), right.holds(1 - z, y, x), "shape " + f.number + " turned");
                    assertEquals(f.holds(x, y, z), other.holds(1 - x, y, z), "shape " + f.number + " mirrored");
                }
            }
            assertEquals(f.volume(), right.volume(), 0.02);
        }
    }

    @Test
    void wholeBlocksHideTheirNeighbours() {
        for (int side = 0; side < 6; side++) {
            assertTrue(Form.FULL.covers(side));
        }
        Form slab = Form.lean(0, 2, 2, 2, 2);
        assertTrue(slab.covers(0));
        assertTrue(!slab.covers(1));
        for (Form.Face face : slab.faces) {
            assertTrue(face.side < 0 || Form.FULL.hides(Form.OPPOSITE[face.side], face));
            // Two slabs side by side show nothing where they meet.
            assertTrue(face.side < 2 || slab.hides(Form.OPPOSITE[face.side], face));
        }
    }
}
