package dev.halo3mc.arms;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** Remembers what was fired, struck and blown up in a level, for tests to ask about. */
public final class ShotWatch implements Consumer<ShotEvents.Event>, AutoCloseable {
    /** A volley and when it was told of. */
    public record Shot(Volley volley, long tick) {
    }

    public final List<Shot> shots = new ArrayList<>();
    public final List<ShotEvents.Met> met = new ArrayList<>();
    public final List<ShotEvents.Burst> bursts = new ArrayList<>();
    private final Map<UUID, Integer> asked = new HashMap<>();
    private final ServerLevel level;

    private ShotWatch(ServerLevel level) {
        this.level = level;
    }

    public static ShotWatch in(ServerLevel level) {
        ShotWatch w = new ShotWatch(level);
        Shots.of(level).listen(w);
        return w;
    }

    /** Takes everything out of the air in a box, so that one test does not hit the next. */
    public static void clear(net.minecraft.world.level.Level level, net.minecraft.world.phys.AABB box) {
        Shots.of((ServerLevel) level).vanish(f -> box.contains(f.at));
    }

    @Override
    public void accept(ShotEvents.Event e) {
        switch (e) {
            case ShotEvents.Fired f -> shots.add(new Shot(f.volley(), level.getGameTime()));
            case ShotEvents.Met m -> met.add(m);
            case ShotEvents.Burst b -> bursts.add(b);
            default -> {
            }
        }
    }

    /** What somebody fired since this was last asked about them. */
    public List<Volley> news(Entity who) {
        int from = asked.getOrDefault(who.getUUID(), 0);
        asked.put(who.getUUID(), shots.size());
        return shots.subList(from, shots.size()).stream().map(Shot::volley).filter(v -> v.owner() == who.getId()).toList();
    }

    /** Everything somebody fired. */
    public List<Shot> by(Entity who) {
        return shots.stream().filter(s -> s.volley().owner() == who.getId()).toList();
    }

    @Override
    public void close() {
        Shots.of(level).ignore(this);
    }
}
