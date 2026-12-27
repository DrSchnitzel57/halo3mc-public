package dev.halo3mc.client.model;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Solid;
import dev.halo3mc.mind.Minds;
import dev.halo3mc.motion.HaloBones;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.loose.BodyPlan;
import java.util.HashSet;
import java.util.Set;

/**
 * Reads what anybody may meet before he meets it, on a thread that is in nobody's way: the first Brute, the first gun
 * of a kind and the first wreck each used to cost a picture or two.
 */
public final class Ahead {
    private static volatile Object of;

    private Ahead() {
    }

    /** Begins, once for every library there is. */
    public static void start() {
        Object now = HaloModels.all();
        if (of == now) {
            return;
        }
        of = now;
        Thread t = new Thread(() -> read(now), "Halo files ahead");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static void read(Object now) {
        long began = System.nanoTime();
        int models = 0;
        try {
            Arms.get();
            Minds.get();
            BodyPlan.get("");
            Set<String> done = new HashSet<>();
            for (HaloModels.Entry e : HaloModels.all()) {
                if (of != now) {
                    return; // the packs have changed, and somebody else goes on
                }
                // What stands on Halo's maps comes with them.
                if (e.id().startsWith("map:") || e.id().startsWith("menu") || e.modelPath() == null || e.modelPath().isEmpty() || !done.add(e.modelPath())) {
                    continue;
                }
                if (HaloModels.model(e.modelPath()) != null) {
                    models++;
                }
                HaloBones.get(e.modelPath());
                if (e.object() != null && e.object().key.endsWith(".vehicle")) {
                    HullLibrary.get(e.id());
                }
                if (e.object() != null) {
                    HaloMotions.get(e.object().animation);
                    e.object().firstPersonAnimation.values().forEach(HaloMotions::get);
                    e.object().firstPerson.values().forEach(HaloModels::model);
                }
            }
            for (Arms.Body b : Arms.get().bodies.values()) {
                Solid.get(b.solid);
            }
        } catch (RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: could not read ahead", e);
        }
        Halo3Mod.LOGGER.info("Halo 3: {} models read ahead in {} ms", models, (System.nanoTime() - began) / 1000000);
    }
}
