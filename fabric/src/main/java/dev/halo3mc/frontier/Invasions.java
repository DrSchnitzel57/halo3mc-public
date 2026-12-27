package dev.halo3mc.frontier;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.war.War;
import dev.halo3mc.war.Wars;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Every now and then, once a base has been held for a while, the Covenant send a Scarab. */
final class Invasions {
    /** Days: from the first base on, and from one to the next at least; and how likely one is on any day after that. */
    private static final int FIRST = 3, BETWEEN = 7;
    private static final float CHANCE = 0.25f;
    private static final Map<ServerLevel, Long> ASKED = new WeakHashMap<>();
    private static final Map<ServerLevel, War> SEEN = new WeakHashMap<>();

    private Invasions() {
    }

    static void tick(ServerLevel level, Frontier f, List<ServerPlayer> all) {
        reward(level, f);
        long time = level.getOverworldClockTime(), day = time / Frontier.DAY, hour = time % Frontier.DAY;
        if (level.dimension() != Level.OVERWORLD || !HaloSettings.naturalSpawns() || level.getDifficulty() == Difficulty.PEACEFUL || hour < 1000 || hour > 9000
                || ASKED.getOrDefault(level, -1L) == day) {
            return;
        }
        Site base = null;
        for (ServerPlayer p : all) {
            base = base == null && level.canSeeSky(p.blockPosition()) ? f.nearest(p.position(), 160.0, s -> s.ours() && !s.fighting()) : base;
        }
        if (base == null) {
            return;
        }
        ASKED.put(level, day);
        if (f.scarab == 0L) {
            f.scarab = day + FIRST; // the first one is some days off yet
            f.changed();
        }
        if (day >= f.scarab && level.getRandom().nextFloat() < CHANCE) {
            come(level, f, base);
        }
    }

    /** @return whether it does */
    static boolean come(ServerLevel level, Frontier f, Site base) {
        double a = level.getRandom().nextDouble() * Math.PI * 2.0;
        Vec3 field = base.at().add(Math.cos(a) * 70.0, 0.0, Math.sin(a) * 70.0);
        if (!Wars.start(level, field).isEmpty()) {
            return false;
        }
        f.scarab = level.getOverworldClockTime() / Frontier.DAY + BETWEEN;
        f.changed();
        for (ServerPlayer p : level.players()) {
            if (base.far(p.position()) < 300.0) {
                FrontierNet.happens(p, "scarab", base);
            }
        }
        return true;
    }

    /** Whoever brings one down has earned something. */
    private static void reward(ServerLevel level, Frontier f) {
        for (War war : Wars.in(level)) {
            if (war.stage() != War.Stage.WON || SEEN.get(level) == war) {
                continue;
            }
            SEEN.put(level, war);
            for (Site s : f.sites()) {
                if (s.ours() && s.far(war.centre()) < 400.0) {
                    s.level = 3;
                    s.orders = Math.min(6, s.orders + 3);
                    Bases.dress(level, s);
                }
            }
            f.changed();
            for (ServerPlayer p : level.players()) {
                if (war.near(p.position()) && !war.scarab().taken()) {
                    FrontierNet.happens(p, "scarab_down", null);
                }
            }
        }
    }

    static int hardness(ServerLevel level) {
        return HaloDifficulty.current(level.getDifficulty()).ordinal();
    }
}
