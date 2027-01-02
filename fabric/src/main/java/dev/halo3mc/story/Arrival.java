package dev.halo3mc.story;

import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The first fight: a while after somebody has climbed out of the {@link Wreck} a Phantom comes to see what fell down. Whom it brings looks at the
 * ship, and notices nobody who keeps his distance and his finger off the trigger.
 */
public final class Arrival {
    /** Quiet ticks before it comes, and how long it waits for a place to land at most. */
    private static final int QUIET = 400, PATIENCE = 1200;

    /** How far off the ship's own way it comes, in degrees. */
    private static final float ROUND = 62.0f;

    /** What the wreck remembers once they are there. */
    private static final String CAME = "came";

    private enum Stage { QUIET, COMES, LOOKS, FIGHT, AFTER }

    private static Arrival on;

    private final ServerLevel level;
    private final Wreck wreck;
    private final int wait;
    private final List<UUID> foes = new ArrayList<>();
    private Stage stage = Stage.QUIET;
    private HaloDropship ship;
    private int since;
    private int many, killed;
    /** Whether the two Grunts have been heard. */
    private boolean heard;

    private Arrival(ServerLevel level, int wait) {
        this.level = level;
        this.wait = wait;
        wreck = Wreck.of(level.getServer());
    }

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (on != null && on.over()) {
                on = null;
                Deck.wanted(server);
            } else if (on == null && server.getTickCount() % 100 == 0 && Campaign.active(server)) {
                resumes(server);
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((who, source) -> {
            if (on != null && on.foes.contains(who.getUUID())) {
                on.killed++;
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> on = null);
    }

    /** @param talk ticks somebody still has something to say */
    static void follows(ServerPlayer p, int talk) {
        on = new Arrival(p.level().getServer().overworld(), talk + QUIET);
    }

    /** The world was closed before it was over. What the Phantom brought is still about then and needs nobody to lead it. */
    private static void resumes(net.minecraft.server.MinecraftServer server) {
        Wreck wreck = Wreck.of(server);
        if (!Deck.there() || !wreck.there() || wreck.step() != Deck.NOTHING) {
            return;
        }
        Arrival again = new Arrival(server.overworld(), QUIET);
        if (again.near() != null) {
            if (wreck.hasSaid(CAME)) {
                Deck.wanted(server);
            } else {
                on = again;
            }
        }
    }

    private ServerPlayer near() {
        ServerPlayer best = null;
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator() && p.position().distanceToSqr(wreck.sill()) < 160.0 * 160.0
                    && (best == null || p.position().distanceToSqr(wreck.sill()) < best.position().distanceToSqr(wreck.sill()))) {
                best = p;
            }
        }
        return best;
    }

    private List<HaloMobEntity> left() {
        List<HaloMobEntity> out = new ArrayList<>();
        for (UUID id : foes) {
            if (level.getEntity(id) instanceof HaloMobEntity mob && mob.isAlive()) {
                out.add(mob);
            }
        }
        return out;
    }

    private void become(Stage next) {
        dev.halo3mc.Halo3Mod.LOGGER.debug("The first fight: {} after {}, {} left", next, since, left().size());
        stage = next;
        since = 0;
    }

    /** @return whether that was all */
    private boolean over() {
        since++;
        ServerPlayer p = near();
        if (p != null && since % 20 == 0) {
            Saga.aim(p, stage == Stage.QUIET || stage == Stage.COMES ? "Look around" : "Drive the scavengers off the Dawn");
        }
        switch (stage) {
            case QUIET -> {
                if (p != null && since > wait && since % 20 == 0) {
                    return !comes() && since > wait + PATIENCE;
                }
            }
            case COMES -> {
                if (!foes.isEmpty() && since > 200) {
                    wreck.says(CAME);
                    become(Stage.LOOKS);
                }
                return since > 2400;
            }
            case LOOKS -> {
                List<HaloMobEntity> left = left();
                if (left.size() < many || left.stream().anyMatch(m -> !m.brain().busy())) {
                    left.forEach(m -> m.brain().busy(false));
                    ship.peaceful(false);
                    if (heard && p != null) {
                        talk(p, "m01_demon", left);
                    }
                    become(Stage.FIGHT);
                } else if (!heard && since > 160 && p != null && since % 20 == 0 && left.stream().anyMatch(m -> m.distanceTo(p) < 42.0f)) {
                    heard = talk(p, "m01_grunts", left);
                }
                many = left.size();
            }
            case FIGHT -> {
                if (left().isEmpty()) {
                    if (killed * 2 >= foes.size()) {
                        become(Stage.AFTER);
                    } else {
                        // Somebody did not live through it, and they went with him. Others come to look.
                        foes.clear();
                        many = 0;
                        killed = 0;
                        become(Stage.QUIET);
                        since = wait - QUIET;
                    }
                }
                return since > 20 * 60 * 15;
            }
            case AFTER -> {
                if (since == 60 && p != null) {
                    Story.show(p, "m01_stragglers", 0);
                }
                // She has to have said it before she asks for something.
                return since > 120 + (Script.scene("m01_stragglers") == null ? 0 : Script.scene("m01_stragglers").ticks(0));
            }
        }
        return false;
    }

    /** Two of them say it, if there still are two. */
    private boolean talk(ServerPlayer p, String scene, List<HaloMobEntity> left) {
        List<HaloMobEntity> grunts = left.stream().filter(m -> m.faction().id().startsWith("grunt")).sorted(java.util.Comparator.comparingDouble(m -> m.distanceToSqr(p))).toList();
        if (grunts.isEmpty()) {
            return false;
        }
        Entity first = grunts.getFirst(), other = grunts.get(Math.min(1, grunts.size() - 1));
        Function<Script.Line, Integer> by = l -> (l.who().equals("flup") ? other : first).getId();
        return Story.show(p, scene, 0, by);
    }

    /** @return whether one is on its way */
    private boolean comes() {
        Vec3 out = Vec3.directionFromRotation(0.0f, wreck.yaw());
        Vec3 zone = Dropships.zone(level, wreck.sill().add(out.scale(62.0)), 0.0, 22.0);
        if (zone == null) {
            return false;
        }
        int hard = level.getDifficulty().getId();
        String[] troops = hard >= 3 ? new String[] {"brute", "brute", "grunt", "grunt", "grunt", "grunt", "grunt", "grunt"}
                : hard == 2 ? new String[] {"brute", "grunt", "grunt", "grunt", "grunt", "grunt"} : new String[] {"brute", "grunt", "grunt", "grunt", "grunt"};
        // It comes round the ship from behind, not through it.
        ship = Dropships.send(level, "phantom", Team.COVENANT, zone, wreck.yaw() + ROUND, Dropships.Load.of("", false, troops), 60, mob -> {
            foes.add(mob.getUUID());
            many++;
            mob.brain().busy(true);
            mob.order(wreck.sill().add(out.scale(26.0 + level.getRandom().nextInt(10))).add(out.yRot((float) Math.PI / 2.0f).scale(level.getRandom().nextInt(25) - 12.0)));
        });
        if (ship != null) {
            ship.peaceful(true);
            become(Stage.COMES);
        }
        return ship != null;
    }
}
