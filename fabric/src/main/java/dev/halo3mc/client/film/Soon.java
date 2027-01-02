package dev.halo3mc.client.film;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.sound.Noises;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.story.CutsceneSpec;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.util.Util;

/**
 * Has the scenes of a mission ready before they are wanted: what is in their files is read while somebody walks there, so that one begins in the very picture in
 * which it is asked for.
 */
public final class Soon {
    /** Read, and waiting for their pictures to be sent for, which only whoever draws may do. */
    private static final ConcurrentLinkedQueue<String> READ = new ConcurrentLinkedQueue<>();
    private static final Set<String> ASKED = new LinkedHashSet<>();
    private static final Deque<String> DONE = new ArrayDeque<>();

    private Soon() {
    }

    /** @param ids of scenes, as {@code cutscenes.json} has them */
    public static void expects(Collection<String> ids) {
        for (String id : ids) {
            CutsceneSpec.Definition def = CutsceneSpec.get(id);
            if (def != null && !def.film().isEmpty() && ASKED.add(def.film())) {
                Util.ioPool().execute(() -> read(def.film()));
            }
        }
    }

    private static void read(String film) {
        try {
            Reel reel = Reel.get(film);
            if (reel == null) {
                return;
            }
            Set<String> who = new LinkedHashSet<>();
            for (Reel.Scene s : reel.scenes) {
                for (Reel.Actor a : s.actors()) {
                    who.add(a.id());
                    who.add(a.holds());
                }
                for (int i = 0; s.troupe() != null && i < s.actors().size(); i++) {
                    if (s.troupe().graph(i).length() > 1) {
                        HaloMotions.get(s.troupe().graph(i));
                    }
                }
                for (Reel.Shot x : s.shots()) {
                    x.plays().forEach(p -> HaloMotions.get(p.graph()));
                    for (List<Reel.Cue> cues : List.of(x.lines(), x.sounds())) {
                        cues.stream().map(Reel.Cue::sound).filter(c -> !c.startsWith("-")).forEach(Noises::prepare);
                    }
                }
            }
            for (String id : who) {
                HaloModels.Entry entry = id.isEmpty() ? null : HaloModels.entry(id);
                if (entry != null) {
                    HaloModels.model(entry.modelPath());
                    READ.add(id);
                }
            }
        } catch (RuntimeException e) {
            Halo3Mod.LOGGER.warn("{} could not be read ahead", film, e);
        }
    }

    /** One of them at a time. */
    public static void tick(net.minecraft.client.Minecraft mc) {
        if (mc.level == null) {
            forget();
            dev.halo3mc.client.film.act.InPlay.forget();
            return;
        }
        String id = READ.poll();
        if (id != null && !DONE.contains(id)) {
            DONE.add(id);
            HaloAssembly.of(id); // sends for its pictures
        }
    }

    /** What has been read is gone, as after a change of packs or when nobody plays any more. */
    public static void forget() {
        ASKED.clear();
        DONE.clear();
        READ.clear();
    }
}
