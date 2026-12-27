package dev.halo3mc.client.menu;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.client.hud.HudCanvas;
import dev.halo3mc.client.menu.Picker.Choice;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** One of Halo's lists to choose from, over the world or over the main menu's scene. */
public class ListScreen extends Screen {
    private static final HudCanvas CANVAS = new HudCanvas();
    private static ListScreen shown;

    private final Picker picker;
    private final Screen before;

    /** @param stays whether there is more to do once something has been taken */
    public ListScreen(String title, Supplier<List<Choice>> choices, boolean stays) {
        this(title, choices, stays, null);
    }

    /** @param before what to go back to, or null for the game */
    public ListScreen(String title, Supplier<List<Choice>> choices, boolean stays, Screen before) {
        super(Component.literal(title));
        this.before = before;
        picker = new Picker(title, choices, stays);
        shown = this;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(before);
    }

    private void after() {
        if (picker.done() && Minecraft.getInstance().gui.screen() == this) {
            onClose();
        }
    }

    private float[] at(double x, double y) {
        var target = minecraft.gameRenderer.mainRenderTarget();
        float lines = Board.lines(target.width, target.height) / height;
        return new float[] {(float) x * lines, (float) y * lines};
    }

    @Override
    public void mouseMoved(double x, double y) {
        float[] p = at(x, y);
        picker.moved(p[0], p[1]);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
        float[] p = at(click.x(), click.y());
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            picker.clicked(p[0], p[1]);
        } else {
            picker.back();
        }
        after();
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sideways, double by) {
        picker.scrolled(by);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        boolean used = picker.key(key.key());
        after();
        return used;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor gui, int x, int y, float part) {
        // Halo's own board brings what it needs; without a world the menu's scene goes behind it.
        if (minecraft.level == null) {
            extractPanorama(gui, part);
        }
    }

    /** Draws it over the world. */
    public static void paint(RenderTarget target) {
        Minecraft mc = Minecraft.getInstance();
        if (shown == null) {
            return;
        }
        if (mc.gui.screen() != shown) {
            shown = null;
            return;
        }
        shown.picker.draw(target, CANVAS, System.nanoTime() / 1.0e9f % 3600.0f);
    }
}
