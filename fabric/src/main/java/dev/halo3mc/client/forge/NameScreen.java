package dev.halo3mc.client.forge;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** One line to write a name into. */
final class NameScreen extends Screen {
    private static final int WIDE = 220;
    private final String now;
    private final Consumer<String> take;
    private EditBox line;

    NameScreen(String title, String now, Consumer<String> take) {
        super(Component.literal(title));
        this.now = now;
        this.take = take;
    }

    @Override
    protected void init() {
        line = new EditBox(font, (width - WIDE) / 2, height / 2 - 10, WIDE, 20, title);
        line.setMaxLength(28);
        line.setValue(now);
        addRenderableWidget(line);
        setInitialFocus(line);
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (key.key() == InputConstants.KEY_RETURN || key.key() == InputConstants.KEY_NUMPADENTER) {
            String name = line.getValue().strip();
            if (!name.isEmpty()) {
                take.accept(name);
                onClose();
            }
            return true;
        }
        return super.keyPressed(key);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int x, int y, float part) {
        super.extractRenderState(gui, x, y, part);
        gui.centeredText(font, title, width / 2, height / 2 - 30, 0xFFBFE4FF);
        gui.centeredText(font, Component.literal("Enter to keep it, Esc to leave it"), width / 2, height / 2 + 18, 0xFF8CA0B4);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
