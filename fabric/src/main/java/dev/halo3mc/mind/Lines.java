package dev.halo3mc.mind;

import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mind.Minds.Attitude;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * How a squad fights for a place, the way Halo's objectives have it: whoever holds it meets you in front of it, falls back when enough of them are
 * dead and makes a last stand in the middle; whoever wants it comes in bounds, some firing while the others go on. Who goes round the side, who
 * stands where and when the leader calls it is decided here; everything else each of them does himself, out of his own file.
 */
public final class Lines {
    /** Those who take part, by level, so that they go on without anybody asking. */
    private static final Map<ServerLevel, List<Lines>> ALL = new WeakHashMap<>();
    /** Of those who began, how many are left when they give up the front, and when they stand with their backs to the wall. */
    private static final double FALL_BACK = 0.6, LAST_STAND = 0.34;
    /** How long they stay at one bound when they attack, and how far those are from where they want to go. */
    private static final int BOUND = 15 * 20;
    private static final double[] BOUNDS = {27.0, 14.0};
    /** For trying things out: writes down what is decided. */
    private static final boolean TELLS = Boolean.getBoolean("halo3mc.lines");

    private final Vec3 middle;
    private final double wide;
    private final boolean attack;
    private final Set<UUID> who = new LinkedHashSet<>();
    private int strong, line = -1, since, flanks;
    private long quiet;
    private Vec3 way;

    private Lines(Vec3 middle, double wide, boolean attack) {
        this.middle = middle;
        this.wide = wide;
        this.attack = attack;
    }

    /** These hold what is there. @param wide how far out it goes */
    public static Lines hold(ServerLevel level, Vec3 middle, double wide, Collection<UUID> who) {
        return begin(level, new Lines(middle, Math.clamp(wide, 9.0, 26.0), false), who);
    }

    /** These come for it; more may join them later. */
    public static Lines take(ServerLevel level, Vec3 place) {
        return begin(level, new Lines(place, 16.0, true), List.of());
    }

    private static Lines begin(ServerLevel level, Lines lines, Collection<UUID> who) {
        lines.who.addAll(who);
        List<Lines> all = ALL.computeIfAbsent(level, l -> new ArrayList<>());
        all.removeIf(l -> l.middle.equals(lines.middle) && l.attack == lines.attack && !lines.attack);
        all.add(lines);
        return lines;
    }

    public void joins(HaloMobEntity one) {
        who.add(one.getUUID());
    }

    /** Whether somebody already sees to those who hold this place. */
    public static boolean held(ServerLevel level, Vec3 middle) {
        return ALL.getOrDefault(level, List.of()).stream().anyMatch(l -> !l.attack && l.middle.equals(middle));
    }

    public static void tick(ServerLevel level) {
        List<Lines> all = ALL.get(level);
        if (all != null && level.getGameTime() % 20 == 0) {
            all.removeIf(l -> !l.goes(level));
        }
    }

    // ------------------------------------------------------------------ once a second

    private boolean goes(ServerLevel level) {
        List<HaloMobEntity> here = new ArrayList<>();
        boolean away = false;
        for (UUID id : who) {
            if (level.getEntity(id) instanceof HaloMobEntity m) {
                if (m.isAlive() && !m.isPassenger() && !m.joined() && m.team() != Team.FLOOD) {
                    here.add(m);
                } else {
                    away |= m.isAlive(); // still in the ship that brings him
                }
            } else {
                away = true;
            }
        }
        if (here.isEmpty()) {
            if (!away && !who.isEmpty() || ++quiet > 180) {
                return false; // dead, all of them, or long gone
            }
            return true;
        }
        quiet = 0;
        strong = Math.max(strong, here.size());
        Brain.Known foe = foe(here);
        if (attack) {
            comes(level, here, foe);
        } else {
            holds(level, here, foe);
        }
        since += 20;
        return true;
    }

    /** Whom they know of that is closest to the place. */
    private Brain.Known foe(List<HaloMobEntity> here) {
        Brain.Known best = null;
        for (HaloMobEntity m : here) {
            Brain.Known k = m.brain().target;
            if (k != null && k.sure && (best == null || k.at.distanceToSqr(middle) < best.at.distanceToSqr(middle))) {
                best = k;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ holding

    private void holds(ServerLevel level, List<HaloMobEntity> here, Brain.Known foe) {
        if (foe == null) {
            return; // whoever searches does that by himself
        }
        Vec3 to = foe.at.subtract(middle).multiply(1.0, 0.0, 1.0);
        to = to.length() < 3.0 ? way == null ? new Vec3(1.0, 0.0, 0.0) : way : to.normalize();
        double left = here.size() / (double) strong;
        int now = Math.max(line, strong < 4 ? 0 : left <= LAST_STAND ? 2 : left <= FALL_BACK ? 1 : 0);
        boolean back = now > line && line >= 0;
        if (now != line || way == null || since > 160 && to.dot(way) < 0.6) {
            line = now;
            way = to;
            since = 0;
            if (back) {
                calls(here, foe, line == 1 ? "new_order_fallback" : "new_order_retreat", "fallback", "wave");
            }
            posts(level, here, back);
        } else if (line == 0 && since > 200 && here.size() >= 5 && flanks < 2) {
            since = 0;
            flanks++;
            flank(level, here, foe);
        }
    }

    /** How far out each kind stands in each of the three lines, in parts of how wide the place is. */
    private static double row(HaloMobEntity m, int line) {
        String id = m.faction().id();
        double[] r = id.contains("sniper") || id.contains("heavy") ? new double[] {-0.1, -0.25, -0.3}
                : id.startsWith("jackal") ? new double[] {0.9, 0.45, 0.1}
                : id.contains("captain") || id.contains("chieftain") ? new double[] {0.3, 0.05, -0.1}
                : id.startsWith("grunt") ? new double[] {0.7, 0.3, -0.3}
                : new double[] {0.6, 0.2, -0.1};
        return r[line];
    }

    private void posts(ServerLevel level, List<HaloMobEntity> here, boolean back) {
        Vec3 side = new Vec3(-way.z, 0.0, way.x);
        // Each keeps to the side he is on already, so that nobody runs through the others.
        if (TELLS) {
            dev.halo3mc.Halo3Mod.LOGGER.info("Lines: {} of {} at {} take line {}{}", here.size(), strong, middle, line, back ? ", back" : "");
        }
        here.sort(Comparator.comparingDouble(m -> m.position().subtract(middle).dot(side)));
        for (int i = 0; i < here.size(); i++) {
            HaloMobEntity m = here.get(i);
            boolean brute = m.faction().id().startsWith("brute");
            if (line == 2 && brute) {
                m.keep(null); // he has had enough of standing behind things
                m.brain().mood(Attitude.AGGRESSIVE, 1200);
                continue;
            }
            double across = ((i + 0.5) / here.size() - 0.5) * wide * (line == 0 ? 1.7 : line == 1 ? 1.2 : 0.7), out = row(m, line) * wide;
            List<Vec3> spots = spots(level, m, middle.add(way.scale(out)).add(side.scale(across)), side);
            if (spots.isEmpty()) {
                continue;
            }
            m.keep(spots);
            m.hold(spots.getFirst());
            if (back) {
                m.brain().falls(spots.getFirst());
            }
        }
    }

    /** Places for somebody around one. */
    private static List<Vec3> spots(ServerLevel level, HaloMobEntity m, Vec3 about, Vec3 side) {
        List<Vec3> out = new ArrayList<>();
        Vec3 deep = new Vec3(side.z, 0.0, -side.x);
        double[][] near = {{0, 0}, {2.5, 0.5}, {-2.5, 0.5}, {1.2, -2.5}, {-1.2, -2.5}, {4.0, -1.5}, {-4.0, -1.5}, {0, 2.5}};
        for (double[] n : near) {
            Vec3 at = about.add(side.scale(n[0])).add(deep.scale(n[1]));
            Vec3 ground = Spots.ground(level, m, at.x, at.y, at.z, 7, 9);
            if (ground != null && out.stream().noneMatch(o -> o.distanceToSqr(ground) < 1.0)) {
                out.add(ground);
            }
        }
        return out;
    }

    /** Two of them go round to where he does not look. */
    private void flank(ServerLevel level, List<HaloMobEntity> here, Brain.Known foe) {
        Vec3 to = foe.at.subtract(middle).multiply(1.0, 0.0, 1.0);
        if (to.length() < 14.0 || to.length() > 60.0) {
            return;
        }
        to = to.normalize();
        int turn = level.getRandom().nextBoolean() ? 1 : -1;
        Vec3 side = new Vec3(-to.z * turn, 0.0, to.x * turn);
        List<HaloMobEntity> fit = new ArrayList<>(here);
        fit.removeIf(m -> m.faction().id().startsWith("grunt") || row(m, 0) < 0.5 || m.brain().danger > 6.0f);
        fit.sort(Comparator.comparingDouble(m -> -m.position().subtract(middle).dot(side)));
        int sent = 0;
        for (HaloMobEntity m : fit) {
            List<Vec3> spots = spots(level, m, foe.at.add(side.scale(13.0)).subtract(to.scale(2.0)), side);
            if (spots.size() < 2) {
                return;
            }
            m.keep(spots);
            m.hold(spots.getFirst());
            if (++sent == 2) {
                break;
            }
        }
        if (sent > 0) {
            if (TELLS) {
                dev.halo3mc.Halo3Mod.LOGGER.info("Lines: {} go round the side at {}", sent, middle);
            }
            calls(here, foe, "new_order_flank", "signal_attack", "point");
        }
    }

    // ------------------------------------------------------------------ attacking

    private void comes(ServerLevel level, List<HaloMobEntity> here, Brain.Known foe) {
        double left = here.size() / (double) strong;
        int now = Math.max(Math.max(line, 0), Math.min(BOUNDS.length, since / BOUND));
        if (strong >= 4 && left < 0.4) {
            now = BOUNDS.length; // whoever is left goes for it
        }
        boolean on = now != line;
        if (on && line >= 0) {
            calls(here, foe, now == BOUNDS.length ? "new_order_charge" : "new_order_advance", "signal_attack", "advance");
        }
        line = now;
        if (on && TELLS) {
            dev.halo3mc.Halo3Mod.LOGGER.info("Lines: {} of {} come for {}, bound {}", here.size(), strong, middle, now);
        }
        for (HaloMobEntity m : here) {
            boolean stays = row(m, 0) < 0.0 || m.faction().id().startsWith("jackal"); // they shoot while the others go
            int own = stays ? Math.max(0, now - 1) : now;
            if (!on && m.keeps() != null || m.brain().target == null && m.ordered() != null && !on) {
                continue;
            }
            if (own >= BOUNDS.length) {
                m.keep(null);
                m.order(middle);
                continue;
            }
            Vec3 to = m.position().subtract(middle).multiply(1.0, 0.0, 1.0);
            double far = to.length();
            if (far < BOUNDS[own]) {
                m.keep(null);
                continue;
            }
            to = to.normalize();
            List<Vec3> spots = spots(level, m, middle.add(to.scale(BOUNDS[own] + m.getRandom().nextDouble() * 4.0)), new Vec3(-to.z, 0.0, to.x));
            m.keep(spots);
            m.order(spots.isEmpty() ? middle : spots.getFirst());
        }
    }

    // ------------------------------------------------------------------ the word

    /** The highest of them says it, where the others can hear. */
    private static void calls(List<HaloMobEntity> here, Brain.Known foe, String word, String... gesture) {
        HaloMobEntity leads = here.stream().filter(m -> m.brain().mind != null).max(Comparator.comparingInt(Brain::rank)).orElse(null);
        if (leads == null) {
            return;
        }
        Entity about = foe == null ? null : foe.who;
        leads.brain().speech.say(word, about);
        if (!leads.busyHands() && !leads.busy()) {
            leads.perform(false, null, gesture);
        }
    }
}
