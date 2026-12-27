package dev.halo3mc.client;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * Whoever draws comes first. Minecraft gives the building of land as many threads as the processor has, all of them as
 * important as the one that draws; whenever land comes in, that one then runs at half its speed for a second or two.
 */
public final class Threads implements PreLaunchEntrypoint {
    private static final String MOST = "max.bg.threads";
    private static final int LOW = 3;

    @Override
    public void onPreLaunch() {
        if (System.getProperty(MOST) == null) {
            // Half of what there is are the same cores counted twice.
            System.setProperty(MOST, Integer.toString(Math.max(2, Runtime.getRuntime().availableProcessors() / 2 - 1)));
        }
    }

    /** Called by the drawing thread itself. */
    static void begin() {
        Thread.currentThread().setPriority(Thread.MAX_PRIORITY);
        Thread keeper = new Thread(() -> {
            // They come and go, and a new one is as important as whoever happened to ask for it.
            Thread[] all = new Thread[256];
            while (true) {
                ThreadGroup group = Thread.currentThread().getThreadGroup();
                while (group.getParent() != null) {
                    group = group.getParent();
                }
                int n = group.enumerate(all, true);
                for (int i = 0; i < n; i++) {
                    if (all[i].getPriority() != LOW && helps(all[i].getName())) {
                        all[i].setPriority(LOW);
                    }
                    all[i] = null;
                }
                try {
                    Thread.sleep(3000L);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "Halo3MC threads");
        keeper.setDaemon(true);
        keeper.setPriority(LOW);
        keeper.start();
    }

    /** Whether nothing on the screen waits for it. */
    static boolean helps(String name) {
        return name.startsWith("Worker-") || name.startsWith("IO-Worker") || name.startsWith("halo3mc ") || name.startsWith("Halo textures") || name.startsWith("Halo3MC ")
                || name.startsWith("ForkJoinPool.commonPool") || name.startsWith("Download-");
    }
}
