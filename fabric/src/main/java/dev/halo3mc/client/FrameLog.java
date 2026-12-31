package dev.halo3mc.client;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Locale;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/**
 * Keeps a note of every picture that came late and what the time went into, in {@code logs/halo3mc-frames.log} beside the
 * game's own log. Nothing is sent anywhere.
 */
public final class FrameLog {
    /** What the time of a picture is counted under. */
    public enum Part { TICK, GATHER, MODELS, EFFECTS, GLOW, HUD, SHADOW, SKY, GROUND, GREEN, CLEAR }

    private static final Part[] PARTS = Part.values();
    /** A picture that takes this much longer than the ones around it is noted. */
    private static final double LATE = 1.7;
    private static final long LEAST = 22_000_000L;
    private static final long SPAN = 10_000_000_000L;
    private static final int FRAMES = 5, STAMPS = 96;

    private static final long[] spent = new long[PARTS.length], began = new long[PARTS.length];
    private static final long[] spentAll = new long[PARTS.length], gpuAll = new long[PARTS.length];
    private static final int[] depth = new int[PARTS.length];
    private static final int[] draws = new int[PARTS.length];
    private static final float[] took = new float[4096];
    private static int pictures, lateOnes, skipped;
    private static long last, spanBegan, gcBefore, gcSeen;
    private static double usual = 16.0e6;
    private static volatile long serverWorst, serverAll;
    private static volatile int serverTicks;
    private static long serverBegan;
    private static final StringBuilder text = new StringBuilder();
    private static Path file;

    // The graphics card's own clock: read some pictures later, so that nobody waits for it.
    private static int[][] stamps;
    private static final byte[][] whose = new byte[FRAMES][STAMPS];
    private static final int[] used = new int[FRAMES];
    private static int slot;
    private static boolean card = true;
    private static long gpuWhole;
    private static int gpuPictures;
    private static double gpuLast;
    private static final double[] gpuPart = new double[PARTS.length];

    private FrameLog() {
    }

    public static void register() {
        Stalls.listen();
        ClientTickEvents.START_CLIENT_TICK.register(mc -> begin(Part.TICK));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> end(Part.TICK));
        ClientTickEvents.START_LEVEL_TICK.register(level -> levelBegan = System.nanoTime());
        ClientTickEvents.END_LEVEL_TICK.register(level -> took("level", System.nanoTime() - levelBegan));
        ServerTickEvents.START_SERVER_TICK.register(server -> serverBegan = System.nanoTime());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long t = System.nanoTime() - serverBegan;
            serverWorst = Math.max(serverWorst, t);
            serverAll += t;
            serverTicks++;
        });
    }

    // What a slow tick was slow at.
    private static final int JOBS = 3;
    private static final String[] job = new String[JOBS];
    private static final long[] jobTook = new long[JOBS];
    private static long levelBegan;

    /** Does something and keeps a note of it when it is among what took longest since the last picture. */
    public static void watch(String what, Runnable does) {
        long from = System.nanoTime();
        does.run();
        took(what, System.nanoTime() - from);
    }

    /** Something the picture had to wait for, wherever it was. */
    public static void note(String what, long nanos) {
        if (nanos > 2_000_000L && RenderSystem.isOnRenderThread()) {
            took(what, nanos);
        }
    }

    private static void took(String what, long t) {
        for (int i = 0; i < JOBS; i++) {
            if (t > jobTook[i]) {
                System.arraycopy(job, i, job, i + 1, JOBS - 1 - i);
                System.arraycopy(jobTook, i, jobTook, i + 1, JOBS - 1 - i);
                job[i] = what;
                jobTook[i] = t;
                return;
            }
        }
    }

    public static void begin(Part part) {
        int i = part.ordinal();
        if (depth[i]++ == 0) {
            began[i] = System.nanoTime();
            if (part != Part.TICK && part != Part.GATHER) stamp(i * 2);
        }
    }

    public static void end(Part part) {
        int i = part.ordinal();
        if (depth[i] > 0 && --depth[i] == 0) {
            spent[i] += System.nanoTime() - began[i];
            if (part != Part.TICK && part != Part.GATHER) stamp(i * 2 + 1);
        }
    }

    public static void count(Part part, int more) {
        draws[part.ordinal()] += more;
    }

    /** A new picture begins, and with it ends the one before. */
    static void next() {
        long now = System.nanoTime();
        long took = now - last;
        last = now;
        Minecraft mc = Minecraft.getInstance();
        stamp(127);
        turn();
        stamp(126);
        if (mc.gui.overlay() != null || mc.isPaused() || took > 5_000_000_000L) {
            clear();
            spanBegan = now;
            pictures = lateOnes = skipped = 0;
            Arrays.fill(spentAll, 0L);
            Arrays.fill(gpuAll, 0L);
            gpuWhole = gpuPictures = 0;
            return;
        }
        if (pictures < FrameLog.took.length) {
            FrameLog.took[pictures++] = took / 1.0e6f;
        }
        for (int i = 0; i < PARTS.length; i++) {
            spentAll[i] += spent[i];
        }
        if (FramePace.screen() > 0.0f && took * 1.0e-9 * FramePace.screen() > 1.4) {
            skipped++;
        }
        if (took > LEAST && took > usual * LATE) {
            if (lateOnes++ < 200) {
                late(mc, took);
            }
        } else {
            usual += (took - usual) * 0.05;
        }
        clear();
        if (now - spanBegan > SPAN) {
            sum(mc, now);
        }
    }

    /** Milliseconds the graphics card lately took for a part of a picture; negative when nobody can tell. */
    public static double card(Part part) {
        return card && stamps != null ? gpuPart[part.ordinal()] : -1.0;
    }

    private static void clear() {
        Arrays.fill(spent, 0L);
        Arrays.fill(depth, 0);
        Arrays.fill(draws, 0);
        Arrays.fill(jobTook, 0L);
    }

    private static void late(Minecraft mc, long took) {
        long gc = collected();
        StringBuilder slow = new StringBuilder();
        for (int i = 0; i < JOBS && jobTook[i] > 3_000_000L; i++) {
            slow.append(String.format(Locale.ROOT, " %s %.1f", job[i], jobTook[i] / 1.0e6));
        }
        line("late %.0f ms:%s  gpu before %.0f  collector %d  entities %d%s", took / 1.0e6, parts(spent, 1), gpuLast, gc - gcSeen, mc.level == null ? 0 : mc.level.getEntityCount(),
                slow.isEmpty() ? "" : "  held up by" + slow);
        gcSeen = gc;
        Stalls.late(took / 1_000_000L);
    }

    private static String parts(long[] of, int over) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < PARTS.length; i++) {
            out.append(String.format(Locale.ROOT, " %s %.1f", PARTS[i].name().toLowerCase(Locale.ROOT), of[i] / 1.0e6 / Math.max(1, over)));
            if (over == 1 && draws[i] > 0) {
                out.append('/').append(draws[i]);
            }
        }
        return out.toString();
    }

    private static void sum(Minecraft mc, long now) {
        float[] all = Arrays.copyOf(took, pictures);
        Arrays.sort(all);
        double whole = 0.0;
        for (float one : all) whole += one;
        int items = 0, things = 0;
        for (Entity e : mc.level == null ? java.util.List.<Entity>of() : mc.level.entitiesForRendering()) {
            things++;
            if (e instanceof net.minecraft.world.entity.item.ItemEntity) items++;
        }
        Runtime memory = Runtime.getRuntime();
        long gc = collected();
        int ticks = Math.max(1, serverTicks);
        if (pictures > 0) {
            line("%.0f a second, middle %.1f ms, 1 in 100 over %.1f, longest %.1f, late %d, screen missed %d;%s;  gpu %.1f:%s;  collector %d ms;  server %.1f, longest %.1f;  "
                            + "memory %d of %d MB;  %s;  things %d, items %d;  %s %s", pictures * 1.0e9 / (now - spanBegan), all[pictures / 2],
                    all[Math.min(pictures - 1, pictures * 99 / 100)], all[pictures - 1], lateOnes, skipped, parts(spentAll, pictures), gpuWhole / 1.0e6 / Math.max(1, gpuPictures),
                    parts(gpuAll, Math.max(2, gpuPictures)), gc - gcBefore, serverAll / 1.0e6 / ticks, serverWorst / 1.0e6,
                    (memory.totalMemory() - memory.freeMemory()) >> 20, memory.maxMemory() >> 20, Stalls.busy(), things, items,
                    mc.level == null ? "title" : mc.level.dimension().identifier().getPath(), mc.player == null ? "" : mc.player.blockPosition().toShortString());
        }
        gcBefore = gc;
        serverWorst = serverAll = 0L;
        serverTicks = 0;
        pictures = lateOnes = skipped = 0;
        Arrays.fill(spentAll, 0L);
        Arrays.fill(gpuAll, 0L);
        gpuWhole = gpuPictures = 0;
        spanBegan = now;
        for (String held = Stalls.next(); held != null; held = Stalls.next()) {
            text.append(held).append('\n');
        }
        write(mc);
    }

    private static long collected() {
        long all = 0;
        for (GarbageCollectorMXBean one : ManagementFactory.getGarbageCollectorMXBeans()) {
            // Some work beside the game for most of the time; only their pauses are felt.
            all += one.getName().endsWith("Cycles") ? 0 : Math.max(0, one.getCollectionTime());
        }
        return all;
    }

    private static void line(String form, Object... what) {
        text.append(LocalTime.now().truncatedTo(ChronoUnit.SECONDS)).append("  ").append(String.format(Locale.ROOT, form, what)).append('\n');
    }

    private static void write(Minecraft mc) {
        String out = text.toString();
        text.setLength(0);
        boolean first = file == null;
        if (first) {
            file = FabricLoader.getInstance().getGameDir().resolve("logs/halo3mc-frames.log");
            Window window = mc.getWindow();
            String head;
            try {
                var info = RenderSystem.getDevice().getDeviceInfo();
                head = info.name() + " (" + info.backendName() + ")";
            } catch (RuntimeException | LinkageError error) {
                head = "?";
            }
            out = String.format(Locale.ROOT, "%s, %d x %d, screen %.2f a second, waits for it %s, limit %d, distance %d, java %s%n", head, window.getWidth(), window.getHeight(),
                    FramePace.screen(), mc.options.enableVsync().get(), mc.options.framerateLimit().get(), mc.options.renderDistance().get(), System.getProperty("java.version")) + out;
        }
        String all = out;
        Util.ioPool().execute(() -> {
            try {
                Files.createDirectories(file.getParent());
                if (first && Files.exists(file)) {
                    Files.move(file, file.resolveSibling("halo3mc-frames-before.log"), StandardCopyOption.REPLACE_EXISTING);
                }
                Files.writeString(file, all, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                // Then there is no log.
            }
        });
    }

    // ------------------------------------------------------------------ the graphics card

    private static void stamp(int what) {
        if (!card || used[slot] >= STAMPS) {
            return;
        }
        try {
            if (stamps == null) {
                if (!"OpenGL".equalsIgnoreCase(RenderSystem.getDevice().getDeviceInfo().backendName())
                        || GL.getCapabilities().glQueryCounter == 0L) {
                    card = false;
                    return;
                }
                stamps = new int[FRAMES][STAMPS];
                for (int[] one : stamps) GL15.glGenQueries(one);
            }
            whose[slot][used[slot]] = (byte) what;
            GL33.glQueryCounter(stamps[slot][used[slot]++], GL33.GL_TIMESTAMP);
        } catch (IllegalStateException | LinkageError error) {
            card = false; // it does not draw with OpenGL
        }
    }

    /** The oldest picture's times come in, and its place is used again. */
    private static void turn() {
        if (!card || stamps == null) {
            return;
        }
        slot = (slot + 1) % FRAMES;
        int many = used[slot];
        used[slot] = 0;
        if (many < 2 || GL15.glGetQueryObjecti(stamps[slot][many - 1], GL15.GL_QUERY_RESULT_AVAILABLE) == 0) {
            return;
        }
        long first = 0L, end = 0L;
        long[] from = new long[PARTS.length], sum = new long[PARTS.length];
        for (int i = 0; i < many; i++) {
            long at = GL33.glGetQueryObjecti64(stamps[slot][i], GL15.GL_QUERY_RESULT);
            int what = whose[slot][i];
            if (i == 0) first = at;
            end = at;
            if (what >= 126) continue;
            if ((what & 1) == 0) from[what >> 1] = at;
            else sum[what >> 1] += at - from[what >> 1];
        }
        for (int i = 0; i < PARTS.length; i++) {
            gpuAll[i] += sum[i];
            gpuPart[i] = sum[i] / 1.0e6;
        }
        gpuWhole += end - first;
        gpuPictures++;
        gpuLast = (end - first) / 1.0e6;
    }
}
