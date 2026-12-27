package dev.halo3mc.client.hud;

import dev.halo3mc.client.hud.HudFile.Motion;
import dev.halo3mc.client.hud.HudFile.Moves;
import dev.halo3mc.client.hud.HudFile.Place;
import dev.halo3mc.client.hud.HudFile.Widget;
import dev.halo3mc.client.model.HaloTextures;
import java.util.IdentityHashMap;
import java.util.Map;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;

/** One HUD in use: which of its parts are showing, since when, and in which of their movements they are. */
public final class HudBoard {
    /** Where on the sheet something hangs that is named rather than measured. */
    public interface Anchors {
        /** Writes the place of an anchor, or returns false when there is none now. */
        boolean at(String anchor, Vector2f out);
    }

    private enum Phase { STARTING, READYING, ACTIVE, LEAVING }

    private static final class Clock {
        boolean shown;
        Phase phase = Phase.ACTIVE;
        /** When this phase began, in seconds. */
        float since;
        /** When it began to flash; not a number while it does not. */
        float flashing = Float.NaN;
    }

    public final HudFile.Board file;
    private final Map<Widget, Clock> clocks = new IdentityHashMap<>();
    /** When what it belongs to was last taken up. */
    private float ready = -1000.0f;
    /** When it was put away; not a number while it is in use. */
    private float left = Float.NaN;

    // what the current movement of a widget says
    private final float[] three = new float[4];
    private float moveX;
    private float moveY;
    private float moveZ;
    private float turn;
    private float scaleX;
    private float scaleY;
    private float alpha;
    private float flash;
    private final float[] seen = new float[4];
    private final Vector2f place = new Vector2f();
    private final Vector2f groupPlace = new Vector2f();
    private final HudCanvas.Paint paint = new HudCanvas.Paint();
    private static final Matrix3x2f TO = new Matrix3x2f();

    public HudBoard(HudFile.Board file) {
        this.file = file;
    }

    /** It has just been taken into the hand, or moved onto the back. */
    public void ready(float now) {
        ready = now;
        left = Float.NaN;
        for (Clock c : clocks.values()) {
            c.shown = false;
        }
    }

    /** It is not in use any more; it may take a moment to go. */
    public void leave(float now) {
        if (Float.isNaN(left)) {
            left = now;
        }
    }

    /** Whether nothing of it moves away any longer. */
    public boolean gone(float now) {
        return !Float.isNaN(left) && now - left > 0.15f;
    }

    /** Draws everything of it that belongs to one layer. */
    public void draw(HudCanvas canvas, HudState state, HudFile.Skin skin, Anchors anchors, String layer, float now) {
        for (Widget group : file.groups) {
            boolean whole = state.allows(group);
            Vector2f origin = null;
            if (whole && (group.place.anchor().equals("parent") || anchors.at(group.place.anchor(), groupPlace))) {
                origin = groupPlace;
                if (group.place.anchor().equals("parent")) {
                    origin.set(0.0f, 0.0f);
                }
                origin.add(group.place.x(), group.place.y());
            }
            for (Widget w : group.inside) {
                String its = w.layer.equals("inherited") ? group.layer : w.layer;
                if (!its.equals(layer)) {
                    continue;
                }
                widget(canvas, state, skin, anchors, group, w, whole && origin != null && state.allows(w), origin, now);
            }
        }
    }

    private void widget(HudCanvas canvas, HudState state, HudFile.Skin skin, Anchors anchors, Widget group, Widget w, boolean allowed,
                        Vector2f origin, float now) {
        Clock clock = clocks.computeIfAbsent(w, k -> new Clock());
        float[] moment = null;
        if (allowed && w.impulses.length > 0) {
            for (int id : w.impulses) {
                float[] m = state.moment(id);
                moment = m != null && (moment == null || m[0] > moment[0]) ? m : moment;
            }
            float length = w.impulse == null ? 1.0f : w.impulse.motion().length / 1000.0f;
            allowed = moment != null && now - moment[0] < length;
        }
        if (allowed && !Float.isNaN(left)) {
            allowed = w.leaving != null && now - left < w.leaving.motion().length / 1000.0f;
        }
        if (!allowed) {
            clock.shown = false;
            clock.flashing = Float.NaN;
            return;
        }
        if (!clock.shown) {
            clock.shown = true;
            clock.since = now;
            clock.phase = w.readying != null && now - ready < 0.1f ? Phase.READYING : w.starting != null ? Phase.STARTING : Phase.ACTIVE;
        }
        Moves moves;
        float since = clock.since;
        if (moment != null) {
            moves = w.impulse;
            since = moment[0];
        } else if (!Float.isNaN(left)) {
            moves = w.leaving;
            since = left;
        } else {
            moves = clock.phase == Phase.READYING ? w.readying : clock.phase == Phase.STARTING ? w.starting : null;
            if (moves != null && moves.by() == 0 && (now - since) * 1000.0f >= moves.motion().length) {
                clock.phase = Phase.ACTIVE;
                clock.since = since = now;
                moves = null;
            }
            if (moves == null) {
                if (w.dies) {
                    return;
                }
                if (w.flashes.length > 0 && state.any(w.flashes) && w.flashing != null) {
                    clock.flashing = Float.isNaN(clock.flashing) ? now : clock.flashing;
                    moves = w.flashing;
                    since = clock.flashing;
                } else {
                    clock.flashing = Float.NaN;
                    moves = w.active;
                }
            }
        }
        float a = moment != null && w.look.a.equals("impulse_value") ? moment[1]
                : state.value(w.look.a.startsWith("grenade_") ? w.look.a + "@" + group.place.anchor() : w.look.a);
        float b = state.value(w.look.b);
        read(moves, moves == null || moves.by() == 0 ? (now - since) * 1000.0f
                : (moves.by() == 1 ? a : b) * moves.motion().length);
        if (alpha <= 0.002f) {
            return;
        }
        Place p = w.place;
        if (p.anchor().equals("parent")) {
            place.set(origin);
        } else if (!anchors.at(p.anchor(), place)) {
            return;
        }
        float wideGroup = p.anchor().equals("parent") ? group.place.scaleX() : 1.0f;
        float highGroup = p.anchor().equals("parent") ? group.place.scaleY() : 1.0f;
        place.add(p.x() * wideGroup + moveX, p.y() * highGroup + moveY);
        float stretch = w.stretch ? canvas.wide / HudFile.WIDE : 1.0f;
        TO.translation(place.x, place.y);
        if (turn != 0.0f) {
            TO.rotate(-turn);
        }
        TO.scale(p.scaleX() * scaleX * stretch * wideGroup, p.scaleY() * scaleY * highGroup);
        look(w, state, skin, a, b);
        if (w.sheet != null) {
            picture(canvas, w);
        } else if (!w.input.isEmpty()) {
            HudFont font = HudFont.of(w.font);
            if (paint.kind == HudCanvas.Kind.SIMPLE) {
                paint.colour[0] = plus(paint.colour[0], paint.colour[2]);
            } else if (paint.kind == HudCanvas.Kind.CROSSHAIR) {
                paint.colour[0] = paint.scalar[0] >= 1.0f ? paint.colour[1] : paint.scalar[0] <= -1.0f ? paint.colour[2] : paint.colour[0];
            }
            if (paint.kind != HudCanvas.Kind.TEXT) {
                paint.scalar[1] = 0.0f;
            }
            canvas.text(font, HudText.number(w.writing, w.input, a, moment != null), TO, p.pinX(), p.pinY(), paint);
        }
    }

    private static int plus(int a, int b) {
        return 0xFF000000 | Math.min(255, (a >> 16 & 255) + (b >> 16 & 255)) << 16 | Math.min(255, (a >> 8 & 255) + (b >> 8 & 255)) << 8
                | Math.min(255, (a & 255) + (b & 255));
    }

    /** Where a movement has got to after some milliseconds. */
    private void read(Moves moves, float time) {
        moveX = moveY = moveZ = turn = flash = 0.0f;
        scaleX = scaleY = alpha = 1.0f;
        seen[0] = seen[1] = 1.0f;
        seen[2] = seen[3] = 0.0f;
        if (moves == null) {
            return;
        }
        Motion m = moves.motion();
        if (moves.by() == 0 && m.length > 0) {
            if (m.loops) {
                time %= m.length;
            } else if (m.swings) {
                time %= m.length * 2;
                time = time > m.length ? m.length * 2 - time : time;
            }
        }
        if (m.position != null) {
            m.position.read(time, three);
            moveX = three[0];
            moveY = three[1];
            moveZ = three[2];
        }
        if (m.turn != null) {
            m.turn.read(time, three);
            turn = three[0];
        }
        if (m.scale != null) {
            m.scale.read(time, three);
            scaleX = three[0];
            scaleY = three[1];
        }
        if (m.alpha != null) {
            m.alpha.read(time, three);
            alpha = three[0];
        }
        if (m.flash != null) {
            m.flash.read(time, three);
            flash = three[0];
        }
        if (m.texture != null) {
            m.texture.read(time, seen);
        }
    }

    /** The shield bar has a colour of its own for somebody nothing can hurt. */
    private static final int INVINCIBLE = HudState.id("invincible");

    private void look(Widget w, HudState state, HudFile.Skin skin, float a, float b) {
        HudFile.Look look = w.look;
        paint.kind = look.kind;
        paint.alpha = alpha;
        boolean invincible = look.kind == HudCanvas.Kind.SHIELD && state.is(INVINCIBLE);
        for (int i = 0; i < 5; i++) {
            String c = look.colours[i];
            paint.colour[i] = 0xFF000000 | (!c.startsWith("custom_color_") ? skin.colour(c)
                    : invincible ? skin.colour("invincible_shield") : look.colour[c.charAt(13) - 'a']);
            String s = look.scalars[i];
            paint.scalar[i] = switch (s) {
                case "external_input_a" -> a;
                case "external_input_b" -> b;
                case "flash_animation" -> flash;
                case "scalar_animation_b" -> 0.0f;
                default -> look.scalar[s.charAt(14) - 'a'];
            };
        }
    }

    private void picture(HudCanvas canvas, Widget w) {
        HaloTextures.Entry picture = HaloTextures.get(w.sheet.path());
        float[] s = w.sheet.sprite(w.sequence, 0);
        float wide = s[2] * w.sheet.wide();
        float high = s[3] * w.sheet.high();
        // The pin counts from the middle of the sprite as its artist set it, in halves of its size.
        float x = -(s[4] * w.sheet.wide() + w.place.pinX() * wide * 0.5f);
        float y = -(s[5] * w.sheet.high() + w.place.pinY() * high * 0.5f);
        if (s[4] == 0.5f && s[2] == 1.0f && w.sheet.sprites().length == 1) {
            x = -(0.5f + w.place.pinX() * 0.5f) * wide;
            y = -(0.5f + w.place.pinY() * 0.5f) * high;
        }
        float u0 = s[0] + s[2] * seen[2];
        float v0 = s[1] + s[3] * seen[3];
        float u1 = u0 + s[2] * seen[0];
        float v1 = v0 + s[3] * seen[1];
        for (int my = 0; my < (w.mirrorY ? 2 : 1); my++) {
            for (int mx = 0; mx < (w.mirrorX ? 2 : 1); mx++) {
                float fx = mx == 0 ? 1.0f : -1.0f;
                float fy = my == 0 ? 1.0f : -1.0f;
                canvas.quad(picture, w.wrap, TO, moveZ, x * fx, y * fy, (x + wide) * fx, (y + high) * fy, u0, v0, u1, v1, paint);
                if (w.extend) {
                    // Whatever its outer edges show goes on to the edges of the picture.
                    float far = 4000.0f;
                    float eu = u1 - 0.5f / w.sheet.wide();
                    float ev = v1 - 0.5f / w.sheet.high();
                    canvas.quad(picture, false, TO, moveZ, (x + wide) * fx, y * fy, far * fx, (y + high) * fy, eu, v0, eu, v1, paint);
                    canvas.quad(picture, false, TO, moveZ, x * fx, (y + high) * fy, (x + wide) * fx, far * fy, u0, ev, u1, ev, paint);
                    canvas.quad(picture, false, TO, moveZ, (x + wide) * fx, (y + high) * fy, far * fx, far * fy, eu, ev, eu, ev, paint);
                }
            }
        }
    }
}
