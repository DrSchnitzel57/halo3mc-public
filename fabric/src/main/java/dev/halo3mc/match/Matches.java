package dev.halo3mc.match;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.Wilds;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

/** All matches there are, one to a map at most, and what the rest of the game has to ask about them. */
public final class Matches {
    private static final Map<ServerLevel, Match> ALL = new WeakHashMap<>();

    private Matches() {
    }

    public static void register() {
        MatchNet.register();
        Lobby.register();
        Rotation.register();
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            Match m = ALL.get(level);
            if (m == null) {
                return;
            }
            m.tick();
            if (m.over()) {
                end(m);
            }
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((who, source, amount) -> {
            Match m = who instanceof ServerPlayer p ? holding(p) : null;
            if (m == null) {
                return true;
            }
            // Nobody in a match ever dies the way Minecraft has it, which would send him elsewhere.
            Seat s = m.seat(who);
            who.setHealth(who.getMaxHealth());
            if (s.body == who && m.stage == Match.Stage.PLAY) {
                m.died(s, source);
            } else {
                Players.lift(m, s, (ServerPlayer) who);
            }
            return false;
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((old, now, alive) -> {
            Match m = holding(now);
            if (m != null) {
                m.join(now, -1);
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((who, source) -> {
            if (who instanceof Rival r && r.match() != null && r.seat().body == r) {
                r.match().died(r.seat(), source);
            } else if (who instanceof dev.halo3mc.entity.HaloMobEntity mob) {
                Match m = of(who.level());
                if (m != null) {
                    m.mode.slain(mob, m.seat(source.getEntity()), source);
                }
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer p = handler.player;
            Match m = in(server, p);
            if (m != null) {
                m.join(p, -1);
            } else {
                if (Lobby.ours(server) || Wilds.is(p.level())) {
                    Lobby.home(p);
                } else {
                    Kept.give(p); // the match he left is long over
                }
                Rotation.welcomes(p);
            }
        });
        // While he is still there and before he is saved. The connection's own event comes from the thread of the network, in the
        // middle of whatever the server is doing.
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.LEAVE.register(p -> {
            Match m = of(p.level());
            Seat s = m == null ? null : m.seat(p);
            if (s != null) {
                m.leave(s, p, false);
                if (!m.peopled() && !Rotation.runs()) {
                    end(m);
                }
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            Wilds.drop(server);
            for (Match m : new ArrayList<>(ALL.values())) {
                if (m.level.getServer() == server) {
                    m.close();
                }
            }
            ALL.clear();
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> mayBreak(level) || player.hasInfiniteMaterials());
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> level instanceof ServerLevel server && of(server) != null && !player.hasInfiniteMaterials()
                ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    /** The match played in a level, or null. */
    public static Match of(Level level) {
        return level instanceof ServerLevel server ? ALL.get(server) : null;
    }

    public static List<Match> all(MinecraftServer server) {
        return ALL.values().stream().filter(m -> m.level.getServer() == server).toList();
    }

    /** The match somebody has a place in, or null. */
    static Match in(MinecraftServer server, ServerPlayer p) {
        return all(server).stream().filter(m -> m.stage != Match.Stage.OVER && m.seat(p.getUUID()) != null).findFirst().orElse(null);
    }

    /** The match somebody is in, even when it is over and only its result is shown; or null. */
    private static Match holding(ServerPlayer p) {
        return all(p.level().getServer()).stream().filter(m -> m.holds(p)).findFirst().orElse(null);
    }

    /** Whether somebody has a place in one, wherever he is. */
    public static boolean busy(ServerPlayer p) {
        return holding(p) != null;
    }

    /** Whether somebody is playing one right now. */
    public static boolean plays(Entity who) {
        Match m = who == null ? null : of(who.level());
        return m != null && m.seat(who) != null;
    }

    public static Traits traits(Entity who) {
        Match m = who == null ? null : of(who.level());
        Seat s = m == null ? null : m.seat(who);
        return s == null ? Traits.SAME : s.traits;
    }

    /**
     * Begins one.
     *
     * @return what is wrong, or null when it goes ahead
     */
    static String begin(MinecraftServer server, Setup setup, List<ServerPlayer> players, Map<java.util.UUID, Integer> teams) {
        MatchFile file = MatchFile.get();
        if (file == null || file.variant(setup.kind(), setup.number()) == null) {
            return "Your Halo files have no rules for that game";
        }
        if (setup.kind().equals(Royale.KIND) && !Wilds.is(setup.map())) {
            return "That game needs a whole world to fall onto";
        }
        if (Wilds.made(setup.map())) {
            // The land has to be made first; whoever is still there then plays on it.
            return Wilds.prepare(server, setup.map(), setup.places(), setup.kind().equals(Royale.KIND), field -> {
                String wrong = begin(Wilds.level(server, setup.map()), setup, file, players.stream().map(p -> server.getPlayerList().getPlayer(p.getUUID()))
                        .filter(java.util.Objects::nonNull).toList(), teams);
                if (wrong != null) {
                    Wilds.over(Wilds.level(server, setup.map()));
                    Lobby.failed(server, wrong);
                }
            }, wrong -> Lobby.failed(server, wrong));
        }
        ServerLevel level = Arenas.level(server, setup.map());
        if (level == null) {
            return "That map is not in this world";
        }
        return begin(level, setup, file, players, teams);
    }

    private static String begin(ServerLevel level, Setup setup, MatchFile file, List<ServerPlayer> players, Map<java.util.UUID, Integer> teams) {
        Match old = of(level);
        if (old != null && !old.peopled()) {
            end(old);
        } else if (old != null) {
            return "Somebody is playing there already";
        }
        Match m = new Match(level, setup.map(), setup, file);
        if (!m.mode.fits()) {
            m.close();
            return "That game cannot be played there";
        }
        ALL.put(level, m);
        for (ServerPlayer p : players) {
            m.join(p, teams.getOrDefault(p.getUUID(), -1));
        }
        m.fill();
        return null;
    }

    static void end(Match m) {
        List<java.util.UUID> stayed = m.seats.stream().filter(s -> s.here && !s.bot).map(s -> s.id).toList();
        ALL.remove(m.level, m);
        m.close();
        if (m.field != null) {
            Wilds.over(m.level);
        }
        Lobby.finished(m.level.getServer(), stayed);
    }

    /** Takes somebody out of a match and back to where he came from; nothing when he is not in it. */
    static void leave(Match m, ServerPlayer p) {
        if (!m.holds(p)) {
            return;
        }
        m.leave(m.seat(p.getUUID()), p, true);
        MatchNet.nothing(p);
        if (!m.peopled() && !Rotation.runs()) {
            end(m);
        }
    }

    /** Ends all there are. @return how many */
    public static int stop(MinecraftServer server) {
        List<Match> all = all(server);
        all.forEach(Matches::end);
        return all.size();
    }

    /** What a player asks for. */
    static void ask(ServerPlayer p, String what) {
        Match m = of(p.level());
        Seat s = m == null ? null : m.seat(p);
        if (s == null) {
            return;
        }
        if (what.equals("leave")) {
            Lobby.quit(p);
            return;
        }
        if (what.equals("sees")) {
            s.sees = true;
            return;
        }
        if (!s.alive() || m.stage != Match.Stage.PLAY) {
            return;
        }
        switch (what) {
            case "swap" -> {
                if (!m.mode.carries(s) && !m.mode.use(s)) {
                    Pack.swap(m, p);
                }
            }
            case "left" -> {
                if (m.mode.carries(s)) {
                    m.mode.drop(s);
                } else {
                    Pack.left(m, p);
                }
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ what others ask

    /** Whether two of them are out to get each other. Says nothing about anybody outside a match. */
    public static boolean foes(Entity a, Entity b) {
        Match m = a == null || b == null || a == b ? null : of(a.level());
        Seat s = m == null ? null : m.seat(a), o = m == null ? null : m.seat(b);
        return s != null && o != null && !s.friend(o);
    }

    /** Whether blocks can be broken here. */
    public static boolean mayBreak(Level level) {
        Match m = of(level);
        return m == null || m.setup.breaks();
    }

    /** What a blow between two of them comes to. */
    public static float scaled(ServerLevel level, Entity by, Entity on, float amount) {
        Match m = of(level);
        if (m == null) {
            return amount;
        }
        Seat b = m.seat(by), v = m.seat(on);
        if (v == null) {
            return b == null ? amount : amount * b.traits.deals;
        }
        if (m.stage != Match.Stage.PLAY || b != null && b != v && b.friend(v) && !m.setup.hurts()) {
            return 0.0f;
        }
        return amount * v.traits.takes * (b == null ? 1.0f : b.traits.deals) * (b != null && b != v && b.bot && v.bot ? m.mode.between() : 1.0f);
    }

    /** Whether Halo's difficulty has a say here; between players everybody is worth the same. */
    public static boolean even(ServerLevel level) {
        return of(level) != null;
    }

    public static void hurt(LivingEntity victim, Entity by, float much) {
        Match m = of(victim.level());
        if (m != null) {
            m.hurt(victim, by, much);
        }
    }

    /** Somebody walks over something in a match. @return whether that has been seen to */
    public static boolean touches(ServerPlayer p, HaloGroundWeaponEntity e) {
        Match m = of(p.level());
        Seat s = m == null ? null : m.seat(p);
        if (s == null) {
            return m != null;
        }
        if (s.alive() && s.traits.mayTake && !m.mode.keeps(e) && !m.mode.carries(s)) {
            if (m.setup.survival()) {
                Pack.touchSurvival(p, e);
            } else {
                Pack.touch(p, e);
            }
        }
        return true;
    }

    /** @return whether a match has given one of the coloured balls to somebody */
    public static boolean power(Entity who, String colour) {
        Match m = of(who.level());
        return m != null && m.power(who, colour);
    }

    /** Somebody has thrown somebody else from the seat he drives a machine from. */
    public static void jacked(Entity who, Entity victim, String machine) {
        Match m = of(who.level());
        Seat a = m == null ? null : m.seat(who), b = m == null ? null : m.seat(victim);
        if (a != null && b != null && !a.friend(b)) {
            Feats.jacked(m, a, b, machine);
        }
    }

    /** Whether somebody may take the wheel, or any seat at all. */
    public static boolean rides(Entity who, boolean drives) {
        Match m = of(who.level());
        Seat s = m == null ? null : m.seat(who);
        return s == null || s.traits.vehicles >= (drives ? 2 : 1);
    }

    public static boolean endless(Entity who) {
        return traits(who).endless;
    }

}
