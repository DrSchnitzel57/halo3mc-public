package dev.halo3mc.client.story;

import java.nio.file.Path;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Clean Halo-styled Survival Campaign launcher: Continue existing campaign or start a fresh random-seed world. */
public final class CampaignScreen extends Screen {
    private final Screen back;
    private Path latest;

    public CampaignScreen(Screen back) {
        super(Component.literal("HALO 3.5 — SURVIVAL CAMPAIGN"));
        this.back = back;
    }

    @Override
    protected void init() {
        latest = CampaignWorld.latestCampaignWorld(minecraft);
        int cx = width / 2;
        int y = height / 2 - 26;
        if (latest != null) {
            addRenderableWidget(Button.builder(Component.literal("Continue Survival Campaign"),
                            b -> CampaignWorld.openOrCreate(this))
                    .bounds(cx - 115, y, 230, 22).build());
            y += 28;
        }
        addRenderableWidget(Button.builder(Component.literal("New Survival Campaign (Random Seed)"),
                        b -> CampaignWorld.createNew(this))
                .bounds(cx - 115, y, 230, 22).build());
        y += 32;
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(cx - 80, y, 160, 20).build());
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(back);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partial) {
        super.extractRenderState(gui, mouseX, mouseY, partial);
        gui.centeredText(font, title, width / 2, height / 2 - 66, 0xFF94DAFF);
        gui.centeredText(font, Component.literal("4-Act open-world Halo 3.5 campaign — ordinary Singleplayer stays untouched."),
                width / 2, height / 2 - 50, 0xFFB8C7D6);
    }
}
