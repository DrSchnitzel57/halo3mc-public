package dev.halo3mc.client.story;

import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.client.HaloCameraOwner;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.hud.HudFrontier;
import dev.halo3mc.story.Cutscene;
import dev.halo3mc.story.CutsceneSpec;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/** Live in-world Halo 3.5 cutscene screen with smooth camera splines, letterbox bars, subtitles, and skip. */
public final class CutsceneScreen extends Screen implements LiveCamera {
    private static final double HOLD_SKIP = 0.6;
    private static final Component SKIP_HINT = Component.literal("Hold Space or Esc to skip");

    private final CutsceneSpec.Definition def;
    private final Vec3 anchor;
    private final Vec3 forward;
    private final Vec3 right;
    private final float baseYaw;
    private final int focusEntityId;
    private final double startedAt;
    private int heldKey;
    private double heldSince;
    private double reach = 1.0;
    private boolean notifiedServer;

    private CutsceneScreen(CutsceneSpec.Definition def, Cutscene.StartPayload payload) {
        super(Component.literal(def.title().isEmpty() ? "Cutscene" : def.title()));
        this.def = def;
        this.anchor = new Vec3(payload.x(), payload.y(), payload.z());
        this.baseYaw = payload.yaw();
        this.forward = Vec3.directionFromRotation(0.0f, baseYaw);
        this.right = new Vec3(-forward.z, 0.0, forward.x);
        this.focusEntityId = payload.focusEntityId();
        this.startedAt = Pictures.clock();
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(Cutscene.StartPayload.TYPE, (payload, ctx) ->
                ctx.client().execute(() -> open(payload)));
    }

    private static void open(Cutscene.StartPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        CutsceneSpec.Definition def = CutsceneSpec.get(payload.id());
        if (mc.level == null || mc.player == null || def == null || def.shots().isEmpty()) {
            return;
        }
        mc.gui.setScreen(new CutsceneScreen(def, payload));
    }

    private double elapsed() {
        return Math.max(0.0, Pictures.clock() - startedAt);
    }

    private CutsceneSpec.Shot currentShot(double t) {
        for (CutsceneSpec.Shot s : def.shots()) {
            if (t <= s.end()) {
                return s;
            }
        }
        return def.shots().getLast();
    }

    private Vec3 worldOf(double[] local) {
        return anchor.add(right.scale(local[0])).add(0.0, local[1], 0.0).add(forward.scale(local[2]));
    }

    @Override
    public Pose camera() {
        Minecraft mc = Minecraft.getInstance();
        double t = Math.clamp(elapsed(), 0.0, def.duration());
        CutsceneSpec.Shot shot = currentShot(t);
        double span = Math.max(0.05, shot.end() - shot.start());
        double u = Math.clamp((t - shot.start()) / span, 0.0, 1.0);
        // Smoothstep easing between shot keyframes.
        double ease = u * u * (3.0 - 2.0 * u);

        Vec3 targetPos = worldOf(shot.from()).lerp(worldOf(shot.to()), ease);
        Vec3 lookAt = worldOf(shot.look());
        if (focusEntityId >= 0 && mc.level != null) {
            Entity focus = mc.level.getEntity(focusEntityId);
            if (focus != null && focus.isAlive()) {
                lookAt = focus.getEyePosition();
            }
        }
        Vec3 safeOrigin = anchor.add(0.0, 1.8, 0.0);
        Vec3 offset = targetPos.subtract(safeOrigin);
        if (mc.level != null && mc.player != null && offset.lengthSqr() > 1e-6) {
            var hit = mc.level.clip(new ClipContext(safeOrigin, targetPos, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
            Vec3 clear = HaloCameraOwner.shortOf(safeOrigin, targetPos, hit);
            double limit = clear.distanceTo(safeOrigin) / offset.length();
            reach = Math.min(limit, reach + Pictures.seconds() * 2.5);
            targetPos = safeOrigin.add(offset.scale(reach));
        }

        Vec3 aim = lookAt.subtract(targetPos);
        float yaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-aim.y, Math.max(1e-4, aim.horizontalDistance())));
        return new Pose(targetPos, yaw, Mth.clamp(pitch, -80.0f, 80.0f));
    }

    @Override
    public float fovScale() {
        return currentShot(Math.clamp(elapsed(), 0.0, def.duration())).fov();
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
    public void extractBackground(GuiGraphicsExtractor gui, int x, int y, float partial) {
        // Keep the live Minecraft world completely clear behind the letterbox bars.
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (heldKey == 0 && (key.key() == InputConstants.KEY_SPACE || key.key() == InputConstants.KEY_ESCAPE)) {
            heldKey = key.key();
            heldSince = elapsed();
        }
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent key) {
        if (heldKey == key.key()) {
            heldKey = 0;
        }
        return true;
    }

    @Override
    public void tick() {
        if (minecraft == null || minecraft.player == null || !minecraft.player.isAlive()
                || elapsed() >= def.duration()
                || (heldKey != 0 && elapsed() - heldSince >= HOLD_SKIP)) {
            finish();
        }
    }

    private void finish() {
        if (!notifiedServer) {
            notifiedServer = true;
            if (ClientPlayNetworking.canSend(Cutscene.SkipPayload.TYPE)) {
                ClientPlayNetworking.send(new Cutscene.SkipPayload(def.id()));
            }
        }
        onClose();
    }

    @Override
    public void onClose() {
        if (!notifiedServer) {
            notifiedServer = true;
            if (ClientPlayNetworking.canSend(Cutscene.SkipPayload.TYPE)) {
                ClientPlayNetworking.send(new Cutscene.SkipPayload(def.id()));
            }
        }
        super.onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int x, int y, float partial) {
        double time = elapsed();
        double edgeFade = Math.clamp(Math.min(time / Math.max(0.1, def.fadeIn()),
                (def.duration() - time) / Math.max(0.1, def.fadeOut())), 0.0, 1.0);
        int bar = (int) Math.round(height * 0.12 * edgeFade);
        gui.fill(0, 0, width, bar, 0xFF000000);
        gui.fill(0, height - bar, width, height, 0xFF000000);

        // Subtle dark fade at very start and very end of the cutscene.
        if (time < def.fadeIn() * 0.5) {
            int alpha = (int) (255 * (1.0 - time / Math.max(0.05, def.fadeIn() * 0.5)));
            gui.fill(0, 0, width, height, (Math.clamp(alpha, 0, 255) << 24));
        } else if (def.duration() - time < def.fadeOut() * 0.5) {
            int alpha = (int) (255 * (1.0 - (def.duration() - time) / Math.max(0.05, def.fadeOut() * 0.5)));
            gui.fill(0, 0, width, height, (Math.clamp(alpha, 0, 255) << 24));
        }

        // Chapter title card in top letterbox during opening 3.5 seconds.
        if (!def.title().isEmpty() && time > 0.3 && time < 4.0 && bar >= 14) {
            gui.centeredText(font, Component.literal(def.title()), width / 2, bar / 2 - 4, 0xFF94DAFF);
        }

        // Render active story subtitle cleanly inside the bottom letterbox bar.
        String subtitle = HudFrontier.activeSubtitle();
        if (subtitle != null && !subtitle.isEmpty() && bar >= 14) {
            gui.centeredText(font, Component.literal(subtitle), width / 2, height - bar + 6, 0xFFF2F7FC);
        }

        // Skip hint & hold progress bar.
        if (bar >= 14 && (time < 2.8 || heldKey != 0)) {
            gui.centeredText(font, SKIP_HINT, width / 2, height - 14, 0xFFB8C7D6);
        }
        if (heldKey != 0) {
            int len = (int) (Math.clamp((time - heldSince) / HOLD_SKIP, 0.0, 1.0) * 120);
            gui.fill(width / 2 - 60, height - 4, width / 2 - 60 + len, height - 1, 0xFF94DAFF);
        }
    }
}
