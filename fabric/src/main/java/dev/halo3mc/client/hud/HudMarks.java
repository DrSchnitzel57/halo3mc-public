package dev.halo3mc.client.hud;

import dev.halo3mc.client.Hooks;
import dev.halo3mc.client.model.HaloTextures;
import dev.halo3mc.mark.Marks;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.locale.Language;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector4f;

/** Draws Halo's waypoints over what they mark, and at the rim of the visor for what is not in sight. */
public final class HudMarks {
    private static final String SHEET = "ui/chud/bitmaps/waypoints";
    /** Its pictures are drawn at twice the size they have on a screen this high. */
    private static final int NOBODYS = 0xFFD7DCE2;
    private static final int STORYS = 0xFFFFC45A;
    private static final float SIZE = 0.5f;
    /** Shares of the sheet, from its middle, that waypoints for unseen things keep to. */
    private static final float RIM_X = 0.86f, RIM_Y = 0.64f;
    private static final HudCanvas.Paint PAINT = new HudCanvas.Paint();
    private static final Matrix3x2f TO = new Matrix3x2f();
    private static List<Marks.Mark> marks = List.of();

    private HudMarks() {
    }

    public static void take(List<Marks.Mark> now) {
        marks = List.copyOf(now);
        if (!marks.isEmpty()) {
            HaloTextures.get(SHEET); // it takes a moment to be read
        }
    }

    private static Vec3 place(ClientLevel level, Marks.Mark m, float partial) {
        Entity on = m.entity() < 0 ? null : level.getEntity(m.entity());
        if (on == null) {
            return m.at();
        }
        if (!m.marker().isEmpty()) {
            double[] from = new double[3];
            Matrix4f at = Hooks.spot(on, m.marker(), partial, from, new Matrix4f());
            if (at != null) {
                return new Vec3(from[0] + at.m30(), from[1] + at.m31() + m.up(), from[2] + at.m32());
            }
        }
        return on.getPosition(partial).add(0.0, on.getBbHeight() + m.up(), 0.0);
    }

    /** Where on the sheet the middle of something is seen; false when it is not in the picture. */
    static boolean seen(Entity e, float partial, float wide, Vector2f out) {
        Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Vec3 at = e.getPosition(partial).add(0.0, dev.halo3mc.arms.Bodies.middle(e), 0.0).subtract(camera.position());
        Vector4f clip = camera.getViewRotationProjectionMatrix(new Matrix4f()).transform(new Vector4f((float) at.x, (float) at.y, (float) at.z, 1.0f));
        if (clip.w <= 0.0f || Math.abs(clip.x) > clip.w || Math.abs(clip.y) > clip.w) {
            return false;
        }
        out.set((clip.x / clip.w + 1.0f) * 0.5f * wide, (1.0f - clip.y / clip.w) * 0.5f * HudFile.HIGH);
        return true;
    }

    /**
     * Where on the sheet something is, from where it is in front of the eye.
     *
     * @param out gets the place
     * @return the way to it from the middle, as an angle, when it has to stay at the rim; else NaN
     */
    static float seat(Vector4f clip, float wide, float high, Vector2f out) {
        float x = clip.x / Math.max(1.0e-4f, Math.abs(clip.w));
        float y = -clip.y / Math.max(1.0e-4f, Math.abs(clip.w));
        float far = (float) Math.hypot(x / RIM_X, y / RIM_Y);
        if (clip.w > 0.0f && far <= 1.0f) {
            out.set((x + 1.0f) * 0.5f * wide, (y + 1.0f) * 0.5f * high);
            return Float.NaN;
        }
        if (far < 1.0e-4f) {
            y = 1.0f; // right behind him
            far = 1.0f / RIM_Y;
        }
        out.set((x / far + 1.0f) * 0.5f * wide, (y / far + 1.0f) * 0.5f * high);
        return (float) Math.atan2(y * high, x * wide);
    }

    static void draw(HudCanvas canvas, HudFile.Skin skin, float partial) {
        HudFile file = HudFile.get();
        List<Marks.Mark> own = HudMatch.marks();
        Marks.Mark hand = dev.halo3mc.client.forge.ForgeHand.mark(partial);
        own = hand == null ? own : List.of(hand);
        HudFile.Sheet sheet = file == null || marks.isEmpty() && own.isEmpty() ? null : file.sheets.get(SHEET);
        Minecraft mc = Minecraft.getInstance();
        if (sheet == null || mc.level == null) {
            return;
        }
        Camera camera = mc.gameRenderer.mainCamera();
        Matrix4f view = camera.getViewRotationProjectionMatrix(new Matrix4f());
        HudFont font = HudFont.of("hud_number");
        HudFont words = HudFont.of("full_screen_hud_message");
        HaloTextures.Entry picture = HaloTextures.get(SHEET);
        Vector2f at = new Vector2f();
        List<Marks.Mark> all = own.isEmpty() ? marks : new java.util.ArrayList<>(own);
        if (!own.isEmpty()) {
            all.addAll(marks);
        }
        for (Marks.Mark m : all) {
            Vec3 where = place(mc.level, m, partial).subtract(camera.position());
            float way = seat(view.transform(new Vector4f((float) where.x, (float) where.y, (float) where.z, 1.0f)), canvas.wide, HudFile.HIGH, at);
            boolean rim = !Float.isNaN(way);
            canvas.straighten(at);
            int colour = 0xFF000000 | skin.colour(switch (m.tone()) {
                case NORMAL -> "navpt_normal";
                case NEUTRAL -> "navpt_neutral";
                case ENEMY -> "navpt_enemy";
                case DEAD -> "navpt_dead";
                case STORY -> "navpt_normal";
            });
            boolean story = m.tone() == Marks.Tone.STORY;
            if (story) {
                colour = STORYS;
            }
            if (m.tone() == Marks.Tone.NEUTRAL) {
                colour = NOBODYS; // Halo's grey is light added to the picture, not paint
            }
            if (m.icon() != null && (!rim || m.far())) {
                sprite(canvas, sheet, picture, m.icon().row, m.icon().at, at.x, at.y, 0.0f, story ? SIZE * 1.3f : SIZE, colour);
            } else if (rim) {
                continue; // only what matters shows at the rim
            }
            if (rim) {
                Marks.Icon arrow = Marks.Icon.ARROW;
                sprite(canvas, sheet, picture, arrow.row, arrow.at, at.x + (float) Math.cos(way) * 30.0f, at.y + (float) Math.sin(way) * 30.0f,
                        way - (float) Math.PI * 0.5f, SIZE * 0.7f, colour);
                continue;
            }
            float down = at.y + 16.0f;
            if (m.far()) {
                int far = (int) Math.round(where.length());
                canvas.text(font, far + "m", at.x, down, 0.8f, 0.0f, -1.0f, colour, 1.0f);
                down += 16.0f;
            }
            if (!m.word().isEmpty()) {
                canvas.text(words, Language.getInstance().getOrDefault(m.word(), m.word()), at.x, down, 0.8f, 0.0f, -1.0f, colour, 1.0f);
            }
        }
    }

    private static void sprite(HudCanvas canvas, HudFile.Sheet sheet, HaloTextures.Entry picture, int row, int i, float x, float y, float turn,
                               float scale, int colour) {
        float[] s = sheet.sprite(row, i);
        float w = s[2] * sheet.wide() * scale * 0.5f;
        float h = s[3] * sheet.high() * scale * 0.5f;
        PAINT.set(HudCanvas.Kind.WAYPOINT, 1.0f, colour);
        TO.translation(x, y).rotate(turn);
        canvas.quad(picture, false, TO, 0.0f, -w, -h, w, h, s[0], s[1], s[0] + s[2], s[1] + s[3], PAINT);
    }
}
