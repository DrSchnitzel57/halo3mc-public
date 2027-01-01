package dev.halo3mc.client.film;

import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.story.LiveCamera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Shows a {@link Film} and nothing else. */
public final class FilmScreen extends Screen implements LiveCamera {
    private final Film film;
    private final Vector3f at = new Vector3f();
    private final Quaternionf turn = new Quaternionf();
    private float wide = 50.0f;
    private long seen;
    private Pose pose;

    public FilmScreen(Film film) {
        super(Component.empty());
        this.film = film;
    }

    /** @return whether the files have it */
    public static boolean open(String name) {
        var player = Minecraft.getInstance().player;
        Film film = Film.start(name, player == null ? net.minecraft.world.phys.Vec3.ZERO : player.position(), player == null ? 0.0f : player.getYRot());
        if (film != null) {
            Minecraft.getInstance().gui.setScreen(new FilmScreen(film));
        }
        return film != null;
    }

    @Override
    public Pose camera() {
        if (seen != Pictures.number() || pose == null) {
            seen = Pictures.number();
            Film.frame();
            wide = film.eye(at, turn);
            pose = new Pose(film.origin().add(at.x, at.y, at.z), new Quaternionf(turn));
        }
        return pose;
    }

    @Override
    public float fov() {
        camera(); // the game asks for this first
        return wide;
    }

    @Override
    public float fovScale() {
        return 1.0f;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean isInGameUi() {
        return true;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor gui) {
    }

    @Override
    public void tick() {
        if (film != Film.now() || film.over()) {
            onClose();
        }
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (key.key() == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
            onClose();
        }
        return true;
    }

    @Override
    public void removed() {
        if (film == Film.now()) {
            Film.stop();
        }
        super.removed();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui) {
        int bar = height / 9;
        gui.fill(0, 0, width, bar, 0xFF000000);
        gui.fill(0, height - bar, width, height, 0xFF000000);
        int black = Math.round(film.black() * 255.0f);
        if (black > 0) {
            gui.fill(0, 0, width, height, black << 24);
        }
        if (!film.said().isEmpty()) {
            gui.centeredText(font, Component.literal(film.said()), width / 2, height - bar / 2 - 4, 0xFFF2F7FC);
        }
    }
}
