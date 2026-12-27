package dev.halo3mc.client.menu;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.halo3mc.client.fx.FxPicture;
import dev.halo3mc.client.fx.ScreenLook;
import dev.halo3mc.client.hud.HudCanvas;
import dev.halo3mc.client.hud.HudFont;
import dev.halo3mc.client.hud.HudKeys;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2f;
import org.joml.Vector4f;

/** A ring of light that closes while a world gets ready, on black, the way Halo waits. Drawn by us, light by light. */
public final class Loading {
    private static final int BLOCKS = 96;
    private static final float RADIUS = 118.0f;
    /** Seconds the world takes to come out of the black. */
    private static final float OUT = 0.9f;
    /** What is worth knowing; the odd letters are Halo's buttons, shown as the keys they are on. */
    private static final String[] TIPS = {
        "Shields come back on their own. Give them a moment behind cover.",
        "Throw a grenade with \ue449, and go to another kind with \ue4f0.",
        "A blow to the back with \ue447 brings down almost anyone.",
        "Hold \ue445 next to a gun, a turret or a seat to take it.",
        "An overcharged Plasma Pistol takes all shields and stops a vehicle dead.",
        "Shoot at a Scarab's legs long enough and it kneels. Then get on board.",
        "The Flood does not care about headshots. Shotguns, blades and fire are another matter.",
        "Grunts run when their leader falls.",
        "Brutes lose their temper with their armour. Be ready to step aside.",
        "Needles that stay in someone go off together.",
        "A Hunter's back is orange for a reason.",
        "Marines take the free seats of your Warthog.",
    };

    private static float progress = -1.0f;
    private static float shown;
    private static long asked;
    private static long began;
    /** Set when a picture is to be the ring, until that picture is drawn. */
    private static boolean wanted;
    /** Whether the world has still to come out of the black, and since when it does. */
    private static boolean hidden;
    private static long opening;
    private static int tip;
    private static final HudCanvas CANVAS = new HudCanvas();

    private Loading() {
    }

    /** Tells it how far things are, 0 to 1, or less than nothing when nobody knows. Call for every picture that waits. */
    public static void at(float share) {
        long now = System.nanoTime();
        if (now - asked > 3_000_000_000L) {
            began = now;
            shown = 0.0f;
            tip = Math.floorMod((int) (now >> 20), TIPS.length);
        }
        asked = now;
        wanted = true;
        hidden = true;
        opening = 0;
        progress = share;
    }

    /** Whether the picture that is being drawn is the ring's. */
    static boolean take() {
        boolean was = wanted;
        wanted = false;
        return was;
    }

    /** How black the world still is just after it is there, 0 to 1. */
    public static float black() {
        if (!hidden) {
            return 0.0f;
        }
        long now = System.nanoTime();
        opening = opening == 0 ? now : opening;
        float since = (now - opening) / 1.0e9f;
        hidden = since < OUT;
        return Math.clamp(1.0f - (since - 0.1f) / (OUT - 0.1f), 0.0f, 1.0f);
    }

    /** The light of one block of the ring: how bright it is and how white. */
    private static float light(int block, float part, float seconds) {
        float at = block / (float) BLOCKS;
        if (part < 0.0f) {
            float behind = (seconds * 0.45f - at) % 1.0f;
            behind = behind < 0.0f ? behind + 1.0f : behind;
            return 0.10f + 0.9f * Math.max(0.0f, 1.0f - behind * 2.6f);
        }
        float past = part - at;
        float edge = Math.max(0.0f, 1.0f - Math.abs(past) * 22.0f);
        float still = past >= 0.0f ? 0.55f + 0.10f * (float) Math.sin(seconds * 2.4f - at * 12.566f) : 0.07f;
        return Math.min(1.2f, still + edge * 0.7f);
    }

    static void paint(RenderTarget target) {
        long now = System.nanoTime();
        float since = (now - began) / 1.0e9f;
        shown = progress < 0.0f ? -1.0f : shown + (progress - shown) * 0.12f;
        com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().clearColorTexture(target.getColorTexture(), new Vector4f(0.0f, 0.0f, 0.0f, 1.0f));
        float high = Board.lines(target.width, target.height);
        float wide = high * target.width / Math.max(1, target.height);
        float shrink = 720.0f / high;
        float come = Math.clamp(since / 0.7f, 0.0f, 1.0f);
        come = 1.0f - (1.0f - come) * (1.0f - come);
        CANVAS.beginFlat(target.width, target.height);
        Matrix3x2f middle = new Matrix3x2f().scale(shrink).translate(wide * 0.5f, high * 0.46f);
        HudCanvas.Paint paint = new HudCanvas.Paint();
        for (int ring = 0; ring < 3; ring++) {
            float radius = (RADIUS - ring * 11.0f) * (1.25f - 0.25f * come);
            float turn = ring == 0 ? 0.0f : (ring == 1 ? 0.07f : -0.11f) * since;
            for (int i = 0; i < BLOCKS; i++) {
                float bright = ring == 0 ? light(i, shown, since) : (i * 7 + ring * 5) % 11 < 4 ? 0.0f
                        : (ring == 1 ? 0.22f : 0.13f) * (0.7f + 0.3f * (float) Math.sin(since * 1.3f + i));
                if (bright <= 0.01f) {
                    continue;
                }
                float white = Math.clamp(bright - 0.45f, 0.0f, 1.0f);
                int rgb = 0xFF000000 | mix(0x2A, 0xE6, white) << 16 | mix(0x86, 0xF6, white) << 8 | mix(0xE8, 0xFF, white);
                Matrix3x2f at = new Matrix3x2f(middle).rotate(turn + i * 6.2831853f / BLOCKS).translate(0.0f, -radius);
                float half = ring == 0 ? 2.7f : 2.0f;
                float deep = ring == 0 ? 3.0f : 1.1f;
                CANVAS.quad(null, false, at, 0.0f, -half, -deep, half, deep, 0.0f, 0.0f, 1.0f, 1.0f,
                        paint.set(HudCanvas.Kind.SOLID, Math.min(1.0f, bright) * come, rgb));
            }
        }
        CANVAS.endFlat(target);
        FxPicture.INSTANCE.develop(target, new ScreenLook(), new FxPicture.Bloom(0.0f, 1.0f, 1.1f));
        if (HudFont.of("body_text") != null) {
            words(target, wide, high, come);
        }
    }

    private static int mix(int a, int b, float share) {
        return Math.round(a + (b - a) * share);
    }

    private static void words(RenderTarget target, float wide, float high, float come) {
        List<Board.Word> words = new ArrayList<>();
        int bright = Math.round(come * 255.0f) << 24;
        words.add(new Board.Word("LOADING", wide * 0.5f, high * 0.46f - 11.0f, 0.0f, "body_text", bright | Board.colour("hilite") & 0xFFFFFF));
        var world = Minecraft.getInstance().getSingleplayerServer();
        if (world != null) {
            words.add(new Board.Word(world.getWorldData().getLevelName(), wide * 0.5f, high * 0.46f + RADIUS + 26.0f, 0.0f, "large_body_text",
                    bright | Board.colour("hilite") & 0xFFFFFF));
        }
        words.add(new Board.Word(HudKeys.fill(TIPS[tip]), wide * 0.5f, high - 84.0f, 0.0f, "body_text", bright | Board.colour("ice") & 0xFFFFFF));
        Board.say(target, CANVAS, words);
    }

    /** The same ring while the game itself starts, when there is nothing yet to draw it with but plain rectangles. */
    public static void startup(GuiGraphicsExtractor gui, float part, float alpha) {
        int wide = gui.guiWidth();
        int high = gui.guiHeight();
        gui.nextStratum();
        gui.fill(0, 0, wide, high, Math.round(alpha * 255.0f) << 24);
        float seconds = System.nanoTime() / 1.0e9f % 3600.0f;
        float scale = high / Board.lines(wide, high) / 4.0f;
        for (int i = 0; i < BLOCKS; i++) {
            float bright = light(i, part, seconds);
            float white = Math.clamp(bright - 0.45f, 0.0f, 1.0f);
            int rgb = mix(0x2A, 0xE6, white) << 16 | mix(0x86, 0xF6, white) << 8 | mix(0xE8, 0xFF, white);
            gui.pose().pushMatrix();
            gui.pose().translate(wide * 0.5f, high * 0.46f).scale(scale).rotate(i * 6.2831853f / BLOCKS).translate(0.0f, -RADIUS * 4.0f);
            gui.fill(-11, -12, 11, 12, Math.round(Math.min(1.0f, bright) * alpha * 255.0f) << 24 | rgb);
            gui.pose().popMatrix();
        }
    }
}
