package dev.halo3mc.client;

import dev.halo3mc.Halo3Mod;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingStream;

/**
 * What Java itself, or something the drawing thread had to wait for, held the game up with. Java's own recorder tells,
 * and only of what took long, so that listening costs next to nothing. {@link FrameLog} writes it down.
 */
final class Stalls {
    private static final boolean ENABLED = Boolean.getBoolean("halo3mc.stalls");
    private static final Duration LONG = Duration.ofMillis(8);
    /** All of these stop everybody. */
    private static final String[] EVERYBODY = {"jdk.SafepointStateSynchronization", "jdk.ExecuteVMOperation", "jdk.GCPhasePause"};
    /** And these whoever runs into them. */
    private static final String[] ONE = {"jdk.JavaMonitorEnter", "jdk.JavaMonitorWait", "jdk.ThreadPark", "jdk.ThreadSleep", "jdk.FileRead", "jdk.FileWrite",
            "jdk.ZAllocationStall", "jdk.ZPageAllocation"};
    private static final Queue<String> seen = new ConcurrentLinkedQueue<>();
    /** What the drawing thread is asked to be at every so often, for the pictures that come late. */
    private static final String[] AT = {"jdk.ExecutionSample", "jdk.NativeMethodSample"};
    private static final Duration OFTEN = Duration.ofMillis(10);

    private record Look(long at, String what) {
    }

    private record Late(long from, long to) {
    }

    private record Busy(long at, String who, float share) {
    }

    private static final java.util.ArrayDeque<Busy> busy = new java.util.ArrayDeque<>();
    private static final java.util.ArrayDeque<Look> looks = new java.util.ArrayDeque<>();
    private static final Queue<Late> late = new ConcurrentLinkedQueue<>();
    private static volatile float machine;
    private static volatile float game;

    private Stalls() {
    }

    static void listen() {
        if (!ENABLED) return;
        Thread.ofPlatform().daemon().name("Halo3MC stalls").start(() -> {
            try (RecordingStream stream = new RecordingStream()) {
                stream.setMaxAge(Duration.ofSeconds(20));
                for (String name : EVERYBODY) {
                    stream.enable(name).withThreshold(LONG).withoutStackTrace();
                    stream.onEvent(name, e -> note(e, "everybody"));
                }
                for (String name : ONE) {
                    stream.enable(name).withThreshold(LONG).withoutStackTrace();
                    stream.onEvent(name, e -> {
                        if (e.getThread() != null && "Render thread".equals(e.getThread().getJavaName())) {
                            note(e, "drawing");
                        }
                    });
                }
                for (String name : AT) {
                    stream.enable(name).withPeriod(OFTEN);
                    stream.onEvent(name, e -> {
                        if (e.getThread("sampledThread") != null && "Render thread".equals(e.getThread("sampledThread").getJavaName())) {
                            looks.add(new Look(e.getStartTime().toEpochMilli(), where(e.getStackTrace())));
                            while (looks.size() > 1000) looks.remove();
                        }
                    });
                }
                stream.enable("jdk.ThreadCPULoad").withPeriod(Duration.ofSeconds(1));
                stream.onEvent("jdk.ThreadCPULoad", e -> {
                    float share = e.getFloat("user") + e.getFloat("system");
                    if (e.getThread() != null && share > 0.004f) {
                        // Of the whole machine; those of one kind go together.
                        busy.add(new Busy(e.getStartTime().toEpochMilli(), (e.getThread().getJavaName() == null ? e.getThread().getOSName() : e.getThread().getJavaName()).replaceAll("[-# ]*\\d+$", ""), share));
                        while (busy.size() > 2000) busy.remove();
                    }
                });
                stream.onFlush(Stalls::told);
                stream.enable("jdk.CPULoad").withPeriod(Duration.ofSeconds(2));
                stream.onEvent("jdk.CPULoad", e -> {
                    machine = e.getFloat("machineTotal");
                    game = e.getFloat("jvmUser") + e.getFloat("jvmSystem");
                });
                stream.start();
            } catch (RuntimeException | LinkageError e) {
                Halo3Mod.LOGGER.info("Halo 3: Java does not tell what holds it up ({})", e.toString());
            }
        });
    }

    /** A picture came late that ends now. */
    static void late(long milliseconds) {
        if (!ENABLED) return;
        long now = System.currentTimeMillis();
        if (late.size() < 40) {
            late.add(new Late(now - milliseconds, now));
        }
    }

    /** Java hands over what it saw about a second later, all at once. */
    private static void told() {
        long until = System.currentTimeMillis() - 2500L;
        for (Late l = late.peek(); l != null && l.to < until; l = late.peek()) {
            late.poll();
            Map<String, Integer> times = new LinkedHashMap<>();
            for (Look k : looks) {
                if (k.at >= l.from && k.at <= l.to) {
                    times.merge(k.what, 1, Integer::sum);
                }
            }
            if (!times.isEmpty() && seen.size() < 80) {
                StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "%tT  the one of %d ms was at", java.time.LocalTime.ofInstant(java.time.Instant.ofEpochMilli(l.to), java.time.ZoneId.systemDefault()), l.to - l.from));
                times.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(5)
                        .forEach(e -> out.append("  ").append(e.getValue()).append("x ").append(e.getKey()));
                Map<String, Float> by = new LinkedHashMap<>();
                for (Busy b : busy) {
                    if (b.at >= l.to - 200 && b.at < l.to + 1000) {
                        by.merge(b.who, b.share * 100.0f, Float::sum);
                    }
                }
                out.append("  | busy:");
                by.entrySet().stream().sorted(Map.Entry.<String, Float>comparingByValue().reversed()).limit(7).forEach(e -> out.append(String.format(Locale.ROOT, " %s %.0f", e.getKey(), e.getValue())));
                seen.add(out.toString());
            }
        }
    }

    /** What it was at, and who of us or of Minecraft had asked for that. */
    private static String where(RecordedStackTrace trace) {
        if (trace == null || trace.getFrames().isEmpty()) {
            return "?";
        }
        StringBuilder out = new StringBuilder();
        String before = "";
        int named = 0;
        for (var frame : trace.getFrames()) {
            String type = frame.getMethod().getType().getName();
            boolean theirs = type.startsWith("java.") || type.startsWith("jdk.") || type.startsWith("sun.") || type.startsWith("org.lwjgl.") || type.startsWith("it.unimi.");
            if (!out.isEmpty() && (theirs || type.equals(before))) {
                continue;
            }
            out.append(out.isEmpty() ? "" : " < ").append(type.substring(type.lastIndexOf('.') + 1)).append('.').append(frame.getMethod().getName());
            before = type;
            if (++named == 5) {
                break;
            }
        }
        return out.toString();
    }

    private static void note(RecordedEvent e, String whom) {
        if (seen.size() > 50) {
            return;
        }
        // Waiting for the next picture's turn is no trouble.
        if (e.getEventType().getName().equals("jdk.ThreadPark") && e.getDuration().toMillis() < 17) {
            return;
        }
        String why = e.hasField("operation") ? e.getString("operation") : e.hasField("name") ? e.getString("name") : "";
        seen.add(String.format(Locale.ROOT, "%tT  held up %s for %.0f ms: %s %s", java.time.LocalTime.ofInstant(e.getStartTime(), java.time.ZoneId.systemDefault()), whom,
                e.getDuration().toNanos() / 1.0e6, e.getEventType().getName().substring(4), why));
    }

    /** The next thing that was noted, or null. */
    static String next() {
        return seen.poll();
    }

    /** How busy the whole machine is and how much of it is the game, of a hundred. */
    static String busy() {
        if (!ENABLED) return "JFR off";
        return String.format(Locale.ROOT, "processor %.0f, of it the game %.0f", machine * 100.0f, game * 100.0f);
    }
}
