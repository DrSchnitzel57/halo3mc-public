package dev.halo3mc.war;

import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.Scarabs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** The battles that are being fought. */
public final class Wars {
    private static final Map<ServerLevel, List<War>> ALL = new WeakHashMap<>();

    private Wars() {
    }

    public static void init() {
        ServerTickEvents.END_LEVEL_TICK.register(Wars::tick);
        ServerTickEvents.END_LEVEL_TICK.register(dev.halo3mc.mind.Lines::tick);
    }

    public static List<War> in(ServerLevel level) {
        return List.copyOf(ALL.getOrDefault(level, List.of()));
    }

    private static void tick(ServerLevel level) {
        List<War> wars = ALL.get(level);
        if (level.getGameTime() % 20 == 0) {
            // A Scarab that was saved in the middle of its battle goes on with it.
            for (HaloScarab scarab : Scarabs.in(level)) {
                if (scarab.wars() && scarab.stage() == HaloScarab.Stage.WALKING && in(level).stream().noneMatch(w -> w.scarab() == scarab)) {
                    wars = ALL.computeIfAbsent(level, l -> new ArrayList<>());
                    wars.add(new War(level, scarab));
                }
            }
        }
        if (wars != null) {
            wars.removeIf(war -> !war.tick());
        }
    }

    /**
     * Begins one.
     *
     * @return why not, or an empty text
     */
    public static String start(ServerLevel level, Vec3 at) {
        String missing = Scarabs.missing();
        if (!missing.isEmpty()) {
            return missing;
        }
        if (dev.halo3mc.match.Matches.of(level) != null) {
            return "Scarabs do not come to matches.";
        }
        if (in(level).stream().anyMatch(w -> w.centre().distanceTo(at) < 300.0)) {
            return "There is a battle here already.";
        }
        ALL.computeIfAbsent(level, l -> new ArrayList<>()).add(new War(level, at));
        return "";
    }

    /** Ends them all; whoever is on the field stays there. */
    public static int stop(ServerLevel level) {
        List<War> gone = ALL.remove(level);
        for (HaloScarab scarab : Scarabs.in(level)) {
            scarab.wars(false);
        }
        return gone == null ? 0 : gone.size();
    }

    /** Ends the one somebody is in the middle of. */
    public static void leave(ServerLevel level, Vec3 at) {
        for (War war : List.copyOf(in(level))) {
            if (war.near(at)) {
                end(war);
                if (war.scarab() != null) {
                    war.scarab().wars(false);
                }
            }
        }
    }

    static void end(War war) {
        List<War> all = ALL.get(war.level);
        if (all != null) {
            all.remove(war);
        }
    }

    public static String info(ServerLevel level) {
        List<String> all = new ArrayList<>();
        in(level).forEach(w -> all.add(w.describe()));
        return all.isEmpty() ? "No battle here. Begin one with /halo3 scarab battle" : String.join("\n", all);
    }

    /** Does not wait for the first troops to be beaten. */
    public static void hurry(ServerLevel level) {
        in(level).forEach(War::call);
    }
}
