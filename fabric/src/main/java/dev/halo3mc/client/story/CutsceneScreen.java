package dev.halo3mc.client.story;

import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.client.HaloCameraOwner;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.couch.Seats;
import dev.halo3mc.client.hud.HudFrontier;
import dev.halo3mc.client.input.Gamepad;
import dev.halo3mc.story.Cutscene;
import dev.halo3mc.story.CutsceneSpec;
import dev.halo3mc.story.Script;
import net.minecraft.core.BlockPos;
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

    private final Cutscene.StartPayload session;
    private CutsceneSpec.Definition def;
    private Script.Scene dialogue;
    /** Halo's own, when it is one of those. */
    private dev.halo3mc.client.film.Film film;
    private final org.joml.Vector3f filmed = new org.joml.Vector3f();
    private final org.joml.Quaternionf turned = new org.joml.Quaternionf();
    private float wide = 50.0f;
    private long seen;
    private Pose pose;
    private int nextTalk;
    private double cueAt;
    private double totalDuration;
    private double startedAt;
    private int warming;
    /** When it was asked for, since when the picture goes dark for it, and how long that takes: what one sees goes on until then. */
    private final double opened = Seats.clock();
    private double dims = Double.NaN;
    private static final double DIM = 0.24, BARS = 0.35, TOO_LONG = 1.4;
    /** Whether anything of it has been seen yet. */
    private boolean first = true;
    private int readyTicks;
    private boolean propReady;
    private Entity focus;
    private Vec3 lastTarget;
    private CutsceneSpec.Shot lastShot;
    private double lift;
    private final Vec3 anchor;
    private final Vec3 forward;
    private final Vec3 right;
    private final float baseYaw;
    private final int focusEntityId;
    private int heldKey;
    private boolean padHolding;
    private double heldSince;
    private double reach = 1.0;
    private boolean told;
    private boolean gone;
    /** Whether everybody who watches can see it by now, what this one has said of it, and who wants to get on. */
    private boolean going;
    private boolean saidReady;
    private boolean shows;
    private boolean voted;
    private int votes;
    private int of = 1;
    /** Where he stands when the scene plays so far away that the land about him is gone meanwhile; else null. */
    private final Vec3 home;
    /** Ticks for which that far land has been drawn behind the black. */
    private int settles;

    private CutsceneScreen(CutsceneSpec.Definition def, Cutscene.StartPayload payload) {
        super(Component.literal(def.title().isEmpty() ? "Cutscene" : def.title()));
        this.session = payload;
        this.anchor = new Vec3(payload.x(), payload.y(), payload.z());
        this.baseYaw = payload.yaw();
        this.forward = Vec3.directionFromRotation(0.0f, baseYaw);
        this.right = new Vec3(-forward.z, 0.0, forward.x);
        this.focusEntityId = payload.focusEntityId();
        Vec3 stands = Minecraft.getInstance().player.position();
        this.home = !def.film().isEmpty() && def.room().isEmpty() && Cutscene.far(stands, anchor) ? stands : null;
        begin(def);
    }

    private void begin(CutsceneSpec.Definition part) {
        def = part;
        film = part.film().isEmpty() ? null : dev.halo3mc.client.film.Film.start(part.film(), anchor, baseYaw);
        totalDuration = film == null ? part.playbackSeconds() : film.seconds();
        dialogue = Script.scene(part.scene());
        Talks.prepare(dialogue);
        nextTalk = 0;
        cueAt = 0.0;
        startedAt = Double.NaN;
        warming = readyTicks = 0;
        lastShot = null;
        focus = null;
        lastTarget = null;
        reach = 1.0;
        if (!part.next().isEmpty()) {
            dev.halo3mc.client.film.Soon.expects(List.of(part.next()));
        }
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(Cutscene.SoonPayload.TYPE, (payload, ctx) -> dev.halo3mc.client.film.Soon.expects(payload.ids()));
        ClientPlayNetworking.registerGlobalReceiver(Cutscene.StartPayload.TYPE, (payload, ctx) -> open(payload));
        ClientPlayNetworking.registerGlobalReceiver(Cutscene.StandsPayload.TYPE, (payload, ctx) -> {
            if (ctx.client().gui.screen() instanceof CutsceneScreen screen && screen.session.session().equals(payload.session())) {
                screen.stands(payload);
            }
        });
    }

    private static void open(Cutscene.StartPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        CutsceneSpec.Definition def = CutsceneSpec.get(payload.id());
        if (mc.level == null || mc.player == null || def == null || def.shots().isEmpty()) {
            return;
        }
        CutsceneScreen screen = new CutsceneScreen(def, payload);
        mc.gui.setScreen(screen);
        Talks.opens(payload.session());
    }

    private void stands(Cutscene.StandsPayload now) {
        going |= now.going();
        votes = now.votes();
        of = now.of();
        if (now.over()) {
            told = true;
            onClose();
        }
    }

    private boolean say(int what) {
        if (minecraft.getConnection() == null || !ClientPlayNetworking.canSend(Cutscene.SayPayload.TYPE)) {
            return false;
        }
        ClientPlayNetworking.send(new Cutscene.SayPayload(session.session(), what));
        return true;
    }

    /** For whoever wants to know how it stands. */
    public boolean begun() {
        return !Double.isNaN(startedAt);
    }

    @Override
    public boolean leads() {
        return begun() || !first || settles > 0;
    }

    public boolean voted() {
        return voted;
    }

    private double elapsed() {
        return Double.isNaN(startedAt) ? 0.0 : Math.max(0.0, Seats.clock() - startedAt);
    }

    public String sceneId() {
        return def.id();
    }

    public double progress() {
        return elapsed() / totalDuration;
    }

    private double authoredTime() {
        return Math.min(def.duration(), elapsed() * def.duration() / totalDuration);
    }

    private Vec3 rotate(Vec3 v) {
        return right.scale(v.x).add(0, v.y, 0).add(forward.scale(v.z));
    }

    /** The server keeps the prop tracked at its final position throughout the flight. */
    public Vec3 propOffset(dev.halo3mc.arena.HaloProp prop) {
        if (def.motion().isEmpty()) return Vec3.ZERO;
        if (prop.getId() == focusEntityId) propReady = true;
        else if (prop.offset().lengthSquared() == 0 || prop.position().distanceToSqr(anchor) > 0.04) return Vec3.ZERO;
        return rotate(def.offset(authoredTime()));
    }

    private boolean ready() {
        if (film != null) {
            return (film.reel.room.isEmpty() || film.reel.room.equals(dev.halo3mc.arena.Arenas.mapOf(minecraft.level))) && film.ready()
                    && (home == null || dev.halo3mc.arena.Terrain.arrived(minecraft.level, BlockPos.containing(anchor), 4));
        }
        if (!minecraft.level.isLoaded(BlockPos.containing(anchor))) return false;
        for (var shot : def.shots()) {
            // Aerial shots can see the tracked model beyond a short terrain streaming radius.
            if (Math.min(shot.from().y, shot.to().y) > 32) continue;
            if (!minecraft.level.isLoaded(BlockPos.containing(anchor.add(rotate(shot.from()))))
                    || !minecraft.level.isLoaded(BlockPos.containing(anchor.add(rotate(shot.to()))))) return false;
        }
        if (focusEntityId < 0 || !def.id().equals(session.id())) return true;
        if (!def.motion().isEmpty()) return propReady;
        focus = minecraft.level.getEntity(focusEntityId);
        return focus != null;
    }

    // Lift the entire dolly path together. Per-frame heightmap clamps jump at every ledge.
    private double clearance(CutsceneSpec.Shot shot) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimensionType().hasSkyLight()
                || Math.max(shot.from().y, shot.to().y) <= 5.5) return -1;
        Vec3 a = anchor.add(rotate(shot.from()));
        Vec3 b = anchor.add(rotate(shot.to()));
        int steps = (int) Math.clamp(Math.ceil(a.distanceTo(b) * 2), 1, 256);
        double rise = 0;
        for (int i = 0; i <= steps; i++) {
            Vec3 p = a.lerp(b, (double) i / steps);
            int surface = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                    Mth.floor(p.x), Mth.floor(p.z));
            rise = Math.max(rise, surface + 2.5 - p.y);
        }
        return rise;
    }

    /** Worked out once for every picture: the game wants to know how wide it sees before it asks where it is, and both must be of the same shot. */
    @Override
    public Pose camera() {
        if (seen != Pictures.number() || pose == null) {
            seen = Pictures.number();
            pose = look();
        }
        return pose;
    }

    private Pose look() {
        if (film != null) {
            film.at(elapsed());
            wide = film.eye(filmed, turned);
            return new Pose(film.origin().add(filmed.x, filmed.y, filmed.z), new org.joml.Quaternionf(turned));
        }
        Minecraft mc = Minecraft.getInstance();
        double t = authoredTime();
        CutsceneSpec.Shot shot = def.shot(t);
        if (shot != lastShot) {
            reach = 1.0;
            lastShot = shot;
            lift = clearance(shot);
        }
        double ease = shot.blend(t);
        Vec3 targetPos = anchor.add(rotate(shot.from().lerp(shot.to(), ease)));
        Vec3 lookAt = anchor.add(rotate(shot.look().lerp(shot.lookTo(), ease)));
        if (focus != null && focus.isAlive()) {
            lastTarget = focus.getEyePosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            if (focus instanceof dev.halo3mc.arena.HaloProp) lastTarget = lastTarget.add(0, 1, 0);
        }
        if (lastTarget != null) lookAt = lastTarget;
        Vec3 safeOrigin = lastTarget != null ? lastTarget : anchor.add(0.0, 1.8, 0.0);
        if (lift >= 0) targetPos = targetPos.add(0, lift, 0);
        // When following an actor, keep the sightline from the subject clear of hills and foliage.
        if (mc.level != null && mc.player != null && (lift < 0 || lastTarget != null)) {
            Vec3 offset = targetPos.subtract(safeOrigin);
            if (offset.lengthSqr() > 1e-6) {
                var hit = mc.level.clip(new ClipContext(safeOrigin, targetPos, ClipContext.Block.VISUAL,
                        ClipContext.Fluid.NONE, mc.player));
                Vec3 clear = HaloCameraOwner.shortOf(safeOrigin, targetPos, hit);
                double limit = clear.distanceTo(safeOrigin) / offset.length();
                reach = Math.min(limit, reach + Pictures.seconds() * 2.5);
                targetPos = safeOrigin.add(offset.scale(reach));
            }
        }

        Vec3 aim = lookAt.subtract(targetPos);
        float yaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-aim.y, Math.max(1e-4, aim.horizontalDistance())));
        return new Pose(targetPos, yaw, Math.clamp(pitch, -80.0f, 80.0f));
    }

    @Override
    public float fov() {
        camera();
        return film == null ? Float.NaN : wide;
    }

    @Override
    public float fovScale() {
        return def.shot(authoredTime()).fov();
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
        // Keep the live Minecraft world completely clear behind the letterbox bars.
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (heldKey == 0 && (key.key() == InputConstants.KEY_SPACE || key.key() == InputConstants.KEY_ESCAPE)) {
            heldKey = key.key();
            heldSince = Seats.clock();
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
                heldSince = Seats.clock();
            }
        } else if (!padNow) {
            padHolding = false;
        }
        if (minecraft == null || minecraft.level == null || minecraft.player == null || !minecraft.player.isAlive() || film == null && !def.film().isEmpty()) {
            onClose();
            return;
        }
        if (home != null && !minecraft.level.isLoaded(BlockPos.containing(home))) {
            minecraft.player.setPos(home); // nothing is under his feet here, but there is
            minecraft.player.setDeltaMovement(Vec3.ZERO);
        }
        Talks.holds(session.session(), skipping() && !voted ? heldSince : Double.NaN);
        if (!voted && skipping() && Seats.clock() - heldSince >= HOLD_SKIP) {
            voted = true;
            if (!say(Cutscene.SayPayload.SKIP)) {
                onClose();
                return;
            }
        }
        if (Double.isNaN(startedAt)) {
            readyTicks = ready() ? readyTicks + 1 : 0;
            if (++warming < (film == null ? 160 : 500) && readyTicks < (film == null ? 8 : 1)) return;
            if (!saidReady) {
                saidReady = true;
                if (readyTicks < (film == null ? 8 : 1)) dev.halo3mc.Halo3Mod.LOGGER.warn("Cutscene {} timed out waiting for stage", def.id());
                going |= !say(Cutscene.SayPayload.READY);
            }
            // The server says when everybody is; but nobody waits for ever.
            if (!going && warming < (film == null ? 280 : 620)) return;
            // What he sees goes dark, and out of that it comes.
            if (first && home != null && (++settles < 4 || settles < 80 && !minecraft.levelRenderer.hasRenderedAllSections())) {
                return; // the camera is there already, and what it sees is being built
            }
            if (first && !def.dark() && home == null) {
                dims = Double.isNaN(dims) ? Seats.clock() : dims;
                if (Seats.clock() - dims < DIM) return;
            }
            if (first) {
                dev.halo3mc.Halo3Mod.LOGGER.info("Cutscene {} began {} ms after it was asked for", def.id(), Math.round((Seats.clock() - opened) * 1000.0));
            }
            first = false;
            lastShot = null;
            startedAt = Seats.clock();
            if (!shows) {
                shows = true;
                Talks.shows(session.session());
            }
        }
        if (dialogue != null && nextTalk < def.said().size() && elapsed() >= cueAt) {
            int talk = def.said().get(nextTalk++);
            Talks.cue(session.session(), dialogue, talk, focusEntityId);
            cueAt += dialogue.ticks(talk) / 20.0 + 1.0;
        }
        if (elapsed() >= totalDuration) {
            if (def.next().isEmpty()) onClose();
            else begin(CutsceneSpec.get(def.next()));
        }
    }

    @Override
    public void removed() {
        if (film != null && film == dev.halo3mc.client.film.Film.now()) {
            dev.halo3mc.client.film.Film.stop();
            FallView.blacken(def.dark() || !def.room().isEmpty() || !film.stays() ? 60 : 8);
        }
        if (!gone) {
            gone = true;
            Talks.holds(session.session(), Double.NaN);
            Talks.closes(session.session(), shows);
            if (!told) {
                say(Cutscene.SayPayload.DONE);
            }
        }
        super.removed();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui) {
        double time = elapsed();
        if (film != null && !begun()) {
            film.ready(); // reads on, with every picture
        }
        // The bars come in over what he sees, stay from one part to the next, and go with the last of it.
        double edgeFade = first ? Math.clamp((Seats.clock() - opened) / BARS, 0.0, 1.0)
                : film != null || !def.next().isEmpty() ? 1.0 : Math.clamp((totalDuration - time) / Math.max(0.1, def.fadeOut()), 0.0, 1.0);
        edgeFade = edgeFade * edgeFade * (3.0 - 2.0 * edgeFade);
        int topBar = (int) Math.round(height * 0.135 * edgeFade);
        int botBar = (int) Math.round(height * 0.165 * edgeFade);
        gui.fill(0, 0, width, topBar, 0xFF000000);
        gui.fill(0, height - botBar, width, height, 0xFF000000);

        // Clean black fade at very opening and closing moments.
        if (first) {
            double dark = def.dark() || !def.room().isEmpty() ? 1.0 : home != null ? (Seats.clock() - opened) / DIM : !Double.isNaN(dims) ? (Seats.clock() - dims) / DIM : (Seats.clock() - opened - TOO_LONG) / 0.5;
            gui.fill(0, 0, width, height, (int) Math.round(Math.clamp(dark, 0.0, 1.0) * 255.0) << 24);
        } else if (film != null) {
            dev.halo3mc.client.film.Title words = begun() ? film.title() : null;
            if (words == null || !dev.halo3mc.client.film.Title.drawn()) {
                gui.fill(0, 0, width, height, Math.round((begun() ? film.black() : 1.0f) * 255.0f) << 24);
            }
            if (words != null && !dev.halo3mc.client.film.Title.drawn() && words.seen() > 0.02f) {
                gui.centeredText(font, words.words(), width / 2, height / 2 - 4, Math.round(words.seen() * 255.0f) << 24 | 0xF2F7FC);
            }
        } else if (time < def.fadeIn() * 0.45) {
            int alpha = (int) (255 * (1.0 - time / Math.max(0.05, def.fadeIn() * 0.45)));
            gui.fill(0, 0, width, height, (Math.clamp(alpha, 0, 255) << 24));
        } else if (totalDuration - time < def.fadeOut() * 0.45) {
            int alpha = (int) (255 * (1.0 - (totalDuration - time) / Math.max(0.05, def.fadeOut() * 0.45)));
            gui.fill(0, 0, width, height, (Math.clamp(alpha, 0, 255) << 24));
        }

        // Chapter title card centered in top letterbox bar during opening 4.5 seconds.
        if (!skipping() && !def.title().isEmpty() && time > 0.25 && time < 4.5 && topBar >= 16) {
            gui.centeredText(font, Component.literal(def.title()), width / 2, topBar / 2 - 4, 0xFF94DAFF);
        }

        // Skip hint tucked cleanly into top-right of the top letterbox bar (never overlaps subtitles!).
        // Where all look at one picture it speaks to all of them, and shows whoever holds the button.
        boolean one = Seats.oneScreen();
        double since = one ? Talks.held() : skipping() && !voted ? heldSince : Double.NaN;
        boolean holding = !Double.isNaN(since);
        Component hint = votes > 0 && of > 1 ? Component.literal(one ? votes + " of " + of + " want to skip"
                : (voted ? "Waiting for the others to skip: " : "Hold to skip as well: ") + votes + " of " + of) : SKIP_HINT;
        boolean roomForHint = font.width(def.title()) + 2 * font.width(hint) + 32 < width;
        if (topBar >= 16 && (holding || votes > 0 && of > 1 || time < 3.8 && roomForHint)) {
            int hintW = font.width(hint);
            int hx = width - hintW - 10;
            int hy = topBar / 2 - 4;
            gui.text(font, hint, hx, hy, 0xFF8FA8BF, false);
            if (holding) {
                int len = (int) (Math.clamp((Seats.clock() - since) / HOLD_SKIP, 0.0, 1.0) * hintW);
                gui.fill(hx, hy + 10, hx + hintW, hy + 12, 0xFF223344);
                gui.fill(hx, hy + 10, hx + len, hy + 12, 0xFF94DAFF);
            }
        }

        // Word-wrapped multi-line subtitles cleanly centered in the bottom letterbox bar.
        String rawSub = film != null ? film.said() : HudFrontier.activeSubtitle();
        if (rawSub != null && !rawSub.isEmpty() && botBar >= 22) {
            int maxWrap = Math.clamp(width - 36, 80, 560);
            List<FormattedCharSequence> lines = font.split(Component.literal(rawSub), maxWrap);
            int shown = lines.size();
            int lineH = 10;
            int totalH = shown * lineH;
            int startY = height - Math.max(botBar, totalH + 8) + Math.max(4, (botBar - totalH) / 2);
            if (totalH + 8 > botBar) gui.fill(0, startY - 4, width, height, 0xFF000000);
            for (int i = 0; i < shown; i++) {
                gui.centeredText(font, lines.get(i), width / 2, startY + i * lineH, i == 0 ? 0xFFF2F7FC : 0xFFD9E6F2);
            }
        }
    }
}
