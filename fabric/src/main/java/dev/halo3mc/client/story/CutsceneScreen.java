package dev.halo3mc.client.story;

import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.client.HaloCameraOwner;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.hud.HudFrontier;
import dev.halo3mc.client.input.Gamepad;
import dev.halo3mc.story.Cutscene;
import dev.halo3mc.story.CutsceneSpec;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/** Live in-world Halo 3.5 cutscene screen with smooth camera splines, letterbox bars, wrapped subtitles, and skip. */
public final class CutsceneScreen extends Screen implements LiveCamera {
    private static final double HOLD_SKIP = 0.6;
    private static final Component SKIP_HINT = Component.literal("Hold Space / Esc / A to skip");

    private final CutsceneSpec.Definition def;
    private final double totalDuration;
    private final Vec3 anchor;
    private final Vec3 forward;
    private final Vec3 right;
    private final float baseYaw;
    private final int focusEntityId;
    private final double startedAt;
    private int heldKey;
    private boolean padHolding;
    private double heldSince;
    private double reach = 1.0;
    private boolean notifiedServer;

    private CutsceneScreen(CutsceneSpec.Definition def, Cutscene.StartPayload payload) {
        super(Component.literal(def.title().isEmpty() ? "Cutscene" : def.title()));
        this.def = def;
        this.totalDuration = Math.max(def.duration(), payload.duration());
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
        Talks.clearForCutscene();
        mc.gui.setScreen(new CutsceneScreen(def, payload));
    }

    private double elapsed() {
        return Math.max(0.0, Pictures.clock() - startedAt);
    }

    private CutsceneSpec.Shot currentShot(double t) {
        // Proportionally stretch shot timeline if spoken dialogue runs longer than the base shot duration.
        double scaled = totalDuration > def.duration() ? t * (def.duration() / totalDuration) : t;
        for (CutsceneSpec.Shot s : def.shots()) {
            if (scaled <= s.end()) {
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
        double t = Math.clamp(elapsed(), 0.0, totalDuration);
        double scaled = totalDuration > def.duration() ? t * (def.duration() / totalDuration) : t;
        CutsceneSpec.Shot shot = currentShot(t);
        double span = Math.max(0.05, shot.end() - shot.start());
        double u = Math.clamp((scaled - shot.start()) / span, 0.0, 1.0);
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
        boolean exterior = targetPos.y > anchor.y + 5.5 || targetPos.distanceToSqr(safeOrigin) > 121.0;
        if (mc.level != null && mc.player != null) {
            if (!exterior) {
                Vec3 offset = targetPos.subtract(safeOrigin);
                if (offset.lengthSqr() > 1e-6) {
                    var hit = mc.level.clip(new ClipContext(safeOrigin, targetPos, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
                    Vec3 clear = HaloCameraOwner.shortOf(safeOrigin, targetPos, hit);
                    double limit = clear.distanceTo(safeOrigin) / offset.length();
                    reach = Math.min(limit, reach + Pictures.seconds() * 2.5);
                    targetPos = safeOrigin.add(offset.scale(reach));
                }
            } else {
                // Exterior establishing shots stay cleanly above hills/cliffs and out of solid blocks.
                int tx = (int) Math.floor(targetPos.x);
                int tz = (int) Math.floor(targetPos.z);
                int surfY = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz);
                if (targetPos.y < surfY + 2.5) {
                    targetPos = new Vec3(targetPos.x, surfY + 2.5, targetPos.z);
                }
                for (int lift = 0; lift < 6 && mc.level.getBlockState(net.minecraft.core.BlockPos.containing(targetPos)).isSolidRender(); lift++) {
                    targetPos = targetPos.add(0.0, 1.2, 0.0);
                }
            }
        }

        Vec3 aim = lookAt.subtract(targetPos);
        float yaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-aim.y, Math.max(1e-4, aim.horizontalDistance())));
        return new Pose(targetPos, yaw, Mth.clamp(pitch, -80.0f, 80.0f));
    }

    @Override
    public float fovScale() {
        return currentShot(Math.clamp(elapsed(), 0.0, totalDuration)).fov();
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

    private boolean skipping() {
        return heldKey != 0 || padHolding;
    }

    @Override
    public void tick() {
        boolean padNow = Gamepad.cutsceneSkipHeld();
        if (padNow && !padHolding) {
            padHolding = true;
            if (heldKey == 0) {
                heldSince = elapsed();
            }
        } else if (!padNow) {
            padHolding = false;
        }
        if (minecraft == null || minecraft.player == null || !minecraft.player.isAlive()
                || elapsed() >= totalDuration
                || (skipping() && elapsed() - heldSince >= HOLD_SKIP)) {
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
                (totalDuration - time) / Math.max(0.1, def.fadeOut())), 0.0, 1.0);
        int topBar = (int) Math.round(height * 0.135 * edgeFade);
        int botBar = (int) Math.round(height * 0.165 * edgeFade);
        gui.fill(0, 0, width, topBar, 0xFF000000);
        gui.fill(0, height - botBar, width, height, 0xFF000000);

        // Clean black fade at very opening and closing moments.
        if (time < def.fadeIn() * 0.45) {
            int alpha = (int) (255 * (1.0 - time / Math.max(0.05, def.fadeIn() * 0.45)));
            gui.fill(0, 0, width, height, (Math.clamp(alpha, 0, 255) << 24));
        } else if (totalDuration - time < def.fadeOut() * 0.45) {
            int alpha = (int) (255 * (1.0 - (totalDuration - time) / Math.max(0.05, def.fadeOut() * 0.45)));
            gui.fill(0, 0, width, height, (Math.clamp(alpha, 0, 255) << 24));
        }

        // Chapter title card centered in top letterbox bar during opening 4.5 seconds.
        if (!def.title().isEmpty() && time > 0.25 && time < 4.5 && topBar >= 16) {
            gui.centeredText(font, Component.literal(def.title()), width / 2, topBar / 2 - 4, 0xFF94DAFF);
        }

        // Skip hint tucked cleanly into top-right of the top letterbox bar (never overlaps subtitles!).
        if (topBar >= 16 && (time < 3.8 || skipping())) {
            int hintW = font.width(SKIP_HINT);
            int hx = width - hintW - 10;
            int hy = topBar / 2 - 4;
            gui.text(font, SKIP_HINT, hx, hy, 0xFF8FA8BF, false);
            if (skipping()) {
                int len = (int) (Math.clamp((time - heldSince) / HOLD_SKIP, 0.0, 1.0) * hintW);
                gui.fill(hx, hy + 10, hx + hintW, hy + 12, 0xFF223344);
                gui.fill(hx, hy + 10, hx + len, hy + 12, 0xFF94DAFF);
            }
        }

        // Word-wrapped multi-line subtitles cleanly centered in the bottom letterbox bar.
        String rawSub = HudFrontier.activeSubtitle();
        if (rawSub != null && !rawSub.isEmpty() && botBar >= 22) {
            int maxWrap = Math.max(240, Math.min(width - 36, 560));
            List<FormattedCharSequence> lines = font.split(Component.literal(rawSub), maxWrap);
            int shown = Math.min(lines.size(), 3);
            int lineH = 10;
            int totalH = shown * lineH;
            int startY = height - botBar + Math.max(4, (botBar - totalH) / 2);
            for (int i = 0; i < shown; i++) {
                gui.centeredText(font, lines.get(i), width / 2, startY + i * lineH, i == 0 ? 0xFFF2F7FC : 0xFFD9E6F2);
            }
        }
    }
}
